package com.hb.dokkan.common.enums.calc;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 伤害与承伤合并结算模式。
 **/
@Getter
@AllArgsConstructor
public enum DamageCalcModeEnum {

    /**
     * 仅计算我方攻击造成伤害。
     **/
    DEALT("攻击造成伤害"),

    /**
     * 仅计算我方防御承受伤害。
     **/
    TAKEN("防御承受伤害"),

    /**
     * 同时计算造成伤害与承受伤害。
     **/
    BOTH("攻防双向结算");

    private final String description;

    public static DamageCalcModeEnum parse(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (DamageCalcModeEnum value : values()) {
            if (value.name().equalsIgnoreCase(code.trim())) {
                return value;
            }
        }
        return null;
    }
}
