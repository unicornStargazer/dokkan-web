package com.hb.dokkan.service.job.sync;

import com.hb.dokkan.common.constants.CardSyncConstants;
import com.hb.dokkan.common.domain.request.data.SyncStartRequest;
import com.hb.dokkan.common.domain.response.challenges.ChallengeSyncResult;
import com.hb.dokkan.common.domain.response.data.SyncProgressResponse;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.config.thread.DokkanThreadPoolExecutor;
import com.hb.dokkan.service.challenges.ChallengeSyncService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 同步任务进度服务。
 **/
@Slf4j
@Component
public class SyncProgressService {

    /**
     * 同步任务快照缓存，key 为 jobId。
     **/
    private final Map<String, SyncProgressResponse> jobs = new ConcurrentHashMap<>();

    /**
     * 实际执行卡片抓取和持久化的同步服务。
     **/
    @Resource
    private SyncDataService syncDataService;

    /**
     * Artwork 单字段回填服务。
     **/
    @Resource
    private ArtworkUrlBackfillService artworkUrlBackfillService;

    /**
     * 后台同步任务使用的业务线程池。
     **/
    @Resource
    private DokkanThreadPoolExecutor executor;

    /**
     * 活动挑战目录与敌人快照同步服务。
     **/
    @Resource
    private ChallengeSyncService challengeSyncService;

    /**
     * 创建并启动异步同步任务。
     *
     * @param request 同步启动请求
     * @return 同步任务 ID
     */
    public String start(SyncStartRequest request) {
        String type = normalizeSyncType(request);
        validateSyncRequest(type, request);
        String jobId = UUID.randomUUID().toString();
        SyncProgressResponse progress = buildInitialProgress(jobId, type, request);
        jobs.put(jobId, progress);

        // 将实际同步提交到业务线程池，接口立即返回 jobId 供前端轮询。
        boolean force = request != null && Boolean.TRUE.equals(request.getForce());
        executor.execute(() -> run(jobId, type, request == null ? null : request.getCardIds(), force));
        log.info("[sync-job:{}] accepted, type={}, total={}", jobId, type, progress.getTotal());
        return jobId;
    }

    /**
     * 启动 artwork 单字段回填专用后台任务。
     *
     * @return 后台任务 ID
     */
    public String startArtworkBackfill() {
        String jobId = UUID.randomUUID().toString();
        SyncProgressResponse progress = buildInitialProgress(jobId,
                CardSyncConstants.ARTWORK_URL_BACKFILL_JOB_TYPE, null);
        jobs.put(jobId, progress);
        executor.execute(() -> runArtworkBackfill(jobId, progress));
        return jobId;
    }

    /**
     * 在后台线程回填 artwork 字段并保存任务状态。
     **/
    private void runArtworkBackfill(String jobId, SyncProgressResponse progress) {
        progress.setStatus(CardSyncConstants.SYNC_STATUS_RUNNING);
        progress.setStartedAt(System.currentTimeMillis());
        SyncProgressContext.bind((percent, stage, message) -> update(progress, percent,
                CardSyncConstants.SYNC_PROGRESS_TOTAL_PERCENT, stage, message));
        try {
            int updated = artworkUrlBackfillService.backfill();
            progress.setStatus(CardSyncConstants.SYNC_STATUS_SUCCESS);
            progress.setCurrent(updated);
            progress.setTotal(updated);
            progress.setPercent(CardSyncConstants.SYNC_PROGRESS_TOTAL_PERCENT);
            progress.setStage(CardSyncConstants.STAGE_COMPLETED);
            progress.setMessage("卡片原画回填完成，更新 " + updated + " 张");
        } catch (Exception exception) {
            progress.setStatus(CardSyncConstants.SYNC_STATUS_FAILED);
            progress.setStage(CardSyncConstants.STAGE_SYNC_FAILED);
            progress.setError(exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage());
            progress.setMessage(CardSyncConstants.MESSAGE_SYNC_FAILED);
            log.error("Artwork URL backfill failed, jobId={}, error={}", jobId, exception.getMessage(), exception);
        } finally {
            SyncProgressContext.clear();
            progress.setFinishedAt(System.currentTimeMillis());
        }
    }

    /**
     * 查询同步任务进度快照。
     *
     * @param jobId 同步任务 ID
     * @return 进度快照，不存在时返回 null
     */
    public SyncProgressResponse get(String jobId) {
        return jobs.get(jobId);
    }

    /**
     * 在线程池中执行常规同步任务并更新进度。
     *
     * @param jobId 同步任务 ID
     * @param type  同步类型
     * @param ids   手动同步卡片 ID 列表
     * @param force 是否强制重新抓取全部卡片
     */
    private void run(String jobId, String type, List<Long> ids, boolean force) {
        SyncProgressResponse progress = jobs.get(jobId);
        if (progress == null) {
            return;
        }
        progress.setStatus(CardSyncConstants.SYNC_STATUS_RUNNING);
        progress.setStartedAt(System.currentTimeMillis());
        SyncProgressContext.bind((percent, stage, message) -> update(progress, percent,
                CardSyncConstants.SYNC_PROGRESS_TOTAL_PERCENT, stage, message));
        try {
            update(progress, CardSyncConstants.SYNC_PROGRESS_START, CardSyncConstants.STAGE_PREPARE_SYNC,
                    CardSyncConstants.MESSAGE_INIT_SYNC_TASK);
            if (CardSyncConstants.SYNC_TYPE_MYSQL.equals(type)) {
                runMysqlSync(progress, force);
            } else if (CardSyncConstants.SYNC_TYPE_ES.equals(type)) {
                runEsSync(progress);
            } else if (CardSyncConstants.SYNC_TYPE_CHALLENGE.equals(type)) {
                runChallengeSync(progress, force);
            } else {
                runManualSync(progress, ids);
            }
            update(progress, progress.getTotal(), progress.getTotal(),
                    CardSyncConstants.STAGE_COMPLETED, CardSyncConstants.MESSAGE_SYNC_SUCCESS);
            progress.setStatus(CardSyncConstants.SYNC_STATUS_SUCCESS);
            log.info("[sync-job:{}] completed, type={}, current={}/{}",
                    jobId, type, progress.getCurrent(), progress.getTotal());
        } catch (Exception exception) {
            if (exception instanceof ChallengeSyncService.ChallengeSyncException challengeException) {
                applyChallengeResult(progress, challengeException.getResult());
            }
            progress.setStatus(CardSyncConstants.SYNC_STATUS_FAILED);
            progress.setStage(CardSyncConstants.STAGE_SYNC_FAILED);
            progress.setError(exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage());
            progress.setMessage(CardSyncConstants.MESSAGE_SYNC_FAILED);
            log.error("[sync-job:{}] failed, type={}, error={}", jobId, type, exception.getMessage(), exception);
        } finally {
            SyncProgressContext.clear();
            progress.setFinishedAt(System.currentTimeMillis());
        }
    }

    /**
     * 执行 MySQL 增量或强制全量重新抓取任务。
     **/
    private void runMysqlSync(SyncProgressResponse progress, boolean force) {
        update(progress, CardSyncConstants.SYNC_PROGRESS_FETCH_START, CardSyncConstants.STAGE_FETCH_EXTERNAL,
                CardSyncConstants.MESSAGE_FETCH_DOKKAN_DB);
        syncDataService.initCard(force);
        update(progress, CardSyncConstants.SYNC_PROGRESS_FINAL_CHECK, CardSyncConstants.STAGE_FINAL_CHECK,
                CardSyncConstants.MESSAGE_FINAL_CHECK);
    }

    /**
     * 执行 ES 全量同步任务。
     **/
    private void runEsSync(SyncProgressResponse progress) {
        update(progress, CardSyncConstants.SYNC_PROGRESS_FETCH_START, CardSyncConstants.STAGE_READ_MYSQL,
                CardSyncConstants.MESSAGE_READ_CARD_DATA);
        syncDataService.syncEsCardData();
        update(progress, CardSyncConstants.SYNC_PROGRESS_ES_WRITE, CardSyncConstants.STAGE_WRITE_ES,
                CardSyncConstants.MESSAGE_ES_SUBMITTING);
    }

    /**
     * 执行全量挑战活动目录和地图敌人快照同步。
     **/
    private void runChallengeSync(SyncProgressResponse progress, boolean force) {
        update(progress, CardSyncConstants.SYNC_PROGRESS_FETCH_START, CardSyncConstants.STAGE_FETCH_EXTERNAL,
                "正在扫描活动挑战目录");
        ChallengeSyncResult result = challengeSyncService.sync(force);
        applyChallengeResult(progress, result);
        update(progress, CardSyncConstants.SYNC_PROGRESS_FINAL_CHECK, CardSyncConstants.STAGE_FINAL_CHECK,
                "活动挑战同步完成");
    }

    /**
     * 将挑战同步统计写入供管理端轮询的快照。
     **/
    private void applyChallengeResult(SyncProgressResponse progress, ChallengeSyncResult result) {
        if (result == null) {
            return;
        }
        progress.setEventProcessed(result.getEventProcessed());
        progress.setEventTotal(result.getEventTotal());
        progress.setMapProcessed(result.getCapturedCount() + result.getPartialCount()
                + result.getNotCapturedCount() + result.getFailedCount());
        progress.setMapTotal(result.getMapTotal());
        progress.setCapturedCount(result.getCapturedCount());
        progress.setPartialCount(result.getPartialCount());
        progress.setNotCapturedCount(result.getNotCapturedCount());
        progress.setFailedCount(result.getFailedCount());
        progress.setUnchangedCount(result.getUnchangedCount());
    }

    /**
     * 执行指定卡片手动同步任务。
     **/
    private void runManualSync(SyncProgressResponse progress, List<Long> ids) {
        int total = ids.size();
        update(progress, CardSyncConstants.SYNC_PROGRESS_MANUAL_FETCH, total,
                CardSyncConstants.STAGE_FETCH_MANUAL_CARD,
                CardSyncConstants.MESSAGE_FETCH_MANUAL_CARD_PREFIX + total + CardSyncConstants.MESSAGE_CARD_ID_SUFFIX);
        int synced = syncDataService.syncCardsByIds(ids);
        update(progress, synced, total, CardSyncConstants.STAGE_WRITE_COMPLETED,
                CardSyncConstants.MESSAGE_SYNCED_PREFIX + synced + CardSyncConstants.MESSAGE_CARD_COUNT_SUFFIX);
    }

    /**
     * 更新同步进度并裁剪进度边界。
     **/
    private void update(SyncProgressResponse progress, int current, String stage, String message) {
        update(progress, current, CardSyncConstants.SYNC_PROGRESS_TOTAL_PERCENT, stage, message);
    }

    /**
     * 更新同步进度并裁剪进度边界。
     **/
    private void update(SyncProgressResponse progress, int current, int total, String stage, String message) {
        progress.setTotal(Math.max(total, CardSyncConstants.DOKKAN_DB_DEFAULT_CHUNK));
        progress.setCurrent(Math.max(0, Math.min(current, progress.getTotal())));
        progress.setPercent(Math.max(0, Math.min(CardSyncConstants.SYNC_PROGRESS_TOTAL_PERCENT,
                (int) Math.round(progress.getCurrent() * 100f / progress.getTotal()))));
        progress.setStage(stage);
        progress.setMessage(message);
    }

    /**
     * 规范化同步类型。
     **/
    private String normalizeSyncType(SyncStartRequest request) {
        return request == null || request.getType() == null
                ? CardSyncConstants.EMPTY_TEXT : request.getType().trim().toLowerCase();
    }

    /**
     * 校验同步启动请求。
     **/
    private void validateSyncRequest(String type, SyncStartRequest request) {
        if (!isSupportedSyncType(type)) {
            throw new DokkanBizException(CardSyncConstants.SYNC_TYPE_ERROR_MESSAGE);
        }
        List<Long> ids = request == null ? null : request.getCardIds();
        if (isInvalidManualSyncRequest(type, ids)) {
            throw new DokkanBizException(CardSyncConstants.MANUAL_SYNC_ERROR_MESSAGE);
        }
    }

    /**
     * 手动补录逐项校验列表是否为空及数量上限。
     **/
    private boolean isInvalidManualSyncRequest(String type, List<Long> ids) {
        if (!CardSyncConstants.SYNC_TYPE_MANUAL.equals(type)) {
            return false;
        }
        return CollectionUtils.isEmpty(ids) || ids.size() > CardSyncConstants.MANUAL_SYNC_MAX_CARD_COUNT;
    }

    /**
     * 逐项判断支持的常规同步类型。
     **/
    private boolean isSupportedSyncType(String type) {
        if (CardSyncConstants.SYNC_TYPE_MYSQL.equals(type)) {
            return true;
        } else if (CardSyncConstants.SYNC_TYPE_ES.equals(type)) {
            return true;
        } else if (CardSyncConstants.SYNC_TYPE_MANUAL.equals(type)) {
            return true;
        }
        return CardSyncConstants.SYNC_TYPE_CHALLENGE.equals(type);
    }

    /**
     * 构建初始进度快照。
     **/
    private SyncProgressResponse buildInitialProgress(String jobId, String type, SyncStartRequest request) {
        List<Long> ids = request == null ? null : request.getCardIds();
        SyncProgressResponse progress = new SyncProgressResponse();
        progress.setJobId(jobId);
        progress.setType(type);
        progress.setStatus(CardSyncConstants.SYNC_STATUS_PENDING);
        progress.setStage(CardSyncConstants.STAGE_WAITING);
        progress.setMessage(CardSyncConstants.MESSAGE_TASK_CREATED);
        if (CardSyncConstants.SYNC_TYPE_MANUAL.equals(type)) {
            progress.setTotal(ids.size());
        } else {
            progress.setTotal(CardSyncConstants.SYNC_PROGRESS_TOTAL_PERCENT);
        }
        return progress;
    }
}
