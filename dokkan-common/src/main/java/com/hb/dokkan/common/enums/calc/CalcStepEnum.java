package com.hb.dokkan.common.enums.calc;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * @Description 计算明细的对外编码和展示名称。同一编码在不同场景下可以有不同名称。
 * @Author stargazer
 * @Date 2026/12/16
 */
@Getter
@RequiredArgsConstructor
public enum CalcStepEnum {
    // 面板共用乘区
    ATTACK_BASE("BASE", "攻击白值"),
    DEFENSE_BASE("BASE", "防御白值"),
    LEADER("LEADER", "队长技乘区"),
    START_OF_TURN("START_OF_TURN", "前置被动乘区"),
    ITEM("ITEM", "道具乘区"),
    LINK("LINK", "链接乘区"),
    DOMAIN("DOMAIN", "领域乘区"),

    // 攻击模式与防御时点决定的乘区
    ACTIVE_BUFF("ACTIVE_BUFF", "主动技乘区(Buff)"),
    KI("KI", "气力乘区"),
    WHEN_ATTACKING("WHEN_ATTACKING", "后置被动乘区"),
    NORMAL("SA", "必杀乘区(普攻)"),
    COUNTER("SA", "必杀乘区(反击显示ATK)"),
    COUNTER_MULT("COUNTER_MULT", "反击倍率乘区"),
    SUPER("SA", "必杀乘区"),
    GIANT("SA", "必杀乘区(巨大化)"),
    SA_CARRY("SA_CARRY", "必杀乘区(跨回合/叠攻)"),
    ACTIVE_SKILL("ACTIVE_SKILL", "主动技倍率乘区"),
    PARTY_BUFF("ACTIVE_BUFF", "主动群体Buff独立乘区"),
    ACTIVE_DEF("ACTIVE", "主动技乘区"),
    ON_HIT("WHEN_ATTACKING", "后置被动乘区(受击时)"),
    POST_ACTION("WHEN_ATTACKING", "后置被动乘区(动后)"),
    SA_DEF("SA_DEF", "必杀防御乘区"),
    CRIT_DEF("ENEMY_CRIT_DEF", "敌方暴击扣除防御"),

    // 敌方面板推导，独立来源的编码和名称需要追加序号
    ENEMY_ATK("ENEMY_ATK", "敌方攻击面板(直传)"),
    ENEMY_NORMAL("ENEMY_NORMAL", "敌方普攻基础面板"),
    ENEMY_SA("ENEMY_SA", "敌方必杀基础面板"),
    ENEMY_SA_ATK_DOWN("ENEMY_SA_ATK_DOWN", "必杀技降攻(普攻生效)"),
    ENEMY_MECH("ENEMY_MECH_", "敌方战斗机制乘区 #"),
    ENEMY_ATK_DOWN("ENEMY_ATK_DOWN_", "非必杀来源降攻 #"),
    ENEMY_CRIT_ATK("ENEMY_CRIT_ATK", "敌方暴击攻击提升"),

    // 双向伤害结算
    DR("DR", "敌方减伤修正"),
    PLAYER_DR("PLAYER_DR", "我方减伤（全加算）"),
    DEALT_TYPE("TYPE", "属性系数修正"),
    TAKEN_TYPE("TYPE", "属性与格挡修正"),
    ENEMY_CRIT_DEF("ENEMY_CRIT_DEF", "敌方暴击扣除我方防御"),
    DEF_GUARD("DEF_GUARD", "扣除敌方防御与格挡"),
    MIN_DAMAGE("MIN_DAMAGE", "触发最低伤害机制（不破防）"),
    RANDOM("RANDOM", "随机数区间 (1.00 ~ 1.03)"),
    COUNTER_TOTAL("COUNTER_TOTAL", "累计反击总伤害");

    private final String code;
    private final String label;
}
