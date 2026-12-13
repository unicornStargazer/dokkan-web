package com.hb.dokkan.api.calc;

import com.hb.dokkan.common.domain.request.calc.DamageCalcRequest;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.domain.response.base.DokkanResponse;
import com.hb.dokkan.common.domain.response.calc.DamageCalcResponse;
import com.hb.dokkan.common.domain.response.calc.PanelCalcResponse;
import com.hb.dokkan.service.DokkanCalcDelegate;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 卡片面板、回合多动与伤害/承伤数值计算 API。
 * 访问摘要日志由 {@link com.hb.dokkan.api.logging.ApiTrafficLoggingAspect} 统一记录。
 **/
@RestController
@RequestMapping("/calc")
@RequiredArgsConstructor
public class DokkanCalcApi {

    /**
     * 数值计算接口参数校验及响应编排服务。
     **/
    private final DokkanCalcDelegate dokkanCalcDelegate;

    /**
     * 计算角色攻击面板（含等效面板与回合多动汇总）及动前/动后四档防御面板。
     *
     * @param request 面板与多动计算请求
     * @return 面板计算结果响应
     **/
    @PostMapping("/panel")
    public DokkanResponse<PanelCalcResponse> calculatePanel(@RequestBody PanelCalcRequest request) {
        return dokkanCalcDelegate.calculatePanel(request);
    }

    /**
     * 合并结算我方攻击造成伤害与防御承受伤害（支持 DEALT / TAKEN / BOTH 模式）。
     *
     * @param request 伤害与承伤合并结算请求
     * @return 伤害/承伤区间与逐步明细响应
     **/
    @PostMapping("/damage")
    public DokkanResponse<DamageCalcResponse> calculateDamage(@RequestBody DamageCalcRequest request) {
        return dokkanCalcDelegate.calculateDamage(request);
    }
}
