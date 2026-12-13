package com.hb.dokkan.infrastructure.mysql.challenges;

import com.hb.dokkan.common.constants.CardSyncConstants;
import com.hb.dokkan.common.utils.DateUtils;
import com.hb.dokkan.common.utils.JsonUtils;
import com.hb.dokkan.infrastructure.mysql.challenges.mapper.ChallengeMapper;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * @Description 活动挑战数据持久化访问类
 * @Author Codex
 * @Date 2026/11/9
 **/
@Repository
public class ChallengeRepository {

    /**
     * 挑战域 MyBatis Mapper。
     **/
    private final ChallengeMapper challengeMapper;

    /**
     * 注入挑战域 MyBatis Mapper。
     *
     * @param challengeMapper 挑战数据访问接口
     */
    public ChallengeRepository(ChallengeMapper challengeMapper) {
        this.challengeMapper = challengeMapper;
    }

    /**
     * 幂等保存活动、关卡和难度目录；源 payload 用于兼容未建模字段。
     *
     * @param region 源地区
     * @param language 源语言
     * @param event 活动目录记录
     * @param detail 活动详情
     */
    @Transactional(rollbackFor = Exception.class)
    public void saveDirectory(String region, String language, Map<String, Object> event,
                              Map<String, Object> detail) {
        Map<String, Object> sourceEvent = mapValue(detail.get("event"));
        long eventId = longValue(event.get("id"));
        String eventRecordId = findOrCreateEvent(region, language, event, sourceEvent, eventId);
        challengeMapper.markStagesNotPresent(eventRecordId);
        challengeMapper.markMapsNotPresentByEvent(eventRecordId);
        List<?> stages = listValue(sourceEvent.get("stages"));
        for (int stageIndex = 0; stageIndex < stages.size(); stageIndex++) {
            Map<String, Object> stage = mapValue(stages.get(stageIndex));
            String stageRecordId = saveStage(region, language, eventRecordId, stage, stageIndex);
            List<?> maps = listValue(stage.get("maps"));
            for (int mapIndex = 0; mapIndex < maps.size(); mapIndex++) {
                saveMapDirectory(region, language, stageRecordId,
                        mapValue(maps.get(mapIndex)), mapIndex);
            }
        }
    }

    /**
     * 在单地图事务中原子替换战斗树并更新有效快照状态。
     *
     * @param region 源地区
     * @param language 源语言
     * @param mapId 源难度地图 ID
     * @param detail 地图详情
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean replaceMapSnapshot(String region, String language, long mapId, Map<String, Object> detail) {
        String mapRecordId = findMapId(region, language, mapId);
        String sourceHash = JsonUtils.sourceHash(JsonUtils.object2Json(detail));
        String existingHash = challengeMapper.selectMapSourceHash(mapRecordId);
        if (Objects.equals(sourceHash, existingHash)) {
            challengeMapper.touchMapSyncSuccess(mapRecordId);
            return false;
        }
        List<Object> battles = listValue(detail.get("battles"));
        challengeMapper.deleteEnemiesByMapRecordId(mapRecordId);
        challengeMapper.deletePhasesByMapRecordId(mapRecordId);
        challengeMapper.deleteBattlesByMapRecordId(mapRecordId);
        for (int battleIndex = 0; battleIndex < battles.size(); battleIndex++) {
            Map<String, Object> battle = mapValue(battles.get(battleIndex));
            String battleRecordId = UUID.randomUUID().toString();
            Map<String, Object> battleParams = new HashMap<>();
            battleParams.put("id", battleRecordId);
            battleParams.put("mapRecordId", mapRecordId);
            battleParams.put("battleIndex", battleIndex);
            battleParams.put("battleNumber", intValue(battle.get("number")));
            battleParams.put("space", stringValue(battle.get("space")));
            battleParams.put("bossFlag", booleanValue(battle.get("boss")));
            battleParams.put("attributes", json(battle));
            challengeMapper.insertBattle(battleParams);
            List<Object> rounds = listValue(battle.get("rounds"));
            for (int phaseIndex = 0; phaseIndex < rounds.size(); phaseIndex++) {
                savePhase(battleRecordId, phaseIndex, mapValue(rounds.get(phaseIndex)));
            }
        }
        Map<String, Object> snapshotParams = new HashMap<>();
        snapshotParams.put("sourceAvailable", booleanValue(detail.get("available")));
        snapshotParams.put("sourcePartial", booleanValue(detail.get("partial")));
        snapshotParams.put("captureStatus", stringValue(detail.get("capture_status")));
        snapshotParams.put("dataStatus", Boolean.TRUE.equals(detail.get("partial"))
                ? CardSyncConstants.CHALLENGE_DATA_STATUS_PARTIAL
                : CardSyncConstants.CHALLENGE_DATA_STATUS_CAPTURED);
        snapshotParams.put("lastSyncStatus", CardSyncConstants.CHALLENGE_MAP_SYNC_STATUS_SUCCESS);
        snapshotParams.put("phaseGroupingConfirmed", booleanValue(detail.get("phase_grouping_confirmed")));
        snapshotParams.put("displayType", stringValue(detail.get("display_type")));
        snapshotParams.put("sourceHash", sourceHash);
        snapshotParams.put("sourcePayload", json(without(detail, "battles")));
        snapshotParams.put("lastObservation", json(detail));
        snapshotParams.put("mapRecordId", mapRecordId);
        challengeMapper.updateMapSnapshot(snapshotParams);
        return true;
    }

    /**
     * 记录一次源站未采集观察，保留已存战斗快照。
     *
     * @param region 源地区
     * @param language 源语言
     * @param mapId 源地图 ID
     * @param detail 源地图响应
     */
    public void recordNotCaptured(String region, String language, long mapId, Map<String, Object> detail) {
        Map<String, Object> params = new HashMap<>();
        params.put("sourceAvailable", booleanValue(detail.get("available")));
        params.put("sourcePartial", booleanValue(detail.get("partial")));
        params.put("captureStatus", stringValue(detail.get("capture_status")));
        params.put("lastSyncStatus", CardSyncConstants.CHALLENGE_MAP_SYNC_STATUS_SUCCESS);
        params.put("lastObservation", json(detail));
        params.put("region", region);
        params.put("language", language);
        params.put("mapId", mapId);
        challengeMapper.updateMapNotCaptured(params);
    }

    /**
     * 记录地图请求或校验失败，同时保留地图目录和当前敌人快照。
     *
     * @param region 源地区
     * @param language 源语言
     * @param mapId 源地图 ID
     * @param error 错误摘要
     */
    public void recordMapFailure(String region, String language, long mapId, String error) {
        challengeMapper.updateMapFailure(CardSyncConstants.CHALLENGE_MAP_SYNC_STATUS_FAILED,
                error, region, language, mapId);
    }

    /**
     * 查询活动分页及每个活动下已采集地图数量。
     *
     * @param region 源地区
     * @param language 源语言
     * @param keyword 活动名称关键字
     * @param dataStatus 快照状态筛选
     * @param offset 起始行
     * @param limit 返回行数
     * @return 活动分页记录
     */
    public List<Map<String, Object>> listEvents(String region, String language, String keyword,
                                                String dataStatus, int offset, int limit) {
        return challengeMapper.selectEventPage(
                CardSyncConstants.CHALLENGE_DATA_STATUS_CAPTURED,
                CardSyncConstants.CHALLENGE_DATA_STATUS_PARTIAL,
                region, language, "%" + keyword + "%", dataStatus, offset, limit);
    }

    /**
     * 统计活动挑战列表符合筛选条件的记录数。
     *
     * @param region 源地区
     * @param language 源语言
     * @param keyword 活动名称关键字
     * @param dataStatus 地图快照状态筛选
     * @return 活动总数
     */
    public long countEvents(String region, String language, String keyword, String dataStatus) {
        return challengeMapper.countEvents(region, language, "%" + keyword + "%", dataStatus);
    }

    /**
     * 查询活动目录下按源顺序排列的所有关卡和难度地图。
     *
     * @param region 源地区
     * @param language 源语言
     * @param eventId 活动 ID
     * @return 活动和关卡地图目录
     */
    public Map<String, Object> getEventDetail(String region, String language, long eventId) {
        Map<String, Object> rawEvent = challengeMapper.selectEventDetail(region, language, eventId);
        if (rawEvent == null) {
            throw new EmptyResultDataAccessException(1);
        }
        Map<String, Object> event = new LinkedHashMap<>(rawEvent);
        List<Map<String, Object>> stages = mutableMapList(
                challengeMapper.selectStagesByEvent(region, language, eventId));
        for (Map<String, Object> stage : stages) {
            stage.put("maps", mutableMapList(
                    challengeMapper.selectMapsByStage(region, language, stage.get("stageId"))));
        }
        event.put("stages", stages);
        return event;
    }

    /**
     * 查询一个地图的完整有序战斗阶段及敌人快照。
     *
     * @param region 源地区
     * @param language 源语言
     * @param mapId 源地图 ID
     * @return 地图详情及状态
     */
    public Map<String, Object> getMapDetail(String region, String language, long mapId) {
        Map<String, Object> rawMap = challengeMapper.selectMapDetail(region, language, mapId);
        if (rawMap == null) {
            throw new EmptyResultDataAccessException(1);
        }
        Map<String, Object> map = new LinkedHashMap<>(rawMap);
        List<Map<String, Object>> battles = mutableMapList(
                challengeMapper.selectBattlesByMap(region, language, mapId));
        for (Map<String, Object> battle : battles) {
            List<Map<String, Object>> phases = mutableMapList(
                    challengeMapper.selectPhasesByBattle(battle.get("id")));
            for (Map<String, Object> phase : phases) {
                List<Map<String, Object>> enemies = mutableMapList(
                        challengeMapper.selectEnemiesByPhase(phase.get("id")));
                for (Map<String, Object> enemy : enemies) {
                    enemy.replaceAll(this::decodeJsonColumn);
                }
                phase.put("enemies", enemies);
                phase.remove("id");
            }
            battle.remove("id");
            battle.put("rounds", phases);
        }
        map.remove("mapRecordId");
        map.put("battles", battles);
        return map;
    }

    /**
     * 保存或更新活动记录并返回本地主键。
     */
    private String findOrCreateEvent(String region, String language, Map<String, Object> event,
                                     Map<String, Object> source, long eventId) {
        String id = challengeMapper.selectEventRecordId(region, language, eventId);
        if (id == null) {
            id = UUID.randomUUID().toString();
        }
        Timestamp releaseTime = dateTime(source.get("release_at"));
        Timestamp latestStageTime = dateTime(source.get("latest_stage_at"));
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("region", region);
        params.put("language", language);
        params.put("eventId", eventId);
        params.put("eventName", stringValue(source.getOrDefault("name", event.get("name"))));
        params.put("groupId", intValue(source.getOrDefault("group", event.get("group"))));
        params.put("categoryId", intValue(source.get("category")));
        params.put("stageCount", intValue(source.get("stage_count")));
        params.put("capturedStages", intValue(source.get("captured_stages")));
        params.put("releaseTime", releaseTime);
        params.put("latestStageTime", latestStageTime);
        params.put("orderByTime", latestDateTime(releaseTime, latestStageTime));
        params.put("releaseDateStatus", stringValue(source.get("release_date_status")));
        params.put("sourceUpdatedText", stringValue(source.get("updated")));
        params.put("bannerList", stringValue(source.get("banner_list")));
        params.put("bannerTop", stringValue(source.get("banner_top")));
        params.put("sourceHash", JsonUtils.sourceHash(JsonUtils.object2Json(source)));
        params.put("sourcePayload", json(without(source, "stages")));
        challengeMapper.upsertEvent(params);
        return challengeMapper.selectEventRecordId(region, language, eventId);
    }

    /**
     * 保存活动逻辑关卡元数据并返回本地主键。
     */
    private String saveStage(String region, String language, String eventRecordId,
                             Map<String, Object> stage, int index) {
        long stageId = longValue(stage.get("id"));
        String id = challengeMapper.selectStageRecordId(region, language, stageId);
        if (id == null) {
            id = UUID.randomUUID().toString();
        }
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("eventRecordId", eventRecordId);
        params.put("region", region);
        params.put("language", language);
        params.put("stageId", stageId);
        params.put("stageName", stringValue(stage.get("name")));
        params.put("displayOrder", index);
        params.put("releaseTime", dateTime(stage.get("release_at")));
        params.put("releaseDateStatus", stringValue(stage.get("release_date_status")));
        params.put("attributes", json(without(stage, "maps")));
        challengeMapper.upsertStage(params);
        return challengeMapper.selectStageRecordId(region, language, stageId);
    }

    /**
     * 保存活动难度目录并返回地图本地主键。
     */
    private String saveMapDirectory(String region, String language, String stageRecordId,
                                    Map<String, Object> source, int index) {
        long mapId = longValue(source.get("id"));
        String id = challengeMapper.selectMapRecordId(region, language, mapId);
        if (id == null) {
            id = UUID.randomUUID().toString();
        }
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("stageRecordId", stageRecordId);
        params.put("region", region);
        params.put("language", language);
        params.put("mapId", mapId);
        params.put("difficulty", intValue(source.get("difficulty")));
        params.put("difficultyName", stringValue(source.get("difficulty_name")));
        params.put("act", intValue(source.get("act")));
        params.put("displayOrder", index);
        params.put("releaseTime", dateTime(source.get("release_at")));
        params.put("releaseDateStatus", stringValue(source.get("release_date_status")));
        params.put("enemyDataFlag", booleanValue(source.get("enemy_data")));
        challengeMapper.upsertMapDirectory(params);
        return challengeMapper.selectMapRecordId(region, language, mapId);
    }

    /**
     * 保存一个阶段及该阶段所有独立敌人出场。
     */
    private void savePhase(String battleRecordId, int phaseIndex, Map<String, Object> phase) {
        String phaseRecordId = UUID.randomUUID().toString();
        Map<String, Object> phaseParams = new HashMap<>();
        phaseParams.put("id", phaseRecordId);
        phaseParams.put("battleRecordId", battleRecordId);
        phaseParams.put("phaseIndex", phaseIndex);
        phaseParams.put("phaseNumber", intValue(phase.get("number")));
        phaseParams.put("comment", stringValue(phase.get("comment")));
        phaseParams.put("attributes", json(without(phase, "enemies")));
        challengeMapper.insertPhase(phaseParams);
        List<Object> enemies = listValue(phase.get("enemies"));
        for (int enemyIndex = 0; enemyIndex < enemies.size(); enemyIndex++) {
            saveEnemy(phaseRecordId, enemyIndex, mapValue(enemies.get(enemyIndex)));
        }
    }

    /**
     * 保存敌人出场的基础属性及完整技能、攻击和 AI JSON。
     */
    private void saveEnemy(String phaseRecordId, int index, Map<String, Object> enemy) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", UUID.randomUUID().toString());
        params.put("phaseRecordId", phaseRecordId);
        params.put("enemyIndex", index);
        params.put("enemyId", longObject(enemy.get("id")));
        params.put("enemyName", stringValue(enemy.get("name")));
        params.put("rarity", intValue(enemy.get("rarity")));
        params.put("element", intValue(enemy.get("element")));
        params.put("resourceId", longObject(enemy.get("resource_id")));
        params.put("thumbnail", stringValue(enemy.get("thumbnail")));
        params.put("hpValue", longObject(enemy.get("hp")));
        params.put("atkValue", longObject(enemy.get("atk")));
        params.put("defValue", longObject(enemy.get("def")));
        params.put("damageReduction", enemy.get("dr"));
        params.put("conditionalDr", booleanValue(enemy.get("conditional_dr")));
        params.put("maxAttacks", intValue(enemy.get("max_attacks")));
        params.put("baseSaWeightShare", enemy.get("base_sa_chance"));
        params.put("superOnlyFinish", booleanValue(enemy.get("super_only_finish")));
        params.put("requiredFlag", booleanValue(enemy.get("required")));
        params.put("availableFlag", booleanValue(enemy.get("available")));
        params.put("skillDefinitions", json(enemy.get("skills")));
        params.put("roundSkill", json(enemy.get("round_skill")));
        params.put("superAttacks", json(enemy.get("attacks")));
        params.put("aiRules", json(enemy.get("ai")));
        params.put("attributes", json(without(enemy, "skills", "round_skill", "attacks", "ai")));
        challengeMapper.insertEnemy(params);
    }

    /**
     * 按唯一键查找地图本地主键；不存在时返回状态异常。
     */
    private String findMapId(String region, String language, long mapId) {
        String id = challengeMapper.selectMapRecordId(region, language, mapId);
        if (id == null) {
            throw new IllegalStateException("Challenge map directory is missing, mapId=" + mapId);
        }
        return id;
    }

    /**
     * 生成排除已拆分子数组的有序对象副本。
     */
    private Map<String, Object> without(Map<String, Object> source, String... fields) {
        Map<String, Object> result = new LinkedHashMap<>(source);
        for (String field : fields) {
            result.remove(field);
        }
        return result;
    }

    /**
     * 将任意源对象序列化为 JSON 列值；null 保持 SQL NULL。
     */
    private String json(Object value) {
        return value == null ? null : JsonUtils.object2Json(value);
    }

    /**
     * 将源字符串转换为 nullable 字符串。
     */
    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /**
     * 将源数字转换为 nullable Integer。
     */
    private Integer intValue(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    /**
     * 将源数字转换为 long；缺少必填 ID 时拒绝写入。
     */
    private long longValue(Object value) {
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException("Missing numeric challenge source ID");
        }
        return number.longValue();
    }

    /**
     * 将可选源数字转换为 nullable Long。
     */
    private Long longObject(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    /**
     * 将可选源布尔值转换为 nullable Boolean。
     */
    private Boolean booleanValue(Object value) {
        return value instanceof Boolean booleanValue ? booleanValue : null;
    }

    /**
     * 将可选数组值转换为列表；缺失字段按空数组处理。
     */
    private List<Object> listValue(Object value) {
        if (!(value instanceof List<?> values)) {
            return List.of();
        }
        return new ArrayList<>(values);
    }

    /**
     * 将 ISO-8601 UTC 时间转换为 JDBC 时间戳；未知或非标准时间保留为空。
     */
    private Timestamp dateTime(Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            return null;
        }
        try {
            return new Timestamp(DateUtils.parseUtcDate(text).getTime());
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /**
     * 选取活动开放时间和最新关卡开放时间中较晚的可用值用于列表排序。
     */
    private Timestamp latestDateTime(Timestamp first, Timestamp second) {
        Date latest = DateUtils.latestDate(first, second);
        return latest == null ? null : new Timestamp(latest.getTime());
    }

    /**
     * 将查询结果列表包装为可修改的有序映射列表。
     */
    private List<Map<String, Object>> mutableMapList(List<Map<String, Object>> rows) {
        if (rows == null || rows.isEmpty()) {
            return new ArrayList<>();
        }
        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            result.add(row == null ? new LinkedHashMap<>() : new LinkedHashMap<>(row));
        }
        return result;
    }

    /**
     * 反序列化地图敌人中的 JSON 列，兼容 MySQL 字符串与字节数组返回形式。
     **/
    private Object decodeJsonColumn(String key, Object value) {
        if (!isJsonColumn(key) || value == null) {
            return value;
        }
        if (value instanceof String text) {
            return JsonUtils.json2Object(text, Object.class);
        }
        if (value instanceof byte[] bytes) {
            return JsonUtils.json2Object(new String(bytes, StandardCharsets.UTF_8), Object.class);
        }
        return value;
    }

    /**
     * 判断是否为地图详情中需要反序列化的 JSON 字段。
     */
    private boolean isJsonColumn(String key) {
        if ("skills".equals(key)) {
            return true;
        } else if ("round_skill".equals(key)) {
            return true;
        } else if ("attacks".equals(key)) {
            return true;
        } else {
            return "ai".equals(key);
        }
    }

    /**
     * 将可选对象值转换为字段映射。
     */
    private Map<String, Object> mapValue(Object value) {
        if (!(value instanceof Map<?, ?> values)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        values.forEach((key, item) -> result.put(Objects.toString(key), item));
        return result;
    }
}
