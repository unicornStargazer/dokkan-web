package com.hb.dokkan.infrastructure.mysql.challenges.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/**
 * @Description 活动挑战数据 MyBatis 访问接口，SQL 统一定义在 ChallengeMapper.xml
 **/
@Mapper
public interface ChallengeMapper {

    /**
     * 按源业务键查询活动本地主键。
     **/
    String selectEventRecordId(@Param("region") String region, @Param("language") String language,
                               @Param("eventId") long eventId);

    /**
     * 按源业务键查询关卡本地主键。
     **/
    String selectStageRecordId(@Param("region") String region, @Param("language") String language,
                               @Param("stageId") long stageId);

    /**
     * 按源业务键查询难度地图本地主键。
     **/
    String selectMapRecordId(@Param("region") String region, @Param("language") String language,
                             @Param("mapId") long mapId);

    /**
     * 幂等写入或更新活动目录。
     **/
    int upsertEvent(Map<String, Object> params);

    /**
     * 将活动下原有逻辑关卡标记为源站未出现，待本轮目录同步重新激活。
     **/
    int markStagesNotPresent(@Param("eventRecordId") String eventRecordId);

    /**
     * 将活动下原有难度地图标记为源站未出现，待本轮目录同步重新激活。
     **/
    int markMapsNotPresentByEvent(@Param("eventRecordId") String eventRecordId);

    /**
     * 幂等写入或更新活动逻辑关卡。
     **/
    int upsertStage(Map<String, Object> params);

    /**
     * 幂等写入或更新活动难度地图目录。
     **/
    int upsertMapDirectory(Map<String, Object> params);

    /**
     * 读取地图当前内容哈希。
     **/
    String selectMapSourceHash(@Param("mapRecordId") String mapRecordId);

    /**
     * 源数据未变化时仅刷新地图最近检查状态。
     **/
    int touchMapSyncSuccess(@Param("mapRecordId") String mapRecordId);

    /**
     * 删除地图下所有敌人记录。
     **/
    int deleteEnemiesByMapRecordId(@Param("mapRecordId") String mapRecordId);

    /**
     * 删除地图下所有阶段记录。
     **/
    int deletePhasesByMapRecordId(@Param("mapRecordId") String mapRecordId);

    /**
     * 删除地图下所有战斗记录。
     **/
    int deleteBattlesByMapRecordId(@Param("mapRecordId") String mapRecordId);

    /**
     * 写入战斗节点。
     **/
    int insertBattle(Map<String, Object> params);

    /**
     * 写入阶段节点。
     **/
    int insertPhase(Map<String, Object> params);

    /**
     * 写入敌人出场记录。
     **/
    int insertEnemy(Map<String, Object> params);

    /**
     * 战斗树替换完成后更新地图快照元数据。
     **/
    int updateMapSnapshot(Map<String, Object> params);

    /**
     * 记录一次源站未采集观察，保留已有战斗快照。
     **/
    int updateMapNotCaptured(Map<String, Object> params);

    /**
     * 记录地图同步失败信息。
     **/
    int updateMapFailure(@Param("syncStatus") String syncStatus, @Param("error") String error,
                         @Param("region") String region, @Param("language") String language,
                         @Param("mapId") long mapId);

    /**
     * 分页查询活动列表及已采集地图统计。
     **/
    List<Map<String, Object>> selectEventPage(@Param("capturedStatus") String capturedStatus,
                                              @Param("partialStatus") String partialStatus,
                                              @Param("region") String region,
                                              @Param("language") String language,
                                              @Param("keywordPattern") String keywordPattern,
                                              @Param("dataStatus") String dataStatus,
                                              @Param("offset") int offset,
                                              @Param("limit") int limit);

    /**
     * 统计符合条件的活动总数。
     **/
    long countEvents(@Param("region") String region, @Param("language") String language,
                     @Param("keywordPattern") String keywordPattern, @Param("dataStatus") String dataStatus);

    /**
     * 查询单个活动基础信息。
     **/
    Map<String, Object> selectEventDetail(@Param("region") String region, @Param("language") String language,
                                          @Param("eventId") long eventId);

    /**
     * 查询活动下有效关卡列表。
     **/
    List<Map<String, Object>> selectStagesByEvent(@Param("region") String region, @Param("language") String language,
                                                  @Param("eventId") long eventId);

    /**
     * 查询关卡下有效难度地图列表。
     **/
    List<Map<String, Object>> selectMapsByStage(@Param("region") String region, @Param("language") String language,
                                                @Param("stageId") Object stageId);

    /**
     * 查询单个难度地图基础信息。
     **/
    Map<String, Object> selectMapDetail(@Param("region") String region, @Param("language") String language,
                                        @Param("mapId") long mapId);

    /**
     * 查询地图下的有序战斗列表。
     **/
    List<Map<String, Object>> selectBattlesByMap(@Param("region") String region, @Param("language") String language,
                                                 @Param("mapId") long mapId);

    /**
     * 查询战斗下的有序阶段列表。
     **/
    List<Map<String, Object>> selectPhasesByBattle(@Param("battleRecordId") Object battleRecordId);

    /**
     * 查询阶段下的有序敌人列表。
     **/
    List<Map<String, Object>> selectEnemiesByPhase(@Param("phaseRecordId") Object phaseRecordId);
}
