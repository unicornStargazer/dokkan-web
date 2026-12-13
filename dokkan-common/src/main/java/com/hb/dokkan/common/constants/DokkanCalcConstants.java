package com.hb.dokkan.common.constants;

import java.math.BigDecimal;

/**
 * 卡片数值计算模块领域常量，统一维护精度、倍率默认值、边界值与字段键名。
 **/
public final class DokkanCalcConstants {

    private DokkanCalcConstants() {
    }

    /**
     * 中间倍率与除法计算保留小数位。
     **/
    public static final int CALC_SCALE = 8;

    /**
     * 展示与中间结果保留小数位。
     **/
    public static final int DISPLAY_SCALE = 2;

    /**
     * 倍率展示保留最大小数位。
     **/
    public static final int MULTIPLIER_DISPLAY_SCALE = 4;

    public static final BigDecimal HUNDRED = new BigDecimal("100");
    public static final BigDecimal HALF = new BigDecimal("0.5");

    /**
     * UR 极限 Z 觉醒白值成长系数。
     **/
    public static final BigDecimal UR_EZA_GROWTH_FACTOR = new BigDecimal("0.4839");

    /**
     * 潜力必杀威力节点每级加成 %。
     **/
    public static final BigDecimal SA_BOOST_PER_NODE_PCT = new BigDecimal("5");

    /**
     * 潜力属性攻击节点每级修正。
     **/
    public static final BigDecimal TYPE_ATK_NODE_STEP = new BigDecimal("0.05");

    /**
     * 潜力属性防御节点每级修正。
     **/
    public static final BigDecimal TYPE_DEF_NODE_STEP = new BigDecimal("0.01");

    /**
     * 潜力连击/暴击每级概率（2%）。
     **/
    public static final BigDecimal POTENTIAL_PROC_PER_LEVEL = new BigDecimal("0.02");

    /**
     * 潜力节点常规上限（属性攻/属性防/必杀威力）。
     **/
    public static final int MAX_POTENTIAL_NODE_LEVEL = 15;

    /**
     * 潜力连击/暴击等级上限（含技能珠）。
     **/
    public static final int MAX_POTENTIAL_PROC_LEVEL = 35;

    /**
     * 潜力满破百分比默认值。
     **/
    public static final int DEFAULT_POTENTIAL_PERCENT = 100;

    /**
     * UR / LR 气力关键常量。
     **/
    public static final int MIN_KI = 1;
    public static final int UR_MAX_KI = 12;
    public static final int LR_MAX_KI = 24;
    public static final int BOSS_DEFAULT_KI = 0;
    public static final BigDecimal DEFAULT_KI_12_PCT = new BigDecimal("150");
    public static final BigDecimal LR_MAX_KI_PCT = new BigDecimal("200");

    /**
     * 默认究极主动技基础倍率 % 与默认超绝特大 10 技倍率 %。
     **/
    public static final BigDecimal DEFAULT_ACTIVE_BASE_PCT = new BigDecimal("550");
    public static final BigDecimal DEFAULT_FALLBACK_SA_BASE_PCT = new BigDecimal("505");

    /**
     * 等效面板与属性修正系数。
     **/
    public static final BigDecimal ALL_TYPES_FACTOR = new BigDecimal("1.5");
    public static final BigDecimal CRIT_BONUS_FACTOR = new BigDecimal("1.25");
    public static final BigDecimal CRIT_EFFECTIVE_FACTOR = new BigDecimal("1.875");
    public static final BigDecimal GUARD_ALL_TYPE_BASE = new BigDecimal("0.8");
    public static final BigDecimal ENEMY_CRIT_ATK_FACTOR = new BigDecimal("1.5");

    /**
     * 伤害结算随机数区间（1.00 ~ 1.03）与最低伤害阈值。
     **/
    public static final BigDecimal RANDOM_MIN = BigDecimal.ONE;
    public static final BigDecimal RANDOM_AVG = new BigDecimal("1.015");
    public static final BigDecimal RANDOM_MAX = new BigDecimal("1.03");
    public static final BigDecimal MIN_DAMAGE_THRESHOLD = new BigDecimal("150");

    /**
     * 单条被动追击最大展开次数保护值。
     **/
    public static final int MAX_FOLLOW_UP_REPEAT = 10;

    /**
     * 敌方攻击方式标识。
     **/
    public static final String ENEMY_ATTACK_NORMAL = "NORMAL";
    public static final String ENEMY_ATTACK_SUPER = "SUPER";

    /**
     * 潜力 JSON 中的攻防键名。
     **/
    public static final String POTENTIAL_ATK_KEY = "atk";
    public static final String POTENTIAL_DEF_KEY = "def";
}
