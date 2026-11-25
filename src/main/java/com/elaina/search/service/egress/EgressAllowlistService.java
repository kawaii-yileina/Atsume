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

    private volatile boolean loaded = false;

    private final Object loadLock = new Object();

    /**
     * 从数据库加载白名单；第一次判断出网或第一次修改前执行。
     *
     * 启动时不再自动加载：这一步会查一次数据库，只有脚本出网才用得到。
     * 正常启动由后台预热完成。
     */
    public void load() {
        if (loaded) {
            return;
        }
        synchronized (loadLock) {
            if (loaded) {
                return;
            }
            try {
                EgressAllowlistEntity entity = allowlistMapper.selectById(CONFIG_ID);
                if (entity == null || entity.getHosts() == null || entity.getHosts().isBlank()) {
                    replaceCache(scriptProperties.getAllowedHosts());
                } else {
                    replaceCache(objectMapper.readValue(entity.getHosts(), new TypeReference<List<String>>() {
                    }));
                }
            } catch (Exception e) {
                log.warn("load egress allowlist failed, fallback to config: {}", e.getMessage());
                replaceCache(scriptProperties.getAllowedHosts());
            }
            loaded = true;
        }
    }

    /**
     * 启动预热：后台读好白名单，第一次搜索不必再查库。
     */
    public void warmUp() {
        load();
    }

    public List<String> list() {
        load();
        return hosts;
    }

    public boolean isAllowed(String host) {
        if (host == null || host.isBlank()) {
            return false;
        }
        load();
        return hostSet.contains(host.toLowerCase(Locale.ROOT));
    }

    @Transactional(rollbackFor = Exception.class)
    public List<String> update(List<String> input) {
        load();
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
