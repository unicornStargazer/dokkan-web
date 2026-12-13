package com.hb.dokkan.api.data;

import com.hb.dokkan.common.domain.request.cards.CardIdSyncRequest;
import com.hb.dokkan.common.domain.request.data.SyncStartRequest;
import com.hb.dokkan.common.domain.response.base.DokkanResponse;
import com.hb.dokkan.common.domain.response.data.SyncProgressResponse;
import com.hb.dokkan.common.utils.JsonUtils;
import com.hb.dokkan.service.DokkanDataDelegate;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * @Description 数据同步服务
 * @Author stargazer
 * @Date 2025/6/2 21:38
 **/
@Slf4j
@RestController
@RequestMapping("/data")
public class DokkanDataApi {

    /**
     * 数据同步接口参数校验及响应编排服务。
     **/
    @Resource
    private DokkanDataDelegate dataDelegate;

    /**
     * 同步 wiki 卡牌数据。
     *
     * @return 同步响应
     **/
    @PostMapping("/init-card")
    public DokkanResponse initCard() {
        log.info("initCard request");
        DokkanResponse response = dataDelegate.initCard();
        log.info("initCard response:{}", JsonUtils.object2Json(response));
        return response;
    }

    /**
     * 同步 ES 卡牌数据。
     *
     * @return 同步响应
     **/
    @PostMapping("/sync-es-card")
    public DokkanResponse syncEsCardData() {
        log.info("syncEsCardData request");
        DokkanResponse response = dataDelegate.syncEsCardData();
        log.info("syncEsCardData response:{}", JsonUtils.object2Json(response));
        return response;
    }

    /**
     * 手动同步指定卡片 ID 到 MySQL、ES 和对象存储。
     *
     * @param request 卡片 ID 同步请求
     * @return 同步数量响应
     **/
    @PostMapping("/sync-card-by-ids")
    public DokkanResponse<Integer> syncCardByIds(@RequestBody CardIdSyncRequest request) {
        log.info("syncCardByIds request:{}", JsonUtils.object2Json(request));
        DokkanResponse<Integer> response = dataDelegate.syncCardByIds(request);
        log.info("syncCardByIds response:{}", JsonUtils.object2Json(response));
        return response;
    }

    /**
     * 启动后台同步任务。
     *
     * @param request 同步启动请求
     * @return 后台任务 ID 响应
     **/
    @PostMapping("/sync-start")
    public DokkanResponse<String> startSync(@RequestBody SyncStartRequest request) {
        return dataDelegate.startSync(request);
    }

    /**
     * 仅补齐卡片 artwork URL，不执行全量卡片同步。
     **/
    @PostMapping("/backfill-artwork")
    public DokkanResponse<String> backfillArtwork() {
        return dataDelegate.startArtworkBackfill();
    }

    /**
     * 查询后台同步任务进度。
     *
     * @param jobId 后台任务 ID
     * @return 同步进度响应
     **/
    @GetMapping("/sync-progress/{jobId}")
    public DokkanResponse<SyncProgressResponse> syncProgress(@PathVariable("jobId") String jobId) {
        log.info("syncProgress request, jobId:{}", jobId);
        DokkanResponse<SyncProgressResponse> response = dataDelegate.syncProgress(jobId);
        log.info("syncProgress response:{}", JsonUtils.object2Json(response));
        return response;
    }

    /**
     * 初始化分类数据。
     *
     * @return 初始化响应
     **/
    @PostMapping("/init-category")
    public DokkanResponse initCategories() {
        log.info("initCategories request");
        DokkanResponse response = dataDelegate.initCategories();
        log.info("initCategories response:{}", JsonUtils.object2Json(response));
        return response;
    }

    /**
     * 初始化链接数据。
     *
     * @return 初始化响应
     **/
    @PostMapping("/init-link")
    public DokkanResponse initLinks() {
        log.info("initLinks request");
        DokkanResponse response = dataDelegate.initLinks();
        log.info("initLinks response:{}", JsonUtils.object2Json(response));
        return response;
    }

}
