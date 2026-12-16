package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.domain.request.calc.DamageDealtInput;
import com.hb.dokkan.common.domain.request.calc.DamageTakenInput;
import com.hb.dokkan.common.domain.response.calc.CalcStepVO;
import com.hb.dokkan.common.domain.response.calc.DamageOutcomeVO;
import com.hb.dokkan.common.enums.calc.CalcStepEnum;
import com.hb.dokkan.service.calc.TypeEffectivenessCalculator.ModifierResult;
import com.hb.dokkan.service.calc.TypeEffectivenessCalculator.ParsedProp;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static com.hb.dokkan.service.calc.CalcMathHelper.*;

/**
 * @Description 双向伤害结算模板。方向策略提供面板与特殊规则，共用减伤、属性、防御、格挡和最低伤害算法。
 * @Author stargazer
 * @Date 2026/12/16
 */
public abstract class DamageSettlementCalculator {
    /** 每次结算独立的攻击面板、受击方减伤、属性修正和进攻方气力。 */
    record Attack(BigDecimal panel, BigDecimal reduction, ModifierResult modifiers, int ki) {
    }

    /** 减伤和属性只算一次，三个随机档位复用同一份精确结果。 */
    private record Hit(BigDecimal afterType, BigDecimal defense, BigDecimal guard, boolean ignoreDefense) {
    }

    /** 保持原精度直到分别判断各档位是否触发最低伤害。 */
    private record Range(BigDecimal min, BigDecimal average, BigDecimal max) {
    }

    final List<CalcStepVO> steps = new ArrayList<>();
    private final CalcStepEnum reductionStep;
    private final CalcStepEnum typeStep;

    /** 两个方向使用不同的明细名称和减伤说明。 */
    DamageSettlementCalculator(CalcStepEnum reductionStep, CalcStepEnum typeStep) {
        this.reductionStep = reductionStep;
        this.typeStep = typeStep;
    }

    /**
     * 结算我方进攻。
     * @param input 进攻和敌方防御参数
     * @param player 我方属性
     * @param enemy 敌方属性
     * @return 造成伤害区间及步骤
     */
    public static DamageOutcomeVO calculateDamageDealt(DamageDealtInput input, ParsedProp player, ParsedProp enemy) {
        DamageSettlementCalculator strategy = new DealtDamageStrategy(input, player, enemy);
        DamageOutcomeVO outcome = strategy.settle();
        return outcome;
    }

    /**
     * 结算敌方进攻。
     * @param input 防御和敌方攻击参数
     * @param player 我方属性
     * @param enemy 敌方属性
     * @return 承伤区间、敌方攻击面板及步骤
     */
    public static DamageOutcomeVO calculateDamageTaken(DamageTakenInput input, ParsedProp player, ParsedProp enemy) {
        String type = input.getEnemyAttackType();
        DamageOutcomeVO outcome = calculateDamageTaken(input, player, enemy, type);
        return outcome;
    }

    /** Boss 动前双攻击可独立指定普攻或必杀，输入对象始终只读。 */
    static DamageOutcomeVO calculateDamageTaken(DamageTakenInput input, ParsedProp player, ParsedProp enemy, String type) {
        DamageSettlementCalculator strategy = new TakenDamageStrategy(input, player, enemy, type);
        DamageOutcomeVO outcome = strategy.settle();
        return outcome;
    }

    /** 固定结算顺序，方向特有的倍率在最低伤害判断前应用，次数在取整后累计。 */
    private DamageOutcomeVO settle() {
        Attack attack = prepare();
        ModifierResult modifiers = attack.modifiers;
        BigDecimal type = modifiers.getTypeModifier();
        BigDecimal guard = modifiers.getGuardModifier();
        boolean ignore = modifiers.isIgnoreDefense();
        // 先减伤再乘属性，敌方暴击扣防的步骤位于属性之后。
        BigDecimal afterDr = reduce(attack);
        BigDecimal afterType = afterDr.multiply(type);
        String detail = modifiers.getFormulaDetail();
        record(typeStep, type, detail, afterType);
        BigDecimal defense = effectiveDefense(ignore);
        Hit hit = new Hit(afterType, defense, guard, ignore);

        // 随机数在扣防之前生效，三个档位分别按同一公式结算。
        BigDecimal min = damage(hit, DokkanCalcConstants.RANDOM_MIN);
        BigDecimal avg = damage(hit, DokkanCalcConstants.RANDOM_AVG);
        BigDecimal max = damage(hit, DokkanCalcConstants.RANDOM_MAX);
        Range raw = new Range(min, avg, max);
        DamageOutcomeVO outcome = new DamageOutcomeVO();
        String relation = modifiers.getRelationDescription();
        outcome.setRelationDescription(relation);
        outcome.setTypeModifier(type);
        outcome.setGuardModifier(guard);
        outcome.setTotalDamageReductionPct(attack.reduction);
        outcome.setEffectiveDefense(defense);
        outcome.setSteps(steps);
        beforeRounding(outcome, attack, min);
        applyMinimum(outcome, attack, hit, raw);
        afterRounding(outcome);
        return outcome;
    }

    /** 减伤超过百分之百时攻击归零，明细保留原始减伤值。 */
    private BigDecimal reduce(Attack attack) {
        BigDecimal factor = remainingRatio(attack.reduction);
        BigDecimal original = attack.panel;
        BigDecimal reduced = original.multiply(factor);
        String pct = fmt(attack.reduction);
        String amount = fmt(reduced);
        String detail;
        if (reductionStep == CalcStepEnum.DR) {
            String panel = fmt(attack.panel);
            detail = "攻击面板 " + panel + " × (1 - " + pct + "%) = " + amount;
        } else {
            detail = "总减伤 = " + pct + "%，减伤后 = " + amount;
        }
        record(reductionStep, factor, detail, reduced);
        return reduced;
    }

    /** 我方暴击同时跳过防御与格挡，特殊倍率在格挡之后应用。 */
    private BigDecimal damage(Hit hit, BigDecimal random) {
        BigDecimal afterType = hit.afterType;
        BigDecimal amount = afterType.multiply(random);
        if (!hit.ignoreDefense) {
            amount = amount.subtract(hit.defense);
            amount = amount.multiply(hit.guard);
        }
        BigDecimal adjusted = adjust(amount);
        return adjusted;
    }

    /**
     * 整段不破防时查表替换区间。跨越阈值时仅替换低于阈值的档位。
     * @param outcome 单次结算结果
     * @param attack 进攻方气力与减伤参数
     * @param hit 生效防御、格挡与属性修正后的攻击
     * @param raw 未取整的三档伤害
     */
    private void applyMinimum(DamageOutcomeVO outcome, Attack attack, Hit hit, Range raw) {
        long[] minimum = DokkanMultiplierTable.getMinDamageRange(attack.ki);
        long midpoint = (minimum[0] + minimum[1]) / 2;
        BigDecimal reductionPct = attack.reduction;
        int reduction = reductionPct.compareTo(DokkanCalcConstants.HUNDRED);
        boolean blocked = reduction >= 0;
        boolean low = belowMinimum(raw.min);
        boolean high = belowMinimum(raw.max);
        outcome.setMinDamageTriggered(blocked || low);
        long min = minimum[0];
        long avg = midpoint;
        long max = minimum[1];
        String detail;
        CalcStepEnum step;
        if (blocked || high) {
            step = CalcStepEnum.MIN_DAMAGE;
            detail = String.format("计算结果低于 150 或减伤 ≥100%%，进攻方 %d 气对应最低伤害区间：%d ~ %d", attack.ki, min, max);
        } else {
            step = CalcStepEnum.RANDOM;
            if (!low) {
                min = floorLong(raw.min);
            }
            boolean middle = belowMinimum(raw.average);
            if (!middle) {
                avg = floorLong(raw.average);
            }
            max = floorLong(raw.max);
            String defense = fmt(hit.defense);
            String guard = fmt(hit.guard);
            detail = String.format("扣除防御 %s 并 ×格挡 %s 后：下限=%d，均值=%d，上限=%d", defense, guard, min, avg, max);
        }
        outcome.setMinDamage(min);
        outcome.setAvgDamage(avg);
        outcome.setMaxDamage(max);
        BigDecimal amount = BigDecimal.valueOf(avg);
        record(step, null, detail, amount);
    }

    /** 达到阈值即使用实际伤害，只有严格低于阈值才查表替换。 */
    private boolean belowMinimum(BigDecimal amount) {
        int compared = amount.compareTo(DokkanCalcConstants.MIN_DAMAGE_THRESHOLD);
        return compared < 0;
    }

    /** 追加当前方向的精度统一的明细。 */
    final void record(CalcStepEnum step, BigDecimal multiplier, String detail, BigDecimal amount) {
        CalcStepVO entry = buildStep(step, multiplier, detail, amount);
        steps.add(entry);
    }

    /** 解析当前攻击的参数与属性。 */
    abstract Attack prepare();

    /** 计算实际参与扣减的防御。 */
    abstract BigDecimal effectiveDefense(boolean ignore);

    /** 承伤无需我方反击和 Dokkan 倍率。 */
    BigDecimal adjust(BigDecimal amount) {
        return amount;
    }

    /** 补齐方向独有字段以及取整前步骤。 */
    abstract void beforeRounding(DamageOutcomeVO outcome, Attack attack, BigDecimal min);

    /** 默认单次结算，无需按次数累计。 */
    void afterRounding(DamageOutcomeVO outcome) {
    }
}
