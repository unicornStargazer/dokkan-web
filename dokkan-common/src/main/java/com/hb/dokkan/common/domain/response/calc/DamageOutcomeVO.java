package com.hb.dokkan.common.domain.response.calc;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 单方向伤害或承伤结算结果。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DamageOutcomeVO implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 随机数取 1.00 时的最低伤害（若触发最低伤害机制，则为查表下限）。
     **/
    private Long minDamage;

    /**
     * 随机数取 1.015 时的平均伤害（若触发最低伤害机制，则为查表上下限均值）。
     **/
    private Long avgDamage;

    /**
     * 随机数取 1.03 时的最高伤害（若触发最低伤害机制，则为查表上限）。
     **/
    private Long maxDamage;

    /**
     * 是否触发最低伤害机制（不破防）。
     **/
    private Boolean minDamageTriggered;

    /**
     * 攻守克制关系描述（例如「敌对阵营 · 天然属性克制」）。
     **/
    private String relationDescription;

    /**
     * 最终属性系数。
     **/
    private BigDecimal typeModifier;

    /**
     * 最终格挡系数。
     **/
    private BigDecimal guardModifier;

    /**
     * 生效总减伤率 %。
     **/
    private BigDecimal totalDamageReductionPct;

    /**
     * 结算时实际生效防御力（我方暴击时为 0；敌方暴击时为扣防后数值）。
     **/
    private BigDecimal effectiveDefense;

    /**
     * 敌方最终攻击面板（仅承伤结算返回；含降攻与敌方暴击 1.5x）。
     **/
    private Long resolvedEnemyAttackPanel;

    /**
     * Dokkan Mode QTE 节点倍率（仅触发 Dokkan Mode 时返回）。
     **/
    private BigDecimal dokkanMultiplier;

    /**
     * 逐步计算明细。
     **/
    private List<CalcStepVO> steps;
}
