package com.elaina.search.script;
import com.elaina.search.script.crypto.CredentialCipher;

import java.util.Base64;

import com.elaina.search.config.script.ScriptProperties;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 凭据加解密测试（A4.1 §9.3 L5）：AES-GCM 往返一致、随机 IV、密钥校验
 *
 * @author elaina
 */
class CredentialCipherTest {

    private CredentialCipher newCipher() {
        byte[] key = new byte[32];
        for (int i = 0; i < key.length; i++) {
            key[i] = (byte) i;
        }
        ScriptProperties properties = new ScriptProperties();
        properties.setCredentialKey(Base64.getEncoder().encodeToString(key));
        return new CredentialCipher(properties);
    }

    @Test
    @DisplayName("加解密往返一致，且相同明文两次密文不同（随机 IV）")
    void should_round_trip_with_random_iv() {
        CredentialCipher cipher = newCipher();
        assertTrue(cipher.isEnabled());
        String plain = "PHPSESSID=abc123; other=value";
        String first = cipher.encrypt(plain);
        String second = cipher.encrypt(plain);
        assertNotEquals(first, second);
        assertEquals(plain, cipher.decrypt(first));
        assertEquals(plain, cipher.decrypt(second));
    }

    @Test
    @DisplayName("未配置密钥时功能关闭，加解密直接报错")
    void should_be_disabled_without_key() {
        CredentialCipher cipher = new CredentialCipher(new ScriptProperties());
        assertFalse(cipher.isEnabled());
        assertThrows(IllegalStateException.class, () -> cipher.encrypt("x"));
    }

    @Test
    @DisplayName("密钥长度非法时只关闭凭据功能，不阻断后端启动")
    void should_disable_on_invalid_key_length() {
        ScriptProperties properties = new ScriptProperties();
        properties.setCredentialKey(Base64.getEncoder().encodeToString(new byte[10]));
        CredentialCipher cipher = new CredentialCipher(properties);
        assertFalse(cipher.isEnabled());
        assertThrows(IllegalStateException.class, () -> cipher.encrypt("x"));
    }

    @Test
    @DisplayName("密钥文件被截断成非法 Base64 时降级为关闭凭据功能")
    void should_disable_on_malformed_base64() {
        ScriptProperties properties = new ScriptProperties();
        properties.setCredentialKey("not-base64!!");
        CredentialCipher cipher = new CredentialCipher(properties);
        assertFalse(cipher.isEnabled());
        assertThrows(IllegalStateException.class, () -> cipher.decrypt("x"));
    }
}
