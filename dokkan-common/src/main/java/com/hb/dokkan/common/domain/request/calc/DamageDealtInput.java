package com.hb.dokkan.common.domain.request.calc;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 攻击造成伤害（我方攻击敌方）结算入参。
 **/
@Data
public class DamageDealtInput implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 我方攻击面板（普通/必杀/主动面板，或反击时的显示 ATK）。
     **/
    private BigDecimal playerAttackPanel;

    /**
     * 敌方减伤率 %（例如 60 表示 60% 减伤），默认 0。
     **/
    private BigDecimal enemyDamageReductionPct = BigDecimal.ZERO;

    /**
     * 敌方防御力（已结算降防后），默认 0。
     **/
    private BigDecimal enemyDefense = BigDecimal.ZERO;

    /**
     * 我方潜力「属性攻击提升」等级（0 ~ 15，每级 +0.05，仅天然属性克制时生效）。
     **/
    private Integer typeAtkBoostLevel = 0;

    /**
     * 我方是否暴击（无视敌方防御与格挡，属性系数调为 (1.5 + 天然克制加成) * 1.25）。
     **/
    private Boolean critical = false;

    /**
     * 我方是否全属性克制（属性系数调为 1.5 + 天然克制加成，格挡系数为 1）。
     **/
    private Boolean effectiveAgainstAllTypes = false;

    /**
     * 防御无效（实际为格挡无效：仅天然属性劣势时把格挡系数改为 1，属性系数不变）。
     **/
    private Boolean disableGuard = false;

    /**
     * 反击倍率（可选，如 2.0 / 3.0 / 4.0 / 5.0）；非暴击先结算防御和格挡再乘反击倍率，暴击直接相乘。
     **/
    private BigDecimal counterMultiplier;

    /**
     * 反击次数（仅当 counterMultiplier 非空时生效，默认 1；>1 时按单次反击伤害 × 次数结算总反击伤害）。
     **/
    private Integer counterCount = 1;

    /**
     * Dokkan Mode QTE 命中节点数（0 ~ 6，可选）；非空时必定触发暴击并乘对应节点倍率（1.0 ~ 2.1）。
     **/
    private Integer dokkanModeNodes;

    /**
     * 我方进攻气力（1 ~ 24，用于触发最低伤害时的查表区间），默认 12。
     **/
    private Integer attackerKi = 12;
}
