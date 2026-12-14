package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.DamageDealtInput;
import com.hb.dokkan.common.domain.request.calc.DamageTakenInput;
import com.hb.dokkan.common.domain.response.calc.CalcStepVO;
import com.hb.dokkan.common.domain.response.calc.DamageOutcomeVO;
import com.hb.dokkan.common.exception.domain.DokkanBizException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import static com.hb.dokkan.service.calc.CalcMathHelper.buildStep;
import static com.hb.dokkan.service.calc.CalcMathHelper.floorLong;
import static com.hb.dokkan.service.calc.CalcMathHelper.fmt;
import static com.hb.dokkan.service.calc.CalcMathHelper.isNonZero;
import static com.hb.dokkan.service.calc.CalcMathHelper.nonNegative;
import static com.hb.dokkan.service.calc.CalcMathHelper.nz;
import static com.hb.dokkan.service.calc.CalcMathHelper.pctToMultiplier;
import static com.hb.dokkan.service.calc.CalcMathHelper.sumPcts;
import static com.hb.dokkan.service.calc.CalcMathHelper.validatePotentialLevel;

/**
 * 攻击造成伤害（我方 -> 敌方）与防御承受伤害（敌方 -> 我方）领域结算器。
 * 规则对应 dokkan-stat-calc Skill 第 3、4 节：
 * 造成/承受伤害 = ((攻击面板 × (1 - 减伤率) × 属性系数 × 随机数[1.00~1.03]) - 生效防御) × 格挡系数。
 **/
public final class DamageSettlementCalculator {

    private DamageSettlementCalculator() {
    }

    /**
     * 结算我方攻击敌方时的伤害区间与逐步明细。
     *
     * @param input      我方进攻与敌方受击参数
     * @param playerProp 解析后的我方属性与阵营
     * @param enemyProp  解析后的敌方属性与阵营
     * @return 伤害区间（最低/平均/最高）及结算步骤
     **/
    public static DamageOutcomeVO calculateDamageDealt(DamageDealtInput input,
                                                       TypeEffectivenessCalculator.ParsedProp playerProp,
                                                       TypeEffectivenessCalculator.ParsedProp enemyProp) {
        if (input.getPlayerAttackPanel() == null || input.getPlayerAttackPanel().compareTo(BigDecimal.ZERO) <= 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "我方攻击面板(playerAttackPanel)必须大于 0");
        }
        int atkNodes = validatePotentialLevel(input.getTypeAtkBoostLevel(), "属性攻击提升等级(typeAtkBoostLevel)");
        BigDecimal enemyDrPct = nz(input.getEnemyDamageReductionPct());
        BigDecimal enemyDef = nz(input.getEnemyDefense());
        boolean dokkanMode = input.getDokkanModeNodes() != null;
        BigDecimal dokkanMult = dokkanMode ? DokkanMultiplierTable.getDokkanModeMultiplier(input.getDokkanModeNodes()) : null;
        // Dokkan Mode 攻击必定触发暴击
        boolean effectiveCritical = dokkanMode || Boolean.TRUE.equals(input.getCritical());
        BigDecimal counterMult = input.getCounterMultiplier();
        if (counterMult != null && counterMult.compareTo(BigDecimal.ZERO) <= 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "反击倍率必须大于 0");
        }

        TypeEffectivenessCalculator.ModifierResult mod = TypeEffectivenessCalculator.resolvePlayerAttack(
                playerProp, enemyProp, atkNodes, effectiveCritical,
                Boolean.TRUE.equals(input.getEffectiveAgainstAllTypes()),
                Boolean.TRUE.equals(input.getDisableGuard()));

        BigDecimal effectiveDef = mod.isIgnoreDefense() ? BigDecimal.ZERO : enemyDef;
        BigDecimal drFactor = nonNegative(BigDecimal.ONE.subtract(
                enemyDrPct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP)));

        List<CalcStepVO> steps = new ArrayList<>();
        BigDecimal afterDr = input.getPlayerAttackPanel().multiply(drFactor);
        steps.add(buildStep("DR", "敌方减伤修正", drFactor, null,
                String.format("攻击面板 %s × (1 - %s%%) = %s", fmt(input.getPlayerAttackPanel()), fmt(enemyDrPct), fmt(afterDr)),
                afterDr));

        BigDecimal afterType = afterDr.multiply(mod.getTypeModifier());
        steps.add(buildStep("TYPE", "属性系数修正", mod.getTypeModifier(), null, mod.getFormulaDetail(), afterType));

        BigDecimal rawMin = computeSingleDealt(input.getPlayerAttackPanel(), drFactor, mod, effectiveDef,
                DokkanCalcConstants.RANDOM_MIN, counterMult, dokkanMult);
        BigDecimal rawAvg = computeSingleDealt(input.getPlayerAttackPanel(), drFactor, mod, effectiveDef,
                DokkanCalcConstants.RANDOM_AVG, counterMult, dokkanMult);
        BigDecimal rawMax = computeSingleDealt(input.getPlayerAttackPanel(), drFactor, mod, effectiveDef,
                DokkanCalcConstants.RANDOM_MAX, counterMult, dokkanMult);

        steps.add(buildStep("DEF_GUARD", "扣除敌方防御与格挡", mod.getGuardModifier(), null,
                String.format("生效敌方防御 = %s，格挡系数 = %s%s%s",
                        fmt(effectiveDef), fmt(mod.getGuardModifier()),
                        counterMult != null ? String.format("，反击倍率 = ×%s", fmt(counterMult)) : "",
                        dokkanMult != null ? String.format("，Dokkan %d节点 = ×%s", input.getDokkanModeNodes(), fmt(dokkanMult)) : ""),
                rawMin));

        int attackerKi = input.getAttackerKi() == null ? DokkanCalcConstants.UR_MAX_KI : input.getAttackerKi();
        DamageOutcomeVO outcome = finalizeDamageOutcome(rawMin, rawAvg, rawMax, enemyDrPct, effectiveDef, null,
                dokkanMult, mod, attackerKi, steps);

        int counterCount = input.getCounterCount() == null ? 1 : input.getCounterCount();
        if (counterCount < 1) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "反击次数(counterCount)必须大于等于 1");
        }
        if (counterMult != null && counterCount > 1) {
            long totalMin = outcome.getMinDamage() * counterCount;
            long totalAvg = outcome.getAvgDamage() * counterCount;
            long totalMax = outcome.getMaxDamage() * counterCount;
            steps.add(buildStep("COUNTER_TOTAL", "累计反击总伤害", BigDecimal.valueOf(counterCount), null,
                    String.format("单次反击伤害 [%d ~ %d] × %d 次 = [%d ~ %d]",
                            outcome.getMinDamage(), outcome.getMaxDamage(), counterCount, totalMin, totalMax),
                    BigDecimal.valueOf(totalAvg)));
            outcome.setMinDamage(totalMin);
            outcome.setAvgDamage(totalAvg);
            outcome.setMaxDamage(totalMax);
        }
        return outcome;
    }

    /**
     * 结算敌方攻击我方时的承伤区间与逐步明细（含敌方面板推导、降攻、全加算减伤、全属性格挡与敌方暴击）。
     *
     * @param input      我方防御与敌方进攻参数
     * @param playerProp 解析后的我方属性与阵营
     * @param enemyProp  解析后的敌方属性与阵营
     * @return 承伤区间、敌方最终攻击面板及结算步骤
     **/
    public static DamageOutcomeVO calculateDamageTaken(DamageTakenInput input,
                                                       TypeEffectivenessCalculator.ParsedProp playerProp,
                                                       TypeEffectivenessCalculator.ParsedProp enemyProp) {
        if (input.getPlayerDefensePanel() == null || input.getPlayerDefensePanel().compareTo(BigDecimal.ZERO) < 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "我方防御面板(playerDefensePanel)不能为空且不能为负数");
        }
        int defNodes = validatePotentialLevel(input.getTypeDefBoostLevel(), "属性防御提升等级(typeDefBoostLevel)");
        boolean guardAll = Boolean.TRUE.equals(input.getGuardAll());
        boolean enemyCrit = Boolean.TRUE.equals(input.getEnemyCritical());
        BigDecimal critDefIgnorePct = enemyCrit ? nz(input.getEnemyCritDefIgnorePct()) : BigDecimal.ZERO;

        List<CalcStepVO> steps = new ArrayList<>();
        BigDecimal enemyAtkPanel = resolveEnemyAttackPanel(input, steps);

        if (enemyCrit) {
            enemyAtkPanel = enemyAtkPanel.multiply(DokkanCalcConstants.ENEMY_CRIT_ATK_FACTOR);
            steps.add(buildStep("ENEMY_CRIT_ATK", "敌方暴击攻击提升", DokkanCalcConstants.ENEMY_CRIT_ATK_FACTOR, null,
                    String.format("敌方暴击先令攻击面板 ×1.5 = %s", fmt(enemyAtkPanel)), enemyAtkPanel));
        }

        TypeEffectivenessCalculator.ModifierResult mod = TypeEffectivenessCalculator.resolveEnemyAttack(
                enemyProp, playerProp, defNodes, guardAll, enemyCrit);

        // 我方所有减伤来源一律加算
        BigDecimal totalDrPct = sumPcts(input.getPlayerDamageReductionPcts());
        BigDecimal drFactor = nonNegative(BigDecimal.ONE.subtract(
                totalDrPct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP)));
        BigDecimal afterDr = enemyAtkPanel.multiply(drFactor);
        steps.add(buildStep("PLAYER_DR", "我方减伤（全加算）", drFactor, null,
                String.format("总减伤 = %s%%，减伤后 = %s", fmt(totalDrPct), fmt(afterDr)), afterDr));

        BigDecimal afterType = afterDr.multiply(mod.getTypeModifier());
        steps.add(buildStep("TYPE", "属性与格挡修正", mod.getTypeModifier(), null, mod.getFormulaDetail(), afterType));

        BigDecimal effectiveDef = input.getPlayerDefensePanel();
        if (enemyCrit && isNonZero(critDefIgnorePct)) {
            BigDecimal remainRatio = nonNegative(BigDecimal.ONE.subtract(
                    critDefIgnorePct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP)));
            effectiveDef = effectiveDef.multiply(remainRatio);
            steps.add(buildStep("ENEMY_CRIT_DEF", "敌方暴击扣除我方防御", remainRatio, null,
                    String.format("原始防御 %s 扣除 %s%% -> 生效防御 %s",
                            fmt(input.getPlayerDefensePanel()), fmt(critDefIgnorePct), fmt(effectiveDef)), effectiveDef));
        }

        BigDecimal rawMin = enemyAtkPanel.multiply(drFactor).multiply(mod.getTypeModifier())
                .multiply(DokkanCalcConstants.RANDOM_MIN).subtract(effectiveDef).multiply(mod.getGuardModifier());
        BigDecimal rawAvg = enemyAtkPanel.multiply(drFactor).multiply(mod.getTypeModifier())
                .multiply(DokkanCalcConstants.RANDOM_AVG).subtract(effectiveDef).multiply(mod.getGuardModifier());
        BigDecimal rawMax = enemyAtkPanel.multiply(drFactor).multiply(mod.getTypeModifier())
                .multiply(DokkanCalcConstants.RANDOM_MAX).subtract(effectiveDef).multiply(mod.getGuardModifier());

        return finalizeDamageOutcome(rawMin, rawAvg, rawMax, totalDrPct, effectiveDef,
                floorLong(enemyAtkPanel), null, mod, DokkanCalcConstants.BOSS_DEFAULT_KI, steps);
    }

    private static BigDecimal computeSingleDealt(BigDecimal atkPanel,
                                                 BigDecimal drFactor,
                                                 TypeEffectivenessCalculator.ModifierResult mod,
                                                 BigDecimal effectiveDef,
                                                 BigDecimal randomFactor,
                                                 BigDecimal counterMult,
                                                 BigDecimal dokkanMult) {
        BigDecimal beforeDef = atkPanel.multiply(drFactor).multiply(mod.getTypeModifier()).multiply(randomFactor);
        BigDecimal result = mod.isIgnoreDefense()
                ? beforeDef
                : beforeDef.subtract(effectiveDef).multiply(mod.getGuardModifier());
        if (counterMult != null) {
            result = result.multiply(counterMult);
        }
        if (dokkanMult != null) {
            result = result.multiply(dokkanMult);
        }
        return result;
    }

    /**
     * 统一处理最低伤害阈值判定与随机数区间输出。
     **/
    private static DamageOutcomeVO finalizeDamageOutcome(BigDecimal rawMin,
                                                         BigDecimal rawAvg,
                                                         BigDecimal rawMax,
                                                         BigDecimal totalDrPct,
                                                         BigDecimal effectiveDef,
                                                         Long resolvedEnemyAtk,
                                                         BigDecimal dokkanMult,
                                                         TypeEffectivenessCalculator.ModifierResult mod,
                                                         int attackerKi,
                                                         List<CalcStepVO> steps) {
        long[] minRange = DokkanMultiplierTable.getMinDamageRange(attackerKi);
        boolean drFullBlock = totalDrPct.compareTo(DokkanCalcConstants.HUNDRED) >= 0;
        boolean triggered = drFullBlock || rawMin.compareTo(DokkanCalcConstants.MIN_DAMAGE_THRESHOLD) < 0;

        long minDamage;
        long avgDamage;
        long maxDamage;
        if (drFullBlock || rawMax.compareTo(DokkanCalcConstants.MIN_DAMAGE_THRESHOLD) < 0) {
            minDamage = minRange[0];
            maxDamage = minRange[1];
            avgDamage = (minRange[0] + minRange[1]) / 2;
            steps.add(buildStep("MIN_DAMAGE", "触发最低伤害机制（不破防）", null, null,
                    String.format("计算结果低于 150 或减伤 ≥100%%，进攻方 %d 气对应最低伤害区间：%d ~ %d",
                            attackerKi, minDamage, maxDamage),
                    BigDecimal.valueOf(avgDamage)));
        } else {
            minDamage = rawMin.compareTo(DokkanCalcConstants.MIN_DAMAGE_THRESHOLD) < 0 ? minRange[0] : floorLong(rawMin);
            avgDamage = rawAvg.compareTo(DokkanCalcConstants.MIN_DAMAGE_THRESHOLD) < 0 ? (minRange[0] + minRange[1]) / 2 : floorLong(rawAvg);
            maxDamage = floorLong(rawMax);
            steps.add(buildStep("RANDOM", "随机数区间 (1.00 ~ 1.03)", null, null,
                    String.format("扣除防御 %s 并 ×格挡 %s 后：下限=%d，均值=%d，上限=%d",
                            fmt(effectiveDef), fmt(mod.getGuardModifier()), minDamage, avgDamage, maxDamage),
                    BigDecimal.valueOf(avgDamage)));
        }

        return DamageOutcomeVO.builder()
                .minDamage(minDamage)
                .avgDamage(avgDamage)
                .maxDamage(maxDamage)
                .minDamageTriggered(triggered)
                .relationDescription(mod.getRelationDescription())
                .typeModifier(mod.getTypeModifier())
                .guardModifier(mod.getGuardModifier())
                .totalDamageReductionPct(totalDrPct)
                .effectiveDefense(effectiveDef)
                .resolvedEnemyAttackPanel(resolvedEnemyAtk)
                .dokkanMultiplier(dokkanMult)
                .steps(steps)
                .build();
    }

    /**
     * 按 Skill 4.1 与 4.2 推导敌方攻击面板（含必杀倍率、机制独立乘区、必杀降攻与其他来源降攻）。
     **/
    private static BigDecimal resolveEnemyAttackPanel(DamageTakenInput input, List<CalcStepVO> steps) {
        if (input.getEnemyAttackPanel() != null) {
            if (input.getEnemyAttackPanel().compareTo(BigDecimal.ZERO) <= 0) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "敌方攻击面板(enemyAttackPanel)必须大于 0");
            }
            steps.add(buildStep("ENEMY_ATK", "敌方攻击面板(直传)", null, null,
                    "直接使用传入的敌方攻击面板 = " + fmt(input.getEnemyAttackPanel()), input.getEnemyAttackPanel()));
            return input.getEnemyAttackPanel();
        }

        BigDecimal baseNormal = input.getEnemyBaseNormalAtk();
        if (baseNormal == null || baseNormal.compareTo(BigDecimal.ZERO) <= 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR,
                    "未传 enemyAttackPanel 时必须提供大于 0 的敌方基础普攻(enemyBaseNormalAtk)");
        }
        boolean isSuper = DokkanCalcConstants.ENEMY_ATTACK_SUPER.equalsIgnoreCase(input.getEnemyAttackType());
        BigDecimal superRaisePct = nz(input.getEnemySuperAtkRaisePct());
        BigDecimal saAtkDownPct = sumPcts(input.getEnemySaAtkDownPcts());
        BigDecimal current;

        if (isSuper) {
            if (input.getEnemyBaseSuperAtk() == null || input.getEnemyBaseSuperAtk().compareTo(BigDecimal.ZERO) <= 0) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "计算敌方必杀时必须提供基础必杀数值(enemyBaseSuperAtk)");
            }
            BigDecimal baseRatio = input.getEnemyBaseSuperAtk().divide(baseNormal, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
            BigDecimal effectiveRatio = nonNegative(baseRatio
                    .add(superRaisePct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP))
                    .subtract(saAtkDownPct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP)));
            current = baseNormal.multiply(effectiveRatio);
            steps.add(buildStep("ENEMY_SA", "敌方必杀基础面板", effectiveRatio, null,
                    String.format("普攻 %s × (基础倍率 %s + 必杀提升 %s%% - 必杀降攻 %s%%) = %s",
                            fmt(baseNormal), fmt(baseRatio), fmt(superRaisePct), fmt(saAtkDownPct), fmt(current)),
                    current));
        } else {
            BigDecimal saRaiseMult = Boolean.TRUE.equals(input.getEnemyHasSuperedThisTurn())
                    ? pctToMultiplier(superRaisePct) : BigDecimal.ONE;
            current = baseNormal.multiply(saRaiseMult);
            steps.add(buildStep("ENEMY_NORMAL", "敌方普攻基础面板", saRaiseMult, null,
                    Boolean.TRUE.equals(input.getEnemyHasSuperedThisTurn())
                            ? String.format("普攻 %s × (1 + 必杀后提升 %s%%) = %s", fmt(baseNormal), fmt(superRaisePct), fmt(current))
                            : String.format("基础普攻 = %s", fmt(current)),
                    current));
            if (isNonZero(saAtkDownPct)) {
                BigDecimal saDownFactor = nonNegative(BigDecimal.ONE.subtract(
                        saAtkDownPct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP)));
                current = current.multiply(saDownFactor);
                steps.add(buildStep("ENEMY_SA_ATK_DOWN", "必杀技降攻(普攻生效)", saDownFactor, null,
                        String.format("普攻无必杀倍率，直接按百分比降低 %s%% -> %s", fmt(saAtkDownPct), fmt(current)), current));
            }
        }

        if (input.getEnemyMechanismBoostPcts() != null) {
            int idx = 1;
            for (BigDecimal boostPct : input.getEnemyMechanismBoostPcts()) {
                if (!isNonZero(boostPct)) {
                    continue;
                }
                BigDecimal mult = pctToMultiplier(boostPct);
                current = current.multiply(mult);
                steps.add(buildStep("ENEMY_MECH_" + idx, "敌方战斗机制乘区 #" + idx, mult, null,
                        String.format("独立乘区 1 + %s%% = %s -> %s", fmt(boostPct), fmt(mult), fmt(current)), current));
                idx++;
            }
        }

        if (input.getEnemyOtherAtkDownSources() != null) {
            int idx = 1;
            for (BigDecimal downPct : input.getEnemyOtherAtkDownSources()) {
                if (!isNonZero(downPct)) {
                    continue;
                }
                BigDecimal factor = nonNegative(BigDecimal.ONE.subtract(
                        downPct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP)));
                current = current.multiply(factor);
                steps.add(buildStep("ENEMY_ATK_DOWN_" + idx, "非必杀来源降攻 #" + idx, factor, null,
                        String.format("独立降攻 (1 - %s%%) = %s -> %s", fmt(downPct), fmt(factor), fmt(current)), current));
                idx++;
            }
        }

        return current;
    }
}
