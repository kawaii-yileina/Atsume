package com.elaina.search.service.impl.script;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.mapper.script.UserSourceCredentialMapper;
import com.elaina.search.model.entity.script.UserSourceCredential;
import com.elaina.search.script.crypto.CredentialCipher;
import com.elaina.search.service.script.ScriptCredentialService;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用户数据源凭据实现：明文入参 → AES-GCM 加密落库；读取时按需解密
 * 安全约定：本类任何日志都不得出现明文凭据；未配置密钥时明确报错。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ScriptCredentialServiceImpl implements ScriptCredentialService {

    private final UserSourceCredentialMapper credentialMapper;

    private final CredentialCipher credentialCipher;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveCredential(long userId, String host, String scriptName, String plainCredential) {
        ThrowUtils.throwIf(StrUtil.isBlank(host), ErrorCode.PARAMS_ERROR, "host 不能为空");
        ThrowUtils.throwIf(StrUtil.isBlank(plainCredential), ErrorCode.PARAMS_ERROR, "凭据不能为空");
        ThrowUtils.throwIf(!credentialCipher.isEnabled(), ErrorCode.OPERATION_ERROR,
                "凭据功能未启用（服务端未配置加密密钥）");
        String cipherText = credentialCipher.encrypt(plainCredential);
        UserSourceCredential existing = selectByUserAndHost(userId, host);
        if (existing == null) {
            UserSourceCredential entity = new UserSourceCredential();
            entity.setUserId(userId);
            entity.setHost(host);
            entity.setScriptName(scriptName);
            entity.setCredentialCipher(cipherText);
            credentialMapper.insert(entity);
        } else {
            existing.setScriptName(scriptName);
            existing.setCredentialCipher(cipherText);
            credentialMapper.updateById(existing);
        }
        // 仅记录 host 与用户，绝不记录凭据内容
        log.info("credential saved, userId={}, host={}", userId, host);
    }

    @Override
    @Transactional(readOnly = true)
    public String getCredential(long userId, String host) {
        if (!credentialCipher.isEnabled() || StrUtil.isBlank(host)) {
            return null;
        }
        UserSourceCredential entity = selectByUserAndHost(userId, host);
        return entity == null ? null : credentialCipher.decrypt(entity.getCredentialCipher());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteCredential(long userId, String host) {
        return credentialMapper.delete(new LambdaQueryWrapper<UserSourceCredential>()
                .eq(UserSourceCredential::getUserId, userId)
                .eq(UserSourceCredential::getHost, host)) > 0;
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> listHosts(long userId) {
        return credentialMapper.selectList(new LambdaQueryWrapper<UserSourceCredential>()
                        .eq(UserSourceCredential::getUserId, userId)
                        .select(UserSourceCredential::getHost))
                .stream()
                .map(UserSourceCredential::getHost)
                .toList();
    }

    private UserSourceCredential selectByUserAndHost(long userId, String host) {
        return credentialMapper.selectOne(new LambdaQueryWrapper<UserSourceCredential>()
                .eq(UserSourceCredential::getUserId, userId)
                .eq(UserSourceCredential::getHost, host));
    }
}
