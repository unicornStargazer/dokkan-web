package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.response.calc.CalcStepVO;
import com.hb.dokkan.common.enums.calc.CalcStepEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;

/**
 * @Description 面板与伤害共用的百分比、精度、校验与明细规则。
 * @Author stargazer
 * @Date 2026/12/16
 */
final class CalcMathHelper {

    /** 仅提供无状态数值运算。 */
    private CalcMathHelper() {
    }

    /** 可选加成缺省时按零处理。 */
    static BigDecimal nz(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    /** 判断是否存在加成或扣减，忽略小数位差异。 */
    static boolean isNonZero(BigDecimal value) {
        if (value == null) {
            return false;
        }
        int sign = value.signum();
        return sign != 0;
    }

    /** 仅正数视为有效的概率或正向加成。 */
    static boolean isPositive(BigDecimal value) {
        if (value == null) {
            return false;
        }
        int sign = value.signum();
        return sign > 0;
    }

    /** 将百分数转成小数，按统一中间精度处理。 */
    static BigDecimal fraction(BigDecimal pct) {
        BigDecimal value = nz(pct);
        BigDecimal ratio = value.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
        return ratio;
    }

    /** 加成倍率以 1 为基准，空值表示没有加成。 */
    static BigDecimal pctToMultiplier(BigDecimal pct) {
        BigDecimal ratio = fraction(pct);
        BigDecimal multiplier = ONE.add(ratio);
        return multiplier;
    }

    /** 减伤、降攻和无视防御的剩余比例最低为零。 */
    static BigDecimal remainingRatio(BigDecimal pct) {
        BigDecimal ratio = fraction(pct);
        BigDecimal remaining = ONE.subtract(ratio);
        BigDecimal factor = nonNegative(remaining);
        return factor;
    }

    /** 同一乘区内百分比相加，忽略缺省列表和空元素。 */
    static BigDecimal sumPcts(List<BigDecimal> values) {
        BigDecimal total = ZERO;
        if (values != null) {
            for (BigDecimal item : values) {
                if (item != null) {
                    total = total.add(item);
                }
            }
        }
        return total;
    }

    /** 概率与生命比例限制在闭区间 [0, 1]。 */
    static BigDecimal clampRate(BigDecimal rate) {
        BigDecimal lowerBounded = nonNegative(rate);
        BigDecimal bounded = lowerBounded.min(ONE);
        return bounded;
    }

    /** 避免超额扣减把乘区变成负值。 */
    static BigDecimal nonNegative(BigDecimal value) {
        BigDecimal bounded = value.max(ZERO);
        return bounded;
    }

    /** 游戏最终数值统一向下取整，不使用展示值再次计算。 */
    static long floorLong(BigDecimal value) {
        BigDecimal integer = value.setScale(0, RoundingMode.FLOOR);
        long rounded = integer.longValue();
        return rounded;
    }

    /** 先按原精度加权，再对本次贡献向下取整。 */
    static long scaledFloor(BigDecimal value, BigDecimal multiplier) {
        BigDecimal scaled = value.multiply(multiplier);
        long rounded = floorLong(scaled);
        return rounded;
    }

    /** 节点等级缺省为零，越界时提示具体字段。 */
    static int validatePotentialLevel(Integer level, String label) {
        int value = level == null ? 0 : level;
        if (value < 0 || value > DokkanCalcConstants.MAX_POTENTIAL_NODE_LEVEL) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, label + "必须在 0-" + DokkanCalcConstants.MAX_POTENTIAL_NODE_LEVEL + " 之间");
        }
        return value;
    }

    /** 保留面板和概率明细使用的展示精度。 */
    static BigDecimal display(BigDecimal value) {
        BigDecimal rounded = value.setScale(DokkanCalcConstants.DISPLAY_SCALE, RoundingMode.HALF_UP);
        return rounded;
    }

    /** 倍率显示保留四位有效小数并去掉尾零。 */
    static BigDecimal displayMultiplier(BigDecimal value) {
        BigDecimal rounded = value.setScale(DokkanCalcConstants.MULTIPLIER_DISPLAY_SCALE, RoundingMode.HALF_UP);
        BigDecimal stripped = rounded.stripTrailingZeros();
        return stripped;
    }

    /** 将明细中的小数转为无科学计数法的文本。 */
    static String fmt(BigDecimal value) {
        BigDecimal number = nz(value);
        BigDecimal scaled = displayMultiplier(number);
        String text = scaled.toPlainString();
        return text;
    }

    /** 统一明细精度。仅展示值取舍，不影响后续运算。 */
    static CalcStepVO buildStep(CalcStepEnum step, BigDecimal multiplier, String detail, BigDecimal value) {
        CalcStepVO record = new CalcStepVO();
        String code = step.getCode();
        String label = step.getLabel();
        BigDecimal intermediate = display(value);
        record.setCode(code);
        record.setName(label);
        record.setDetail(detail);
        record.setIntermediateValue(intermediate);
        if (multiplier != null) {
            BigDecimal factor = displayMultiplier(multiplier);
            record.setMultiplier(factor);
        }
        return record;
    }
}
