package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.domain.request.calc.PassiveFollowUpParam;
import com.hb.dokkan.common.domain.request.calc.TurnMultiActionConfig;
import com.hb.dokkan.common.domain.response.calc.DefenseBreakdownVO;
import com.hb.dokkan.common.domain.response.calc.PanelSideResultVO;
import com.hb.dokkan.common.domain.response.calc.TurnScenarioSummaryVO;
import com.hb.dokkan.common.domain.response.calc.TurnSummaryVO;
import com.hb.dokkan.common.enums.calc.CalcAttackModeEnum;
import com.hb.dokkan.common.enums.calc.CounterTierEnum;
import com.hb.dokkan.common.enums.calc.SuperAttackTierEnum;
import com.hb.dokkan.common.utils.StringUtils;
import com.hb.dokkan.service.calc.AttackPanelCalculator.Bonus;
import com.hb.dokkan.service.calc.TurnScenarioCalculator.Scenario;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static com.hb.dokkan.service.calc.CalcMathHelper.*;
import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;

/**
 * @Description 解析本次请求的追击槽位、概率和叠攻起点，三个场景共享同一个只读回合计划。
 * @Author stargazer
 * @Date 2026/12/16
 */
public final class TurnMultiActionCalculator {
    /** 单个追击位置的触发概率和触发后的必杀概率。 */
    record Slot(BigDecimal trigger, BigDecimal superRate) {
    }

    /** 防御侧只依赖必杀次数，不需要预先算出攻击面板。 */
    record SuperCounts(int guaranteed, int max) {
    }

    /** 独立于首动的追击必杀参数。 */
    record FollowUp(int ki, BigDecimal base, Bonus bonus) {
    }

    final CalcAttackModeEnum mode;
    final List<Slot> slots;
    final Bonus primary;
    final FollowUp followUp;
    final BigDecimal priorStack;
    final BigDecimal expectedFactor;
    final BigDecimal activeFactor;
    final BigDecimal aaNormal;
    final boolean includeActive;
    final boolean hasPotential;
    final int counters;
    final CounterTierEnum tier;
    private final BigDecimal critRate;
    private final BigDecimal aaWithActive;

    /**
     * 在回合汇总开启后解析参数，纯反击无需解析首动与追击必杀档位。
     * @param request 面板与追击请求
     * @param mode 首动模式
     * @param lr 是否使用 LR 追击默认倍率
     * @param slots 与防御侧共享的追击槽位
     */
    TurnMultiActionCalculator(PanelCalcRequest request, CalcAttackModeEnum mode, boolean lr, List<Slot> slots) {
        this.mode = mode;
        this.slots = slots;
        TurnMultiActionConfig config = request.getTurnConfig();
        Boolean active = config.getIncludeActiveSkillInMaxTurn();
        includeActive = active != null && active;
        critRate = resolveTotalCritRate(config);
        expectedFactor = resolveExpectedEffectiveFactor(config, critRate);
        Boolean guaranteed = config.getActiveSkillGuaranteedCrit();
        activeFactor = guaranteed != null && guaranteed ? DokkanCalcConstants.CRIT_EFFECTIVE_FACTOR : expectedFactor;

        // 纯反击至少有一次反击，且不掷首动与被动追击的潜力骰子。
        Integer count = config.getNormalCounterCount();
        counters = Math.max(mode == CalcAttackModeEnum.COUNTER ? 1 : 0, count == null ? 0 : count);
        tier = counterTier(config, request);
        Integer level = config.getPotentialAaLevel();
        hasPotential = level != null && level > 0;
        BigDecimal single = potentialRate(level);
        BigDecimal fail = failureProbability(single);
        BigDecimal normal = ONE.subtract(fail);
        aaNormal = clampRate(normal);
        if (includeActive) {
            BigDecimal miss = ONE.subtract(single);
            fail = fail.multiply(miss);
        }
        BigDecimal withActive = ONE.subtract(fail);
        aaWithActive = clampRate(withActive);

        // 首动必杀的层数已包含本次增量，行动前先扣掉一层。
        Integer layers = request.getSaStackCount();
        int stackCount = layers == null ? 0 : layers;
        int prior = Math.max(0, mode == CalcAttackModeEnum.SUPER ? stackCount - 1 : stackCount);
        BigDecimal perLayer = request.getSaStackAtkPerTurnPct();
        BigDecimal stack = nz(perLayer);
        BigDecimal times = BigDecimal.valueOf(prior);
        priorStack = stack.multiply(times);
        BigDecimal temporary = request.getSaTempAtkPct();
        BigDecimal temp = nz(temporary);
        BigDecimal explicit = request.getSaStackPenaltyPct();
        BigDecimal penalty = nz(explicit);
        boolean positive = isPositive(stack);
        if (explicit == null && stackCount > 0 && positive) {
            penalty = stack;
        }
        primary = new Bonus(temp, stack, penalty);
        if (mode == CalcAttackModeEnum.COUNTER) {
            followUp = null;
        } else {
            followUp = resolveFollowUp(request, config, lr);
        }
    }

    /** 分别运行三个独立场景，单次反击参考值使用保底场景。 */
    TurnSummaryVO calculate(AttackPanelCalculator attack, DefenseBreakdownVO defense) {
        Long regularDef = null;
        Long peakDef = null;
        if (defense != null) {
            PanelSideResultVO regular = defense.getPostActionGuaranteed();
            PanelSideResultVO peak = defense.getPostActionMax();
            regularDef = regular.getFinalValue();
            peakDef = peak.getFinalValue();
        }
        TurnScenarioCalculator guaranteed = new TurnScenarioCalculator(this, attack, Scenario.GUARANTEED);
        TurnScenarioCalculator expected = new TurnScenarioCalculator(this, attack, Scenario.EXPECTED);
        TurnScenarioCalculator maximum = new TurnScenarioCalculator(this, attack, Scenario.MAX);
        TurnScenarioSummaryVO low = guaranteed.calculate(regularDef);
        TurnScenarioSummaryVO average = expected.calculate(regularDef);
        TurnScenarioSummaryVO high = maximum.calculate(peakDef);

        TurnSummaryVO summary = new TurnSummaryVO();
        BigDecimal crit = percent(critRate);
        BigDecimal factor = displayMultiplier(expectedFactor);
        BigDecimal normalChance = percent(aaNormal);
        BigDecimal activeChance = percent(aaWithActive);
        summary.setTotalCritRatePct(crit);
        summary.setExpectedEffectiveMultiplier(factor);
        summary.setAaTriggerChanceNormalPct(normalChance);
        summary.setAaTriggerChanceWithActivePct(activeChance);
        summary.setGuaranteedTurn(low);
        summary.setExpectedTurn(average);
        summary.setMaxTurn(high);
        if (counters > 0) {
            BigDecimal multiplier = tier.getMultiplier();
            long displayed = guaranteed.counterDisplay();
            long actual = guaranteed.counterEffective();
            summary.setNormalCounterCount(counters);
            summary.setSingleCounterDisplayAtk(displayed);
            summary.setSingleCounterMultiplier(multiplier);
            summary.setSingleCounterEffectiveAtk(actual);
        }
        return summary;
    }

    /**
     * 合并独立的被动、潜力与链接暴击来源。
     * @param config 可选多动配置
     * @return 介于零和一之间的总暴击概率
     */
    public static BigDecimal resolveTotalCritRate(TurnMultiActionConfig config) {
        if (config == null) {
            return ZERO;
        }
        BigDecimal passivePct = config.getPassiveCritChancePct();
        BigDecimal passive = rate(passivePct);
        Integer level = config.getPotentialCritLevel();
        BigDecimal potential = potentialRate(level);
        BigDecimal linkPct = config.getLinkCritChancePct();
        BigDecimal link = rate(linkPct);
        BigDecimal fail = ONE.subtract(passive);
        BigDecimal potentialMiss = ONE.subtract(potential);
        BigDecimal linkMiss = ONE.subtract(link);
        fail = fail.multiply(potentialMiss);
        fail = fail.multiply(linkMiss);
        BigDecimal probability = ONE.subtract(fail);
        BigDecimal bounded = clampRate(probability);
        return bounded;
    }

    /**
     * 按暴击与非暴击两种结果加权。
     * @param config 包含全属性克制开关的可选配置
     * @param totalCritRate 总暴击概率
     * @return 期望等效倍率
     */
    public static BigDecimal resolveExpectedEffectiveFactor(TurnMultiActionConfig config, BigDecimal totalCritRate) {
        Boolean allTypes = null;
        if (config != null) {
            allTypes = config.getEffectiveAgainstAllTypes();
        }
        BigDecimal regular = allTypes != null && allTypes ? DokkanCalcConstants.ALL_TYPES_FACTOR : ONE;
        BigDecimal critical = totalCritRate.multiply(DokkanCalcConstants.CRIT_EFFECTIVE_FACTOR);
        BigDecimal nonCrit = ONE.subtract(totalCritRate);
        BigDecimal ordinary = nonCrit.multiply(regular);
        BigDecimal expected = critical.add(ordinary);
        return expected;
    }

    /**
     * 普攻、必杀和反击允许显式开启或由非空动作配置隐式开启多动。
     * @param request 面板请求
     * @param mode 首动模式
     * @return 是否生成回合汇总
     */
    public static boolean shouldComputeTurnSummary(PanelCalcRequest request, CalcAttackModeEnum mode) {
        TurnMultiActionConfig config = request.getTurnConfig();
        if (config == null || mode == CalcAttackModeEnum.ACTIVE || mode == CalcAttackModeEnum.GIANT) {
            return false;
        }
        Boolean enabled = config.getEnabled();
        Boolean active = config.getIncludeActiveSkillInMaxTurn();
        Boolean allTypes = config.getEffectiveAgainstAllTypes();
        var followUps = config.getPassiveFollowUps();
        if (followUps != null) {
            boolean empty = followUps.isEmpty();
            if (!empty) {
                return true;
            }
        }
        Integer count = config.getNormalCounterCount();
        Integer aa = config.getPotentialAaLevel();
        Integer crit = config.getPotentialCritLevel();
        BigDecimal passive = config.getPassiveCritChancePct();
        BigDecimal link = config.getLinkCritChancePct();
        boolean hasPassive = isPositive(passive);
        boolean hasLink = isPositive(link);
        return (enabled != null && enabled) || (active != null && active) || (allTypes != null && allTypes)
                || (count != null && count > 0) || (aa != null && aa > 0) || (crit != null && crit > 0) || hasPassive || hasLink;
    }

    /** 防御保底只含必定触发的必杀，极限包含任意可能触发的必杀和潜力追击。 */
    static SuperCounts superCounts(CalcAttackModeEnum mode, List<Slot> slots, TurnMultiActionConfig config) {
        int guaranteed = mode == CalcAttackModeEnum.SUPER ? 1 : 0;
        int max = guaranteed;
        for (Slot slot : slots) {
            BigDecimal trigger = slot.trigger;
            BigDecimal superRate = slot.superRate;
            int guaranteedTrigger = trigger.compareTo(ONE);
            int guaranteedSuper = superRate.compareTo(ONE);
            if (guaranteedTrigger >= 0 && guaranteedSuper >= 0) {
                guaranteed++;
            }
            boolean possible = isPositive(slot.trigger);
            boolean canSuper = isPositive(slot.superRate);
            if (possible && canSuper) {
                max++;
            }
        }
        if (config != null) {
            Integer level = config.getPotentialAaLevel();
            if (level != null && level > 0) {
                max++;
            }
        }
        SuperCounts counts = new SuperCounts(guaranteed, max);
        return counts;
    }

    /** 单条被动有次数上限，重复槽位共用不可变的概率值。 */
    static List<Slot> expandSlots(TurnMultiActionConfig config) {
        List<Slot> slots = new ArrayList<>();
        if (config == null) {
            return slots;
        }
        List<PassiveFollowUpParam> params = config.getPassiveFollowUps();
        if (params == null) {
            return slots;
        }
        for (PassiveFollowUpParam param : params) {
            if (param == null) {
                continue;
            }
            Integer repeat = param.getCount();
            int count = Math.min(DokkanCalcConstants.MAX_FOLLOW_UP_REPEAT, repeat == null ? 1 : repeat);
            BigDecimal triggerPct = param.getTriggerChancePct();
            BigDecimal superPct = param.getSuperChancePct();
            BigDecimal trigger = rate(triggerPct);
            BigDecimal superRate = rate(superPct);
            Slot slot = new Slot(trigger, superRate);
            for (int i = 0; i < count; i++) {
                slots.add(slot);
            }
        }
        return slots;
    }

    /** 每次实际攻击独立判定潜力追击，先累乘全部失败的概率。 */
    private BigDecimal failureProbability(BigDecimal single) {
        BigDecimal miss = ONE.subtract(single);
        BigDecimal failure = ONE;
        if (mode != CalcAttackModeEnum.COUNTER) {
            failure = miss;
            for (Slot slot : slots) {
                BigDecimal chance = single.multiply(slot.trigger);
                BigDecimal slotMiss = ONE.subtract(chance);
                failure = failure.multiply(slotMiss);
            }
        }
        if (counters > 0 && hasPotential) {
            BigDecimal counterMiss = miss.pow(counters);
            failure = failure.multiply(counterMiss);
        }
        return failure;
    }

    /** 缺省的追击加成沿用首动，只有正叠攻才扣追击惩罚。 */
    private FollowUp resolveFollowUp(PanelCalcRequest request, TurnMultiActionConfig config, boolean lr) {
        Integer ki = config.getFollowUpSaKi();
        BigDecimal base = followUpBase(request, config, lr);
        BigDecimal temp = config.getFollowUpSaTempAtkPct();
        BigDecimal stack = config.getFollowUpSaStackAtkPct();
        if (temp == null) {
            temp = primary.temp();
        }
        if (stack == null) {
            stack = primary.stack();
        }
        boolean positive = isPositive(stack);
        BigDecimal penalty = ZERO;
        if (positive) {
            penalty = request.getSaStackPenaltyPct();
            if (penalty == null) {
                penalty = stack;
            }
        }
        Bonus bonus = new Bonus(temp, stack, penalty);
        FollowUp follow = new FollowUp(ki == null ? DokkanCalcConstants.UR_MAX_KI : ki, base, bonus);
        return follow;
    }

    /** 追击倍率优先取显式值和档位，LR 再根据等级或主必杀倍率推断。 */
    private BigDecimal followUpBase(PanelCalcRequest request, TurnMultiActionConfig config, boolean lr) {
        BigDecimal direct = config.getFollowUpSaBaseMultiplierPct();
        if (direct != null) {
            return direct;
        }
        String code = config.getFollowUpSaDamageTier();
        boolean hasTier = StringUtils.isNotBlank(code);
        Integer level = request.getSaLevel();
        if (hasTier) {
            Integer specified = config.getFollowUpSaLevel();
            int fallback = level == null ? DokkanCalcConstants.LR_BASE_SA_LEVEL : level;
            SuperAttackTierEnum damageTier = SuperAttackTierEnum.parse(code);
            BigDecimal base = DokkanMultiplierTable.getSuperAttackBaseMultiplierPct(damageTier, specified == null ? fallback : specified);
            return base;
        }
        BigDecimal first = null;
        if (mode == CalcAttackModeEnum.SUPER) {
            first = AttackModeStrategy.superBase(request);
        }
        if (lr) {
            if (level == null || level < 1 || level > DokkanCalcConstants.LR_EZA_SA_LEVEL) {
                level = inferLrLevel(first);
            }
            if (level != null) {
                BigDecimal base = DokkanMultiplierTable.getSuperAttackBaseMultiplierPct(SuperAttackTierEnum.COLOSSAL, level);
                return base;
            }
        }
        return first == null ? DokkanCalcConstants.DEFAULT_FALLBACK_SA_BASE_PCT : first;
    }

    /** 无明确等级时使用旧版主必杀倍率分界。 */
    private static Integer inferLrLevel(BigDecimal first) {
        if (first == null) {
            return null;
        }
        int eza = first.compareTo(DokkanCalcConstants.LR_EZA_PRIMARY_THRESHOLD);
        if (eza >= 0) {
            return DokkanCalcConstants.LR_EZA_SA_LEVEL;
        }
        int base = first.compareTo(DokkanCalcConstants.LR_BASE_PRIMARY_THRESHOLD);
        return base >= 0 ? DokkanCalcConstants.LR_BASE_SA_LEVEL : null;
    }

    /** 回合反击档位优先于单次面板档位。 */
    private static CounterTierEnum counterTier(TurnMultiActionConfig config, PanelCalcRequest request) {
        String code = config.getNormalCounterTier();
        CounterTierEnum selected = CounterTierEnum.parse(code);
        if (selected == null) {
            String fallback = request.getCounterTier();
            selected = CounterTierEnum.parse(fallback);
        }
        return selected == null ? CounterTierEnum.TREMENDOUS : selected;
    }

    /** 将百分数转成有效的触发概率。 */
    private static BigDecimal rate(BigDecimal pct) {
        BigDecimal ratio = fraction(pct);
        BigDecimal probability = clampRate(ratio);
        return probability;
    }

    /** 潜力节点的每级概率对连击和暴击通用。 */
    private static BigDecimal potentialRate(Integer level) {
        BigDecimal count = BigDecimal.valueOf(level == null ? 0 : level);
        BigDecimal raw = count.multiply(DokkanCalcConstants.POTENTIAL_PROC_PER_LEVEL);
        BigDecimal probability = clampRate(raw);
        return probability;
    }

    /** 仅用于输出，将小数概率转为两位小数的百分比。 */
    static BigDecimal percent(BigDecimal rate) {
        BigDecimal pct = rate.multiply(DokkanCalcConstants.HUNDRED);
        BigDecimal rounded = display(pct);
        return rounded;
    }
}
