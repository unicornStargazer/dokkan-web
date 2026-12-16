package com.hb.dokkan.common.domain.response.calc;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 伤害与承伤合并结算接口响应。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DamageCalcResponse implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 本次实际执行的结算模式（DEALT / TAKEN / BOTH）。
     **/
    private String mode;

    /**
     * 我方属性与阵营（标准化中文，如 "超技"）。
     **/
    private String playerPropType;

    /**
     * 敌方属性与阵营（标准化中文，如 "极速"）。
     **/
    private String enemyPropType;

    /**
     * 攻击造成伤害结算结果（mode 为 DEALT 或 BOTH 时返回）。
     **/
    private DamageOutcomeVO dealtResult;

    /**
     * 防御承受伤害结算结果（mode 为 TAKEN 或 BOTH 时返回）。
     * 当 taken.bossPreActionPair = true 时，返回 Boss 必杀承伤结果（与 bossSuperResult 相同）。
     **/
    private DamageOutcomeVO takenResult;

    /**
     * Boss 动前普攻承伤结果（仅当 taken.bossPreActionPair = true 时返回）。
     **/
    private DamageOutcomeVO bossNormalResult;

    /**
     * Boss 动前必杀承伤结果（仅当 taken.bossPreActionPair = true 时返回）。
     **/
    private DamageOutcomeVO bossSuperResult;
}
