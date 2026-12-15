package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.domain.request.calc.PassiveFollowUpParam;
import com.hb.dokkan.common.domain.request.calc.TurnMultiActionConfig;
import com.hb.dokkan.common.domain.response.calc.ResolvedCardStatsVO;
import com.hb.dokkan.common.domain.response.calc.TurnActionItemVO;
import com.hb.dokkan.common.domain.response.calc.TurnScenarioSummaryVO;
import com.hb.dokkan.common.domain.response.calc.TurnSummaryVO;
import com.hb.dokkan.common.enums.calc.CalcAttackModeEnum;
import com.hb.dokkan.common.enums.calc.CounterTierEnum;
import com.hb.dokkan.common.enums.calc.SuperAttackTierEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.common.utils.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * 回合多动与等效面板计算器：统一计算保底一回合、通常期望一回合与极限一回合（主动技 + 首动 + 被动追击 + 潜力追击）。
 **/
public final class TurnMultiActionCalculator {

    static final BigDecimal ZERO = BigDecimal.ZERO;
    static final BigDecimal ONE = BigDecimal.ONE;
    static final BigDecimal HUNDRED = DokkanCalcConstants.HUNDRED;
    static final BigDecimal HALF = DokkanCalcConstants.HALF;
    static final BigDecimal ALL_TYPES_FACTOR = DokkanCalcConstants.ALL_TYPES_FACTOR;
    static final BigDecimal CRIT_FACTOR = DokkanCalcConstants.CRIT_EFFECTIVE_FACTOR;
    private static final BigDecimal POTENTIAL_STEP = DokkanCalcConstants.POTENTIAL_PROC_PER_LEVEL;

    private TurnMultiActionCalculator() {
    }

    /**
     * 单次动作基础评估回调，由 CardStatCalcService 提供以复用完整 10 步/固定数值/乘区引擎。
     **/
    @FunctionalInterface
    public interface SingleActionEvaluator {
        ActionEvalResult evaluate(CalcAttackModeEnum mode,
                                  Integer kiOverride,
                                  BigDecimal saBasePctOverride,
                                  BigDecimal currentActionTempAtkPct,
                                  BigDecimal priorTurnTempAtkPct,
                                  BigDecimal priorStackTotalPct,
                                  BigDecimal currentActionStackGainPct,
                                  BigDecimal stackPenaltyPct,
                                  boolean includeActiveBuff,
                                  boolean includeSingleAttackOnly);
    }

    /**
     * 回调返回的精简单动结果。
     **/
    public record ActionEvalResult(BigDecimal exactAtk, BigDecimal kiMultiplier, BigDecimal saOrActiveMultiplier) {
    }

    /**
     * 计算角色总暴击率（小数 0~1）：1 - (1 - 被动) * (1 - 潜力) * (1 - 链接)。
     **/
    public static BigDecimal resolveTotalCritRate(TurnMultiActionConfig cfg) {
        if (cfg == null) {
            return ZERO;
        }
        BigDecimal passive = clampRate(nz(cfg.getPassiveCritChancePct()).divide(HUNDRED, 8, RoundingMode.HALF_UP));
        int critLv = cfg.getPotentialCritLevel() == null ? 0 : Math.max(0, cfg.getPotentialCritLevel());
        BigDecimal potential = clampRate(POTENTIAL_STEP.multiply(BigDecimal.valueOf(critLv)));
        BigDecimal link = clampRate(nz(cfg.getLinkCritChancePct()).divide(HUNDRED, 8, RoundingMode.HALF_UP));
        BigDecimal fail = ONE.subtract(passive).multiply(ONE.subtract(potential)).multiply(ONE.subtract(link));
        return clampRate(ONE.subtract(fail));
    }

    /**
     * 计算非必暴动作的期望等效倍率：P(crit)*1.875 + (1-P(crit))*(全克 ? 1.5 : 1.0)。
     **/
    public static BigDecimal resolveExpectedEffectiveFactor(TurnMultiActionConfig cfg, BigDecimal totalCritRate) {
        boolean allTypes = cfg != null && Boolean.TRUE.equals(cfg.getEffectiveAgainstAllTypes());
        BigDecimal nonCritFactor = allTypes ? ALL_TYPES_FACTOR : ONE;
        return totalCritRate.multiply(CRIT_FACTOR).add(ONE.subtract(totalCritRate).multiply(nonCritFactor));
    }

    /**
     * 判断请求是否需要生成回合多动汇总。
     **/
    public static boolean shouldComputeTurnSummary(PanelCalcRequest req, CalcAttackModeEnum attackMode) {
        if (attackMode != CalcAttackModeEnum.SUPER
                && attackMode != CalcAttackModeEnum.NORMAL
                && attackMode != CalcAttackModeEnum.COUNTER) {
            return false;
        }
        TurnMultiActionConfig cfg = req.getTurnConfig();
        if (cfg == null) {
            return false;
        }
        if (Boolean.TRUE.equals(cfg.getEnabled())) {
            return true;
        }
        return Boolean.TRUE.equals(cfg.getIncludeActiveSkillInMaxTurn())
                || (cfg.getPassiveFollowUps() != null && !cfg.getPassiveFollowUps().isEmpty())
                || (cfg.getNormalCounterCount() != null && cfg.getNormalCounterCount() > 0)
                || (cfg.getPotentialAaLevel() != null && cfg.getPotentialAaLevel() > 0)
                || Boolean.TRUE.equals(cfg.getEffectiveAgainstAllTypes())
                || isPositive(cfg.getPassiveCritChancePct())
                || (cfg.getPotentialCritLevel() != null && cfg.getPotentialCritLevel() > 0)
                || isPositive(cfg.getLinkCritChancePct());
    }

    /**
     * 计算多动防御所需的保底必杀数与极限必杀数（供防御精细拆分复用）。
     **/
    public static int[] resolveSuperCounts(PanelCalcRequest req, CalcAttackModeEnum attackMode) {
        boolean primaryIsSuper = attackMode == CalcAttackModeEnum.SUPER;
        TurnMultiActionConfig cfg = req.getTurnConfig();
        if (cfg == null) {
            int single = primaryIsSuper ? 1 : 0;
            return new int[]{single, single};
        }
        int guaranteed = primaryIsSuper ? 1 : 0;
        int maxSupers = primaryIsSuper ? 1 : 0;
        for (FollowUpSlot slot : expandSlots(cfg.getPassiveFollowUps())) {
            if (slot.triggerRate.compareTo(ONE) >= 0 && slot.superRate.compareTo(ONE) >= 0) {
                guaranteed++;
            }
            if (slot.triggerRate.compareTo(ZERO) > 0 && slot.superRate.compareTo(ZERO) > 0) {
                maxSupers++;
            }
        }
        int aaLv = cfg.getPotentialAaLevel() == null ? 0 : Math.max(0, cfg.getPotentialAaLevel());
        if (aaLv > 0) {
            maxSupers++;
        }
        return new int[]{guaranteed, maxSupers};
    }

    /**
     * 计算完整回合汇总（保底一回合、通常期望一回合、极限一回合）。
     **/
    public static TurnSummaryVO calculateTurnSummary(PanelCalcRequest req,
                                                     CalcAttackModeEnum primaryMode,
                                                     ResolvedCardStatsVO resolvedCard,
                                                     Long postActionGuaranteedDef,
                                                     Long postActionMaxDef,
                                                     SingleActionEvaluator evaluator) {
        TurnMultiActionConfig cfg = req.getTurnConfig();
        List<FollowUpSlot> slots = expandSlots(cfg.getPassiveFollowUps());
        BigDecimal totalCritRate = resolveTotalCritRate(cfg);
        BigDecimal expectedFactor = resolveExpectedEffectiveFactor(cfg, totalCritRate);
        BigDecimal activeExpectedFactor = Boolean.TRUE.equals(cfg.getActiveSkillGuaranteedCrit())
                ? CRIT_FACTOR : expectedFactor;

        int aaLv = cfg.getPotentialAaLevel() == null ? 0 : Math.max(0, cfg.getPotentialAaLevel());
        BigDecimal aaSingleRate = clampRate(POTENTIAL_STEP.multiply(BigDecimal.valueOf(aaLv)));
        boolean isCounterPrimary = primaryMode == CalcAttackModeEnum.COUNTER;
        int rawCounterCount = cfg.getNormalCounterCount() == null ? 0 : Math.max(0, cfg.getNormalCounterCount());
        int normalCounterCount = isCounterPrimary ? Math.max(1, rawCounterCount) : rawCounterCount;
        CounterTierEnum counterTier = resolveCounterTier(cfg, req);

        // 精准潜力追击触发概率：非纯反击时含首动与追击，纯反击时按反击次数独立掷骰
        BigDecimal aaFailNormal = isCounterPrimary ? ONE : ONE.subtract(aaSingleRate);
        if (!isCounterPrimary) {
            for (FollowUpSlot slot : slots) {
                aaFailNormal = aaFailNormal.multiply(ONE.subtract(slot.triggerRate.multiply(aaSingleRate)));
            }
        }
        if (normalCounterCount > 0 && aaLv > 0) {
            aaFailNormal = aaFailNormal.multiply(ONE.subtract(aaSingleRate).pow(normalCounterCount));
        }
        BigDecimal aaProbNormal = aaLv == 0 ? ZERO : clampRate(ONE.subtract(aaFailNormal));

        boolean includeActiveInMax = Boolean.TRUE.equals(cfg.getIncludeActiveSkillInMaxTurn());
        BigDecimal aaFailWithActive = includeActiveInMax ? aaFailNormal.multiply(ONE.subtract(aaSingleRate)) : aaFailNormal;
        BigDecimal aaProbWithActive = aaLv == 0 ? ZERO : clampRate(ONE.subtract(aaFailWithActive));

        // 纯反击模式（attackMode = COUNTER）：一回合 = 实际反击面板(显示 ATK × 反击倍率) × 反击次数（极限回合可选含主动技）
        if (isCounterPrimary) {
            return buildCounterOnlyTurnSummary(req, cfg, normalCounterCount, counterTier, includeActiveInMax,
                    totalCritRate, expectedFactor, activeExpectedFactor, aaProbNormal, aaProbWithActive,
                    postActionGuaranteedDef, postActionMaxDef, evaluator);
        }

        // 准备首动与追击必杀基础参数
        boolean primaryIsSuper = primaryMode == CalcAttackModeEnum.SUPER;
        boolean isLr = Boolean.TRUE.equals(resolvedCard.getIsLr());
        BigDecimal primarySaBasePct = primaryIsSuper ? resolvePrimarySaBasePct(req) : null;
        BigDecimal followUpSaBasePct = resolveFollowUpSaBasePct(req, cfg, primarySaBasePct, isLr);
        int followUpKi = resolveFollowUpKi(cfg, isLr);

        BigDecimal primaryTempPct = nz(req.getSaTempAtkPct());
        BigDecimal followTempPct = cfg.getFollowUpSaTempAtkPct() != null ? cfg.getFollowUpSaTempAtkPct() : primaryTempPct;
        BigDecimal primaryStackPerTurn = nz(req.getSaStackAtkPerTurnPct());
        BigDecimal followStackPerTurn = cfg.getFollowUpSaStackAtkPct() != null ? cfg.getFollowUpSaStackAtkPct() : primaryStackPerTurn;

        int initialSaStackCount = req.getSaStackCount() == null ? 0 : Math.max(0, req.getSaStackCount());
        // 若首动是必杀，saStackCount 表示含首动在内的总层数，因此回合开始前已叠层数为 max(0, saStackCount - 1)
        int priorStackCount = primaryIsSuper ? Math.max(0, initialSaStackCount - 1) : initialSaStackCount;
        BigDecimal initialPriorStackPct = primaryStackPerTurn.multiply(BigDecimal.valueOf(priorStackCount));

        BigDecimal primaryStackPenalty = resolvePenalty(req, primaryStackPerTurn, primaryIsSuper && initialSaStackCount > 0);
        BigDecimal followStackPenalty = isPositive(followStackPerTurn)
                ? (req.getSaStackPenaltyPct() != null ? req.getSaStackPenaltyPct() : followStackPerTurn)
                : ZERO;

        // 常规回合（非主动技回合）：若开启 includeActiveSkillInMaxTurn，常规回合不含该攻击型主动技自带的群体 buff
        boolean regularIncludesActiveBuff = !includeActiveInMax;

        // 1. 保底一回合（仅 100% 必中动作，含指定次数普攻反击，不含主动技与潜力追击）
        CounterCapture guaranteedCounter = new CounterCapture();
        TurnScenarioSummaryVO guaranteedTurn = buildGuaranteedTurn(
                primaryIsSuper, primarySaBasePct, followUpSaBasePct, followUpKi,
                primaryTempPct, followTempPct, primaryStackPerTurn, followStackPerTurn,
                initialPriorStackPct, primaryStackPenalty, followStackPenalty,
                regularIncludesActiveBuff, slots, normalCounterCount, counterTier, guaranteedCounter,
                expectedFactor, postActionGuaranteedDef, evaluator);

        // 2. 通常期望一回合（不含主动技，按被动追击概率与潜力追击概率加权，含指定次数普攻反击）
        TurnScenarioSummaryVO expectedTurn = buildExpectedTurn(
                primaryIsSuper, primarySaBasePct, followUpSaBasePct, followUpKi,
                primaryTempPct, followTempPct, primaryStackPerTurn, followStackPerTurn,
                initialPriorStackPct, primaryStackPenalty, followStackPenalty,
                regularIncludesActiveBuff, slots, normalCounterCount, counterTier,
                aaProbNormal, expectedFactor, postActionGuaranteedDef, evaluator);

        // 3. 极限一回合（攻击型主动技 + 首动 + 全部被动追击必杀 + 潜力追击必杀 + 指定次数普攻反击）
        TurnScenarioSummaryVO maxTurn = buildMaxTurn(
                includeActiveInMax, primaryIsSuper, primarySaBasePct, followUpSaBasePct, followUpKi,
                primaryTempPct, followTempPct, primaryStackPerTurn, followStackPerTurn,
                initialPriorStackPct, primaryStackPenalty, followStackPenalty,
                slots, normalCounterCount, counterTier, aaLv > 0, expectedFactor, activeExpectedFactor, postActionMaxDef, evaluator);

        return TurnSummaryVO.builder()
                .totalCritRatePct(totalCritRate.multiply(HUNDRED).setScale(2, RoundingMode.HALF_UP))
                .expectedEffectiveMultiplier(expectedFactor.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros())
                .aaTriggerChanceNormalPct(aaProbNormal.multiply(HUNDRED).setScale(2, RoundingMode.HALF_UP))
                .aaTriggerChanceWithActivePct(aaProbWithActive.multiply(HUNDRED).setScale(2, RoundingMode.HALF_UP))
                .guaranteedTurn(guaranteedTurn)
                .expectedTurn(expectedTurn)
                .maxTurn(maxTurn)
                .normalCounterCount(normalCounterCount > 0 ? normalCounterCount : null)
                .singleCounterDisplayAtk(guaranteedCounter.displayAtk)
                .singleCounterMultiplier(normalCounterCount > 0 ? counterTier.getMultiplier() : null)
                .singleCounterEffectiveAtk(guaranteedCounter.effectiveAtk)
                .build();
    }

    private static TurnScenarioSummaryVO buildGuaranteedTurn(boolean primaryIsSuper,
                                                             BigDecimal primarySaBasePct,
                                                             BigDecimal followUpSaBasePct,
                                                             int followUpKi,
                                                             BigDecimal primaryTempPct,
                                                             BigDecimal followTempPct,
                                                             BigDecimal primaryStackPerTurn,
                                                             BigDecimal followStackPerTurn,
                                                             BigDecimal initialPriorStackPct,
                                                             BigDecimal primaryStackPenalty,
                                                             BigDecimal followStackPenalty,
                                                             boolean includeActiveBuff,
                                                             List<FollowUpSlot> slots,
                                                             int normalCounterCount,
                                                             CounterTierEnum counterTier,
                                                             CounterCapture counterCapture,
                                                             BigDecimal expectedFactor,
                                                             Long postDef,
                                                             SingleActionEvaluator evaluator) {
        List<TurnActionItemVO> actions = new ArrayList<>();
        BigDecimal priorTemp = ZERO;
        BigDecimal priorStack = initialPriorStackPct;
        int superCount = 0;
        int order = 1;

        // 首动
        ActionEvalResult first = evaluatePrimary(primaryIsSuper, primarySaBasePct, primaryTempPct,
                priorStack, primaryStackPerTurn, primaryStackPenalty, includeActiveBuff, evaluator);
        actions.add(toActionItem(order++, primaryIsSuper ? "PRIMARY_SUPER" : "PRIMARY_NORMAL",
                primaryIsSuper ? "第 1 动 · 首动必杀" : "第 1 动 · 首动普攻",
                HUNDRED, first, expectedFactor, ONE,
                primaryIsSuper ? "100% 常规首动" : "首动普通攻击"));
        if (primaryIsSuper) {
            superCount++;
            priorTemp = priorTemp.add(primaryTempPct);
            priorStack = priorStack.add(primaryStackPerTurn);
        }

        // 仅统计 trigger = 100% 的保底被动追击
        for (FollowUpSlot slot : slots) {
            if (slot.triggerRate.compareTo(ONE) < 0) {
                continue;
            }
            boolean guaranteedSuper = slot.superRate.compareTo(ONE) >= 0;
            if (guaranteedSuper) {
                ActionEvalResult res = evaluator.evaluate(CalcAttackModeEnum.SUPER, followUpKi, followUpSaBasePct,
                        followTempPct, priorTemp, priorStack, followStackPerTurn, followStackPenalty, includeActiveBuff, false);
                actions.add(toActionItem(order++, "PASSIVE_SUPER",
                        String.format("第 %d 动 · 必中被动追击必杀(%d气)", order - 1, followUpKi),
                        HUNDRED, res, expectedFactor, ONE,
                        buildCarryNote(priorTemp, priorStack, followUpKi, true)));
                superCount++;
                priorTemp = priorTemp.add(followTempPct);
                priorStack = priorStack.add(followStackPerTurn);
            } else {
                ActionEvalResult res = evaluator.evaluate(CalcAttackModeEnum.NORMAL, null, null,
                        ZERO, priorTemp, priorStack, ZERO, ZERO, includeActiveBuff, false);
                actions.add(toActionItem(order++, "PASSIVE_NORMAL",
                        String.format("第 %d 动 · 必中被动追击普攻(保底)", order - 1),
                        HUNDRED, res, expectedFactor, ONE,
                        buildCarryNote(priorTemp, priorStack, null, false)));
            }
        }

        if (normalCounterCount > 0) {
            appendNormalCounters(actions, order, normalCounterCount, counterTier,
                    priorTemp, priorStack, includeActiveBuff, expectedFactor, counterCapture, evaluator);
        }

        return summarize("保底一回合（非极限）",
                normalCounterCount > 0
                        ? String.format("不含主动技、概率追击与潜力追击，含 %d 次普攻反击（%s %sx）",
                        normalCounterCount, counterTier.getDescription(), counterTier.getMultiplier())
                        : "不含主动技、概率追击与潜力追击，仅统计 100% 必中动作",
                actions, BigDecimal.valueOf(superCount), postDef);
    }

    private static TurnScenarioSummaryVO buildExpectedTurn(boolean primaryIsSuper,
                                                           BigDecimal primarySaBasePct,
                                                           BigDecimal followUpSaBasePct,
                                                           int followUpKi,
                                                           BigDecimal primaryTempPct,
                                                           BigDecimal followTempPct,
                                                           BigDecimal primaryStackPerTurn,
                                                           BigDecimal followStackPerTurn,
                                                           BigDecimal initialPriorStackPct,
                                                           BigDecimal primaryStackPenalty,
                                                           BigDecimal followStackPenalty,
                                                           boolean includeActiveBuff,
                                                           List<FollowUpSlot> slots,
                                                           int normalCounterCount,
                                                           CounterTierEnum counterTier,
                                                           BigDecimal aaProbNormal,
                                                           BigDecimal expectedFactor,
                                                           Long postDef,
                                                           SingleActionEvaluator evaluator) {
        List<TurnActionItemVO> actions = new ArrayList<>();
        BigDecimal expTemp = ZERO;
        BigDecimal expStack = initialPriorStackPct;
        BigDecimal expSuperCount = ZERO;
        int order = 1;

        // 首动（100%）
        ActionEvalResult first = evaluatePrimary(primaryIsSuper, primarySaBasePct, primaryTempPct,
                expStack, primaryStackPerTurn, primaryStackPenalty, includeActiveBuff, evaluator);
        actions.add(toActionItem(order++, primaryIsSuper ? "PRIMARY_SUPER" : "PRIMARY_NORMAL",
                primaryIsSuper ? "第 1 动 · 首动必杀" : "第 1 动 · 首动普攻",
                HUNDRED, first, expectedFactor, ONE, "100% 常规首动"));
        if (primaryIsSuper) {
            expSuperCount = expSuperCount.add(ONE);
            expTemp = expTemp.add(primaryTempPct);
            expStack = expStack.add(primaryStackPerTurn);
        }

        // 被动追击期望贡献
        int passiveIdx = 1;
        for (FollowUpSlot slot : slots) {
            if (slot.triggerRate.compareTo(ZERO) <= 0) {
                continue;
            }
            BigDecimal pSuper = slot.triggerRate.multiply(slot.superRate);
            BigDecimal pNormal = slot.triggerRate.multiply(ONE.subtract(slot.superRate));
            if (pSuper.compareTo(ZERO) > 0) {
                ActionEvalResult res = evaluator.evaluate(CalcAttackModeEnum.SUPER, followUpKi, followUpSaBasePct,
                        followTempPct, expTemp, expStack, followStackPerTurn, followStackPenalty, includeActiveBuff, false);
                actions.add(toActionItem(order++, "PASSIVE_SUPER",
                        String.format("被动追击#%d · 必杀(%d气)", passiveIdx, followUpKi),
                        pSuper.multiply(HUNDRED), res, expectedFactor, pSuper,
                        buildCarryNote(expTemp, expStack, followUpKi, true)));
            }
            if (pNormal.compareTo(ZERO) > 0) {
                ActionEvalResult res = evaluator.evaluate(CalcAttackModeEnum.NORMAL, null, null,
                        ZERO, expTemp, expStack, ZERO, ZERO, includeActiveBuff, false);
                actions.add(toActionItem(order++, "PASSIVE_NORMAL",
                        String.format("被动追击#%d · 普攻", passiveIdx),
                        pNormal.multiply(HUNDRED), res, expectedFactor, pNormal,
                        buildCarryNote(expTemp, expStack, null, false)));
            }
            expSuperCount = expSuperCount.add(pSuper);
            expTemp = expTemp.add(pSuper.multiply(followTempPct));
            expStack = expStack.add(pSuper.multiply(followStackPerTurn));
            passiveIdx++;
        }

        // 潜力追击期望贡献（50% 追击必杀 + 50% 追击普攻）
        if (aaProbNormal.compareTo(ZERO) > 0) {
            BigDecimal pAaSuper = aaProbNormal.multiply(HALF);
            BigDecimal pAaNormal = aaProbNormal.multiply(HALF);
            ActionEvalResult aaSuper = evaluator.evaluate(CalcAttackModeEnum.SUPER, followUpKi, followUpSaBasePct,
                    followTempPct, expTemp, expStack, followStackPerTurn, followStackPenalty, includeActiveBuff, false);
            actions.add(toActionItem(order++, "POTENTIAL_SUPER",
                    String.format("潜力追击 · 必杀(%d气)", followUpKi),
                    pAaSuper.multiply(HUNDRED), aaSuper, expectedFactor, pAaSuper,
                    String.format("潜力追击总触发率 %s%% 的 50%%", aaProbNormal.multiply(HUNDRED).setScale(1, RoundingMode.HALF_UP))));

            ActionEvalResult aaNormal = evaluator.evaluate(CalcAttackModeEnum.NORMAL, null, null,
                    ZERO, expTemp, expStack, ZERO, ZERO, includeActiveBuff, false);
            actions.add(toActionItem(order++, "POTENTIAL_NORMAL",
                    "潜力追击 · 普攻(维持当前气力)",
                    pAaNormal.multiply(HUNDRED), aaNormal, expectedFactor, pAaNormal,
                    String.format("潜力追击总触发率 %s%% 的 50%%", aaProbNormal.multiply(HUNDRED).setScale(1, RoundingMode.HALF_UP))));
            expSuperCount = expSuperCount.add(pAaSuper);
        }

        if (normalCounterCount > 0) {
            appendNormalCounters(actions, order, normalCounterCount, counterTier,
                    expTemp, expStack, includeActiveBuff, expectedFactor, null, evaluator);
        }

        return summarize("通常期望一回合（非极限 · APT）",
                normalCounterCount > 0
                        ? String.format("不含主动技，按追击/潜力/暴击率加权，含 %d 次普攻反击（%s %sx）",
                        normalCounterCount, counterTier.getDescription(), counterTier.getMultiplier())
                        : "不含主动技，按被动追击概率、潜力追击概率与暴击率加权期望",
                actions, expSuperCount.setScale(2, RoundingMode.HALF_UP), postDef);
    }

    private static TurnScenarioSummaryVO buildMaxTurn(boolean includeActiveInMax,
                                                      boolean primaryIsSuper,
                                                      BigDecimal primarySaBasePct,
                                                      BigDecimal followUpSaBasePct,
                                                      int followUpKi,
                                                      BigDecimal primaryTempPct,
                                                      BigDecimal followTempPct,
                                                      BigDecimal primaryStackPerTurn,
                                                      BigDecimal followStackPerTurn,
                                                      BigDecimal initialPriorStackPct,
                                                      BigDecimal primaryStackPenalty,
                                                      BigDecimal followStackPenalty,
                                                      List<FollowUpSlot> slots,
                                                      int normalCounterCount,
                                                      CounterTierEnum counterTier,
                                                      boolean hasPotentialAa,
                                                      BigDecimal expectedFactor,
                                                      BigDecimal activeExpectedFactor,
                                                      Long postMaxDef,
                                                      SingleActionEvaluator evaluator) {
        List<TurnActionItemVO> actions = new ArrayList<>();
        BigDecimal priorTemp = ZERO;
        BigDecimal priorStack = initialPriorStackPct;
        int superCount = 0;

        // 0. 攻击型主动技（行动前释放，吃行动前已有叠攻；若带群体/自身主动 Buff，后续全部多动同步享受）
        if (includeActiveInMax) {
            ActionEvalResult activeRes = evaluator.evaluate(CalcAttackModeEnum.ACTIVE, null, null,
                    ZERO, ZERO, initialPriorStackPct, ZERO, ZERO, true, false);
            actions.add(toActionItem(0, "ACTIVE", "行动前 · 攻击型主动技",
                    HUNDRED, activeRes, activeExpectedFactor, ONE,
                    "最高气力系数；吃回合前已有叠攻，释放后主动Buff作用于后续多动"));
        }

        int order = 1;
        // 1. 首动
        ActionEvalResult first = evaluatePrimary(primaryIsSuper, primarySaBasePct, primaryTempPct,
                priorStack, primaryStackPerTurn, primaryStackPenalty, true, evaluator);
        actions.add(toActionItem(order++, primaryIsSuper ? "PRIMARY_SUPER" : "PRIMARY_NORMAL",
                primaryIsSuper ? "第 1 动 · 首动必杀" : "第 1 动 · 首动普攻",
                HUNDRED, first, expectedFactor, ONE,
                includeActiveInMax ? "享受主动技Buff（如有）" : "首动攻击"));
        if (primaryIsSuper) {
            superCount++;
            priorTemp = priorTemp.add(primaryTempPct);
            priorStack = priorStack.add(primaryStackPerTurn);
        }

        // 2. 全部被动追击均触发（只要必杀概率 > 0 即按必杀上限结算）
        for (FollowUpSlot slot : slots) {
            if (slot.triggerRate.compareTo(ZERO) <= 0) {
                continue;
            }
            if (slot.superRate.compareTo(ZERO) > 0) {
                ActionEvalResult res = evaluator.evaluate(CalcAttackModeEnum.SUPER, followUpKi, followUpSaBasePct,
                        followTempPct, priorTemp, priorStack, followStackPerTurn, followStackPenalty, true, false);
                actions.add(toActionItem(order++, "PASSIVE_SUPER",
                        String.format("第 %d 动 · 被动追击必杀(%d气)", order - 1, followUpKi),
                        HUNDRED, res, expectedFactor, ONE,
                        buildCarryNote(priorTemp, priorStack, followUpKi, true)));
                superCount++;
                priorTemp = priorTemp.add(followTempPct);
                priorStack = priorStack.add(followStackPerTurn);
            } else {
                ActionEvalResult res = evaluator.evaluate(CalcAttackModeEnum.NORMAL, null, null,
                        ZERO, priorTemp, priorStack, ZERO, ZERO, true, false);
                actions.add(toActionItem(order++, "PASSIVE_NORMAL",
                        String.format("第 %d 动 · 被动追击普攻", order - 1),
                        HUNDRED, res, expectedFactor, ONE,
                        buildCarryNote(priorTemp, priorStack, null, false)));
            }
        }

        // 3. 潜力追击必杀（极限上限）
        if (hasPotentialAa) {
            ActionEvalResult aaRes = evaluator.evaluate(CalcAttackModeEnum.SUPER, followUpKi, followUpSaBasePct,
                    followTempPct, priorTemp, priorStack, followStackPerTurn, followStackPenalty, true, false);
            actions.add(toActionItem(order++, "POTENTIAL_SUPER",
                    String.format("第 %d 动 · 潜力追击必杀(%d气)", order - 1, followUpKi),
                    HUNDRED, aaRes, expectedFactor, ONE,
                    buildCarryNote(priorTemp, priorStack, followUpKi, true)));
            superCount++;
            priorTemp = priorTemp.add(followTempPct);
            priorStack = priorStack.add(followStackPerTurn);
        }

        // 4. 普攻反击（按用户指定次数计入反击等效伤害面板 = 显示 ATK × 反击倍率）
        if (normalCounterCount > 0) {
            appendNormalCounters(actions, order, normalCounterCount, counterTier,
                    priorTemp, priorStack, true, expectedFactor, null, evaluator);
        }

        String maxBaseDesc = includeActiveInMax
                ? "攻击型主动技 + 首动 + 全部被动追击必杀 + 潜力追击必杀"
                : "首动 + 全部被动追击必杀 + 潜力追击必杀（未开启主动技）";
        return summarize("极限一回合（峰值上限）",
                normalCounterCount > 0
                        ? String.format("%s + %d 次普攻反击（%s %sx）",
                        maxBaseDesc, normalCounterCount, counterTier.getDescription(), counterTier.getMultiplier())
                        : maxBaseDesc,
                actions, BigDecimal.valueOf(superCount), postMaxDef);
    }

    /**
     * 按指定次数追加普攻反击动作：单次反击按「触发时普攻显示 ATK × 反击倍率」计入回合总面板。
     **/
    private static void appendNormalCounters(List<TurnActionItemVO> actions,
                                             int startOrder,
                                             int counterCount,
                                             CounterTierEnum counterTier,
                                             BigDecimal priorTemp,
                                             BigDecimal priorStack,
                                             boolean includeActiveBuff,
                                             BigDecimal expectedFactor,
                                             CounterCapture capture,
                                             SingleActionEvaluator evaluator) {
        ActionEvalResult displayRes = evaluator.evaluate(CalcAttackModeEnum.NORMAL, null, null,
                ZERO, priorTemp, priorStack, ZERO, ZERO, includeActiveBuff, false);
        BigDecimal counterMult = counterTier.getMultiplier();
        BigDecimal singleCounterExact = displayRes.exactAtk().multiply(counterMult);
        ActionEvalResult counterEval = new ActionEvalResult(
                singleCounterExact,
                displayRes.kiMultiplier(),
                displayRes.saOrActiveMultiplier().multiply(counterMult));
        if (capture != null) {
            capture.displayAtk = floorLong(displayRes.exactAtk());
            capture.effectiveAtk = floorLong(singleCounterExact);
        }
        String note = String.format("单次显示 ATK %,d × %s反击 %sx（共 %d 次）",
                floorLong(displayRes.exactAtk()), counterTier.getDescription(), counterMult.stripTrailingZeros().toPlainString(), counterCount);
        for (int i = 1; i <= counterCount; i++) {
            actions.add(toActionItem(startOrder + i - 1, "NORMAL_COUNTER",
                    String.format("普攻反击 #%d（%s %sx）", i, counterTier.getDescription(), counterMult.stripTrailingZeros().toPlainString()),
                    HUNDRED, counterEval, expectedFactor, ONE, note));
        }
    }

    private static CounterTierEnum resolveCounterTier(TurnMultiActionConfig cfg, PanelCalcRequest req) {
        CounterTierEnum parsed = CounterTierEnum.parse(cfg == null ? null : cfg.getNormalCounterTier());
        if (parsed != null) {
            return parsed;
        }
        parsed = CounterTierEnum.parse(req == null ? null : req.getCounterTier());
        return parsed != null ? parsed : CounterTierEnum.TREMENDOUS;
    }

    /**
     * 纯反击模式（attackMode = COUNTER）回合汇总：按「实际反击面板（显示 ATK × 反击倍率）× 次数」结算。
     **/
    private static TurnSummaryVO buildCounterOnlyTurnSummary(PanelCalcRequest req,
                                                             TurnMultiActionConfig cfg,
                                                             int counterCount,
                                                             CounterTierEnum counterTier,
                                                             boolean includeActiveInMax,
                                                             BigDecimal totalCritRate,
                                                             BigDecimal expectedFactor,
                                                             BigDecimal activeExpectedFactor,
                                                             BigDecimal aaProbNormal,
                                                             BigDecimal aaProbWithActive,
                                                             Long postGuaranteedDef,
                                                             Long postMaxDef,
                                                             SingleActionEvaluator evaluator) {
        BigDecimal priorTemp = nz(req.getSaTempAtkPct());
        int stackCount = req.getSaStackCount() == null ? 0 : Math.max(0, req.getSaStackCount());
        BigDecimal priorStack = nz(req.getSaStackAtkPerTurnPct()).multiply(BigDecimal.valueOf(stackCount));
        boolean regularIncludesActiveBuff = !includeActiveInMax;

        CounterCapture regularCapture = new CounterCapture();
        List<TurnActionItemVO> regularActions = new ArrayList<>();
        appendNormalCounters(regularActions, 1, counterCount, counterTier,
                priorTemp, priorStack, regularIncludesActiveBuff, expectedFactor, regularCapture, evaluator);
        String regularDesc = String.format("反击实际面板（显示 ATK × %sx）× %d 次",
                counterTier.getMultiplier().stripTrailingZeros().toPlainString(), counterCount);
        TurnScenarioSummaryVO guaranteedTurn = summarize("保底一回合（反击汇总）", regularDesc,
                regularActions, ZERO, postGuaranteedDef);
        TurnScenarioSummaryVO expectedTurn = summarize("通常期望一回合（反击汇总）", regularDesc,
                new ArrayList<>(regularActions), ZERO, postGuaranteedDef);

        List<TurnActionItemVO> maxActions = new ArrayList<>();
        if (includeActiveInMax) {
            ActionEvalResult activeRes = evaluator.evaluate(CalcAttackModeEnum.ACTIVE, null, null,
                    ZERO, ZERO, priorStack, ZERO, ZERO, true, false);
            maxActions.add(toActionItem(0, "ACTIVE", "行动前 · 攻击型主动技",
                    HUNDRED, activeRes, activeExpectedFactor, ONE,
                    "最高气力系数；释放后主动Buff作用于本回合反击"));
        }
        appendNormalCounters(maxActions, 1, counterCount, counterTier,
                priorTemp, priorStack, true, expectedFactor, null, evaluator);
        String maxDesc = includeActiveInMax
                ? String.format("攻击型主动技 + 反击实际面板（显示 ATK × %sx）× %d 次",
                counterTier.getMultiplier().stripTrailingZeros().toPlainString(), counterCount)
                : regularDesc;
        TurnScenarioSummaryVO maxTurn = summarize("极限一回合（峰值上限）", maxDesc,
                maxActions, ZERO, postMaxDef);

        return TurnSummaryVO.builder()
                .totalCritRatePct(totalCritRate.multiply(HUNDRED).setScale(2, RoundingMode.HALF_UP))
                .expectedEffectiveMultiplier(expectedFactor.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros())
                .aaTriggerChanceNormalPct(aaProbNormal.multiply(HUNDRED).setScale(2, RoundingMode.HALF_UP))
                .aaTriggerChanceWithActivePct(aaProbWithActive.multiply(HUNDRED).setScale(2, RoundingMode.HALF_UP))
                .guaranteedTurn(guaranteedTurn)
                .expectedTurn(expectedTurn)
                .maxTurn(maxTurn)
                .normalCounterCount(counterCount)
                .singleCounterDisplayAtk(regularCapture.displayAtk)
                .singleCounterMultiplier(counterTier.getMultiplier())
                .singleCounterEffectiveAtk(regularCapture.effectiveAtk)
                .build();
    }

    private static final class CounterCapture {
        Long displayAtk;
        Long effectiveAtk;
    }

    private static ActionEvalResult evaluatePrimary(boolean primaryIsSuper,
                                                    BigDecimal primarySaBasePct,
                                                    BigDecimal primaryTempPct,
                                                    BigDecimal priorStack,
                                                    BigDecimal primaryStackPerTurn,
                                                    BigDecimal primaryStackPenalty,
                                                    boolean includeActiveBuff,
                                                    SingleActionEvaluator evaluator) {
        if (primaryIsSuper) {
            return evaluator.evaluate(CalcAttackModeEnum.SUPER, null, primarySaBasePct,
                    primaryTempPct, ZERO, priorStack, primaryStackPerTurn, primaryStackPenalty, includeActiveBuff, true);
        }
        return evaluator.evaluate(CalcAttackModeEnum.NORMAL, null, null,
                primaryTempPct, ZERO, priorStack, ZERO, ZERO, includeActiveBuff, true);
    }

    private static TurnActionItemVO toActionItem(int order,
                                                 String actionType,
                                                 String label,
                                                 BigDecimal probPct,
                                                 ActionEvalResult eval,
                                                 BigDecimal expectedFactor,
                                                 BigDecimal weight,
                                                 String note) {
        BigDecimal raw = eval.exactAtk();
        BigDecimal allTypes = raw.multiply(ALL_TYPES_FACTOR);
        BigDecimal crit = raw.multiply(CRIT_FACTOR);
        BigDecimal expectedEff = raw.multiply(expectedFactor);
        return TurnActionItemVO.builder()
                .order(order)
                .actionType(actionType)
                .label(label)
                .probabilityPct(probPct.setScale(2, RoundingMode.HALF_UP))
                .kiMultiplier(eval.kiMultiplier().setScale(4, RoundingMode.HALF_UP).stripTrailingZeros())
                .saOrActiveMultiplier(eval.saOrActiveMultiplier().setScale(4, RoundingMode.HALF_UP).stripTrailingZeros())
                .rawValue(floorLong(raw))
                .effectiveAllTypesValue(floorLong(allTypes))
                .criticalValue(floorLong(crit))
                .expectedEffectiveValue(floorLong(expectedEff))
                .weightedRawContribution(floorLong(raw.multiply(weight)))
                .weightedEffectiveAllTypesContribution(floorLong(allTypes.multiply(weight)))
                .weightedCriticalContribution(floorLong(crit.multiply(weight)))
                .weightedExpectedEffectiveContribution(floorLong(expectedEff.multiply(weight)))
                .note(note)
                .build();
    }

    private static TurnScenarioSummaryVO summarize(String name,
                                                   String description,
                                                   List<TurnActionItemVO> actions,
                                                   BigDecimal superCount,
                                                   Long postDef) {
        long rawSum = 0L;
        long allTypesSum = 0L;
        long critSum = 0L;
        long expectedSum = 0L;
        for (TurnActionItemVO item : actions) {
            rawSum += item.getWeightedRawContribution();
            allTypesSum += item.getWeightedEffectiveAllTypesContribution();
            critSum += item.getWeightedCriticalContribution();
            expectedSum += item.getWeightedExpectedEffectiveContribution();
        }
        return TurnScenarioSummaryVO.builder()
                .scenarioName(name)
                .description(description)
                .totalRawAtk(rawSum)
                .totalEffectiveAllTypesAtk(allTypesSum)
                .totalCriticalAtk(critSum)
                .totalExpectedEffectiveAtk(expectedSum)
                .superAttackCount(superCount)
                .postActionDefense(postDef)
                .actions(actions)
                .build();
    }

    private static BigDecimal resolvePrimarySaBasePct(PanelCalcRequest req) {
        if (req.getSaBaseMultiplierPct() != null) {
            return req.getSaBaseMultiplierPct();
        }
        if (StringUtils.isNotBlank(req.getSaDamageTier()) && req.getSaLevel() != null) {
            return DokkanMultiplierTable.getSuperAttackBaseMultiplierPct(
                    SuperAttackTierEnum.parse(req.getSaDamageTier()), req.getSaLevel());
        }
        throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR,
                "计算必杀面板时必须提供 saBaseMultiplierPct 或 (saDamageTier + saLevel)");
    }

    private static BigDecimal resolveFollowUpSaBasePct(PanelCalcRequest req,
                                                       TurnMultiActionConfig cfg,
                                                       BigDecimal primarySaBasePct,
                                                       boolean isLr) {
        if (cfg.getFollowUpSaBaseMultiplierPct() != null) {
            return cfg.getFollowUpSaBaseMultiplierPct();
        }
        if (StringUtils.isNotBlank(cfg.getFollowUpSaDamageTier())) {
            int lv = cfg.getFollowUpSaLevel() != null ? cfg.getFollowUpSaLevel()
                    : (req.getSaLevel() != null ? req.getSaLevel() : 20);
            return DokkanMultiplierTable.getSuperAttackBaseMultiplierPct(
                    SuperAttackTierEnum.parse(cfg.getFollowUpSaDamageTier()), lv);
        }
        if (isLr) {
            if (req.getSaLevel() != null && req.getSaLevel() >= 1 && req.getSaLevel() <= 25) {
                return DokkanMultiplierTable.getSuperAttackBaseMultiplierPct(
                        SuperAttackTierEnum.COLOSSAL, req.getSaLevel());
            }
            if (primarySaBasePct != null && primarySaBasePct.compareTo(new BigDecimal("600")) >= 0) {
                return new BigDecimal("450");
            }
            if (primarySaBasePct != null && primarySaBasePct.compareTo(new BigDecimal("540")) >= 0) {
                return new BigDecimal("425");
            }
        }
        return primarySaBasePct != null ? primarySaBasePct : DokkanCalcConstants.DEFAULT_FALLBACK_SA_BASE_PCT;
    }

    private static int resolveFollowUpKi(TurnMultiActionConfig cfg, boolean isLr) {
        if (cfg.getFollowUpSaKi() != null) {
            return cfg.getFollowUpSaKi();
        }
        return DokkanCalcConstants.UR_MAX_KI;
    }

    private static BigDecimal resolvePenalty(PanelCalcRequest req, BigDecimal stackPerTurn, boolean hasStacks) {
        if (hasStacks && isPositive(stackPerTurn)) {
            return req.getSaStackPenaltyPct() != null ? req.getSaStackPenaltyPct() : stackPerTurn;
        }
        return nz(req.getSaStackPenaltyPct());
    }

    private static String buildCarryNote(BigDecimal priorTemp, BigDecimal priorStack, Integer kiUsed, boolean isSuper) {
        StringBuilder sb = new StringBuilder();
        if (isSuper && kiUsed != null) {
            sb.append("追击必杀降至 ").append(kiUsed).append(" 气");
        } else {
            sb.append("追击普攻维持当前气力");
        }
        if (isPositive(priorTemp) || isPositive(priorStack)) {
            sb.append("，承接前序累计 ");
            if (isPositive(priorTemp)) {
                sb.append("临时+").append(priorTemp.stripTrailingZeros().toPlainString()).append("% ");
            }
            if (isPositive(priorStack)) {
                sb.append("叠攻+").append(priorStack.stripTrailingZeros().toPlainString()).append("%");
            }
        }
        return sb.toString().trim();
    }

    private static List<FollowUpSlot> expandSlots(List<PassiveFollowUpParam> params) {
        List<FollowUpSlot> slots = new ArrayList<>();
        if (params == null) {
            return slots;
        }
        for (PassiveFollowUpParam param : params) {
            if (param == null) {
                continue;
            }
            int count = param.getCount() == null ? 1 : Math.max(0, Math.min(DokkanCalcConstants.MAX_FOLLOW_UP_REPEAT, param.getCount()));
            BigDecimal triggerRate = clampRate(nz(param.getTriggerChancePct()).divide(HUNDRED, 8, RoundingMode.HALF_UP));
            BigDecimal superRate = clampRate(nz(param.getSuperChancePct()).divide(HUNDRED, 8, RoundingMode.HALF_UP));
            for (int i = 0; i < count; i++) {
                slots.add(new FollowUpSlot(triggerRate, superRate));
            }
        }
        return slots;
    }

    private record FollowUpSlot(BigDecimal triggerRate, BigDecimal superRate) {
    }

    private static BigDecimal clampRate(BigDecimal rate) {
        if (rate.compareTo(ZERO) < 0) {
            return ZERO;
        }
        if (rate.compareTo(ONE) > 0) {
            return ONE;
        }
        return rate;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? ZERO : v;
    }

    private static boolean isPositive(BigDecimal v) {
        return v != null && v.compareTo(ZERO) > 0;
    }

    private static long floorLong(BigDecimal v) {
        return v.setScale(0, RoundingMode.FLOOR).longValue();
    }
}
