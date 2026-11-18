package com.elaina.search.service.user;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Locale;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.exception.BusinessException;
import com.elaina.search.exception.ThrowUtils;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

/**
 * 邮箱验证码发送与校验。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class EmailCodeService {

    private static final String CODE_PREFIX = "nexus:email:code:";
    private static final String COOLDOWN_PREFIX = "nexus:email:cooldown:";
    private static final String DAILY_PREFIX = "nexus:email:daily:";
    private static final String ATTEMPT_PREFIX = "nexus:email:attempt:";
    private static final Duration CODE_TTL = Duration.ofMinutes(10);
    private static final Duration COOLDOWN = Duration.ofSeconds(60);
    private static final Duration DAILY_TTL = Duration.ofDays(1);
    private static final int DAILY_LIMIT = 10;
    private static final int MAX_ATTEMPTS = 5;

    private final StringRedisTemplate redisTemplate;

    private final JavaMailSender mailSender;

    @Value("${spring.mail.host:}")
    private String mailHost;

    @Value("${spring.mail.username:}")
    private String mailUsername;

    @Value("${nexus.email.from:}")
    private String mailFrom;

    private final SecureRandom random = new SecureRandom();

    public void send(String email, String purpose) {
        String normalizedEmail = normalizeEmail(email);
        String normalizedPurpose = normalizePurpose(purpose);
        ThrowUtils.throwIf(StrUtil.isBlank(mailHost), ErrorCode.OPERATION_ERROR,
                "邮件服务未配置，请设置 MAIL_HOST 等环境变量");
        String cooldownKey = COOLDOWN_PREFIX + normalizedPurpose + ":" + normalizedEmail;
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(cooldownKey, "1", COOLDOWN);
        ThrowUtils.throwIf(!Boolean.TRUE.equals(acquired), ErrorCode.TOO_MANY_REQUEST_ERROR,
                "验证码发送过于频繁，请稍后再试");

        String dailyKey = DAILY_PREFIX + normalizedPurpose + ":" + normalizedEmail;
        Long daily = redisTemplate.opsForValue().increment(dailyKey);
        if (daily != null && daily == 1L) {
            redisTemplate.expire(dailyKey, DAILY_TTL);
        }
        if (daily != null && daily > DAILY_LIMIT) {
            redisTemplate.delete(cooldownKey);
            throw new BusinessException(ErrorCode.TOO_MANY_REQUEST_ERROR, "今日验证码发送次数已达上限");
        }

        String code = String.format("%06d", random.nextInt(1_000_000));
        String codeKey = CODE_PREFIX + normalizedPurpose + ":" + normalizedEmail;
        redisTemplate.opsForValue().set(codeKey, code, CODE_TTL);
        redisTemplate.delete(ATTEMPT_PREFIX + normalizedPurpose + ":" + normalizedEmail);
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            String from = StrUtil.isNotBlank(mailFrom) ? mailFrom : mailUsername;
            if (StrUtil.isNotBlank(from)) {
                message.setFrom(from);
            }
            message.setTo(normalizedEmail);
            message.setSubject("NexusSearch 邮箱验证码");
            message.setText("你的验证码是：" + code + "\n\n，10 分钟内有效。若非本人操作，请忽略此邮件。");
            mailSender.send(message);
            log.info("email code sent, purpose={}, email={}", normalizedPurpose,
                    maskEmail(normalizedEmail));
        } catch (RuntimeException e) {
            redisTemplate.delete(codeKey);
            redisTemplate.delete(cooldownKey);
            log.warn("email code send failed, email={}, reason={}", maskEmail(normalizedEmail),
                    e.getMessage());
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "验证码邮件发送失败，请稍后重试");
        }
    }

    public void verify(String email, String code, String purpose) {
        String normalizedEmail = normalizeEmail(email);
        String normalizedPurpose = normalizePurpose(purpose);
        ThrowUtils.throwIf(StrUtil.isBlank(code), ErrorCode.PARAMS_ERROR, "验证码不能为空");
        String codeKey = CODE_PREFIX + normalizedPurpose + ":" + normalizedEmail;
        String expected = redisTemplate.opsForValue().get(codeKey);
        ThrowUtils.throwIf(StrUtil.isBlank(expected), ErrorCode.PARAMS_ERROR, "验证码已过期，请重新获取");

        String attemptKey = ATTEMPT_PREFIX + normalizedPurpose + ":" + normalizedEmail;
        Long attempts = redisTemplate.opsForValue().increment(attemptKey);
        if (attempts != null && attempts == 1L) {
            redisTemplate.expire(attemptKey, CODE_TTL);
        }
        if (attempts != null && attempts > MAX_ATTEMPTS) {
            redisTemplate.delete(codeKey);
            throw new BusinessException(ErrorCode.TOO_MANY_REQUEST_ERROR, "验证码错误次数过多，请重新获取");
        }
        boolean matches = MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                code.trim().getBytes(StandardCharsets.UTF_8));
        ThrowUtils.throwIf(!matches, ErrorCode.PARAMS_ERROR, "验证码错误");
        redisTemplate.delete(codeKey);
        redisTemplate.delete(attemptKey);
    }

    public String normalizeEmail(String email) {
        if (email == null) {
            return "";
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizePurpose(String purpose) {
        String value = purpose == null ? "" : purpose.trim().toUpperCase(Locale.ROOT);
        ThrowUtils.throwIf(!"REGISTER".equals(value) && !"LOGIN".equals(value)
                        && !"RESET".equals(value),
                ErrorCode.PARAMS_ERROR, "验证码用途不合法");
        return value;
    }

    private String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
