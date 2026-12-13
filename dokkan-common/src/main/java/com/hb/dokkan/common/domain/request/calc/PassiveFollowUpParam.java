package com.hb.dokkan.common.domain.request.calc;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/**
 * 单条被动追击词条配置。
 **/
@Data
public class PassiveFollowUpParam implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 发动额外攻击的触发概率 %（0-100，如 100 必定、70 高概率、50 中概率）。
     **/
    private BigDecimal triggerChancePct = new BigDecimal("100");

    /**
     * 触发额外攻击后转化为必杀技的概率 %（0-100，如 100 必定必杀、70 高概率必杀、0 纯普攻）。
     **/
    private BigDecimal superChancePct = new BigDecimal("100");

    /**
     * 相同追击词条的重复次数（例如「额外发动 2 次必杀」传 2），默认 1。
     **/
    private Integer count = 1;
}
