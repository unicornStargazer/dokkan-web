package com.hb.dokkan.common.enums.calc;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;

/**
 * 反击威力档位及倍率。
 **/
@Getter
@AllArgsConstructor
public enum CounterTierEnum {

    /**
     * 绝大反击（2.0x）。
     **/
    ENORMOUS("绝大", new BigDecimal("2.0")),

    /**
     * 超绝大反击（3.0x）。
     **/
    TREMENDOUS("超绝大", new BigDecimal("3.0")),

    /**
     * 激烈反击（4.0x）。
     **/
    FEROCIOUS("激烈", new BigDecimal("4.0")),

    /**
     * 超激烈反击（5.0x）。
     **/
    SUPER_FEROCIOUS("超激烈", new BigDecimal("5.0"));

    private final String description;
    private final BigDecimal multiplier;

    public static CounterTierEnum parse(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String normalized = code.trim();
        for (CounterTierEnum value : values()) {
            if (value.name().equalsIgnoreCase(normalized) || value.description.equals(normalized)) {
                return value;
            }
        }
        return null;
    }
}
