package com.hb.dokkan.common.domain.request.calc;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 防御承受伤害（敌方攻击我方）结算入参。
 **/
@Data
public class DamageTakenInput implements Serializable {
    private static final long serialVersionUID = 1L;

    /* ==================== 我方防御侧 ==================== */

    /**
     * 我方防御面板（来自 /calc/panel；若同时配置了 enemyCritDefIgnorePct，则应传入扣防前的防御面板）。
     **/
    private BigDecimal playerDefensePanel;

    /**
     * 我方各项减伤率列表 %（整体减伤、普攻减伤、道具减伤等全部加算）。
     **/
    private List<BigDecimal> playerDamageReductionPcts;

    /**
     * 我方潜力「属性防御提升」等级（0 ~ 15，每级 -0.01，仅天然属性优势或全属性格挡时生效）。
     **/
    private Integer typeDefBoostLevel = 0;

    /**
     * 我方是否拥有全属性格挡（「防御所有攻击」，属性系数 0.8 - 节点*0.01，格挡系数 0.5）。
     **/
    private Boolean guardAll = false;

    /* ==================== 敌方攻击侧（直传或按规则推导） ==================== */

    /**
     * 直接传入敌方最终攻击面板（不含敌方暴击 1.5x；若传入则跳过下方 Boss 基础面板推导）。
     **/
    private BigDecimal enemyAttackPanel;

    /**
     * 敌方攻击方式：NORMAL（普攻，默认）或 SUPER（必杀）。
     **/
    private String enemyAttackType = "NORMAL";

    /**
     * Boss 基础普攻数值（例如 600000）。
     **/
    private BigDecimal enemyBaseNormalAtk;

    /**
     * Boss 基础必杀数值（例如 1320000，用于计算基础必杀倍率 = 基础必杀 / 基础普攻）。
     **/
    private BigDecimal enemyBaseSuperAtk;

    /**
     * Boss 必杀附带的攻击提升 %（例如 80；同回合多次必杀仅生效 1 层）。
     **/
    private BigDecimal enemySuperAtkRaisePct = BigDecimal.ZERO;

    /**
     * 计算敌方普攻时，敌方本回合是否已经释放过必杀（若为 true，普攻叠加 1 层必杀提升）。
     **/
    private Boolean enemyHasSuperedThisTurn = false;

    /**
     * Boss 各项不同战斗机制当前的攻击提升列表 %（例如 [50, 50]，每条机制作为独立乘区相乘）。
     **/
    private List<BigDecimal> enemyMechanismBoostPcts;

    /**
     * 我方必杀技来源的降攻列表 %（同来源相加；敌方必杀时从必杀倍率扣减，普攻时按百分比降 ATK）。
     **/
    private List<BigDecimal> enemySaAtkDownPcts;

    /**
     * 非必杀来源（主动技、被动、道具等）各自汇总后的降攻列表 %（不同来源彼此相乘，例如 [74, 30]）。
     **/
    private List<BigDecimal> enemyOtherAtkDownSources;

    /* ==================== 敌方暴击 ==================== */

    /**
     * 敌方是否暴击（先令敌方攻击面板 * 1.5，属性系数调整为 1，无视非全属性格挡，并按比例扣除我方防御）。
     **/
    private Boolean enemyCritical = false;

    /**
     * 敌方暴击扣除我方总体防御的百分比 %（例如 70 表示扣掉 70%，仅剩 30%），默认 0。
     **/
    private BigDecimal enemyCritDefIgnorePct = BigDecimal.ZERO;

    /* ==================== Boss 动前双攻击场景 ==================== */

    /**
     * 是否计算 Boss 动前普攻与必杀两种承伤结果（默认 false）。
     * 开启后：响应中额外返回 bossNormalResult（普攻承伤）与 bossSuperResult（必杀承伤），
     * 两者共享本对象的防御侧与敌方基础参数，仅攻击方式不同。
     * 要求：不得同时传 enemyAttackPanel（直传模式不支持双结果推导）。
     **/
    private Boolean bossPreActionPair = false;
}
