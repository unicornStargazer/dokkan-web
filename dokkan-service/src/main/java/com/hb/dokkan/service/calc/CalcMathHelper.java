package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.response.calc.CalcStepVO;
import com.hb.dokkan.common.exception.domain.DokkanBizException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 数值计算包内通用数学、校验与步骤记录辅助类。
 * 精度约定：中间除法保留 {@link DokkanCalcConstants#CALC_SCALE} 位并 HALF_UP，最终游戏数值按规则 FLOOR 向下取整。
 **/
final class CalcMathHelper {

    private CalcMathHelper() {
    }

    static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    static boolean isNonZero(BigDecimal value) {
        return value != null && value.compareTo(BigDecimal.ZERO) != 0;
    }

    static boolean isPositive(BigDecimal value) {
        return value != null && value.compareTo(BigDecimal.ZERO) > 0;
    }

    /**
     * 单位 1 百分比换算为倍率：例如 50% -> 1.5。
     **/
    static BigDecimal pctToMultiplier(BigDecimal pct) {
        return BigDecimal.ONE.add(nz(pct).divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP));
    }

    static BigDecimal sumPcts(List<BigDecimal> values) {
        if (values == null || values.isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal item : values) {
            if (item != null) {
                total = total.add(item);
            }
        }
        return total;
    }

    static BigDecimal applyMultiplierAndFlat(BigDecimal current, BigDecimal multiplier, BigDecimal flat) {
        return current.multiply(multiplier).add(nz(flat));
    }

    static BigDecimal clampRate(BigDecimal rate) {
        if (rate.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (rate.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE;
        }
        return rate;
    }

    static BigDecimal nonNegative(BigDecimal value) {
        return value.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : value;
    }

    static long floorLong(BigDecimal value) {
        return value.setScale(0, RoundingMode.FLOOR).longValue();
    }

    static int validatePotentialLevel(Integer level, String label) {
        int val = level == null ? 0 : level;
        if (val < 0 || val > DokkanCalcConstants.MAX_POTENTIAL_NODE_LEVEL) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR,
                    label + "必须在 0-" + DokkanCalcConstants.MAX_POTENTIAL_NODE_LEVEL + " 之间");
        }
        return val;
    }

    static String appendFlatDetail(String detail, BigDecimal flat) {
        return isNonZero(flat) ? detail + "，再加固定值 +" + fmt(flat) : detail;
    }

    static String fmt(BigDecimal value) {
        if (value == null) {
            return "0";
        }
        BigDecimal scaled = value.setScale(DokkanCalcConstants.MULTIPLIER_DISPLAY_SCALE, RoundingMode.HALF_UP)
                .stripTrailingZeros();
        return scaled.scale() < 0
                ? scaled.setScale(0, RoundingMode.HALF_UP).toPlainString()
                : scaled.toPlainString();
    }

    static CalcStepVO buildStep(String code,
                                String name,
                                BigDecimal multiplier,
                                BigDecimal flatBonus,
                                String detail,
                                BigDecimal intermediateValue) {
        return CalcStepVO.builder()
                .code(code)
                .name(name)
                .multiplier(multiplier == null ? null : multiplier.setScale(DokkanCalcConstants.MULTIPLIER_DISPLAY_SCALE, RoundingMode.HALF_UP).stripTrailingZeros())
                .flatBonus(isNonZero(flatBonus) ? flatBonus : null)
                .detail(detail)
                .intermediateValue(intermediateValue == null ? null : intermediateValue.setScale(DokkanCalcConstants.DISPLAY_SCALE, RoundingMode.HALF_UP))
                .build();
    }

    static void recordStep(List<CalcStepVO> steps,
                           String code,
                           String name,
                           BigDecimal multiplier,
                           BigDecimal flatBonus,
                           String detail,
                           BigDecimal intermediateValue) {
        if (steps != null) {
            steps.add(buildStep(code, name, multiplier, flatBonus, detail, intermediateValue));
        }
    }
}
