package com.hb.dokkan.common.domain.response.calc;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 回合多动中单次攻击动作的数值明细。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TurnActionItemVO implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 动作序号（0 表示行动前主动技，1 起表示常规首动与后续追击）。
     **/
    private Integer order;

    /**
     * 动作类型：ACTIVE / PRIMARY_SUPER / PRIMARY_NORMAL / PASSIVE_SUPER / PASSIVE_NORMAL / POTENTIAL_SUPER / POTENTIAL_NORMAL。
     **/
    private String actionType;

    /**
     * 动作中文名称（如「主动技攻击」「第 1 动 · 24气超必杀」「第 2 动 · 被动追击必杀(12气)」「潜力追击必杀(12气)」）。
     **/
    private String label;

    /**
     * 该动作在本口径下的权重/触发概率 %（极限/保底口径为 100%，期望口径按实际概率展示）。
     **/
    private BigDecimal probabilityPct;

    /**
     * 本次动作使用的气力系数（如 2.0、1.5）。
     **/
    private BigDecimal kiMultiplier;

    /**
     * 本次动作使用的必杀/主动乘区倍率（如 6.2、5.0、7.25）。
     **/
    private BigDecimal saOrActiveMultiplier;

    /**
     * 本次动作原始攻击面板（×1.0）。
     **/
    private Long rawValue;

    /**
     * 本次动作全属性克制后等效面板（×1.5）。
     **/
    private Long effectiveAllTypesValue;

    /**
     * 本次动作暴击后等效面板（×1.875）。
     **/
    private Long criticalValue;

    /**
     * 本次动作按暴击率与全克加权的期望有效面板。
     **/
    private Long expectedEffectiveValue;

    /**
     * 按本口径触发概率加权后的原始面板贡献（极限/保底口径等于 rawValue）。
     **/
    private Long weightedRawContribution;

    /**
     * 按本口径触发概率加权后的全克等效贡献。
     **/
    private Long weightedEffectiveAllTypesContribution;

    /**
     * 按本口径触发概率加权后的暴击等效贡献。
     **/
    private Long weightedCriticalContribution;

    /**
     * 按本口径触发概率加权后的期望有效贡献。
     **/
    private Long weightedExpectedEffectiveContribution;

    /**
     * 说明（如已叠加本回合临时/永久层数、降为 12 气等）。
     **/
    private String note;
}
