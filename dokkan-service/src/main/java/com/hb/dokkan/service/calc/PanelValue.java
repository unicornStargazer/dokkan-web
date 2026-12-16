package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CalcValidationMessages;
import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.HpScalingParam;
import com.hb.dokkan.common.domain.response.calc.CalcStepVO;
import com.hb.dokkan.common.domain.response.calc.PanelSideResultVO;
import com.hb.dokkan.common.enums.calc.CalcStepEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import static com.hb.dokkan.service.calc.CalcMathHelper.*;
import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;

/**
 * @Description 单次面板计算的精确值及明细。攻防共用乘区内先乘后加规则，多动可关闭明细。
 * @Author stargazer
 * @Date 2026/12/16
 */
final class PanelValue {
    private final List<CalcStepVO> steps;
    private BigDecimal current;
    private boolean hasFlatBonus;

    /** 从对应侧的白值开始。 */
    PanelValue(long base, CalcStepEnum side) {
        steps = new ArrayList<>();
        current = BigDecimal.valueOf(base);
        CalcStepVO initial = buildStep(side, null, "基础白值（含潜力与技能珠）= " + base, current);
        steps.add(initial);
    }

    /** 从共享乘区的精确值继续计算，单动带上已有明细，多动只复用数值。 */
    PanelValue(PanelValue shared, boolean trace) {
        current = shared.current;
        hasFlatBonus = shared.hasFlatBonus;
        if (trace) {
            steps = new ArrayList<>(shared.steps);
        } else {
            steps = null;
        }
    }

    /** 返回未经展示精度处理的当前值。 */
    BigDecimal exact() {
        return current;
    }

    /** 多动复用公式时跳过字符串格式化。 */
    boolean tracing() {
        return steps != null;
    }

    /** 普通双队长与固定加成。 */
    void leader(BigDecimal mainPct, BigDecimal friendPct, BigDecimal flat) {
        BigDecimal main = nz(mainPct);
        BigDecimal friend = nz(friendPct);
        BigDecimal total = main.add(friend);
        BigDecimal multiplier = pctToMultiplier(total);
        String detail = null;
        if (steps != null) {
            String first = fmt(main);
            String second = fmt(friend);
            String factor = fmt(multiplier);
            detail = String.format("1 + (%s%% + %s%%) = %s", first, second, factor);
        }
        apply(CalcStepEnum.LEADER, multiplier, flat, detail);
    }

    /** 前置被动的常规、仅动前和 HP 加成均在同一乘区叠加。 */
    void startOfTurn(BigDecimal regular, BigDecimal preOnly, BigDecimal hp, BigDecimal flat) {
        BigDecimal passive = regular.add(preOnly);
        BigDecimal total = passive.add(hp);
        BigDecimal multiplier = pctToMultiplier(total);
        String detail = null;
        if (steps != null) {
            String parts = fmt(regular);
            boolean hasPre = isNonZero(preOnly);
            boolean hasHp = isNonZero(hp);
            if (hasPre) {
                String prePct = fmt(preOnly);
                parts += "% + 仅动前 " + prePct;
            }
            if (hasHp) {
                String hpPct = fmt(hp);
                parts += "% + HP浮动 " + hpPct;
            }
            String formula = hasPre || hasHp ? "(" + parts + "%)" : parts + "%";
            String factor = fmt(multiplier);
            detail = "1 + " + formula + " = " + factor;
        }
        apply(CalcStepEnum.START_OF_TURN, multiplier, flat, detail);
    }

    /** HP 比例先限制区间，再按高血或低血增强方向插值。 */
    static BigDecimal hpBonus(HpScalingParam param, String label) {
        if (param == null) {
            return ZERO;
        }
        BigDecimal max = param.getMaxPct();
        if (max == null) {
            return ZERO;
        }
        BigDecimal currentHp = param.getCurrentHp();
        BigDecimal maxHp = param.getMaxHp();
        boolean validMax = isPositive(maxHp);
        if (currentHp == null || !validMax) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, label + CalcValidationMessages.INVALID_HP);
        }
        BigDecimal ratio = currentHp.divide(maxHp, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
        BigDecimal factor = clampRate(ratio);
        Boolean high = param.getHighHpStronger();
        if (high != null && !high) {
            factor = ONE.subtract(factor);
        }
        BigDecimal minPct = param.getMinPct();
        BigDecimal min = nz(minPct);
        BigDecimal range = max.subtract(min);
        BigDecimal gain = factor.multiply(range);
        BigDecimal bonus = min.add(gain);
        return bonus;
    }

    /** 无百分比和固定加成时省略可选乘区。 */
    void optional(CalcStepEnum step, BigDecimal pct, BigDecimal flat) {
        boolean hasPct = isNonZero(pct);
        boolean hasFlat = isNonZero(flat);
        if (!hasPct && !hasFlat) {
            return;
        }
        BigDecimal multiplier = pctToMultiplier(pct);
        String detail = null;
        if (steps != null) {
            String percent = fmt(pct);
            String factor = fmt(multiplier);
            detail = "1 + " + percent + "% = " + factor;
        }
        apply(step, multiplier, flat, detail);
    }

    /** 按原精度完成一个乘区，固定值只在本乘区乘算结束后加入。 */
    void apply(CalcStepEnum step, BigDecimal multiplier, BigDecimal flat, String detail) {
        current = current.multiply(multiplier);
        boolean withFlat = isNonZero(flat);
        if (withFlat) {
            current = current.add(flat);
            hasFlatBonus = true;
        }
        if (steps == null) {
            return;
        }
        if (withFlat) {
            String amount = fmt(flat);
            detail += "，再加固定值 +" + amount;
        }
        CalcStepVO record = buildStep(step, multiplier, detail, current);
        if (withFlat) {
            record.setFlatBonus(flat);
        }
        steps.add(record);
    }

    /** 仅在面板结算结束后生成取整结果和展示精度值。 */
    PanelSideResultVO finish() {
        PanelSideResultVO side = new PanelSideResultVO();
        long value = floorLong(current);
        BigDecimal exact = display(current);
        side.setFinalValue(value);
        side.setExactValue(exact);
        side.setUsedStepOrder(hasFlatBonus);
        side.setSteps(steps);
        return side;
    }
}
