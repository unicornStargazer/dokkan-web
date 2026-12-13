package com.hb.dokkan.service.client;

import com.google.common.util.concurrent.RateLimiter;
import com.hb.dokkan.common.constants.CardSyncConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.dto.data.kx.*;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.common.utils.DateUtils;
import com.hb.dokkan.common.utils.JsonUtils;
import com.hb.dokkan.config.kx.KxWikiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeoutException;

/**
 * @Description KX Wiki 客户端，统一限速、重试、繁转简和失败日志
 * @Author Codex
 * @Date 2026/11/8
 **/
@Component
@Slf4j
public class KxWikiClient {
    /**
     * KX Wiki 专用 HTTP 客户端。
     **/
    private final WebClient webClient;
    /**
     * KX Wiki 地址、区域、语言及限速重试配置。
     **/
    private final KxWikiProperties properties;
    /**
     * 所有 KX Wiki 端点共用的进程内请求限速器。
     **/
    private final RateLimiter rateLimiter;

    /**
     * 初始化进程内共享的限速器；非法配置阻止客户端启动。
     **/
    public KxWikiClient(@Qualifier("kxWikiWebClient") WebClient webClient, KxWikiProperties properties) {
        if (!isValidConfiguration(properties)) {
            throw new IllegalArgumentException(CardSyncConstants.KX_WIKI_INVALID_CONFIG_MESSAGE);
        }
        this.webClient = webClient;
        this.properties = properties;
        this.rateLimiter = RateLimiter.create(properties.getPermitsPerSecond());
    }

    /**
     * 依次校验共享限速、单次超时和重试次数的有效范围。
     **/
    private static boolean isValidConfiguration(KxWikiProperties properties) {
        if (properties.getPermitsPerSecond() <= 0) {
            return false;
        } else if (properties.getTimeoutMills() <= 0) {
            return false;
        } else {
            return properties.getRetryTimes() >= 0;
        }
    }

    /**
     * 查询 status；请求或解析失败时返回空 Optional，不更新同步水位。
     **/
    public Optional<KxWikiStatusDTO> getStatus() {
        return get(CardSyncConstants.KX_WIKI_STATUS_PATH, KxWikiStatusDTO.class);
    }

    /**
     * 读取卡片分页；失败抛业务异常，禁止把失败页当作列表结束。
     **/
    public KxWikiPageResponse<KxWikiCardListItemDTO> listCards(int page) {
        return getPage(CardSyncConstants.KX_WIKI_CARDS_PATH, page, properties.getLang(),
                CardSyncConstants.KX_WIKI_CARDS_FIELD, KxWikiCardListItemDTO.class);
    }

    /**
     * 查询国际服最新数据库批次；请求、解析或必要字段缺失时抛错，不确认指纹。
     *
     * @return 包含新卡和新极限路线的批次
     **/
    public KxWikiLatestDdlDTO getLatestDdl() {
        KxWikiLatestDdlDTO response = get(CardSyncConstants.KX_WIKI_LATEST_DDL_PATH, KxWikiLatestDdlDTO.class)
                .orElseThrow(() -> new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR));
        if (!isValidLatestDdl(response)) {
            log.error("KX Wiki invalid latest batch, path={}", CardSyncConstants.KX_WIKI_LATEST_DDL_PATH);
            throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR);
        }
        return response;
    }

    /**
     * 逐项验证批次指纹和候选数组，禁止将不完整响应当成空批次。
     **/
    private boolean isValidLatestDdl(KxWikiLatestDdlDTO response) {
        if (response.getFingerprint() == null || response.getFingerprint().isBlank()) {
            return false;
        } else if (response.getNewUnits() == null) {
            return false;
        } else {
            return response.getNewEzas() != null;
        }
    }

    /**
     * 查询时间线分页或完整日期；复用共享限速、超时和重试，失败抛业务异常。
     *
     * @param page 查询页码
     * @param day 可选 ISO 日期，用于补取截断分组
     * @return 已验证可用的时间线页
     **/
    public KxWikiTimelineDTO getCardTimeline(int page, String day) {
        Optional<String> raw = request(CardSyncConstants.KX_WIKI_TIMELINE_PATH, page, properties.getLang(),
                CardSyncConstants.KX_WIKI_DAY_PARAM, day);
        KxWikiTimelineDTO response = parse(raw, KxWikiTimelineDTO.class)
                .orElseThrow(() -> new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR));
        if (!isValidTimeline(response)) {
            log.error("KX Wiki invalid timeline, page={}, day={}", page, day);
            throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR);
        }
        response.getGroups().forEach(this::validateTimelineGroup);
        return response;
    }

    /**
     * 补取被截断的一天并校验总数，缺失或仍截断时失败，禁止漏卡后确认水位。
     *
     * @param group 分页中的日期分组
     * @return 当天完整开放记录
     **/
    public KxWikiTimelineGroupDTO completeTimelineGroup(KxWikiTimelineGroupDTO group) {
        validateTimelineGroup(group);
        if (!Boolean.TRUE.equals(group.getTruncated())) {
            return group;
        }
        KxWikiTimelineDTO response = getCardTimeline(1, group.getDate());
        KxWikiTimelineGroupDTO complete = response.getGroups().stream()
                .filter(item -> Objects.equals(item.getDate(), group.getDate())).findFirst()
                .orElseThrow(() -> new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR));
        if (Boolean.TRUE.equals(complete.getTruncated()) || !Objects.equals(complete.getTotal(), group.getTotal())) {
            log.error("KX Wiki incomplete timeline day, day={}", group.getDate());
            throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR);
        }
        return complete;
    }

    /**
     * 校验日期与当天记录，完整分组必须与声明数量相符。
     **/
    private void validateTimelineGroup(KxWikiTimelineGroupDTO group) {
        try {
            DateUtils.parseIsoDate(group.getDate());
            if (!isValidTimelineGroup(group)) {
                throw new IllegalArgumentException("Incomplete timeline group");
            }
        } catch (RuntimeException exception) {
            log.error("KX Wiki invalid timeline group", exception);
            throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR, exception);
        }
    }

    /**
     * 分支校验数组、条目标识和完整性标记，空数组只允许 total 为零。
     **/
    private boolean isValidTimelineGroup(KxWikiTimelineGroupDTO group) {
        if (group.getItems() == null || group.getTotal() == null) {
            return false;
        } else if (group.getTruncated() == null) {
            return false;
        } else if (group.getItems().stream().anyMatch(item -> item == null || item.getId() == null)) {
            return false;
        } else if (Boolean.TRUE.equals(group.getTruncated())) {
            return group.getTotal() >= group.getItems().size();
        } else {
            return group.getTotal() == group.getItems().size();
        }
    }

    /**
     * 校验时间线可用状态、页数和分组，防止失败响应推进水位。
     **/
    private boolean isValidTimeline(KxWikiTimelineDTO response) {
        if (!Boolean.TRUE.equals(response.getAvailable())) {
            return false;
        } else if (response.getPages() == null || response.getPages() < 1) {
            return false;
        } else {
            return response.getGroups() != null;
        }
    }

    /**
     * 查询单字段原画 URL；不请求 enrichment 或 extras 数据。
     **/
    public Optional<String> getCardArtworkUrl(long cardId) {
        return Optional.ofNullable(getCardArtworkUrls(cardId).get(cardId));
    }

    /**
     * 请求本体卡片详情并一次提取本体与所有形态的原画 URL，避免对形态 ID 发起非法查询。
     *
     * @param baseCardId 本体卡片 ID
     * @return 按卡片 ID 映射的有效原画 URL，源站未提供原画的卡片不包含在结果中
     **/
    public Map<Long, String> getCardArtworkUrls(long baseCardId) {
        Optional<Map<String, Object>> response = getCardArtworkResponse(baseCardId);
        Map<String, Object> detail = response.orElseThrow(
                () -> new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR));
        Object sourceCardId = detail == null ? null : detail.get("id");
        if (!(sourceCardId instanceof Number number) || number.longValue() != baseCardId) {
            throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR);
        }
        Map<Long, String> urls = new LinkedHashMap<>();
        String baseUrl = extractArtworkUrl(detail.get("artwork"), detail.get("artwork_url"));
        if (baseUrl != null) {
            urls.put(baseCardId, baseUrl);
        }
        Object artworkValue = detail.get("artwork");
        if (artworkValue instanceof Map<?, ?> artwork) {
            collectFormArtworkUrls(artwork.get("forms"), urls);
        }
        collectLegacyFormArtworkUrls(detail.get("forms"), urls);
        return urls;
    }

    /**
     * 提取单个原画对象或扁平字段中的 URL，兼容 artwork_url 与 url 两种键名。
     **/
    private String extractArtworkUrl(Object artworkValue, Object directArtworkUrl) {
        String direct = readOptionalString(directArtworkUrl);
        if (direct != null) {
            return direct;
        }
        if (artworkValue == null) {
            return null;
        }
        if (!(artworkValue instanceof Map<?, ?> artwork)) {
            throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR);
        }
        String nestedArtworkUrl = readOptionalString(artwork.get("artwork_url"));
        if (nestedArtworkUrl != null) {
            return nestedArtworkUrl;
        }
        return readOptionalString(artwork.get("url"));
    }

    /**
     * 从本体 artwork.forms 列表提取各形态卡片的原画 URL。
     **/
    private void collectFormArtworkUrls(Object formsValue, Map<Long, String> target) {
        if (formsValue == null) {
            return;
        }
        if (!(formsValue instanceof List<?> forms)) {
            throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR);
        }
        for (Object item : forms) {
            if (!(item instanceof Map<?, ?> formArtwork)) {
                throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR);
            }
            Object cardIdValue = formArtwork.get("card_id");
            if (!(cardIdValue instanceof Number cardId)) {
                continue;
            }
            String url = extractArtworkUrl(formArtwork, null);
            if (url != null) {
                target.putIfAbsent(cardId.longValue(), url);
            }
        }
    }

    /**
     * 兼容旧结构中挂在顶层 forms[].artwork 或 forms[].artwork_url 的形态原画。
     **/
    private void collectLegacyFormArtworkUrls(Object formsValue, Map<Long, String> target) {
        if (!(formsValue instanceof List<?> forms)) {
            return;
        }
        for (Object item : forms) {
            if (!(item instanceof Map<?, ?> form)) {
                continue;
            }
            Object cardIdValue = form.get("card_id");
            if (!(cardIdValue instanceof Number cardId)) {
                continue;
            }
            String url = extractArtworkUrl(form.get("artwork"), form.get("artwork_url"));
            if (url != null) {
                target.putIfAbsent(cardId.longValue(), url);
            }
        }
    }

    /**
     * 校验可选字符串字段，非字符串视为上游结构异常。
     **/
    private String readOptionalString(Object value) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof String text)) {
            throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR);
        }
        return org.apache.commons.lang3.StringUtils.trimToNull(text);
    }

    /**
     * 仅读取原画回填所需的卡片详情 JSON map；跳过繁转简以降低回填 CPU 与内存开销。
     **/
    private Optional<Map<String, Object>> getCardArtworkResponse(long cardId) {
        Optional<String> raw = request(String.format(CardSyncConstants.KX_WIKI_CARD_DETAIL_PATH, cardId),
                null, properties.getLang(), null, null, false);
        if (raw.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(JsonUtils.json2Map(raw.get(), String.class, Object.class));
        } catch (RuntimeException exception) {
            throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR, exception);
        }
    }

    /**
     * 查询卡片详情，保留原始 JSON 供内容 hash 使用；失败返回空 Optional。
     **/
    public Optional<KxWikiCardDetailDTO> getCardDetail(long cardId) {
        Optional<String> raw = request(String.format(CardSyncConstants.KX_WIKI_CARD_DETAIL_PATH, cardId), null, properties.getLang());
        return parse(raw, KxWikiCardDetailDTO.class).map(detail -> {
            detail.setSourceJson(raw.orElseThrow());
            return detail;
        });
    }

    /**
     * 查询必杀 enrichment；失败返回空 Optional，不写入缺少倍率的卡片。
     **/
    public Optional<KxWikiEnrichmentDTO> getEnrichment(long cardId) {
        Optional<String> raw = request(String.format(CardSyncConstants.KX_WIKI_CARD_ENRICHMENT_PATH, cardId), null, properties.getLang());
        return parse(raw, KxWikiEnrichmentDTO.class).map(enrichment -> {
            enrichment.setSourceJson(raw.orElseThrow());
            return enrichment;
        });
    }

    /**
     * 查询极限开放日期 extras；失败返回空 Optional。
     **/
    public Optional<KxWikiExtrasDTO> getExtras(long cardId) {
        Optional<String> raw = request(String.format(CardSyncConstants.KX_WIKI_CARD_EXTRAS_PATH, cardId), null, properties.getLang());
        return parse(raw, KxWikiExtrasDTO.class).map(extras -> {
            extras.setSourceJson(raw.orElseThrow());
            return extras;
        });
    }

    /**
     * 获取指定页的挑战活动目录原始结构；源请求或 JSON 解析失败时抛业务异常。
     *
     * @param page 源站页码
     * @return 挑战目录页
     */
    public Map<String, Object> listChallengeEvents(int page) {
        String raw = request(CardSyncConstants.KX_WIKI_EVENTS_PATH, page, properties.getLang(),
                CardSyncConstants.KX_WIKI_GROUP_PARAM, CardSyncConstants.KX_WIKI_CHALLENGE_GROUP_ID)
                .orElseThrow(() -> new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR));
        return parseMap(raw, CardSyncConstants.KX_WIKI_EVENTS_PATH);
    }

    /**
     * 获取挑战活动的关卡与难度目录。
     *
     * @param eventId 源活动 ID
     * @return 活动详情原始结构
     */
    public Map<String, Object> getChallengeEvent(long eventId) {
        String path = String.format(CardSyncConstants.KX_WIKI_EVENT_DETAIL_PATH, eventId);
        String raw = request(path, null, properties.getLang())
                .orElseThrow(() -> new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR));
        return parseMap(raw, path);
    }

    /**
     * 获取一张难度地图的敌人战斗树；源请求或 JSON 解析失败时抛业务异常。
     *
     * @param mapId 源难度地图 ID
     * @return 地图详情原始结构
     */
    public Map<String, Object> getChallengeMap(long mapId) {
        String path = String.format(CardSyncConstants.KX_WIKI_MAP_DETAIL_PATH, mapId);
        String raw = request(path, null, properties.getLang())
                .orElseThrow(() -> new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR));
        return parseMap(raw, path);
    }

    /**
     * 按语言读取全部分类；失败抛业务异常，已有中文名由持久化层保护。
     **/
    public List<KxWikiReferenceItemDTO> listCategories(String language) {
        return listReference(CardSyncConstants.KX_WIKI_CATEGORIES_PATH, language);
    }

    /**
     * 读取全部链接参考数据；失败抛业务异常。
     **/
    public List<KxWikiReferenceItemDTO> listLinks() {
        return listReference(CardSyncConstants.KX_WIKI_LINKS_PATH, properties.getLang());
    }

    /**
     * 顺序遍历 reference 分页，限定页数防止上游异常造成无限循环。
     **/
    private List<KxWikiReferenceItemDTO> listReference(String path, String language) {
        List<KxWikiReferenceItemDTO> items = new ArrayList<>();
        for (int page = 1; page <= CardSyncConstants.KX_WIKI_MAX_PAGES; page++) {
            KxWikiPageResponse<KxWikiReferenceItemDTO> response = getPage(path, page, language,
                    CardSyncConstants.KX_WIKI_ITEMS_FIELD, KxWikiReferenceItemDTO.class);
            items.addAll(response.getItems());
            if (page >= response.getPages()) {
                return items;
            }
        }
        throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR);
    }

    /**
     * 读取明确字段的分页模型，空页返回空 items，失败页抛业务异常。
     **/
    private <T> KxWikiPageResponse<T> getPage(String path, int page, String language, String field, Class<T> itemType) {
        String raw = request(path, page, language).orElseThrow(() -> new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR));
        try {
            Map<String, Object> values = JsonUtils.json2Map(raw, String.class, Object.class);
            if (!isValidPageResponse(values, field)) {
                throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR);
            }
            KxWikiPageResponse<T> response = new KxWikiPageResponse<>();
            response.setPage(page);
            response.setPages(((Number) values.get(CardSyncConstants.KX_WIKI_PAGES_FIELD)).intValue());
            response.setItems(JsonUtils.convertList(values.get(field), itemType));
            return response;
        } catch (RuntimeException exception) {
            log.error("KX Wiki page parse failed, path={}, page={}", path, page, exception);
            throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR, exception);
        }
    }

    /**
     * 校验分页数组和总页数，防止字段缺失被当作成功空页。
     **/
    private boolean isValidPageResponse(Map<String, Object> values, String itemsField) {
        if (!(values.get(itemsField) instanceof List<?>)) {
            return false;
        } else if (!(values.get(CardSyncConstants.KX_WIKI_PAGES_FIELD) instanceof Number pages)) {
            return false;
        } else {
            return pages.intValue() >= 1;
        }
    }

    /**
     * 单对象 GET 的统一入口。
     **/
    private <T> Optional<T> get(String path, Class<T> type) {
        return parse(request(path, null, properties.getLang()), type);
    }

    /**
     * 在客户端边界转换已解码的中文文本，再按严格 JSON 工具反序列化。
     **/
    private <T> Optional<T> parse(Optional<String> raw, Class<T> type) {
        try {
            return raw.map(value -> JsonUtils.json2Object(value, type));
        } catch (RuntimeException exception) {
            log.error("KX Wiki response parse failed, target={}", type.getSimpleName(), exception);
            return Optional.empty();
        }
    }

    /**
     * 解析挑战接口 JSON 对象，拒绝把格式错误响应当成空对象。
     *
     * @param raw 原始 JSON
     * @param path 接口路径，供日志定位
     * @return JSON 字段映射
     */
    private Map<String, Object> parseMap(String raw, String path) {
        try {
            Map<String, Object> values = JsonUtils.json2Map(raw, String.class, Object.class);
            if (values == null || values.isEmpty()) {
                throw new IllegalArgumentException("Empty object response");
            }
            return values;
        } catch (RuntimeException exception) {
            log.error("KX Wiki challenge response parse failed, path={}", path, exception);
            throw new DokkanBizException(ExceptionErrorCode.GET_WIKI_INFO_ERROR, exception);
        }
    }

    /**
     * 每次尝试都取得共享许可，仅对 429、5xx、超时和网络异常进行退避重试。
     **/
    private Optional<String> request(String path, Integer page, String language) {
        return request(path, page, language, null, null);
    }

    /**
     * 发起带一个额外查询参数的 KX Wiki 请求，仍使用共享限流与重试策略。
     *
     * @param path 请求路径
     * @param page 可选页码
     * @param language 请求语言
     * @param parameterName 额外查询参数名
     * @param parameterValue 额外查询参数值
     * @return 简体化后的 JSON 文本
     */
    private Optional<String> request(String path, Integer page, String language,
                                     String parameterName, Object parameterValue) {
        return request(path, page, language, parameterName, parameterValue, true);
    }

    /**
     * 发起带可选查询参数的 KX Wiki 请求；仅提取 URL 时可跳过全量 JSON 繁转简。
     **/
    private Optional<String> request(String path, Integer page, String language,
                                     String parameterName, Object parameterValue, boolean simplifyText) {
        for (int attempt = 0; attempt <= properties.getRetryTimes(); attempt++) {
            try {
                rateLimiter.acquire();
                String raw = webClient.get().uri(builder -> {
                    builder.path(path).queryParam(CardSyncConstants.KX_WIKI_REGION_PARAM, properties.getRegion())
                            .queryParam(CardSyncConstants.KX_WIKI_LANGUAGE_PARAM, language);
                    if (page != null) {
                        builder.queryParam(CardSyncConstants.KX_WIKI_PAGE_PARAM, page);
                    }
                    if (parameterName != null && parameterValue != null) {
                        builder.queryParam(parameterName, parameterValue);
                    }
                    return builder.build();
                }).retrieve().bodyToMono(String.class).timeout(Duration.ofMillis(properties.getTimeoutMills())).block();
                if (raw == null) {
                    return Optional.empty();
                }
                // 常规同步先解码 JSON 转义再繁转简；纯 URL 提取场景保留原 JSON。
                return Optional.of(simplifyText ? JsonUtils.simplifyJsonText(raw) : raw);
            } catch (RuntimeException exception) {
                boolean retryable = isRetryable(exception);
                if (!retryable || attempt == properties.getRetryTimes()) {
                    log.error("KX Wiki request failed, path={}, page={}, attempt={}", path, page, attempt, exception);
                    return Optional.empty();
                }
                long delay = retryDelay(exception, attempt);
                log.warn("KX Wiki retry, path={}, page={}, delayMs={}", path, page, delay);
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }

    /**
     * 判断异常链是否属于允许重试的瞬时错误。
     **/
    private boolean isRetryable(Throwable exception) {
        if (exception instanceof WebClientResponseException response) {
            return response.getStatusCode().value() == CardSyncConstants.HTTP_TOO_MANY_REQUESTS
                    || response.getStatusCode().is5xxServerError();
        }
        if (exception instanceof WebClientRequestException) {
            return true;
        } else if (exception instanceof TimeoutException) {
            return true;
        } else if (exception.getCause() != null) {
            return isRetryable(exception.getCause());
        } else {
            return false;
        }
    }

    /**
     * 优先使用 429 Retry-After 秒数或 HTTP 日期，否则指数退避。
     **/
    private long retryDelay(RuntimeException exception, int attempt) {
        long backoff = (long) (CardSyncConstants.KX_WIKI_RETRY_DELAY_MILLIS * Math.pow(2, attempt));
        if (exception instanceof WebClientResponseException response
                && response.getStatusCode().value() == CardSyncConstants.HTTP_TOO_MANY_REQUESTS) {
            String retryAfter = response.getHeaders().getFirst(org.springframework.http.HttpHeaders.RETRY_AFTER);
            return DateUtils.retryAfterMillis(retryAfter, backoff);
        }
        return backoff;
    }
}
