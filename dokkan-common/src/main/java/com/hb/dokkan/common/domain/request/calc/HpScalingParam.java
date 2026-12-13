package com.hb.dokkan.common.domain.request.calc;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 基于 HP 比例的浮动被动参数（计入前置被动乘区）。
 **/
@Data
public class HpScalingParam implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * true 表示剩余 HP 越多加成越高；false 表示剩余 HP 越少加成越高。
     **/
    private Boolean highHpStronger = true;

    /**
     * 最小增幅百分比（例如 10 表示 10%），默认 0。
     **/
    private BigDecimal minPct = BigDecimal.ZERO;

    /**
     * 最大增幅百分比（例如 60 表示 60%）。
     **/
    private BigDecimal maxPct;

    /**
     * 当前生命值。
     **/
    private BigDecimal currentHp;

    /**
     * 最大生命值。
     **/
    private BigDecimal maxHp;
}
