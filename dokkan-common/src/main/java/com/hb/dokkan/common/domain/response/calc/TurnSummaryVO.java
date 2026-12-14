package com.hb.dokkan.common.domain.response.calc;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 完整一回合多动汇总：同时提供保底一回合、通常期望一回合与极限一回合对比。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TurnSummaryVO implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 角色总暴击率 %（按 1 - (1-被动)*(1-潜力)*(1-链接) 计算）。
     **/
    private BigDecimal totalCritRatePct;

    /**
     * 等效面板加权平均倍率（结合总暴击率与全属性克制）。
     **/
    private BigDecimal expectedEffectiveMultiplier;

    /**
     * 通常回合（不含主动技）下潜力追击总触发概率 %。
     **/
    private BigDecimal aaTriggerChanceNormalPct;

    /**
     * 含主动技回合下潜力追击总触发概率 %（未开主动技时与通常一致）。
     **/
    private BigDecimal aaTriggerChanceWithActivePct;

    /**
     * 非极限 · 保底一回合（仅 100% 必中动作，不含主动技与潜力追击）。
     **/
    private TurnScenarioSummaryVO guaranteedTurn;

    /**
     * 非极限 · 通常期望一回合（不含主动技，按被动追击与潜力追击概率加权）。
     **/
    private TurnScenarioSummaryVO expectedTurn;

    /**
     * 极限一回合（攻击型主动技 + 首动 + 全部被动追击必杀 + 潜力追击必杀）。
     **/
    private TurnScenarioSummaryVO maxTurn;

    /**
     * 本回合普攻反击次数（用户指定 > 0 时返回）。
     **/
    private Integer normalCounterCount;

    /**
     * 单次普攻反击的显示 ATK（未乘反击倍率，用于带入伤害结算公式）。
     **/
    private Long singleCounterDisplayAtk;

    /**
     * 普攻反击倍率（2.0 / 3.0 / 4.0 / 5.0）。
     **/
    private BigDecimal singleCounterMultiplier;

    /**
     * 单次普攻反击的等效伤害面板（显示 ATK × 反击倍率）。
     **/
    private Long singleCounterEffectiveAtk;
}
