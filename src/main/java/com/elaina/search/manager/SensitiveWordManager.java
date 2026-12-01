package com.elaina.search.manager;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import jakarta.annotation.PostConstruct;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * 敏感词管理器（DFA 字典树实现）
 * 词库外置 data/sensitive_words.txt，可通过 load() 热更新
 *
 * @author elaina
 */
@Component
@Slf4j
public class SensitiveWordManager {

    /**
     * 结束标识
     */
    private static final String IS_END = "isEnd";

    /**
     * 词库资源路径
     */
    private static final String WORD_FILE = "sensitive_words.txt";

    @Getter
    private volatile Map<String, Object> dictionary = new HashMap<>();

    @PostConstruct
    public void init() {
        load();
    }

    /**
     * 加载（或热更新）词库
     */
    public synchronized void load() {
        Set<String> words = readWords();
        if (words.isEmpty()) {
            log.warn("sensitive word file empty or missing, path={}", WORD_FILE);
            return;
        }
        Map<String, Object> newDictionary = buildDictionary(words);
        this.dictionary = newDictionary;
        log.info("sensitive words loaded, size={}", words.size());
    }

    /**
     * 判断文本是否包含敏感词
     */
    public boolean contains(String text) {
        return !matchAll(text).isEmpty();
    }

    /**
     * 返回命中的全部敏感词
     */
    public Set<String> matchAll(String text) {
        Set<String> hits = new HashSet<>();
        if (StringUtils.isBlank(text)) {
            return hits;
        }
        for (int i = 0; i < text.length(); i++) {
            int length = matchFrom(dictionary, text.substring(i));
            if (length > 0) {
                hits.add(text.substring(i, i + length));
            }
        }
        return hits;
    }

    /**
     * 脱敏：命中词替换为等长 *
     */
    public String desensitize(String text) {
        if (StringUtils.isBlank(text) || dictionary.isEmpty()) {
            return text;
        }
        StringBuilder builder = new StringBuilder(text);
        for (int i = 0; i < text.length(); i++) {
            int length = matchFrom(dictionary, text.substring(i));
            if (length > 0) {
                builder.replace(i, i + length, "*".repeat(length));
            }
        }
        return builder.toString();
    }

    private int matchFrom(Map<String, Object> dictionary, String text) {
        Map<String, Object> current = dictionary;
        int maxLength = 0;
        for (int i = 0; i < text.length(); i++) {
            Object node = current.get(String.valueOf(text.charAt(i)));
            if (!(node instanceof Map)) {
                break;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> next = (Map<String, Object>) node;
            current = next;
            if (Objects.equals(IS_END, current.get(IS_END))) {
                maxLength = i + 1;
            }
        }
        return maxLength;
    }

    private Map<String, Object> buildDictionary(Set<String> words) {
        Map<String, Object> root = new HashMap<>();
        for (String word : words) {
            Map<String, Object> current = root;
            for (int i = 0; i < word.length(); i++) {
                String ch = String.valueOf(word.charAt(i));
                @SuppressWarnings("unchecked")
                Map<String, Object> next = (Map<String, Object>) current.get(ch);
                if (next == null) {
                    next = new HashMap<>();
                    current.put(ch, next);
                }
                current = next;
            }
            current.put(IS_END, IS_END);
        }
        return root;
    }

    private Set<String> readWords() {
        Set<String> words = new HashSet<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource(WORD_FILE).getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String word = line.trim();
                if (!word.isEmpty() && !word.startsWith("#")) {
                    words.add(word);
                }
            }
        } catch (IOException e) {
            log.warn("read sensitive words failed: {}", e.getMessage());
        }
        return words;
    }

    /**
     * 对外暴露词量，供健康检查展示
     */
    public int wordCount() {
        return countWords(dictionary, 0);
    }

    private int countWords(Map<String, Object> node, int count) {
        for (Map.Entry<String, Object> entry : node.entrySet()) {
            if (IS_END.equals(entry.getKey())) {
                count++;
            } else if (entry.getValue() instanceof Map<?, ?> child) {
                @SuppressWarnings("unchecked")
                Map<String, Object> childMap = (Map<String, Object>) child;
                count = countWords(childMap, count);
            }
        }
        return count;
    }

    /**
     * 批量脱敏便捷方法
     */
    public List<String> desensitizeAll(List<String> texts) {
        if (texts == null) {
            return List.of();
        }
        return texts.stream().map(this::desensitize).toList();
    }
}
