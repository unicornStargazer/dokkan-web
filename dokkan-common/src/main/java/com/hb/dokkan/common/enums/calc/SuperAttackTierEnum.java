package com.hb.dokkan.common.enums.calc;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 必杀基础倍率档位（对应 Skill 9.2 必杀基础倍率表）。
 **/
@Getter
@AllArgsConstructor
public enum SuperAttackTierEnum {

    LOW("低伤害"),
    HUGE("中等伤害"),
    DESTRUCTIVE("大/破坏性伤害"),
    EXTREME("特大/大规模伤害"),
    SUPREME("超特大伤害"),
    IMMENSE("超绝特大伤害"),
    COLOSSAL("极大伤害"),
    MEGA_COLOSSAL("超极大伤害");

    private final String description;

    public static SuperAttackTierEnum parse(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String normalized = code.trim();
        for (SuperAttackTierEnum value : values()) {
            if (value.name().equalsIgnoreCase(normalized) || value.description.equals(normalized)) {
                return value;
            }
        }
        return null;
    }
}
