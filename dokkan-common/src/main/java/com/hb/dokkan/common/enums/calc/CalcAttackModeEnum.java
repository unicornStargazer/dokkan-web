package com.hb.dokkan.common.enums.calc;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 面板攻击计算模式。
 **/
@Getter
@AllArgsConstructor
public enum CalcAttackModeEnum {

    /**
     * 普通必杀技。
     **/
    SUPER("必杀技"),

    /**
     * 普通攻击。
     **/
    NORMAL("普通攻击"),

    /**
     * 攻击型主动技（含攻击叠加群体 buff 型主动技）。
     **/
    ACTIVE("攻击型主动技"),

    /**
     * 反击（计算触发反击时的显示 ATK，并提供对应反击倍率参考）。
     **/
    COUNTER("反击"),

    /**
     * 巨大化或激怒（忽略链接、领域、道具与原形态跨回合必杀/主动加成）。
     **/
    GIANT("巨大化/激怒");

    private final String description;

    public static CalcAttackModeEnum parse(String code) {
        if (code == null || code.isBlank()) {
            return SUPER;
        }
        for (CalcAttackModeEnum value : values()) {
            if (value.name().equalsIgnoreCase(code.trim())) {
                return value;
            }
        }
        return null;
    }
}
