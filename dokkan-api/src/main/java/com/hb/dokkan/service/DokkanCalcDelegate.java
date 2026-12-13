package com.hb.dokkan.service;

import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.DamageCalcRequest;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.domain.response.base.DokkanResponse;
import com.hb.dokkan.common.domain.response.calc.DamageCalcResponse;
import com.hb.dokkan.common.domain.response.calc.PanelCalcResponse;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.service.calc.CardStatCalcService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * 卡片数值计算接口编排与入参校验服务。
 **/
@Service
@RequiredArgsConstructor
public class DokkanCalcDelegate {

    /**
     * 卡片数值计算核心领域服务。
     **/
    private final CardStatCalcService cardStatCalcService;

    /**
     * 校验请求并执行角色面板、动前/动后防御及回合多动计算。
     *
     * @param request 面板计算请求
     * @return 面板计算封装响应
     **/
    public DokkanResponse<PanelCalcResponse> calculatePanel(PanelCalcRequest request) {
        if (Objects.isNull(request)) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "面板计算请求体不能为空");
        }
        PanelCalcResponse result = cardStatCalcService.calculatePanel(request);
        return DokkanResponse.<PanelCalcResponse>builder()
                .withModel(result)
                .success();
    }

    /**
     * 校验请求并执行攻击造成伤害与防御承受伤害合并结算。
     *
     * @param request 伤害与承伤合并结算请求
     * @return 伤害/承伤结算封装响应
     **/
    public DokkanResponse<DamageCalcResponse> calculateDamage(DamageCalcRequest request) {
        if (Objects.isNull(request)) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "伤害计算请求体不能为空");
        }
        DamageCalcResponse result = cardStatCalcService.calculateDamage(request);
        return DokkanResponse.<DamageCalcResponse>builder()
                .withModel(result)
                .success();
    }
}
