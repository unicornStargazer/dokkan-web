package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CalcValidationMessages;
import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.DamageDealtInput;
import com.hb.dokkan.common.domain.response.calc.DamageOutcomeVO;
import com.hb.dokkan.common.enums.calc.CalcStepEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.service.calc.TypeEffectivenessCalculator.ModifierResult;
import com.hb.dokkan.service.calc.TypeEffectivenessCalculator.ParsedProp;

import java.math.BigDecimal;

import static com.hb.dokkan.service.calc.CalcMathHelper.*;

/**
 * @Description 我方进攻策略，处理暴击无视防御、Dokkan Mode 与反击次数。
 * @Author stargazer
 * @Date 2026/12/16
 */
final class DealtDamageStrategy extends DamageSettlementCalculator {
    private final DamageDealtInput input;
    private final ParsedProp player;
    private final ParsedProp enemy;
    private final BigDecimal counter;
    private BigDecimal dokkan;

    /** 绑定当前进攻参数，倍率校验按原业务顺序执行。 */
    DealtDamageStrategy(DamageDealtInput input, ParsedProp player, ParsedProp enemy) {
        super(CalcStepEnum.DR, CalcStepEnum.DEALT_TYPE);
        this.input = input;
        this.player = player;
        this.enemy = enemy;
        counter = input.getCounterMultiplier();
    }

    /** Dokkan Mode 即使零节点也强制暴击。 */
    @Override
    Attack prepare() {
        BigDecimal panel = input.getPlayerAttackPanel();
        boolean valid = isPositive(panel);
        if (!valid) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_ATTACK_PANEL);
        }
        Integer level = input.getTypeAtkBoostLevel();
        int nodes = validatePotentialLevel(level, "属性攻击提升等级(typeAtkBoostLevel)");
        Integer dokkanNodes = input.getDokkanModeNodes();
        if (dokkanNodes != null) {
            dokkan = DokkanMultiplierTable.getDokkanModeMultiplier(dokkanNodes);
        }
        boolean positive = isPositive(counter);
        if (counter != null && !positive) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_COUNTER_MULTIPLIER);
        }
        ModifierResult modifiers = TypeEffectivenessCalculator.resolvePlayerAttack(player, enemy, nodes, input);
        BigDecimal dr = input.getEnemyDamageReductionPct();
        BigDecimal reduction = nz(dr);
        Integer ki = input.getAttackerKi();
        Attack attack = new Attack(panel, reduction, modifiers, ki == null ? DokkanCalcConstants.UR_MAX_KI : ki);
        return attack;
    }

    /** 暴击时防御归零，其余情况使用原始敌防。 */
    @Override
    BigDecimal effectiveDefense(boolean ignore) {
        if (ignore) {
            return BigDecimal.ZERO;
        }
        BigDecimal defense = input.getEnemyDefense();
        BigDecimal effective = nz(defense);
        return effective;
    }

    /** 单次反击与 Dokkan 倍率在最低伤害判断前依次乘算。 */
    @Override
    BigDecimal adjust(BigDecimal amount) {
        if (counter != null) {
            amount = amount.multiply(counter);
        }
        if (dokkan != null) {
            amount = amount.multiply(dokkan);
        }
        return amount;
    }

    /** 扣防和格挡步骤沿用未经最低伤害替换的下限。 */
    @Override
    void beforeRounding(DamageOutcomeVO outcome, Attack attack, BigDecimal min) {
        outcome.setDokkanMultiplier(dokkan);
        BigDecimal defense = outcome.getEffectiveDefense();
        BigDecimal guard = outcome.getGuardModifier();
        String effective = fmt(defense);
        String factor = fmt(guard);
        String detail = "生效敌方防御 = " + effective + "，格挡系数 = " + factor;
        if (counter != null) {
            String multiplier = fmt(counter);
            detail += "，反击倍率 = ×" + multiplier;
        }
        if (dokkan != null) {
            Integer nodes = input.getDokkanModeNodes();
            String multiplier = fmt(dokkan);
            detail += "，Dokkan " + nodes + "节点 = ×" + multiplier;
        }
        record(CalcStepEnum.DEF_GUARD, guard, detail, min);
    }

    /** 反击次数乘以已经完成最低伤害替换和取整的单次区间。 */
    @Override
    void afterRounding(DamageOutcomeVO outcome) {
        Integer count = input.getCounterCount();
        if (count != null && count < 1) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_COUNTER_COUNT);
        }
        if (counter == null || count == null || count == 1) {
            return;
        }
        long min = outcome.getMinDamage();
        long avg = outcome.getAvgDamage();
        long max = outcome.getMaxDamage();
        long totalMin = min * count;
        long totalAvg = avg * count;
        long totalMax = max * count;
        String detail = String.format("单次反击伤害 [%d ~ %d] × %d 次 = [%d ~ %d]", min, max, count, totalMin, totalMax);
        BigDecimal times = BigDecimal.valueOf(count);
        BigDecimal average = BigDecimal.valueOf(totalAvg);
        record(CalcStepEnum.COUNTER_TOTAL, times, detail, average);
        outcome.setMinDamage(totalMin);
        outcome.setAvgDamage(totalAvg);
        outcome.setMaxDamage(totalMax);
    }
}
