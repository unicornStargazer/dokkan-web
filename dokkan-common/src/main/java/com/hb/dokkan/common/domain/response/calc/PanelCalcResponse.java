package com.hb.dokkan.common.domain.response.calc;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 面板计算接口响应。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PanelCalcResponse implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 攻击计算模式。
     **/
    private String attackMode;

    /**
     * 解析后的角色白值与属性信息。
     **/
    private ResolvedCardStatsVO resolvedCard;

    /**
     * 攻击面板计算结果（calcAtk = true 时返回）。
     **/
    private PanelSideResultVO attackResult;

    /**
     * 单次防御面板计算结果（兼容旧字段，等价于动后保底防御）。
     **/
    private PanelSideResultVO defenseResult;

    /**
     * 动前与动后防御精细拆分（动前、动前受击、动后保底、极限多动后）。
     **/
    private DefenseBreakdownVO defenseBreakdown;

    /**
     * 回合多动汇总（保底一回合 / 通常期望一回合 / 极限一回合，含全克与暴击等效面板）。
     **/
    private TurnSummaryVO turnSummary;
}
