package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CalcValidationMessages;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.domain.request.calc.TurnMultiActionConfig;
import com.hb.dokkan.common.domain.response.calc.DefenseBreakdownVO;
import com.hb.dokkan.common.domain.response.calc.PanelSideResultVO;
import com.hb.dokkan.common.domain.response.calc.ResolvedCardStatsVO;
import com.hb.dokkan.common.enums.calc.CalcAttackModeEnum;
import com.hb.dokkan.common.enums.calc.CalcStepEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;

import java.math.BigDecimal;

import static com.hb.dokkan.service.calc.CalcMathHelper.*;
import static java.math.BigDecimal.ZERO;

/**
 * @Description 按防御时点选择生效的被动和叠防，四档共用同一乘区模板。
 * @Author stargazer
 * @Date 2026/12/16
 */
final class DefensePanelCalculator {
    private final PanelCalcRequest request;
    private final long base;
    private final boolean cannotAttack;

    /** 动后包含受击时生效的后置乘区，动前静态面板不包含。 */
    private enum Phase { BEFORE, ON_HIT, AFTER }

    /** 只有启用防御侧才需要防御白值。 */
    DefensePanelCalculator(PanelCalcRequest request, ResolvedCardStatsVO card) {
        this.request = request;
        Long defense = card.getBaseDef();
        if (defense == null || defense <= 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_BASE_DEFENSE);
        }
        base = defense;
        Boolean restricted = card.getCannotAttack();
        cannotAttack = restricted != null && restricted;
    }

    /** 无法攻击时动后仍按动前受击规则处理，不增加必杀次数。 */
    DefenseBreakdownVO calculate(CalcAttackModeEnum mode, TurnMultiActionCalculator.SuperCounts counts) {
        TurnMultiActionConfig config = request.getTurnConfig();
        boolean regularBuff = true;
        if (!cannotAttack && config != null) {
            Boolean maxOnly = config.getIncludeActiveSkillInMaxTurn();
            regularBuff = maxOnly == null || !maxOnly;
        }
        // 先区分已有叠防与本回合必杀增量，避免将本轮增量带入动前。
        int guaranteed = counts.guaranteed();
        int max = counts.max();
        var priorPcts = request.getPreActionSaDefBoostPcts();
        BigDecimal prior = sumPcts(priorPcts);
        BigDecimal regularGain = turnGain(mode, config, guaranteed);
        BigDecimal maxGain = turnGain(mode, config, max);
        BigDecimal regularTotal = prior.add(regularGain);
        BigDecimal maxTotal = prior.add(maxGain);
        Phase post = cannotAttack ? Phase.ON_HIT : Phase.AFTER;

        PanelSideResultVO before = calculatePhase(Phase.BEFORE, prior, regularBuff);
        PanelSideResultVO onHit = calculatePhase(Phase.ON_HIT, prior, regularBuff);
        PanelSideResultVO after = calculatePhase(post, regularTotal, regularBuff);
        PanelSideResultVO peak = calculatePhase(post, maxTotal, true);
        DefenseBreakdownVO breakdown = new DefenseBreakdownVO();
        breakdown.setPreAction(before);
        breakdown.setPreActionOnHit(onHit);
        breakdown.setPostActionGuaranteed(after);
        breakdown.setPostActionMax(peak);
        breakdown.setGuaranteedSuperCount(guaranteed);
        breakdown.setMaxSuperCount(max);
        return breakdown;
    }

    /** 首动和追击有独立叠防时分别计数，否则沿用旧参数的每次必杀加成。 */
    private BigDecimal turnGain(CalcAttackModeEnum mode, TurnMultiActionConfig config, int count) {
        if (cannotAttack) {
            return ZERO;
        }
        var boosts = request.getSaDefBoostPcts();
        BigDecimal legacy = sumPcts(boosts);
        if (config == null) {
            return legacy;
        }
        BigDecimal primary = config.getPrimarySaDefRaisePct();
        BigDecimal follow = config.getFollowUpSaDefRaisePct();
        if (primary == null && follow == null) {
            boolean multi = TurnMultiActionCalculator.shouldComputeTurnSummary(request, mode);
            if (!multi || count <= 1) {
                return legacy;
            }
            BigDecimal times = BigDecimal.valueOf(count);
            BigDecimal total = legacy.multiply(times);
            return total;
        }
        BigDecimal firstGain = primary == null ? legacy : primary;
        BigDecimal repeatGain = follow == null ? firstGain : follow;
        boolean firstSuper = mode == CalcAttackModeEnum.SUPER;
        int repeats = Math.max(0, firstSuper ? count - 1 : count);
        BigDecimal times = BigDecimal.valueOf(repeats);
        BigDecimal gain = repeatGain.multiply(times);
        if (firstSuper) {
            gain = gain.add(firstGain);
        }
        return gain;
    }

    /**
     * 防御乘区模板。敌方降防参与必杀乘区，暴击扣防在最终面板上处理。
     * @param phase 当前防御时点
     * @param saDefPct 已有叠防与本回合提升总和
     * @param active 当前时点是否计入主动增益
     * @return 独立的防御数值与步骤
     */
    private PanelSideResultVO calculatePhase(Phase phase, BigDecimal saDefPct, boolean active) {
        PanelValue panel = new PanelValue(base, CalcStepEnum.DEFENSE_BASE);
        BigDecimal leader = request.getLeaderDefPct();
        BigDecimal friend = request.getFriendLeaderDefPct();
        BigDecimal leaderFlat = request.getLeaderDefFlat();
        panel.leader(leader, friend, leaderFlat);

        // 仅动前的加成在行动时失效，受击时仍然保留。
        var startPcts = request.getStartOfTurnDefPcts();
        BigDecimal regular = sumPcts(startPcts);
        BigDecimal preOnly = ZERO;
        if (phase != Phase.AFTER) {
            var before = request.getPreActionOnlyDefPcts();
            preOnly = sumPcts(before);
        }
        var scaling = request.getHpScalingDef();
        BigDecimal hp = PanelValue.hpBonus(scaling, "前置防御 HP 浮动被动");
        BigDecimal flat = request.getStartOfTurnDefFlat();
        panel.startOfTurn(regular, preOnly, hp, flat);

        // 道具、链接、主动、领域与后置彼此独立。
        var items = request.getItemDefPcts();
        BigDecimal item = sumPcts(items);
        BigDecimal itemFlat = request.getItemDefFlat();
        panel.optional(CalcStepEnum.ITEM, item, itemFlat);
        var links = request.getLinkDefPcts();
        BigDecimal link = sumPcts(links);
        panel.optional(CalcStepEnum.LINK, link, null);
        if (active) {
            var buffs = request.getActiveBuffDefPcts();
            BigDecimal buff = sumPcts(buffs);
            panel.optional(CalcStepEnum.ACTIVE_DEF, buff, null);
        }
        BigDecimal domain = request.getDomainDefPct();
        panel.optional(CalcStepEnum.DOMAIN, domain, null);
        applyPostPassive(panel, phase);
        applySuperDefense(panel, saDefPct);
        Long preCrit = applyCriticalDefense(panel);
        PanelSideResultVO side = panel.finish();
        side.setPreCritDefense(preCrit);
        return side;
    }

    /** 受击和攻击时的后置加成同区加算，固定值一并后加。 */
    private void applyPostPassive(PanelValue panel, Phase phase) {
        if (phase == Phase.BEFORE) {
            return;
        }
        var onHit = request.getPreActionPostDefPcts();
        BigDecimal pct = sumPcts(onHit);
        BigDecimal hitFlat = request.getPreActionPostDefFlat();
        BigDecimal flat = nz(hitFlat);
        if (phase == Phase.AFTER) {
            var attacks = request.getWhenAttackingDefPcts();
            BigDecimal extra = sumPcts(attacks);
            BigDecimal attackFlat = request.getWhenAttackingDefFlat();
            BigDecimal extraFlat = nz(attackFlat);
            pct = pct.add(extra);
            flat = flat.add(extraFlat);
        }
        CalcStepEnum step = phase == Phase.AFTER ? CalcStepEnum.POST_ACTION : CalcStepEnum.ON_HIT;
        panel.optional(step, pct, flat);
    }

    /** 敌方降防与必杀叠防相抵，即便净值为零也保留明细。 */
    private void applySuperDefense(PanelValue panel, BigDecimal saDefPct) {
        BigDecimal reduction = request.getEnemyDefDownPct();
        BigDecimal down = nz(reduction);
        boolean hasDown = isNonZero(down);
        boolean hasBoost = isNonZero(saDefPct);
        if (!hasDown && !hasBoost) {
            return;
        }
        BigDecimal net = saDefPct.subtract(down);
        BigDecimal raw = pctToMultiplier(net);
        BigDecimal multiplier = nonNegative(raw);
        String boost = fmt(saDefPct);
        String penalty = fmt(down);
        String factor = fmt(multiplier);
        String detail = hasDown ? "1 + 必杀防提升 " + boost + "% - 敌方降防 " + penalty + "% = " + factor : "1 + " + boost + "% = " + factor;
        panel.apply(CalcStepEnum.SA_DEF, multiplier, null, detail);
    }

    /** 暴击按总防御扣减，同时保留扣减前防御供承伤复用。 */
    private Long applyCriticalDefense(PanelValue panel) {
        BigDecimal ignore = request.getEnemyCritDefIgnorePct();
        boolean enabled = isNonZero(ignore);
        if (!enabled) {
            return null;
        }
        BigDecimal defense = panel.exact();
        long before = floorLong(defense);
        BigDecimal ratio = remainingRatio(ignore);
        String ignored = fmt(ignore);
        String factor = fmt(ratio);
        String detail = "暴击直接扣除总防御 " + ignored + "%，保留比例 = " + factor;
        panel.apply(CalcStepEnum.CRIT_DEF, ratio, null, detail);
        return before;
    }
}
