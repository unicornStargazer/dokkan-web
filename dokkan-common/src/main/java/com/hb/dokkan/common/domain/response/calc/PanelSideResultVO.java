package com.hb.dokkan.common.domain.response.calc;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 单侧（攻击或防御）面板计算结果。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PanelSideResultVO implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 最终面板数值（向下取整）。
     **/
    private Long finalValue;

    /**
     * 未最终取整的精确数值，便于与游戏数值核对。
     **/
    private BigDecimal exactValue;

    /**
     * 敌方暴击扣防前的防御面板（仅防御侧且存在敌方暴击扣防时有值）。
     **/
    private Long preCritDefense;

    /**
     * 是否因存在固定数值加成而启用严格分步结算。
     **/
    private Boolean usedStepOrder;

    /**
     * 反击模式下的显示 ATK（未乘反击倍率，带入伤害结算时先扣敌防再乘反击倍率）。
     **/
    private Long counterDisplayAtk;

    /**
     * 反击倍率（仅反击模式且传入反击档位时返回）。
     **/
    private BigDecimal counterMultiplier;

    /**
     * 反击实际伤害面板 = 显示 ATK * 反击倍率（仅反击模式返回）。
     **/
    private Long counterCritReferenceValue;

    /**
     * 全属性克制后等效攻击面板 = 原始面板 * 1.5（仅攻击侧返回）。
     **/
    private Long effectiveAllTypesValue;

    /**
     * 暴击后等效攻击面板 = 原始面板 * 1.875（仅攻击侧返回）。
     **/
    private Long criticalValue;

    /**
     * 按配置总暴击率与全属性克制加权后的期望有效攻击面板（仅攻击侧返回）。
     **/
    private Long expectedEffectiveValue;

    /**
     * 逐步乘区计算明细。
     **/
    private List<CalcStepVO> steps;
}
