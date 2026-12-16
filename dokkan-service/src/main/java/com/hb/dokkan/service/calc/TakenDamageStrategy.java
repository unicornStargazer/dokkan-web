package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CalcValidationMessages;
import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.DamageTakenInput;
import com.hb.dokkan.common.domain.response.calc.CalcStepVO;
import com.hb.dokkan.common.domain.response.calc.DamageOutcomeVO;
import com.hb.dokkan.common.enums.calc.CalcStepEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.service.calc.TypeEffectivenessCalculator.ModifierResult;
import com.hb.dokkan.service.calc.TypeEffectivenessCalculator.ParsedProp;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import static com.hb.dokkan.service.calc.CalcMathHelper.*;

/**
 * @Description 我方承伤策略。由直传面板或 Boss 普攻、必杀和机制推导敌方最终攻击。
 * @Author stargazer
 * @Date 2026/12/16
 */
final class TakenDamageStrategy extends DamageSettlementCalculator {
    private final DamageTakenInput input;
    private final ParsedProp player;
    private final ParsedProp enemy;
    private final String type;
    private final boolean critical;

    /** 攻击类型允许由 Boss 双攻击场景单独指定。 */
    TakenDamageStrategy(DamageTakenInput input, ParsedProp player, ParsedProp enemy, String type) {
        super(CalcStepEnum.PLAYER_DR, CalcStepEnum.TAKEN_TYPE);
        this.input = input;
        this.player = player;
        this.enemy = enemy;
        this.type = type;
        Boolean crit = input.getEnemyCritical();
        critical = crit != null && crit;
    }

    /** 敌方暴击先提升攻击面板，再计算我方全加算减伤。 */
    @Override
    Attack prepare() {
        BigDecimal defense = input.getPlayerDefensePanel();
        BigDecimal value = nz(defense);
        int sign = value.signum();
        if (defense == null || sign < 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_DEFENSE_PANEL);
        }
        Integer level = input.getTypeDefBoostLevel();
        int nodes = validatePotentialLevel(level, "属性防御提升等级(typeDefBoostLevel)");
        BigDecimal panel = enemyPanel();
        if (critical) {
            panel = panel.multiply(DokkanCalcConstants.ENEMY_CRIT_ATK_FACTOR);
            String amount = fmt(panel);
            record(CalcStepEnum.ENEMY_CRIT_ATK, DokkanCalcConstants.ENEMY_CRIT_ATK_FACTOR, "敌方暴击先令攻击面板 ×1.5 = " + amount, panel);
        }
        ModifierResult modifiers = TypeEffectivenessCalculator.resolveEnemyAttack(enemy, player, nodes, input);
        var reductions = input.getPlayerDamageReductionPcts();
        BigDecimal reduction = sumPcts(reductions);
        Attack attack = new Attack(panel, reduction, modifiers, DokkanCalcConstants.BOSS_DEFAULT_KI);
        return attack;
    }

    /** 敌方暴击按指定比例扣防，全属性格挡仍由属性规则决定。 */
    @Override
    BigDecimal effectiveDefense(boolean ignore) {
        BigDecimal defense = input.getPlayerDefensePanel();
        BigDecimal pct = input.getEnemyCritDefIgnorePct();
        boolean reduces = isNonZero(pct);
        if (!critical || !reduces) {
            return defense;
        }
        BigDecimal ratio = remainingRatio(pct);
        BigDecimal effective = defense.multiply(ratio);
        String original = fmt(defense);
        String ignored = fmt(pct);
        String amount = fmt(effective);
        String detail = String.format("原始防御 %s 扣除 %s%% -> 生效防御 %s", original, ignored, amount);
        record(CalcStepEnum.ENEMY_CRIT_DEF, ratio, detail, effective);
        return effective;
    }

    /** 返回包含暴击提升、尚未应用我方减伤的敌方攻击面板。 */
    @Override
    void beforeRounding(DamageOutcomeVO outcome, Attack attack, BigDecimal min) {
        BigDecimal panel = attack.panel();
        long resolved = floorLong(panel);
        outcome.setResolvedEnemyAttackPanel(resolved);
    }

    /** 直传面板跳过推导，推导时先算对应攻击类型，再按机制和各独立降攻来源依次修正。 */
    private BigDecimal enemyPanel() {
        BigDecimal direct = input.getEnemyAttackPanel();
        if (direct != null) {
            boolean valid = isPositive(direct);
            if (!valid) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_ENEMY_PANEL);
            }
            String amount = fmt(direct);
            record(CalcStepEnum.ENEMY_ATK, null, "直接使用传入的敌方攻击面板 = " + amount, direct);
            return direct;
        }
        BigDecimal normal = input.getEnemyBaseNormalAtk();
        boolean valid = isPositive(normal);
        if (!valid) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_ENEMY_NORMAL);
        }
        BigDecimal boost = input.getEnemySuperAtkRaisePct();
        BigDecimal raise = nz(boost);
        var sources = input.getEnemySaAtkDownPcts();
        BigDecimal reduction = sumPcts(sources);
        String superType = DokkanCalcConstants.ENEMY_ATTACK_SUPER;
        boolean isSuper = superType.equalsIgnoreCase(type);
        BigDecimal panel;
        if (isSuper) {
            panel = superPanel(normal, raise, reduction);
        } else {
            panel = normalPanel(normal, raise, reduction);
        }
        var mechanisms = input.getEnemyMechanismBoostPcts();
        panel = applySources(panel, mechanisms, CalcStepEnum.ENEMY_MECH);
        var other = input.getEnemyOtherAtkDownSources();
        panel = applySources(panel, other, CalcStepEnum.ENEMY_ATK_DOWN);
        return panel;
    }

    /** 必杀降攻在必杀倍率内扣减，每个百分比先独立舍入。 */
    private BigDecimal superPanel(BigDecimal normal, BigDecimal raise, BigDecimal reduction) {
        BigDecimal base = input.getEnemyBaseSuperAtk();
        boolean valid = isPositive(base);
        if (!valid) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_ENEMY_SUPER);
        }
        BigDecimal ratio = base.divide(normal, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
        BigDecimal extra = fraction(raise);
        BigDecimal down = fraction(reduction);
        BigDecimal adjusted = ratio.add(extra);
        adjusted = adjusted.subtract(down);
        BigDecimal effective = nonNegative(adjusted);
        BigDecimal panel = normal.multiply(effective);
        String attack = fmt(normal);
        String factor = fmt(ratio);
        String boost = fmt(raise);
        String penalty = fmt(reduction);
        String amount = fmt(panel);
        String detail = String.format("普攻 %s × (基础倍率 %s + 必杀提升 %s%% - 必杀降攻 %s%%) = %s", attack, factor, boost, penalty, amount);
        record(CalcStepEnum.ENEMY_SA, effective, detail, panel);
        return panel;
    }

    /** 普攻只在已经发动必杀时继承提升，必杀降攻按独立比例扣减。 */
    private BigDecimal normalPanel(BigDecimal normal, BigDecimal raise, BigDecimal reduction) {
        Boolean supered = input.getEnemyHasSuperedThisTurn();
        BigDecimal factor = BigDecimal.ONE;
        BigDecimal panel = normal;
        String attack = fmt(normal);
        String detail = "基础普攻 = " + attack;
        if (supered != null && supered) {
            factor = pctToMultiplier(raise);
            panel = normal.multiply(factor);
            String boost = fmt(raise);
            String amount = fmt(panel);
            detail = String.format("普攻 %s × (1 + 必杀后提升 %s%%) = %s", attack, boost, amount);
        }
        record(CalcStepEnum.ENEMY_NORMAL, factor, detail, panel);
        boolean reduced = isNonZero(reduction);
        if (reduced) {
            BigDecimal remaining = remainingRatio(reduction);
            panel = panel.multiply(remaining);
            String penalty = fmt(reduction);
            String amount = fmt(panel);
            String formula = String.format("普攻无必杀倍率，直接按百分比降低 %s%% -> %s", penalty, amount);
            record(CalcStepEnum.ENEMY_SA_ATK_DOWN, remaining, formula, panel);
        }
        return panel;
    }

    /** 各来源独立相乘，只为实际生效的乘区连续编号。 */
    private BigDecimal applySources(BigDecimal panel, List<BigDecimal> sources, CalcStepEnum step) {
        if (sources == null) {
            return panel;
        }
        boolean boost = step == CalcStepEnum.ENEMY_MECH;
        String code = step.getCode();
        String name = step.getLabel();
        int index = 0;
        for (BigDecimal pct : sources) {
            boolean active = isNonZero(pct);
            if (!active) {
                continue;
            }
            BigDecimal factor;
            if (boost) {
                factor = pctToMultiplier(pct);
            } else {
                factor = remainingRatio(pct);
            }
            panel = panel.multiply(factor);
            String percent = fmt(pct);
            String multiplier = fmt(factor);
            String amount = fmt(panel);
            String formula = boost ? "独立乘区 1 + %s%% = %s -> %s" : "独立降攻 (1 - %s%%) = %s -> %s";
            String detail = String.format(formula, percent, multiplier, amount);
            CalcStepVO entry = buildStep(step, factor, detail, panel);
            index++;
            entry.setCode(code + index);
            entry.setName(name + index);
            steps.add(entry);
        }
        return panel;
    }
}
