package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CalcValidationMessages;
import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.domain.request.calc.TurnMultiActionConfig;
import com.hb.dokkan.common.domain.response.calc.PanelSideResultVO;
import com.hb.dokkan.common.domain.response.calc.ResolvedCardStatsVO;
import com.hb.dokkan.common.enums.calc.CalcAttackModeEnum;
import com.hb.dokkan.common.enums.calc.CalcStepEnum;
import com.hb.dokkan.common.enums.calc.CounterTierEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;

import java.math.BigDecimal;

import static com.hb.dokkan.service.calc.CalcMathHelper.*;
import static java.math.BigDecimal.ZERO;

/**
 * @Description 单次攻击与回合多动共用的十步攻击面板模板。每次请求独立持有白值和面板参数。
 * @Author stargazer
 * @Date 2026/12/16
 */
final class AttackPanelCalculator {
    private final PanelCalcRequest request;
    private final CalcAttackModeEnum mode;
    private final PanelValue shared;
    private final BigDecimal activeBuff;
    private final BigDecimal regularPost;
    private final BigDecimal firstPost;
    private final boolean lr;

    /** 本次动作生效的临时加攻、累计叠攻和惩罚。 */
    record Bonus(BigDecimal temp, BigDecimal stack, BigDecimal penalty) {
    }

    /** 追击必杀可覆盖首动的气力和基础倍率。 */
    record Action(CalcAttackModeEnum mode, Bonus bonus, Integer kiOverride, BigDecimal baseOverride) {
    }

    /** 保留精确面板，供回合加权和反击乘算使用。 */
    record Evaluation(BigDecimal attack, BigDecimal kiMultiplier, BigDecimal skillMultiplier) {
    }

    /** 在启用攻击侧时校验叠攻层数和攻击白值。 */
    AttackPanelCalculator(PanelCalcRequest request, ResolvedCardStatsVO card, CalcAttackModeEnum mode) {
        this.request = request;
        this.mode = mode;
        Integer stacks = request.getSaStackCount();
        if (stacks != null && stacks < 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_STACK_COUNT);
        }
        Long attack = card.getBaseAtk();
        if (attack == null || attack <= 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_BASE_ATTACK);
        }
        Boolean isLr = card.getIsLr();
        lr = isLr != null && isLr;
        shared = new PanelValue(attack, CalcStepEnum.ATTACK_BASE);
        applySharedBonuses(shared);
        var buffs = request.getActiveBuffAtkPcts();
        activeBuff = sumPcts(buffs);
        var regularPcts = request.getWhenAttackingAtkPcts();
        regularPost = sumPcts(regularPcts);
        var singlePcts = request.getSingleAttackOnlyAtkPcts();
        firstPost = sumPcts(singlePcts);
    }

    /** 单动展示包含完整明细，反击需同时返回显示 ATK 和实际面板。 */
    PanelSideResultVO calculate() {
        Bonus bonus = singleBonus(mode);
        Action action = new Action(mode, bonus, null, null);
        boolean first = mode != CalcAttackModeEnum.COUNTER && mode != CalcAttackModeEnum.ACTIVE;
        PanelValue panel = new PanelValue(shared, true);
        evaluate(panel, action, first, true);

        // 反击倍率在全部普通乘区之后生效，等效面板以实际值为准。
        Long displayed = null;
        BigDecimal counterMultiplier = null;
        if (mode == CalcAttackModeEnum.COUNTER) {
            BigDecimal attack = panel.exact();
            displayed = floorLong(attack);
            counterMultiplier = applyCounter(panel, displayed);
        }
        PanelSideResultVO side = panel.finish();
        if (displayed != null) {
            Long actual = side.getFinalValue();
            side.setCounterDisplayAtk(displayed);
            side.setCounterMultiplier(counterMultiplier);
            side.setCounterCritReferenceValue(actual);
        }
        BigDecimal exact = panel.exact();
        fillEffectiveValues(side, exact, mode);
        return side;
    }

    /** 多动按场景传入实际叠层，跳过明细生成。 */
    Evaluation evaluateTurn(Action action, boolean first, boolean includeActiveBuff) {
        PanelValue panel = new PanelValue(shared, false);
        Evaluation evaluation = evaluate(panel, action, first, includeActiveBuff);
        return evaluation;
    }

    /** 所有回合场景在链接之前的乘区完全相同，每个请求只计算一次。 */
    private void applySharedBonuses(PanelValue panel) {
        // 白值 → 队长 → 前置。吃珠按队长乘区计算。
        applyLeader(panel);
        var startPcts = request.getStartOfTurnAtkPcts();
        BigDecimal start = sumPcts(startPcts);
        var scaling = request.getHpScalingAtk();
        BigDecimal hp = PanelValue.hpBonus(scaling, "前置攻击 HP 浮动被动");
        BigDecimal startFlat = request.getStartOfTurnAtkFlat();
        panel.startOfTurn(start, ZERO, hp, startFlat);

        // 巨大化没有道具与链接，且不会进入多动。
        if (mode != CalcAttackModeEnum.GIANT) {
            var items = request.getItemAtkPcts();
            BigDecimal itemPct = sumPcts(items);
            BigDecimal itemFlat = request.getItemAtkFlat();
            panel.optional(CalcStepEnum.ITEM, itemPct, itemFlat);
            var links = request.getLinkAtkPcts();
            BigDecimal linkPct = sumPcts(links);
            panel.optional(CalcStepEnum.LINK, linkPct, null);
        }
    }

    /**
     * 从共享乘区继续执行动作模板，保留各动作独立的气力与末段策略。
     * @param panel 已应用队长、前置、道具和链接的面板
     * @param action 生效的攻击模式、加成和追击覆盖值
     * @param first 是否享受只对首动有效的暂时加攻
     * @param includeActiveBuff 当前场景是否包含主动技增益
     * @return 未取整攻击值与气力、技能倍率
     */
    private Evaluation evaluate(PanelValue panel, Action action, boolean first, boolean includeActiveBuff) {
        AttackModeStrategy strategy = AttackModeStrategy.forMode(action.mode);
        // 攻击型主动技的群体增益由对应策略在末尾应用。
        BigDecimal buff = includeActiveBuff && strategy != AttackModeStrategy.GIANT ? activeBuff : ZERO;
        if (strategy != AttackModeStrategy.ACTIVE) {
            panel.optional(CalcStepEnum.ACTIVE_BUFF, buff, null);
        }

        // 气力 → 领域 → 后置 → 当前模式的必杀或主动技倍率。
        BigDecimal ki = applyKi(panel, action);
        if (strategy != AttackModeStrategy.GIANT) {
            BigDecimal domain = request.getDomainAtkPct();
            panel.optional(CalcStepEnum.DOMAIN, domain, null);
        }
        applyWhenAttacking(panel, first);
        BigDecimal skill = strategy.apply(panel, request, action, buff);
        BigDecimal attack = panel.exact();
        Evaluation evaluation = new Evaluation(attack, ki, skill);
        return evaluation;
    }

    /** 单动的层数已经包含本次叠攻，普通攻击和反击不扣必杀惩罚。 */
    private Bonus singleBonus(CalcAttackModeEnum mode) {
        Integer count = request.getSaStackCount();
        BigDecimal layers = BigDecimal.valueOf(count == null ? 0 : count);
        BigDecimal gain = request.getSaStackAtkPerTurnPct();
        BigDecimal perLayer = nz(gain);
        BigDecimal stack = perLayer.multiply(layers);
        BigDecimal penalty = ZERO;
        if (mode == CalcAttackModeEnum.SUPER) {
            BigDecimal explicit = request.getSaStackPenaltyPct();
            penalty = nz(explicit);
            if (explicit == null && count != null && count > 0) {
                penalty = perLayer;
            }
        }
        BigDecimal tempPct = request.getSaTempAtkPct();
        BigDecimal temp = nz(tempPct);
        Bonus bonus = new Bonus(temp, stack, penalty);
        return bonus;
    }

    /** 吃珠加攻与双队长加算，固定值仍在队长倍率之后加入。 */
    private void applyLeader(PanelValue panel) {
        BigDecimal main = request.getLeaderAtkPct();
        BigDecimal friend = request.getFriendLeaderAtkPct();
        BigDecimal flat = request.getLeaderAtkFlat();
        Integer orbs = request.getLeaderNukeOrbCount();
        BigDecimal perOrb = request.getLeaderNukeAtkPerOrbPct();
        boolean nuke = isNonZero(perOrb);
        if (orbs == null || orbs == 0 || !nuke) {
            panel.leader(main, friend, flat);
            return;
        }
        BigDecimal count = BigDecimal.valueOf(orbs);
        BigDecimal extra = perOrb.multiply(count);
        BigDecimal leader = nz(main);
        BigDecimal ally = nz(friend);
        BigDecimal combined = leader.add(ally);
        BigDecimal total = combined.add(extra);
        BigDecimal multiplier = pctToMultiplier(total);
        String detail = null;
        boolean tracing = panel.tracing();
        if (tracing) {
            String leaders = fmt(combined);
            String orbPct = fmt(perOrb);
            String factor = fmt(multiplier);
            detail = String.format("1 + (主/副队长 %s%% + 吃珠 %d×%s%%) = %s", leaders, orbs, orbPct, factor);
        }
        panel.apply(CalcStepEnum.LEADER, multiplier, flat, detail);
    }

    /** 主动技使用最高气力，追击覆盖值优先于请求中的直接倍率。 */
    private BigDecimal applyKi(PanelValue panel, Action action) {
        boolean active = action.mode == CalcAttackModeEnum.ACTIVE;
        BigDecimal multiplier = DokkanMultiplierTable.resolveKiMultiplier(request, action.kiOverride, lr, active);
        String detail = null;
        boolean tracing = panel.tracing();
        if (tracing) {
            String factor = fmt(multiplier);
            String maxKi = lr ? "LR 24气" : "UR 12气";
            detail = active ? "攻击型主动技按最高气力（" + maxKi + "）：" + factor : "气力系数 = " + factor;
        }
        panel.apply(CalcStepEnum.KI, multiplier, null, detail);
        return multiplier;
    }

    /** 追击和反击不继承首动专属后置加攻。 */
    private void applyWhenAttacking(PanelValue panel, boolean first) {
        BigDecimal regular = regularPost;
        BigDecimal flat = request.getWhenAttackingAtkFlat();
        BigDecimal extra = first ? firstPost : ZERO;
        boolean hasExtra = isNonZero(extra);
        if (!hasExtra) {
            panel.optional(CalcStepEnum.WHEN_ATTACKING, regular, flat);
            return;
        }
        BigDecimal total = regular.add(extra);
        boolean hasTotal = isNonZero(total);
        boolean hasFlat = isNonZero(flat);
        if (!hasTotal && !hasFlat) {
            return;
        }
        BigDecimal multiplier = pctToMultiplier(total);
        String detail = null;
        boolean tracing = panel.tracing();
        if (tracing) {
            String regularText = fmt(regular);
            String extraText = fmt(extra);
            String factor = fmt(multiplier);
            detail = String.format("1 + (常规 %s%% + 单次暂时 %s%%) = %s", regularText, extraText, factor);
        }
        panel.apply(CalcStepEnum.WHEN_ATTACKING, multiplier, flat, detail);
    }

    /** 反击明细展示取整 ATK，实际乘算使用未取整面板。 */
    private BigDecimal applyCounter(PanelValue panel, long displayed) {
        String code = request.getCounterTier();
        CounterTierEnum tier = CounterTierEnum.parse(code);
        if (tier == null) {
            tier = CounterTierEnum.TREMENDOUS;
        }
        BigDecimal multiplier = tier.getMultiplier();
        BigDecimal current = panel.exact();
        BigDecimal actual = current.multiply(multiplier);
        String label = tier.getDescription();
        String factor = fmt(multiplier);
        String amount = fmt(actual);
        String detail = String.format("显示 ATK %d × %s反击 %sx = %s", displayed, label, factor, amount);
        panel.apply(CalcStepEnum.COUNTER_MULT, multiplier, null, detail);
        return multiplier;
    }

    /** 单动的全克、暴击和期望值均从原始精度独立计算。 */
    private void fillEffectiveValues(PanelSideResultVO side, BigDecimal attack, CalcAttackModeEnum mode) {
        TurnMultiActionConfig cfg = request.getTurnConfig();
        BigDecimal rate = TurnMultiActionCalculator.resolveTotalCritRate(cfg);
        BigDecimal expected = TurnMultiActionCalculator.resolveExpectedEffectiveFactor(cfg, rate);
        if (mode == CalcAttackModeEnum.ACTIVE && cfg != null) {
            Boolean guaranteed = cfg.getActiveSkillGuaranteedCrit();
            if (guaranteed != null && guaranteed) {
                expected = DokkanCalcConstants.CRIT_EFFECTIVE_FACTOR;
            }
        }
        long allTypes = scaledFloor(attack, DokkanCalcConstants.ALL_TYPES_FACTOR);
        long critical = scaledFloor(attack, DokkanCalcConstants.CRIT_EFFECTIVE_FACTOR);
        long average = scaledFloor(attack, expected);
        side.setEffectiveAllTypesValue(allTypes);
        side.setCriticalValue(critical);
        side.setExpectedEffectiveValue(average);
    }
}
