package com.hb.dokkan.common.domain.request.calc;

import lombok.Data;

import java.io.Serializable;

/**
 * 攻击造成伤害与防御承受伤害合并结算请求。
 **/
@Data
public class DamageCalcRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 结算模式：DEALT（造成伤害）、TAKEN（承受伤害）、BOTH（双向同时结算）。
     * 若未显式传入，则根据 dealt / taken 是否非空自动推断。
     **/
    private String mode;

    /**
     * 可选卡片 ID；当未显式传入 playerPropType 时自动从数据库补全我方属性。
     **/
    private Long cardId;

    /**
     * 我方属性与阵营（如 "超力"、"SUPER_STR" 或枚举码 "13"）。
     **/
    private String playerPropType;

    /**
     * 敌方属性与阵营（如 "极速"、"EXTREME_AGL" 或枚举码 "20"）。
     **/
    private String enemyPropType;

    /**
     * 攻击造成伤害入参（mode 为 DEALT 或 BOTH 时必填）。
     **/
    private DamageDealtInput dealt;

    /**
     * 防御承受伤害入参（mode 为 TAKEN 或 BOTH 时必填）。
     **/
    private DamageTakenInput taken;
}
