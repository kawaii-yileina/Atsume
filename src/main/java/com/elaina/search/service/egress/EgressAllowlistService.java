package com.elaina.search.service.egress;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import com.elaina.search.common.ErrorCode;
import com.elaina.search.config.script.ScriptProperties;
import com.elaina.search.exception.ThrowUtils;
import com.elaina.search.mapper.egress.EgressAllowlistMapper;
import com.elaina.search.model.entity.egress.EgressAllowlistEntity;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 出网白名单：数据库持久化，管理员修改后立即生效。
 *
 * @author elaina
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class EgressAllowlistService {

    private static final long CONFIG_ID = 1L;

    private static final int MAX_HOSTS = 500;

    private static final Pattern HOST_PATTERN = Pattern.compile(
            "^(?=.{1,253}$)([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)(\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+$");

    private final EgressAllowlistMapper allowlistMapper;

    private final ObjectMapper objectMapper;

    private final ScriptProperties scriptProperties;

    private volatile List<String> hosts = List.of();

    private volatile Set<String> hostSet = Set.of();

    @PostConstruct
    public void load() {
        try {
            EgressAllowlistEntity entity = allowlistMapper.selectById(CONFIG_ID);
            if (entity == null || entity.getHosts() == null || entity.getHosts().isBlank()) {
                replaceCache(scriptProperties.getAllowedHosts());
                return;
            }
            replaceCache(objectMapper.readValue(entity.getHosts(), new TypeReference<List<String>>() {
            }));
        } catch (Exception e) {
            log.warn("load egress allowlist failed, fallback to config: {}", e.getMessage());
            replaceCache(scriptProperties.getAllowedHosts());
        }
    }

    public List<String> list() {
        return hosts;
    }

    public boolean isAllowed(String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        return hostSet.contains(host.toLowerCase(Locale.ROOT));
    }

    @Transactional(rollbackFor = Exception.class)
    public List<String> update(List<String> input) {
        ThrowUtils.throwIf(input == null, ErrorCode.PARAMS_ERROR, "白名单不能为空");
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String raw : input) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String host = normalize(raw);
            ThrowUtils.throwIf(host == null, ErrorCode.PARAMS_ERROR, "域名格式不正确: " + raw);
            normalized.add(host);
        }
        ThrowUtils.throwIf(normalized.size() > MAX_HOSTS, ErrorCode.PARAMS_ERROR,
                "白名单最多 " + MAX_HOSTS + " 个域名");
        List<String> next = new ArrayList<>(normalized);
        try {
            String json = objectMapper.writeValueAsString(next);
            EgressAllowlistEntity entity = allowlistMapper.selectById(CONFIG_ID);
            if (entity == null) {
                entity = new EgressAllowlistEntity();
                entity.setId(CONFIG_ID);
                entity.setHosts(json);
                allowlistMapper.insert(entity);
            } else {
                entity.setHosts(json);
                allowlistMapper.updateById(entity);
            }
        } catch (Exception e) {
            ThrowUtils.throwIf(true, ErrorCode.SYSTEM_ERROR, "保存出网白名单失败");
        }
        replaceCache(next);
        return hosts;
    }

    private String normalize(String raw) {
        String value = raw.trim().toLowerCase(Locale.ROOT);
        try {
            if (value.contains("://") || value.contains("/")) {
                URI uri = value.contains("://") ? URI.create(value) : URI.create("https://" + value);
                value = uri.getHost();
            } else if (value.contains(":")) {
                value = URI.create("https://" + value).getHost();
            }
        } catch (RuntimeException e) {
            return null;
        }
        if (value == null) {
            return null;
        }
        value = value.replaceAll("\\.$", "");
        return HOST_PATTERN.matcher(value).matches() ? value : null;
    }

    private void replaceCache(List<String> next) {
        List<String> cleaned = next.stream()
                .filter(item -> item != null && !item.isBlank())
                .map(item -> item.trim().toLowerCase(Locale.ROOT))
                .distinct()
                .toList();
        this.hosts = List.copyOf(cleaned);
        this.hostSet = Set.copyOf(cleaned);
    }
}
