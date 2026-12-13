package com.hb.dokkan.common.domain.response.calc;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 单个乘区或结算步骤的计算明细。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CalcStepVO implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 步骤编码（如 BASE、LEADER、START_OF_TURN、SA 等）。
     **/
    private String code;

    /**
     * 步骤中文名称。
     **/
    private String name;

    /**
     * 本步乘区倍率（如 5.4、6.2）；若为纯加法或最终汇总步骤可为空。
     **/
    private BigDecimal multiplier;

    /**
     * 本步固定数值加成（如有）。
     **/
    private BigDecimal flatBonus;

    /**
     * 计算公式说明。
     **/
    private String detail;

    /**
     * 执行完本步后的中间数值。
     **/
    private BigDecimal intermediateValue;
}
