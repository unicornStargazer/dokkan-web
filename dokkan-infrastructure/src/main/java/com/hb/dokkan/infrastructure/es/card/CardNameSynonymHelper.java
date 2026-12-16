package com.hb.dokkan.infrastructure.es.card;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 卡片名称译名、简称同义词与「属性前缀+角色简写」通用解析工具。
 * 词表维护于 classpath:dict/card-name-synonyms.json 与 classpath:dict/card-shorthand-roots.json。
 **/
@Slf4j
public final class CardNameSynonymHelper {

    private static final String SYNONYM_RESOURCE_PATH = "dict/card-name-synonyms.json";
    private static final String SHORTHAND_ROOTS_PATH = "dict/card-shorthand-roots.json";
    private static final int MAX_EXPANDED_TERMS = 12;
    private static final int MAX_SHORTHAND_LENGTH = 6;

    /**
     * 属性前缀到 ES propType 列表的映射（双字精确匹配阵营+属性，单字匹配超/极双阵营）。
     **/
    private static final Map<String, List<String>> PROP_PREFIX_MAP = buildPropPrefixMap();

    /**
     * 预加载的同义词组列表；每组内所有词双向等价。
     **/
    private static final List<List<String>> SYNONYM_GROUPS = loadSynonymGroups();

    /**
     * 预加载的单字角色字根映射（如 技黑 -> 技 + 黑悟空，技巴 -> 技 + 巴达克）。
     **/
    private static final Map<String, List<String>> SHORTHAND_ROOTS = loadShorthandRoots();

    private CardNameSynonymHelper() {
    }

    /**
     * 解析卡片名称查询：同时给出直接同义词展开与可选的「属性+角色简写」组合分支。
     *
     * @param rawKeyword 原始查询关键词
     * @return 解析后的查询计划
     **/
    public static ParsedCardQuery parseQuery(String rawKeyword) {
        if (StringUtils.isBlank(rawKeyword)) {
            return ParsedCardQuery.EMPTY;
        }
        String trimmed = rawKeyword.trim();
        List<String> directKeywords = expandKeywords(trimmed);
        if (trimmed.length() < 2 || trimmed.length() > MAX_SHORTHAND_LENGTH) {
            return new ParsedCardQuery(directKeywords, Collections.emptyList(), Collections.emptyList());
        }
        for (Map.Entry<String, List<String>> entry : PROP_PREFIX_MAP.entrySet()) {
            String prefix = entry.getKey();
            if (!trimmed.startsWith(prefix) || trimmed.length() <= prefix.length()) {
                continue;
            }
            String remainder = trimmed.substring(prefix.length()).trim();
            if (StringUtils.isBlank(remainder)) {
                continue;
            }
            List<String> shorthandKeywords = expandShorthandRemainder(remainder);
            if (!shorthandKeywords.isEmpty()) {
                return new ParsedCardQuery(directKeywords, entry.getValue(), shorthandKeywords);
            }
        }
        return new ParsedCardQuery(directKeywords, Collections.emptyList(), Collections.emptyList());
    }

    /**
     * 将输入关键词按同义词组展开为去重候选词列表（原词始终排在首位）。
     *
     * @param rawKeyword 原始查询关键词
     * @return 展开后的候选关键词列表，最多 {@value #MAX_EXPANDED_TERMS} 条
     **/
    public static List<String> expandKeywords(String rawKeyword) {
        if (StringUtils.isBlank(rawKeyword)) {
            return Collections.emptyList();
        }
        String trimmed = rawKeyword.trim();
        Set<String> expanded = new LinkedHashSet<>();
        expanded.add(trimmed);
        for (List<String> group : SYNONYM_GROUPS) {
            String matchedTerm = findLongestMatch(trimmed, group);
            if (matchedTerm == null) {
                continue;
            }
            for (String alias : group) {
                if (alias.equals(matchedTerm)) {
                    continue;
                }
                String replaced = trimmed.replace(matchedTerm, alias);
                if (StringUtils.isNotBlank(replaced)) {
                    expanded.add(replaced);
                }
                if (expanded.size() >= MAX_EXPANDED_TERMS) {
                    return new ArrayList<>(expanded);
                }
            }
        }
        return new ArrayList<>(expanded);
    }

    private static List<String> expandShorthandRemainder(String remainder) {
        Set<String> candidates = new LinkedHashSet<>();
        List<String> rootTargets = SHORTHAND_ROOTS.get(remainder);
        if (rootTargets != null) {
            for (String target : rootTargets) {
                candidates.addAll(expandKeywords(target));
            }
        } else if (remainder.length() >= 2) {
            // 2 字及以上剩余词（如「力悟饭」「技布罗利」「极技黑空」）直接走同义词展开。
            candidates.addAll(expandKeywords(remainder));
        }
        if (candidates.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> result = new ArrayList<>(candidates);
        return result.size() > MAX_EXPANDED_TERMS ? result.subList(0, MAX_EXPANDED_TERMS) : result;
    }

    private static String findLongestMatch(String keyword, List<String> group) {
        for (String term : group) {
            if (keyword.contains(term)) {
                return term;
            }
        }
        return null;
    }

    private static Map<String, List<String>> buildPropPrefixMap() {
        // 双字精确阵营+属性放前面，优先于单字属性匹配。
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("超速", List.of("超速"));
        map.put("超技", List.of("超技"));
        map.put("超知", List.of("超知"));
        map.put("超力", List.of("超力"));
        map.put("超体", List.of("超体"));
        map.put("极速", List.of("极速"));
        map.put("极技", List.of("极技"));
        map.put("极知", List.of("极知"));
        map.put("极力", List.of("极力"));
        map.put("极体", List.of("极体"));
        map.put("速", List.of("超速", "极速"));
        map.put("技", List.of("超技", "极技"));
        map.put("知", List.of("超知", "极知"));
        map.put("力", List.of("超力", "极力"));
        map.put("体", List.of("超体", "极体"));
        return Collections.unmodifiableMap(map);
    }

    private static List<List<String>> loadSynonymGroups() {
        ClassLoader classLoader = CardNameSynonymHelper.class.getClassLoader();
        try (InputStream input = classLoader.getResourceAsStream(SYNONYM_RESOURCE_PATH)) {
            if (input == null) {
                log.warn("未找到卡片名称同义词词表: {}", SYNONYM_RESOURCE_PATH);
                return Collections.emptyList();
            }
            ObjectMapper mapper = new ObjectMapper();
            List<List<String>> rawGroups = mapper.readValue(input, new TypeReference<>() {
            });
            List<List<String>> normalized = new ArrayList<>();
            for (List<String> rawGroup : rawGroups) {
                if (rawGroup == null || rawGroup.size() < 2) {
                    continue;
                }
                List<String> cleaned = new ArrayList<>();
                for (String term : rawGroup) {
                    if (StringUtils.isNotBlank(term)) {
                        cleaned.add(term.trim());
                    }
                }
                if (cleaned.size() >= 2) {
                    cleaned.sort(Comparator.comparingInt(String::length).reversed());
                    normalized.add(Collections.unmodifiableList(cleaned));
                }
            }
            return Collections.unmodifiableList(normalized);
        } catch (Exception e) {
            log.warn("加载卡片名称同义词词表失败: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    private static Map<String, List<String>> loadShorthandRoots() {
        ClassLoader classLoader = CardNameSynonymHelper.class.getClassLoader();
        try (InputStream input = classLoader.getResourceAsStream(SHORTHAND_ROOTS_PATH)) {
            if (input == null) {
                log.warn("未找到角色简写字根词表: {}", SHORTHAND_ROOTS_PATH);
                return Collections.emptyMap();
            }
            ObjectMapper mapper = new ObjectMapper();
            Map<String, List<String>> rawMap = mapper.readValue(input, new TypeReference<>() {
            });
            Map<String, List<String>> normalized = new LinkedHashMap<>();
            for (Map.Entry<String, List<String>> entry : rawMap.entrySet()) {
                String rootKey = entry.getKey();
                List<String> rawTargets = entry.getValue();
                if (StringUtils.isBlank(rootKey) || rawTargets == null || rawTargets.isEmpty()) {
                    continue;
                }
                List<String> cleaned = new ArrayList<>();
                for (String target : rawTargets) {
                    if (StringUtils.isNotBlank(target)) {
                        cleaned.add(target.trim());
                    }
                }
                if (!cleaned.isEmpty()) {
                    normalized.put(rootKey.trim(), Collections.unmodifiableList(cleaned));
                }
            }
            return Collections.unmodifiableMap(normalized);
        } catch (Exception e) {
            log.warn("加载角色简写字根词表失败: {}", e.getMessage());
            return Collections.emptyMap();
        }
    }

    /**
     * 卡片名称解析结果：支持直接同义词匹配以及「属性+角色简写」组合匹配。
     **/
    @Getter
    public static final class ParsedCardQuery {
        public static final ParsedCardQuery EMPTY = new ParsedCardQuery(
                Collections.emptyList(), Collections.emptyList(), Collections.emptyList());

        private final List<String> directKeywords;
        private final List<String> shorthandPropTypes;
        private final List<String> shorthandKeywords;

        public ParsedCardQuery(List<String> directKeywords, List<String> shorthandPropTypes, List<String> shorthandKeywords) {
            this.directKeywords = directKeywords;
            this.shorthandPropTypes = shorthandPropTypes;
            this.shorthandKeywords = shorthandKeywords;
        }

        public boolean hasShorthand() {
            return !shorthandPropTypes.isEmpty() && !shorthandKeywords.isEmpty();
        }
    }
}
