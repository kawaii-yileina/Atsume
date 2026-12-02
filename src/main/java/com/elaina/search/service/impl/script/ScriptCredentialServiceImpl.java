package com.elaina.search.service.impl.script;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.mapper.script.SourceCredentialMapper;
import com.elaina.search.model.entity.script.SourceCredential;
import com.elaina.search.script.crypto.CredentialCipher;
import com.elaina.search.service.script.ScriptCredentialService;

import org.apache.commons.lang3.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 站点凭据实现：保存即 AES-GCM 加密，读取时才解密。
 *
 * 安全约束：任何日志都不输出明文；未配置加密密钥时明确报错。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ScriptCredentialServiceImpl implements ScriptCredentialService {

    private final SourceCredentialMapper credentialMapper;

    private final CredentialCipher credentialCipher;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveCredential(String host, String scriptName, String plainCredential) {
        ThrowUtils.throwIf(StringUtils.isBlank(host), ErrorCode.PARAMS_ERROR, "host 不能为空");
        ThrowUtils.throwIf(StringUtils.isBlank(plainCredential), ErrorCode.PARAMS_ERROR, "凭据不能为空");
        ThrowUtils.throwIf(!credentialCipher.isEnabled(), ErrorCode.OPERATION_ERROR,
                "凭据功能未启用，请检查是否配置了加密密钥");
        String cipherText = credentialCipher.encrypt(plainCredential);
        SourceCredential existing = selectByHost(host);
        if (existing == null) {
            SourceCredential entity = new SourceCredential();
            entity.setHost(host);
            entity.setScriptName(scriptName);
            entity.setCredentialCipher(cipherText);
            credentialMapper.insert(entity);
        } else {
            existing.setScriptName(scriptName);
            existing.setCredentialCipher(cipherText);
            credentialMapper.updateById(existing);
        }
        log.info("credential saved, host={}", host);
    }

    @Override
    @Transactional(readOnly = true)
    public String getCredential(String host) {
        if (!credentialCipher.isEnabled() || StringUtils.isBlank(host)) {
            return null;
        }
        SourceCredential entity = selectByHost(host);
        return entity == null ? null : credentialCipher.decrypt(entity.getCredentialCipher());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteCredential(String host) {
        return credentialMapper.delete(new LambdaQueryWrapper<SourceCredential>()
                .eq(SourceCredential::getHost, host)) > 0;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> listHosts() {
        return credentialMapper.selectList(new LambdaQueryWrapper<SourceCredential>()
                        .select(SourceCredential::getHost))
                .stream()
                .map(SourceCredential::getHost)
                .toList();
    }

    private SourceCredential selectByHost(String host) {
        return credentialMapper.selectOne(new LambdaQueryWrapper<SourceCredential>()
                .eq(SourceCredential::getHost, host));
    }
}
