package com.hb.dokkan.common.domain.response.calc;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 单种一回合口径（保底 / 期望 / 极限）的攻击汇总与动作序列。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TurnScenarioSummaryVO implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 口径名称（保底一回合 / 通常期望一回合 / 极限一回合）。
     **/
    private String scenarioName;

    /**
     * 口径说明。
     **/
    private String description;

    /**
     * 一回合总原始攻击面板（×1.0）。
     **/
    private Long totalRawAtk;

    /**
     * 一回合总全属性克制等效面板（×1.5）。
     **/
    private Long totalEffectiveAllTypesAtk;

    /**
     * 一回合总暴击等效面板（×1.875）。
     **/
    private Long totalCriticalAtk;

    /**
     * 一回合总期望有效面板（结合总暴击率、全属性克制与主动必暴加权）。
     **/
    private Long totalExpectedEffectiveAtk;

    /**
     * 本口径下必杀次数（期望口径为小数，如 2.45 次）。
     **/
    private BigDecimal superAttackCount;

    /**
     * 本口径下动后防御面板（若计算了防御侧）。
     **/
    private Long postActionDefense;

    /**
     * 各动作明细列表。
     **/
    private List<TurnActionItemVO> actions;
}
