package com.hb.dokkan.service.job.sync;

import com.google.common.collect.Lists;
import com.hb.dokkan.common.constants.CardSyncConstants;
import com.hb.dokkan.common.domain.po.mysql.cards.CardPO;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.infrastructure.es.card.DokkanEsCardRepository;
import com.hb.dokkan.infrastructure.mysql.cards.DokkanCardRepository;
import com.hb.dokkan.service.client.KxWikiClient;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;

/**
 * 单独补齐卡片 artwork URL，不触发卡片全量同步或 ES 索引重建。
 **/
@Slf4j
@Service
public class ArtworkUrlBackfillService {

    /**
     * 读取当前 MySQL 中的卡片及 artwork URL。
     **/
    @Resource
    private DokkanCardRepository cardRepository;

    /**
     * 按本体卡 ID 一次读取本体和所有形态的 artwork 字段。
     **/
    @Resource
    private KxWikiClient kxWikiClient;

    /**
     * 对现有 ES 文档执行 artwork_url 局部更新。
     **/
    @Resource
    private DokkanEsCardRepository esCardRepository;

    /**
     * 复用项目虚拟线程执行批次内并发抓取，重叠网络 RTT 且仍受 KxWikiClient 限速器约束。
     **/
    @Resource(name = "dokkanExecutor")
    private Executor dokkanExecutor;

    /**
     * 确保 ES mapping 存在，按本体卡分组补齐本体及形态缺失 URL，并修复已有 MySQL URL 对应的 ES 文档。
     * 单卡或单批失败时隔离记录并继续处理其余卡片，任务末尾汇总报错，支持幂等重跑恢复。
     *
     * @return 本轮确认并刷新到 ES 的 artwork URL 数量
     **/
    public int backfill() {
        esCardRepository.ensureArtworkUrlMapping();
        List<CardPO> cards = cardRepository.listArtworkMetadata();
        Map<Long, List<CardPO>> groupsByRoot = groupByRootCard(cards);
        List<Long> rootCardIds = new ArrayList<>(groupsByRoot.keySet());
        Set<Long> failedRootCardIds = new LinkedHashSet<>();
        int updated = 0;
        int processed = 0;
        for (List<Long> rootBatch : Lists.partition(rootCardIds, CardSyncConstants.ARTWORK_URL_BACKFILL_BATCH_SIZE)) {
            BatchBackfillPlan plan = buildBatchPlan(rootBatch, groupsByRoot, failedRootCardIds);
            updated += persistBatch(rootBatch, plan, failedRootCardIds);
            processed += plan.cardCount;
            updateProgress(processed, cards.size());
        }
        if (!failedRootCardIds.isEmpty()) {
            log.error("Artwork URL backfill completed with failures, updated={}, failedRootCardIds={}",
                    updated, failedRootCardIds);
            throw new DokkanBizException("部分卡片原画回填失败，已处理 " + updated + " 张，失败本体卡数="
                    + failedRootCardIds.size());
        }
        return updated;
    }

    /**
     * 将本体卡及其所有形态卡按本体 ID 分组；形态卡不再直接请求上游详情接口。
     **/
    private Map<Long, List<CardPO>> groupByRootCard(List<CardPO> cards) {
        Map<Long, List<CardPO>> groups = new LinkedHashMap<>();
        for (CardPO card : cards) {
            Long rootCardId = card.getBaseCardId() == null ? card.getCardId() : card.getBaseCardId();
            groups.computeIfAbsent(rootCardId, key -> new ArrayList<>()).add(card);
        }
        return groups;
    }

    /**
     * 为当前批次收集 MySQL 缺失写入项和 ES 局部更新项；仅对存在缺失原画的本体卡并发请求 KX Wiki。
     **/
    private BatchBackfillPlan buildBatchPlan(List<Long> rootBatch, Map<Long, List<CardPO>> groupsByRoot,
                                             Set<Long> failedRootCardIds) {
        List<Long> rootsToFetch = new ArrayList<>();
        for (Long rootCardId : rootBatch) {
            List<CardPO> groupCards = groupsByRoot.getOrDefault(rootCardId, List.of());
            if (groupCards.stream().anyMatch(card -> existingArtworkUrl(card) == null)) {
                rootsToFetch.add(rootCardId);
            }
        }
        Map<Long, Map<Long, String>> fetchedByRoot = fetchArtworkUrlsConcurrently(rootsToFetch, failedRootCardIds);
        BatchBackfillPlan plan = new BatchBackfillPlan();
        for (Long rootCardId : rootBatch) {
            List<CardPO> groupCards = groupsByRoot.getOrDefault(rootCardId, List.of());
            plan.cardCount += groupCards.size();
            Map<Long, String> fetchedUrls = fetchedByRoot.getOrDefault(rootCardId, Map.of());
            for (CardPO card : groupCards) {
                String existingUrl = existingArtworkUrl(card);
                if (existingUrl != null) {
                    plan.esUpdates.put(card.getCardId(), existingUrl);
                    continue;
                }
                String fetchedUrl = StringUtils.trimToNull(fetchedUrls.get(card.getCardId()));
                if (fetchedUrl != null) {
                    plan.mysqlUpdates.put(card.getCardId(), fetchedUrl);
                    plan.esUpdates.put(card.getCardId(), fetchedUrl);
                }
            }
        }
        return plan;
    }

    /**
     * 在当前批次内有界并发拉取缺失本体卡原画，单卡失败隔离到失败集合，不中断批次其余卡片。
     **/
    private Map<Long, Map<Long, String>> fetchArtworkUrlsConcurrently(List<Long> rootsToFetch,
                                                                      Set<Long> failedRootCardIds) {
        if (rootsToFetch.isEmpty()) {
            return Map.of();
        }
        if (dokkanExecutor == null || rootsToFetch.size() == 1) {
            Map<Long, Map<Long, String>> results = new LinkedHashMap<>();
            for (Long rootCardId : rootsToFetch) {
                fetchSingleRoot(rootCardId, results, failedRootCardIds);
            }
            return results;
        }
        Map<Long, Map<Long, String>> results = new ConcurrentHashMap<>();
        Set<Long> batchFailed = ConcurrentHashMap.newKeySet();
        Semaphore permits = new Semaphore(CardSyncConstants.ARTWORK_URL_BACKFILL_MAX_CONCURRENCY);
        List<CompletableFuture<Void>> futures = new ArrayList<>(rootsToFetch.size());
        for (Long rootCardId : rootsToFetch) {
            futures.add(CompletableFuture.runAsync(() -> {
                try {
                    permits.acquire();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    batchFailed.add(rootCardId);
                    log.error("Artwork URL fetch interrupted, rootCardId={}", rootCardId, exception);
                    return;
                }
                try {
                    fetchSingleRoot(rootCardId, results, batchFailed);
                } finally {
                    permits.release();
                }
            }, dokkanExecutor));
        }
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        for (Long rootCardId : rootsToFetch) {
            if (batchFailed.contains(rootCardId)) {
                failedRootCardIds.add(rootCardId);
            }
        }
        return results;
    }

    /**
     * 执行单张本体卡的原画抓取，异常记录到失败集合而不抛出。
     **/
    private void fetchSingleRoot(Long rootCardId, Map<Long, Map<Long, String>> results, Set<Long> failedRootCardIds) {
        try {
            Map<Long, String> urls = kxWikiClient.getCardArtworkUrls(rootCardId);
            if (urls != null && !urls.isEmpty()) {
                results.put(rootCardId, urls);
            }
        } catch (RuntimeException exception) {
            failedRootCardIds.add(rootCardId);
            log.error("Artwork URL fetch failed, rootCardId={}", rootCardId, exception);
        }
    }

    /**
     * 先单条批量 SQL 写入 MySQL 缺失项，再仅对 ES 中缺少 artwork_url 的文档执行 bulk 局部更新。
     * MySQL 和 ES 均已有值的卡不会触发任何写操作；单批 ES 失败不影响其他批次，重跑可自动修复。
     **/
    private int persistBatch(List<Long> rootBatch, BatchBackfillPlan plan, Set<Long> failedRootCardIds) {
        if (!plan.mysqlUpdates.isEmpty()) {
            cardRepository.batchUpdateArtworkUrlsIfMissing(plan.mysqlUpdates);
        }
        if (plan.esUpdates.isEmpty()) {
            return 0;
        }
        try {
            Set<Long> missingInEs = esCardRepository.findCardIdsMissingArtworkUrl(plan.esUpdates.keySet());
            if (missingInEs.isEmpty()) {
                return 0;
            }
            Map<Long, String> pendingEsUpdates = new LinkedHashMap<>();
            for (Long cardId : missingInEs) {
                String url = plan.esUpdates.get(cardId);
                if (url != null) {
                    pendingEsUpdates.put(cardId, url);
                }
            }
            if (pendingEsUpdates.isEmpty()) {
                return 0;
            }
            return esCardRepository.updateArtworkUrls(pendingEsUpdates);
        } catch (RuntimeException exception) {
            failedRootCardIds.addAll(rootBatch);
            log.error("Artwork URL ES batch update failed, rootBatch={}", rootBatch, exception);
            return 0;
        }
    }

    /**
     * 获取已经保存在 MySQL 的 URL；缺失时返回 null。
     **/
    private String existingArtworkUrl(CardPO card) {
        return StringUtils.trimToNull(card.getArtworkUrl());
    }

    /**
     * 把当前批次的进度写入原有任务快照，不逐卡输出日志。
     **/
    private void updateProgress(int processed, int total) {
        int percent = total == 0 ? CardSyncConstants.SYNC_PROGRESS_TOTAL_PERCENT
                : (int) Math.round(processed * 100.0 / total);
        SyncProgressContext.update(percent, CardSyncConstants.STAGE_FETCH_EXTERNAL,
                "已检查 " + processed + "/" + total + " 张卡片原画");
    }

    /**
     * 单批回填计划：分离 MySQL 缺失写入和 ES 局部刷新集合，避免重复写库。
     **/
    private static final class BatchBackfillPlan {
        private final Map<Long, String> mysqlUpdates = new LinkedHashMap<>();
        private final Map<Long, String> esUpdates = new LinkedHashMap<>();
        private int cardCount;
    }
}
