package com.elaina.search.script.crypto;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import com.elaina.search.config.script.ScriptProperties;

import org.apache.commons.lang3.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 用户凭据加解密（A4.1 §9.3 L5）：AES-GCM，密文格式 Base64(IV || CipherText)
 * 密钥来自 {@code atsume.script.credential-key}（Base64 编码的 16/24/32 字节），
 * 未配置时凭据功能整体关闭。明文永不落库、永不进日志、永不进模型上下文。
 *
 * @author elaina
 */
@Component
@Slf4j
public class CredentialCipher {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private static final int IV_LENGTH = 12;

    private static final int TAG_LENGTH_BITS = 128;

    private final SecureRandom random = new SecureRandom();

    private final SecretKeySpec key;

    private final boolean enabled;

    public CredentialCipher(ScriptProperties properties) {
        String configured = properties.getCredentialKey();
        String keySource = "atsume.script.credential-key";
        if (StringUtils.isBlank(configured)) {
            // 桌面版首次启动自动生成本地密钥，保证模型 API Key 和用户 Cookie 可以直接保存。
            configured = loadOrCreateKey(properties.getCredentialKeyFile());
            keySource = properties.getCredentialKeyFile();
        }
        if (StringUtils.isBlank(configured)) {
            this.key = null;
            this.enabled = false;
            log.warn("未配置 credential-key 且没有可用的本地密钥文件，用户凭据功能关闭");
            return;
        }
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(configured.trim());
        } catch (IllegalArgumentException e) {
            // 密钥文件被截断或手工改坏时，只关闭凭据功能，不能让整个后端起不来。
            this.key = null;
            this.enabled = false;
            log.error("凭据密钥不是合法的 Base64，用户凭据功能已关闭；请检查 {}", keySource);
            return;
        }
        if (raw.length != 16 && raw.length != 24 && raw.length != 32) {
            this.key = null;
            this.enabled = false;
            log.error("凭据密钥长度非法（{} 字节，需 16/24/32），用户凭据功能已关闭；请检查 {}",
                    raw.length, keySource);
            return;
        }
        this.key = new SecretKeySpec(raw, "AES");
        this.enabled = true;
    }

    /**
     * 读取本地密钥文件；不存在时生成 32 字节随机密钥并落盘。
     * 只把密钥写进数据目录，绝不写入日志或数据库。
     */
    private String loadOrCreateKey(String keyFile) {
        if (StringUtils.isBlank(keyFile)) {
            return null;
        }
        Path path = Path.of(keyFile.trim());
        try {
            if (Files.exists(path)) {
                String existing = Files.readString(path, StandardCharsets.UTF_8).trim();
                if (StringUtils.isNotBlank(existing)) {
                    return existing;
                }
            }
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            byte[] secret = new byte[32];
            random.nextBytes(secret);
            String encoded = Base64.getEncoder().encodeToString(secret);
            Files.writeString(path, encoded, StandardCharsets.UTF_8);
            log.info("已在本地生成凭据密钥文件: {}", path.toAbsolutePath());
            return encoded;
        } catch (IOException e) {
            log.warn("读取或创建本地凭据密钥文件失败: {}, reason={}", path, e.getMessage());
            return null;
        }
    }

    /**
     * 凭据功能是否可用（未配置密钥时为 false，调用方应给出明确提示而非静默失败）
     */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * 加密明文凭据；调用方保证 plainText 非空
     */
    public String encrypt(String plainText) {
        if (!enabled) {
            throw new IllegalStateException("凭据加密未启用（未配置 credential-key）");
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            byte[] cipherText = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + cipherText.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(cipherText, 0, combined, iv.length, cipherText.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("凭据加密失败", e);
        }
    }

    /**
     * 解密密文；密文损坏时抛出，避免返回半截凭据
     */
    public String decrypt(String encoded) {
        if (!enabled) {
            throw new IllegalStateException("凭据加密未启用（未配置 credential-key）");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(encoded);
            if (combined.length <= IV_LENGTH) {
                throw new IllegalArgumentException("密文长度非法");
            }
            byte[] iv = Arrays.copyOfRange(combined, 0, IV_LENGTH);
            byte[] cipherText = Arrays.copyOfRange(combined, IV_LENGTH, combined.length);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            return new String(cipher.doFinal(cipherText), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("凭据解密失败", e);
        }
    }
}
