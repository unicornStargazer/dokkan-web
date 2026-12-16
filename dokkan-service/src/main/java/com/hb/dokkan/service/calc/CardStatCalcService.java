package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CardSyncConstants;
import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.po.mysql.cards.CardPO;
import com.hb.dokkan.common.domain.po.mysql.cards.CardSkillPO;
import com.hb.dokkan.common.domain.po.mysql.cards.CardStatePO;
import com.hb.dokkan.common.domain.request.calc.DamageCalcRequest;
import com.hb.dokkan.common.domain.request.calc.DamageDealtInput;
import com.hb.dokkan.common.domain.request.calc.DamageTakenInput;
import com.hb.dokkan.common.domain.request.calc.HpScalingParam;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.domain.request.calc.TurnMultiActionConfig;
import com.hb.dokkan.common.domain.response.calc.CalcStepVO;
import com.hb.dokkan.common.domain.response.calc.DamageCalcResponse;
import com.hb.dokkan.common.domain.response.calc.DamageOutcomeVO;
import com.hb.dokkan.common.domain.response.calc.DefenseBreakdownVO;
import com.hb.dokkan.common.domain.response.calc.PanelCalcResponse;
import com.hb.dokkan.common.domain.response.calc.PanelSideResultVO;
import com.hb.dokkan.common.domain.response.calc.ResolvedCardStatsVO;
import com.hb.dokkan.common.domain.response.calc.TurnSummaryVO;
import com.hb.dokkan.common.enums.CardPropTypeEnum;
import com.hb.dokkan.common.enums.CardRarityEnum;
import com.hb.dokkan.common.enums.CardStateEnum;
import com.hb.dokkan.common.enums.calc.CalcAttackModeEnum;
import com.hb.dokkan.common.enums.calc.CounterTierEnum;
import com.hb.dokkan.common.enums.calc.DamageCalcModeEnum;
import com.hb.dokkan.common.enums.calc.SuperAttackTierEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.common.utils.JsonUtils;
import com.hb.dokkan.common.utils.StringUtils;
import com.hb.dokkan.infrastructure.mysql.cards.CardSkillRepository;
import com.hb.dokkan.infrastructure.mysql.cards.CardStateRepository;
import com.hb.dokkan.infrastructure.mysql.cards.DokkanCardRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import static com.hb.dokkan.service.calc.CalcMathHelper.appendFlatDetail;
import static com.hb.dokkan.service.calc.CalcMathHelper.applyMultiplierAndFlat;
import static com.hb.dokkan.service.calc.CalcMathHelper.clampRate;
import static com.hb.dokkan.service.calc.CalcMathHelper.floorLong;
import static com.hb.dokkan.service.calc.CalcMathHelper.fmt;
import static com.hb.dokkan.service.calc.CalcMathHelper.isNonZero;
import static com.hb.dokkan.service.calc.CalcMathHelper.nonNegative;
import static com.hb.dokkan.service.calc.CalcMathHelper.nz;
import static com.hb.dokkan.service.calc.CalcMathHelper.pctToMultiplier;
import static com.hb.dokkan.service.calc.CalcMathHelper.recordStep;
import static com.hb.dokkan.service.calc.CalcMathHelper.sumPcts;
import static com.hb.dokkan.service.calc.CalcMathHelper.validatePotentialLevel;

/**
 * Dokkan 角色面板计算与伤害/承伤编排领域服务（严格遵循 dokkan-stat-calc Skill）。
 * 职责：负责可选 cardId 白值与属性补全、动前/动后防御拆分、单次与回合多动攻击面板计算，并将伤害/承伤结算委托给 {@link DamageSettlementCalculator}。
 **/
@Service
public class CardStatCalcService {

    /**
     * 匹配被动中表示角色自身无法攻击的描述（兼容简繁体与英文）。
     **/
    private static final Pattern CANNOT_ATTACK_CLAUSE_PATTERN = Pattern.compile(
            "(?:(?:无法|無法|不能)(?:进行|進行|发动|發動)?攻[击擊]|(?i)\\bcannot\\s+attack\\b)");

    /**
     * 排除作用对象为敌方的「无法攻击」（如使敌人无法攻击），避免误判自身无法攻击。
     **/
    private static final Pattern ENEMY_TARGET_PATTERN = Pattern.compile("[敌敵]|(?i)\\b(?:enemy|enemies|target)\\b");

    private final DokkanCardRepository dokkanCardRepository;
    private final CardStateRepository cardStateRepository;
    private final CardSkillRepository cardSkillRepository;

    public CardStatCalcService(DokkanCardRepository dokkanCardRepository,
                               CardStateRepository cardStateRepository) {
        this(dokkanCardRepository, cardStateRepository, null);
    }

    @Autowired
    public CardStatCalcService(@Autowired(required = false) DokkanCardRepository dokkanCardRepository,
                               @Autowired(required = false) CardStateRepository cardStateRepository,
                               @Autowired(required = false) CardSkillRepository cardSkillRepository) {
        this.dokkanCardRepository = dokkanCardRepository;
        this.cardStateRepository = cardStateRepository;
        this.cardSkillRepository = cardSkillRepository;
    }

    /**
     * 计算角色攻击面板（含全克/暴击等效面板及可选回合多动汇总）与动前/动后四档防御面板。
     *
     * @param request 面板与多动计算请求，百分比字段以百分数数值传入
     * @return 面板计算结果及逐步乘区明细
     **/
    public PanelCalcResponse calculatePanel(PanelCalcRequest request) {
        CalcAttackModeEnum attackMode = CalcAttackModeEnum.parse(request.getAttackMode());
        if (attackMode == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "不支持的攻击模式：" + request.getAttackMode());
        }
        boolean calcAtk = !Boolean.FALSE.equals(request.getCalcAtk());
        boolean calcDef = !Boolean.FALSE.equals(request.getCalcDef());
        if (!calcAtk && !calcDef) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "calcAtk 与 calcDef 不能同时为 false");
        }

        ResolvedCardStatsVO resolvedCard = resolveCardStats(request);
        boolean cannotAttack = Boolean.TRUE.equals(resolvedCard.getCannotAttack());
        boolean effectiveCalcAtk = calcAtk && !cannotAttack;

        PanelSideResultVO atkResult = effectiveCalcAtk ? calculateSingleAttackPanel(request, attackMode, resolvedCard) : null;
        DefenseBreakdownVO defenseBreakdown = calcDef ? calculateDefenseBreakdown(request, attackMode, resolvedCard) : null;
        PanelSideResultVO defResult = defenseBreakdown == null ? null : defenseBreakdown.getPostActionGuaranteed();

        TurnSummaryVO turnSummary = null;
        if (effectiveCalcAtk && TurnMultiActionCalculator.shouldComputeTurnSummary(request, attackMode)) {
            Long postGuaranteedDef = defenseBreakdown == null || defenseBreakdown.getPostActionGuaranteed() == null
                    ? null : defenseBreakdown.getPostActionGuaranteed().getFinalValue();
            Long postMaxDef = defenseBreakdown == null || defenseBreakdown.getPostActionMax() == null
                    ? null : defenseBreakdown.getPostActionMax().getFinalValue();
            turnSummary = TurnMultiActionCalculator.calculateTurnSummary(
                    request, attackMode, resolvedCard, postGuaranteedDef, postMaxDef,
                    (mode, kiOverride, saBaseOverride, curTempPct, priorTempPct, priorStackPct, curStackGainPct, stackPenaltyPct, includeActiveBuff, includeSingleAttackOnly) ->
                            executeAttackPipeline(request, resolvedCard, mode, kiOverride, saBaseOverride,
                                    curTempPct, priorTempPct, priorStackPct, curStackGainPct, stackPenaltyPct,
                                    includeActiveBuff, includeSingleAttackOnly, null));
        }

        return PanelCalcResponse.builder()
                .attackMode(attackMode.name())
                .resolvedCard(resolvedCard)
                .attackResult(atkResult)
                .defenseResult(defResult)
                .defenseBreakdown(defenseBreakdown)
                .turnSummary(turnSummary)
                .build();
    }

    /**
     * 合并结算我方攻击造成伤害与防御承受伤害（支持 DEALT / TAKEN / BOTH 三种模式）。
     *
     * @param request 伤害与承伤合并结算请求
     * @return 伤害/承伤区间与逐步计算明细
     **/
    public DamageCalcResponse calculateDamage(DamageCalcRequest request) {
        DamageCalcModeEnum mode = resolveDamageMode(request);
        String resolvedPlayerPropRaw = resolvePlayerPropType(request);
        TypeEffectivenessCalculator.ParsedProp playerProp =
                TypeEffectivenessCalculator.parsePropType(resolvedPlayerPropRaw, "我方属性(playerPropType)");
        TypeEffectivenessCalculator.ParsedProp enemyProp =
                TypeEffectivenessCalculator.parsePropType(request.getEnemyPropType(), "敌方属性(enemyPropType)");

        DamageOutcomeVO dealtOutcome = null;
        DamageOutcomeVO preActionTakenOutcome = null;
        DamageOutcomeVO takenOutcome = null;
        DamageOutcomeVO bossNormalOutcome = null;
        DamageOutcomeVO bossSuperOutcome = null;
        if (mode == DamageCalcModeEnum.DEALT || mode == DamageCalcModeEnum.BOTH) {
            DamageDealtInput dealtInput = request.getDealt();
            if (dealtInput == null) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "计算造成伤害时 dealt 参数不能为空");
            }
            dealtOutcome = DamageSettlementCalculator.calculateDamageDealt(dealtInput, playerProp, enemyProp);
        }
        if (mode == DamageCalcModeEnum.TAKEN || mode == DamageCalcModeEnum.BOTH) {
            DamageTakenInput preActionInput = request.getPreActionTaken();
            DamageTakenInput postActionInput = request.getTaken();
            if (preActionInput == null && postActionInput == null) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "计算承受伤害时 preActionTaken 或 taken 至少填一项");
            }
            if (preActionInput != null) {
                if (Boolean.TRUE.equals(preActionInput.getBossPreActionPair())) {
                    // Boss 动前双攻击场景：同一动前防御参数下分别推导普攻与必杀承伤
                    if (preActionInput.getEnemyAttackPanel() != null) {
                        throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR,
                                "bossPreActionPair 模式不支持 enemyAttackPanel 直传，请改用 enemyBaseNormalAtk/enemyBaseSuperAtk 推导");
                    }
                    DamageTakenInput normalInput = JsonUtils.json2Object(JsonUtils.object2Json(preActionInput), DamageTakenInput.class);
                    normalInput.setEnemyAttackType(DokkanCalcConstants.ENEMY_ATTACK_NORMAL);
                    DamageTakenInput superInput = JsonUtils.json2Object(JsonUtils.object2Json(preActionInput), DamageTakenInput.class);
                    superInput.setEnemyAttackType(DokkanCalcConstants.ENEMY_ATTACK_SUPER);
                    superInput.setBossPreActionPair(false);
                    bossNormalOutcome = DamageSettlementCalculator.calculateDamageTaken(normalInput, playerProp, enemyProp);
                    bossSuperOutcome = DamageSettlementCalculator.calculateDamageTaken(superInput, playerProp, enemyProp);
                    preActionTakenOutcome = bossSuperOutcome;
                } else {
                    preActionTakenOutcome = DamageSettlementCalculator.calculateDamageTaken(preActionInput, playerProp, enemyProp);
                }
            }
            if (postActionInput != null) {
                takenOutcome = DamageSettlementCalculator.calculateDamageTaken(postActionInput, playerProp, enemyProp);
            }
        }

        var responseBuilder = DamageCalcResponse.builder();
        responseBuilder.mode(mode.name());
        responseBuilder.playerPropType(playerProp.getDisplayName());
        responseBuilder.enemyPropType(enemyProp.getDisplayName());
        responseBuilder.dealtResult(dealtOutcome);
        responseBuilder.preActionTakenResult(preActionTakenOutcome);
        responseBuilder.takenResult(takenOutcome);
        responseBuilder.bossNormalResult(bossNormalOutcome);
        responseBuilder.bossSuperResult(bossSuperOutcome);
        return responseBuilder.build();
    }

    /* ==================== 1. 统一攻击面板计算流水线 ==================== */

    private PanelSideResultVO calculateSingleAttackPanel(PanelCalcRequest req,
                                                         CalcAttackModeEnum mode,
                                                         ResolvedCardStatsVO resolvedCard) {
        int stackCount = req.getSaStackCount() == null ? 0 : req.getSaStackCount();
        if (stackCount < 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "叠攻层数(saStackCount)不能为负数");
        }
        BigDecimal stackPerTurn = nz(req.getSaStackAtkPerTurnPct());
        BigDecimal stackTotalPct = stackPerTurn.multiply(BigDecimal.valueOf(stackCount));
        BigDecimal stackPenaltyPct = BigDecimal.ZERO;
        if (mode == CalcAttackModeEnum.SUPER) {
            if (stackCount > 0 && isNonZero(stackPerTurn)) {
                stackPenaltyPct = req.getSaStackPenaltyPct() != null ? req.getSaStackPenaltyPct() : stackPerTurn;
            } else if (req.getSaStackPenaltyPct() != null) {
                stackPenaltyPct = req.getSaStackPenaltyPct();
            }
        }

        boolean isGiant = mode == CalcAttackModeEnum.GIANT;
        boolean hasFlatBonus = isNonZero(req.getLeaderAtkFlat())
                || isNonZero(req.getStartOfTurnAtkFlat())
                || (!isGiant && isNonZero(req.getItemAtkFlat()))
                || isNonZero(req.getWhenAttackingAtkFlat());

        List<CalcStepVO> steps = new ArrayList<>();
        boolean includeSingleAttackOnly = mode != CalcAttackModeEnum.COUNTER && mode != CalcAttackModeEnum.ACTIVE;
        TurnMultiActionCalculator.ActionEvalResult eval = executeAttackPipeline(
                req, resolvedCard, mode, null, null,
                nz(req.getSaTempAtkPct()), BigDecimal.ZERO, stackTotalPct, BigDecimal.ZERO, stackPenaltyPct,
                true, includeSingleAttackOnly, steps);

        BigDecimal current = eval.exactAtk();
        Long counterDisplayAtk = null;
        BigDecimal counterMult = null;
        Long counterActualRef = null;
        if (mode == CalcAttackModeEnum.COUNTER) {
            CounterTierEnum tier = CounterTierEnum.parse(req.getCounterTier());
            if (tier == null) {
                tier = CounterTierEnum.TREMENDOUS;
            }
            counterDisplayAtk = floorLong(current);
            counterMult = tier.getMultiplier();
            current = current.multiply(counterMult);
            counterActualRef = floorLong(current);
            recordStep(steps, "COUNTER_MULT", "反击倍率乘区", counterMult, null,
                    String.format("显示 ATK %d × %s反击 %sx = %s",
                            counterDisplayAtk, tier.getDescription(), fmt(counterMult), fmt(current)),
                    current);
        }

        BigDecimal exact = current.setScale(DokkanCalcConstants.DISPLAY_SCALE, RoundingMode.HALF_UP);
        long finalVal = floorLong(current);
        long effectiveAllTypesVal = floorLong(current.multiply(DokkanCalcConstants.ALL_TYPES_FACTOR));
        long criticalVal = floorLong(current.multiply(DokkanCalcConstants.CRIT_EFFECTIVE_FACTOR));

        BigDecimal critRate = TurnMultiActionCalculator.resolveTotalCritRate(req.getTurnConfig());
        BigDecimal expectedFactor = mode == CalcAttackModeEnum.ACTIVE
                && req.getTurnConfig() != null
                && Boolean.TRUE.equals(req.getTurnConfig().getActiveSkillGuaranteedCrit())
                ? DokkanCalcConstants.CRIT_EFFECTIVE_FACTOR
                : TurnMultiActionCalculator.resolveExpectedEffectiveFactor(req.getTurnConfig(), critRate);
        long expectedEffectiveVal = floorLong(current.multiply(expectedFactor));

        return PanelSideResultVO.builder()
                .finalValue(finalVal)
                .exactValue(exact)
                .usedStepOrder(hasFlatBonus)
                .counterDisplayAtk(counterDisplayAtk)
                .counterMultiplier(counterMult)
                .counterCritReferenceValue(counterActualRef)
                .effectiveAllTypesValue(effectiveAllTypesVal)
                .criticalValue(criticalVal)
                .expectedEffectiveValue(expectedEffectiveVal)
                .steps(steps)
                .build();
    }

    /**
     * 统一攻击乘区流水线（单次面板与回合多动共享），严格按 Skill 1.1 十步顺序执行：
     * 白值 -> 队长技 -> 前置被动 -> 道具 -> 链接 -> 主动Buff -> 气力 -> 领域 -> 后置被动 -> 必杀/主动乘区。
     * 传入 {@code steps == null} 时跳过明细构造以供多动轻量复用。
     **/
    private TurnMultiActionCalculator.ActionEvalResult executeAttackPipeline(PanelCalcRequest req,
                                                                             ResolvedCardStatsVO resolvedCard,
                                                                             CalcAttackModeEnum mode,
                                                                             Integer kiOverride,
                                                                             BigDecimal saBaseOverride,
                                                                             BigDecimal curTempPct,
                                                                             BigDecimal priorTempPct,
                                                                             BigDecimal priorStackPct,
                                                                             BigDecimal curStackGainPct,
                                                                             BigDecimal stackPenaltyPct,
                                                                             boolean includeActiveBuff,
                                                                             boolean includeSingleAttackOnly,
                                                                             List<CalcStepVO> steps) {
        Long baseAtk = resolvedCard.getBaseAtk();
        if (baseAtk == null || baseAtk <= 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "攻击白值必须大于 0（可传 baseAtk、maxLvAtk 或 cardId）");
        }

        boolean isGiant = mode == CalcAttackModeEnum.GIANT;
        BigDecimal current = BigDecimal.valueOf(baseAtk);
        recordStep(steps, "BASE", "攻击白值", null, null, "基础白值（含潜力与技能珠）= " + baseAtk, current);

        // 2. 队长技（百分比 -> 固定数值）
        BigDecimal leaderPct = nz(req.getLeaderAtkPct()).add(nz(req.getFriendLeaderAtkPct()));
        BigDecimal nukePct = BigDecimal.ZERO;
        if (req.getLeaderNukeOrbCount() != null && req.getLeaderNukeAtkPerOrbPct() != null) {
            nukePct = req.getLeaderNukeAtkPerOrbPct().multiply(BigDecimal.valueOf(req.getLeaderNukeOrbCount()));
            leaderPct = leaderPct.add(nukePct);
        }
        BigDecimal leaderMult = pctToMultiplier(leaderPct);
        BigDecimal leaderFlat = nz(req.getLeaderAtkFlat());
        current = applyMultiplierAndFlat(current, leaderMult, leaderFlat);
        if (steps != null) {
            String leaderDetail = isNonZero(nukePct)
                    ? String.format("1 + (主/副队长 %s%% + 吃珠 %d×%s%%) = %s",
                    fmt(nz(req.getLeaderAtkPct()).add(nz(req.getFriendLeaderAtkPct()))),
                    req.getLeaderNukeOrbCount(), fmt(req.getLeaderNukeAtkPerOrbPct()), fmt(leaderMult))
                    : String.format("1 + (%s%% + %s%%) = %s",
                    fmt(nz(req.getLeaderAtkPct())), fmt(nz(req.getFriendLeaderAtkPct())), fmt(leaderMult));
            recordStep(steps, "LEADER", "队长技乘区", leaderMult, leaderFlat, appendFlatDetail(leaderDetail, leaderFlat), current);
        }

        // 3. 前置被动（含队友辅助与 HP 浮动 -> 固定数值）
        BigDecimal sotListPct = sumPcts(req.getStartOfTurnAtkPcts());
        BigDecimal hpPct = computeHpScalingPct(req.getHpScalingAtk(), "前置攻击 HP 浮动被动");
        BigDecimal sotTotalPct = sotListPct.add(hpPct);
        BigDecimal sotMult = pctToMultiplier(sotTotalPct);
        BigDecimal sotFlat = nz(req.getStartOfTurnAtkFlat());
        current = applyMultiplierAndFlat(current, sotMult, sotFlat);
        if (steps != null) {
            String sotDetail = isNonZero(hpPct)
                    ? String.format("1 + (%s%% + HP浮动 %s%%) = %s", fmt(sotListPct), fmt(hpPct), fmt(sotMult))
                    : String.format("1 + %s%% = %s", fmt(sotTotalPct), fmt(sotMult));
            recordStep(steps, "START_OF_TURN", "前置被动乘区", sotMult, sotFlat, appendFlatDetail(sotDetail, sotFlat), current);
        }

        // 4. 道具乘区（巨大化期间不可用）
        if (!isGiant) {
            BigDecimal itemPct = sumPcts(req.getItemAtkPcts());
            BigDecimal itemFlat = nz(req.getItemAtkFlat());
            if (isNonZero(itemPct) || isNonZero(itemFlat)) {
                BigDecimal itemMult = pctToMultiplier(itemPct);
                current = applyMultiplierAndFlat(current, itemMult, itemFlat);
                recordStep(steps, "ITEM", "道具乘区", itemMult, itemFlat,
                        appendFlatDetail(String.format("1 + %s%% = %s", fmt(itemPct), fmt(itemMult)), itemFlat), current);
            }
        }

        // 5. 链接乘区（巨大化无链接）
        if (!isGiant) {
            BigDecimal linkPct = sumPcts(req.getLinkAtkPcts());
            if (isNonZero(linkPct)) {
                BigDecimal linkMult = pctToMultiplier(linkPct);
                current = current.multiply(linkMult);
                recordStep(steps, "LINK", "链接乘区", linkMult, null,
                        String.format("1 + %s%% = %s", fmt(linkPct), fmt(linkMult)), current);
            }
        }

        // 6. 主动技 Buff 乘区（攻击型主动技的独立群体 buff 乘区在第 10 步后应用）
        BigDecimal activeBuffPct = (!isGiant && includeActiveBuff) ? sumPcts(req.getActiveBuffAtkPcts()) : BigDecimal.ZERO;
        if (mode != CalcAttackModeEnum.ACTIVE && isNonZero(activeBuffPct)) {
            BigDecimal activeBuffMult = pctToMultiplier(activeBuffPct);
            current = current.multiply(activeBuffMult);
            recordStep(steps, "ACTIVE_BUFF", "主动技乘区(Buff)", activeBuffMult, null,
                    String.format("1 + %s%% = %s", fmt(activeBuffPct), fmt(activeBuffMult)), current);
        }

        // 7. 气力乘区（攻击型主动技按最高气力；追击必杀按最低必杀气力）
        boolean isLr = Boolean.TRUE.equals(resolvedCard.getIsLr());
        boolean forceMaxKi = mode == CalcAttackModeEnum.ACTIVE;
        BigDecimal kiMult = DokkanMultiplierTable.resolveKiMultiplier(
                kiOverride != null ? null : req.getKiMultiplierPct(),
                kiOverride != null ? kiOverride : req.getKi(),
                isLr,
                req.getKi12MultiplierPct(),
                req.getKi1MultiplierPct(),
                forceMaxKi);
        current = current.multiply(kiMult);
        if (steps != null) {
            String kiDetail = forceMaxKi
                    ? String.format("攻击型主动技按最高气力（%s）：%s", isLr ? "LR 24气" : "UR 12气", fmt(kiMult))
                    : String.format("气力系数 = %s", fmt(kiMult));
            recordStep(steps, "KI", "气力乘区", kiMult, null, kiDetail, current);
        }

        // 8. 领域乘区（巨大化不享受领域）
        if (!isGiant && isNonZero(req.getDomainAtkPct())) {
            BigDecimal domainMult = pctToMultiplier(req.getDomainAtkPct());
            current = current.multiply(domainMult);
            recordStep(steps, "DOMAIN", "领域乘区", domainMult, null,
                    String.format("1 + %s%% = %s", fmt(req.getDomainAtkPct()), fmt(domainMult)), current);
        }

        // 9. 后置被动乘区（百分比 -> 固定数值；单次暂时加攻仅首动生效，追击/反击自动剔除）
        BigDecimal baseWhenAtkPct = sumPcts(req.getWhenAttackingAtkPcts());
        BigDecimal singleOnlyAtkPct = includeSingleAttackOnly ? sumPcts(req.getSingleAttackOnlyAtkPcts()) : BigDecimal.ZERO;
        BigDecimal whenAtkPct = baseWhenAtkPct.add(singleOnlyAtkPct);
        BigDecimal whenAtkFlat = nz(req.getWhenAttackingAtkFlat());
        if (isNonZero(whenAtkPct) || isNonZero(whenAtkFlat)) {
            BigDecimal whenAtkMult = pctToMultiplier(whenAtkPct);
            current = applyMultiplierAndFlat(current, whenAtkMult, whenAtkFlat);
            String whenFormula = isNonZero(singleOnlyAtkPct)
                    ? String.format("1 + (常规 %s%% + 单次暂时 %s%%) = %s", fmt(baseWhenAtkPct), fmt(singleOnlyAtkPct), fmt(whenAtkMult))
                    : String.format("1 + %s%% = %s", fmt(whenAtkPct), fmt(whenAtkMult));
            recordStep(steps, "WHEN_ATTACKING", "后置被动乘区", whenAtkMult, whenAtkFlat,
                    appendFlatDetail(whenFormula, whenAtkFlat), current);
        }

        // 10. 必杀 / 主动技乘区
        return applyFinalSuperOrActiveStep(req, mode, current, kiMult, saBaseOverride,
                curTempPct, priorTempPct, priorStackPct, curStackGainPct, stackPenaltyPct, activeBuffPct, steps);
    }

    private TurnMultiActionCalculator.ActionEvalResult applyFinalSuperOrActiveStep(PanelCalcRequest req,
                                                                                   CalcAttackModeEnum mode,
                                                                                   BigDecimal current,
                                                                                   BigDecimal kiMult,
                                                                                   BigDecimal saBaseOverride,
                                                                                   BigDecimal curTempPct,
                                                                                   BigDecimal priorTempPct,
                                                                                   BigDecimal priorStackPct,
                                                                                   BigDecimal curStackGainPct,
                                                                                   BigDecimal stackPenaltyPct,
                                                                                   BigDecimal activeBuffPct,
                                                                                   List<CalcStepVO> steps) {
        int nodes = validatePotentialLevel(req.getSaBoostNodes(), "必杀威力节点数(saBoostNodes)");
        BigDecimal nodePct = DokkanCalcConstants.SA_BOOST_PER_NODE_PCT.multiply(BigDecimal.valueOf(nodes));
        BigDecimal externalPct = sumPcts(req.getSaExternalAtkPcts());
        BigDecimal totalStackPct = nz(priorStackPct).add(nz(curStackGainPct));

        if (mode == CalcAttackModeEnum.NORMAL || mode == CalcAttackModeEnum.COUNTER) {
            BigDecimal totalPct = nz(priorTempPct).add(nz(curTempPct)).add(totalStackPct).add(externalPct);
            BigDecimal saMult = pctToMultiplier(totalPct);
            current = current.multiply(saMult);
            if (steps != null) {
                String label = mode == CalcAttackModeEnum.COUNTER ? "必杀乘区(反击显示ATK)" : "必杀乘区(普攻)";
                recordStep(steps, "SA", label, saMult, null,
                        String.format("1 + (临时 %s%% + 叠攻 %s%% + 队友 %s%%) = %s",
                                fmt(nz(priorTempPct).add(nz(curTempPct))), fmt(totalStackPct), fmt(externalPct), fmt(saMult)),
                        current);
            }
            return new TurnMultiActionCalculator.ActionEvalResult(current, kiMult, saMult);
        }

        if (mode == CalcAttackModeEnum.ACTIVE) {
            BigDecimal carryPct = totalStackPct.add(externalPct);
            if (isNonZero(carryPct)) {
                BigDecimal saCarryMult = pctToMultiplier(carryPct);
                current = current.multiply(saCarryMult);
                recordStep(steps, "SA_CARRY", "必杀乘区(跨回合/叠攻)", saCarryMult, null,
                        String.format("1 + (已叠攻 %s%% + 队友 %s%%) = %s",
                                fmt(totalStackPct), fmt(externalPct), fmt(saCarryMult)), current);
            }
            BigDecimal activeBasePct = req.getActiveSkillBaseMultiplierPct();
            if (activeBasePct == null || activeBasePct.compareTo(BigDecimal.ZERO) <= 0) {
                activeBasePct = DokkanCalcConstants.DEFAULT_ACTIVE_BASE_PCT;
            }
            BigDecimal activeExtraPct = nz(req.getActiveSkillExtraAtkPct());
            BigDecimal activePenaltyPct = nz(req.getActiveSkillSelfBuffPenaltyPct());
            BigDecimal activeMult = activeBasePct.add(activeExtraPct).add(nodePct).subtract(activePenaltyPct)
                    .divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
            current = current.multiply(activeMult);
            recordStep(steps, "ACTIVE_SKILL", "主动技倍率乘区", activeMult, null,
                    String.format("(%s%% + 额外 %s%% + %d级节点 %s%% - 惩罚 %s%%) = %s",
                            fmt(activeBasePct), fmt(activeExtraPct), nodes, fmt(nodePct), fmt(activePenaltyPct), fmt(activeMult)),
                    current);

            if (isNonZero(activeBuffPct)) {
                BigDecimal activeBuffMult = pctToMultiplier(activeBuffPct);
                current = current.multiply(activeBuffMult);
                recordStep(steps, "ACTIVE_BUFF", "主动群体Buff独立乘区", activeBuffMult, null,
                        String.format("1 + %s%% = %s", fmt(activeBuffPct), fmt(activeBuffMult)), current);
            }
            return new TurnMultiActionCalculator.ActionEvalResult(current, kiMult, activeMult);
        }

        BigDecimal basePct = saBaseOverride != null ? saBaseOverride : resolveSuperAttackBasePct(req);
        if (mode == CalcAttackModeEnum.GIANT) {
            BigDecimal saMult = basePct.add(nodePct).add(nz(curTempPct))
                    .divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
            current = current.multiply(saMult);
            recordStep(steps, "SA", "必杀乘区(巨大化)", saMult, null,
                    String.format("基础 %s%% + 临时 %s%% + %d级节点 %s%% = %s",
                            fmt(basePct), fmt(nz(curTempPct)), nodes, fmt(nodePct), fmt(saMult)), current);
            return new TurnMultiActionCalculator.ActionEvalResult(current, kiMult, saMult);
        }

        BigDecimal selfBuffPenaltyPct = nz(req.getSaSelfBuffPenaltyPct());
        BigDecimal totalTempPct = nz(priorTempPct).add(nz(curTempPct));
        BigDecimal saMult = basePct.add(nodePct).add(totalTempPct).add(totalStackPct).add(externalPct)
                .subtract(nz(stackPenaltyPct)).subtract(selfBuffPenaltyPct)
                .divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
        current = current.multiply(saMult);
        recordStep(steps, "SA", "必杀乘区", saMult, null,
                String.format("基础 %s%% + %d级节点 %s%% + 临时 %s%% + 叠攻 %s%% + 队友 %s%% - 惩罚(%s%%+%s%%) = %s",
                        fmt(basePct), nodes, fmt(nodePct), fmt(totalTempPct), fmt(totalStackPct),
                        fmt(externalPct), fmt(nz(stackPenaltyPct)), fmt(selfBuffPenaltyPct), fmt(saMult)),
                current);
        return new TurnMultiActionCalculator.ActionEvalResult(current, kiMult, saMult);
    }

    private BigDecimal resolveSuperAttackBasePct(PanelCalcRequest req) {
        if (req.getSaBaseMultiplierPct() != null) {
            if (req.getSaBaseMultiplierPct().compareTo(BigDecimal.ZERO) <= 0) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "必杀基础倍率必须大于 0");
            }
            return req.getSaBaseMultiplierPct();
        }
        if (StringUtils.isNotBlank(req.getSaDamageTier()) && req.getSaLevel() != null) {
            return DokkanMultiplierTable.getSuperAttackBaseMultiplierPct(
                    SuperAttackTierEnum.parse(req.getSaDamageTier()), req.getSaLevel());
        }
        throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR,
                "计算必杀面板时必须提供 saBaseMultiplierPct 或 (saDamageTier + saLevel)");
    }

    /* ==================== 2. 动前 / 动后防御精细拆分 ==================== */

    private DefenseBreakdownVO calculateDefenseBreakdown(PanelCalcRequest req,
                                                         CalcAttackModeEnum attackMode,
                                                         ResolvedCardStatsVO resolvedCard) {
        boolean cannotAttack = Boolean.TRUE.equals(resolvedCard.getCannotAttack());
        TurnMultiActionConfig cfg = req.getTurnConfig();
        boolean multiActionOn = !cannotAttack && TurnMultiActionCalculator.shouldComputeTurnSummary(req, attackMode);
        boolean activeInMaxOnly = !cannotAttack && cfg != null && Boolean.TRUE.equals(cfg.getIncludeActiveSkillInMaxTurn());
        int[] superCounts = cannotAttack ? new int[]{0, 0} : TurnMultiActionCalculator.resolveSuperCounts(req, attackMode);
        int guaranteedSupers = superCounts[0];
        int maxSupers = superCounts[1];

        BigDecimal preExistingSaDefPct = sumPcts(req.getPreActionSaDefBoostPcts());
        BigDecimal legacySaDefPct = sumPcts(req.getSaDefBoostPcts());

        BigDecimal guaranteedTurnSaDefPct;
        BigDecimal maxTurnSaDefPct;
        if (cannotAttack) {
            guaranteedTurnSaDefPct = BigDecimal.ZERO;
            maxTurnSaDefPct = BigDecimal.ZERO;
        } else if (cfg != null && (cfg.getPrimarySaDefRaisePct() != null || cfg.getFollowUpSaDefRaisePct() != null)) {
            BigDecimal primaryRaise = cfg.getPrimarySaDefRaisePct() != null ? cfg.getPrimarySaDefRaisePct() : legacySaDefPct;
            BigDecimal followRaise = cfg.getFollowUpSaDefRaisePct() != null ? cfg.getFollowUpSaDefRaisePct() : primaryRaise;
            boolean primaryIsSuper = attackMode == CalcAttackModeEnum.SUPER;
            int guaranteedFollows = Math.max(0, guaranteedSupers - (primaryIsSuper ? 1 : 0));
            int maxFollows = Math.max(0, maxSupers - (primaryIsSuper ? 1 : 0));
            guaranteedTurnSaDefPct = (primaryIsSuper ? primaryRaise : BigDecimal.ZERO)
                    .add(followRaise.multiply(BigDecimal.valueOf(guaranteedFollows)));
            maxTurnSaDefPct = (primaryIsSuper ? primaryRaise : BigDecimal.ZERO)
                    .add(followRaise.multiply(BigDecimal.valueOf(maxFollows)));
        } else if (multiActionOn && isNonZero(legacySaDefPct)) {
            guaranteedTurnSaDefPct = legacySaDefPct.multiply(BigDecimal.valueOf(Math.max(1, guaranteedSupers)));
            maxTurnSaDefPct = legacySaDefPct.multiply(BigDecimal.valueOf(Math.max(1, maxSupers)));
        } else {
            guaranteedTurnSaDefPct = legacySaDefPct;
            maxTurnSaDefPct = legacySaDefPct;
        }

        PanelSideResultVO preAction = calculateDefenseVariant(
                req, resolvedCard, false, false, preExistingSaDefPct, !activeInMaxOnly);
        PanelSideResultVO preActionOnHit = calculateDefenseVariant(
                req, resolvedCard, true, false, preExistingSaDefPct, !activeInMaxOnly);
        PanelSideResultVO postGuaranteed = calculateDefenseVariant(
                req, resolvedCard, true, !cannotAttack, preExistingSaDefPct.add(guaranteedTurnSaDefPct), !activeInMaxOnly);
        PanelSideResultVO postMax = calculateDefenseVariant(
                req, resolvedCard, true, !cannotAttack, preExistingSaDefPct.add(maxTurnSaDefPct), true);

        return DefenseBreakdownVO.builder()
                .preAction(preAction)
                .preActionOnHit(preActionOnHit)
                .postActionGuaranteed(postGuaranteed)
                .postActionMax(postMax)
                .guaranteedSuperCount(guaranteedSupers)
                .maxSuperCount(maxSupers)
                .build();
    }

    private PanelSideResultVO calculateDefenseVariant(PanelCalcRequest req,
                                                      ResolvedCardStatsVO resolvedCard,
                                                      boolean includePreActionPost,
                                                      boolean includeWhenAttacking,
                                                      BigDecimal totalSaDefPct,
                                                      boolean includeActiveBuffDef) {
        Long baseDef = resolvedCard.getBaseDef();
        if (baseDef == null || baseDef <= 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "防御白值必须大于 0（可传 baseDef、maxLvDef 或 cardId）");
        }

        BigDecimal postDefPct = BigDecimal.ZERO;
        BigDecimal postDefFlat = BigDecimal.ZERO;
        if (includePreActionPost) {
            postDefPct = postDefPct.add(sumPcts(req.getPreActionPostDefPcts()));
            postDefFlat = postDefFlat.add(nz(req.getPreActionPostDefFlat()));
        }
        if (includeWhenAttacking) {
            postDefPct = postDefPct.add(sumPcts(req.getWhenAttackingDefPcts()));
            postDefFlat = postDefFlat.add(nz(req.getWhenAttackingDefFlat()));
        }

        boolean hasFlatBonus = isNonZero(req.getLeaderDefFlat())
                || isNonZero(req.getStartOfTurnDefFlat())
                || isNonZero(req.getItemDefFlat())
                || isNonZero(postDefFlat);

        List<CalcStepVO> steps = new ArrayList<>();
        BigDecimal current = BigDecimal.valueOf(baseDef);
        recordStep(steps, "BASE", "防御白值", null, null, "基础白值（含潜力与技能珠）= " + baseDef, current);

        // 2. 队长技
        BigDecimal leaderPct = nz(req.getLeaderDefPct()).add(nz(req.getFriendLeaderDefPct()));
        BigDecimal leaderMult = pctToMultiplier(leaderPct);
        BigDecimal leaderFlat = nz(req.getLeaderDefFlat());
        current = applyMultiplierAndFlat(current, leaderMult, leaderFlat);
        recordStep(steps, "LEADER", "队长技乘区", leaderMult, leaderFlat,
                appendFlatDetail(String.format("1 + (%s%% + %s%%) = %s",
                        fmt(nz(req.getLeaderDefPct())), fmt(nz(req.getFriendLeaderDefPct())), fmt(leaderMult)), leaderFlat),
                current);

        // 3. 前置被动（含仅行动前生效的 DEF 加成；行动后自动剔除）
        BigDecimal sotListPct = sumPcts(req.getStartOfTurnDefPcts());
        BigDecimal preOnlyPct = includeWhenAttacking ? BigDecimal.ZERO : sumPcts(req.getPreActionOnlyDefPcts());
        BigDecimal hpPct = computeHpScalingPct(req.getHpScalingDef(), "前置防御 HP 浮动被动");
        BigDecimal sotTotalPct = sotListPct.add(preOnlyPct).add(hpPct);
        BigDecimal sotMult = pctToMultiplier(sotTotalPct);
        BigDecimal sotFlat = nz(req.getStartOfTurnDefFlat());
        current = applyMultiplierAndFlat(current, sotMult, sotFlat);
        String sotDetail = buildDefenseSotDetail(sotListPct, preOnlyPct, hpPct, sotMult);
        recordStep(steps, "START_OF_TURN", "前置被动乘区", sotMult, sotFlat, appendFlatDetail(sotDetail, sotFlat), current);

        // 4. 道具乘区
        BigDecimal itemPct = sumPcts(req.getItemDefPcts());
        BigDecimal itemFlat = nz(req.getItemDefFlat());
        if (isNonZero(itemPct) || isNonZero(itemFlat)) {
            BigDecimal itemMult = pctToMultiplier(itemPct);
            current = applyMultiplierAndFlat(current, itemMult, itemFlat);
            recordStep(steps, "ITEM", "道具乘区", itemMult, itemFlat,
                    appendFlatDetail(String.format("1 + %s%% = %s", fmt(itemPct), fmt(itemMult)), itemFlat), current);
        }

        // 5. 链接乘区
        BigDecimal linkPct = sumPcts(req.getLinkDefPcts());
        if (isNonZero(linkPct)) {
            BigDecimal linkMult = pctToMultiplier(linkPct);
            current = current.multiply(linkMult);
            recordStep(steps, "LINK", "链接乘区", linkMult, null,
                    String.format("1 + %s%% = %s", fmt(linkPct), fmt(linkMult)), current);
        }

        // 6. 主动技乘区
        BigDecimal activeDefPct = includeActiveBuffDef ? sumPcts(req.getActiveBuffDefPcts()) : BigDecimal.ZERO;
        if (isNonZero(activeDefPct)) {
            BigDecimal activeMult = pctToMultiplier(activeDefPct);
            current = current.multiply(activeMult);
            recordStep(steps, "ACTIVE", "主动技乘区", activeMult, null,
                    String.format("1 + %s%% = %s", fmt(activeDefPct), fmt(activeMult)), current);
        }

        // 7. 领域乘区
        if (isNonZero(req.getDomainDefPct())) {
            BigDecimal domainMult = pctToMultiplier(req.getDomainDefPct());
            current = current.multiply(domainMult);
            recordStep(steps, "DOMAIN", "领域乘区", domainMult, null,
                    String.format("1 + %s%% = %s", fmt(req.getDomainDefPct()), fmt(domainMult)), current);
        }

        // 8. 后置被动乘区
        if (isNonZero(postDefPct) || isNonZero(postDefFlat)) {
            BigDecimal whenMult = pctToMultiplier(postDefPct);
            current = applyMultiplierAndFlat(current, whenMult, postDefFlat);
            String stepLabel = includeWhenAttacking ? "后置被动乘区(动后)" : "后置被动乘区(受击时)";
            recordStep(steps, "WHEN_ATTACKING", stepLabel, whenMult, postDefFlat,
                    appendFlatDetail(String.format("1 + %s%% = %s", fmt(postDefPct), fmt(whenMult)), postDefFlat), current);
        }

        // 9. 必杀防御乘区（防御叠加无惩罚，敌方必杀降防在此乘区扣减）
        BigDecimal saDefPct = nz(totalSaDefPct);
        BigDecimal enemyDefDownPct = nz(req.getEnemyDefDownPct());
        if (isNonZero(saDefPct) || isNonZero(enemyDefDownPct)) {
            BigDecimal saDefMult = nonNegative(BigDecimal.ONE.add(
                    saDefPct.subtract(enemyDefDownPct).divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP)));
            current = current.multiply(saDefMult);
            String detail = isNonZero(enemyDefDownPct)
                    ? String.format("1 + 必杀防提升 %s%% - 敌方降防 %s%% = %s", fmt(saDefPct), fmt(enemyDefDownPct), fmt(saDefMult))
                    : String.format("1 + %s%% = %s", fmt(saDefPct), fmt(saDefMult));
            recordStep(steps, "SA_DEF", "必杀防御乘区", saDefMult, null, detail, current);
        }

        Long preCritDefense = null;
        BigDecimal critIgnorePct = nz(req.getEnemyCritDefIgnorePct());
        if (isNonZero(critIgnorePct)) {
            preCritDefense = floorLong(current);
            BigDecimal remainRatio = nonNegative(BigDecimal.ONE.subtract(
                    critIgnorePct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP)));
            current = current.multiply(remainRatio);
            recordStep(steps, "ENEMY_CRIT_DEF", "敌方暴击扣除防御", remainRatio, null,
                    String.format("暴击直接扣除总防御 %s%%，保留比例 = %s", fmt(critIgnorePct), fmt(remainRatio)), current);
        }

        return PanelSideResultVO.builder()
                .finalValue(floorLong(current))
                .exactValue(current.setScale(DokkanCalcConstants.DISPLAY_SCALE, RoundingMode.HALF_UP))
                .preCritDefense(preCritDefense)
                .usedStepOrder(hasFlatBonus)
                .steps(steps)
                .build();
    }

    /* ==================== 3. 可选 cardId 查库补全与基础辅助 ==================== */

    private ResolvedCardStatsVO resolveCardStats(PanelCalcRequest req) {
        CardPO card = null;
        CardStatePO chosenState = null;
        long dbPotentialAtk = 0L;
        long dbPotentialDef = 0L;
        int potentialPct = req.getPotentialPercent() == null ? DokkanCalcConstants.DEFAULT_POTENTIAL_PERCENT : req.getPotentialPercent();

        if (req.getCardId() != null) {
            if (dokkanCardRepository == null || cardStateRepository == null) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "当前环境未初始化卡片仓储，无法按 cardId 补全");
            }
            card = dokkanCardRepository.queryByCardId(req.getCardId());
            if (card == null) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_CARD_NOT_FOUND, "未找到卡片 ID：" + req.getCardId());
            }
            List<CardStatePO> states = cardStateRepository.queryByCardIds(List.of(req.getCardId()));
            chosenState = pickCardState(states, req.getStateKey());
            if (potentialPct > 0 && StringUtils.isNotBlank(card.getPotential())) {
                long[] bonus = extractPotentialBonus(card.getPotential(), potentialPct);
                dbPotentialAtk = bonus[0];
                dbPotentialDef = bonus[1];
            }
        }

        long skillOrbAtk = req.getSkillOrbAtk() == null ? 0L : req.getSkillOrbAtk();
        long skillOrbDef = req.getSkillOrbDef() == null ? 0L : req.getSkillOrbDef();

        Long finalBaseAtk = resolveBaseStat(
                req.getBaseAtk(), req.getMaxLvAtk(), req.getLv1Atk(), Boolean.TRUE.equals(req.getUrEza()),
                req.getPotentialAtk() != null ? req.getPotentialAtk() : dbPotentialAtk,
                skillOrbAtk, chosenState == null ? null : chosenState.getAtkValue());

        Long finalBaseDef = resolveBaseStat(
                req.getBaseDef(), req.getMaxLvDef(), req.getLv1Def(), Boolean.TRUE.equals(req.getUrEza()),
                req.getPotentialDef() != null ? req.getPotentialDef() : dbPotentialDef,
                skillOrbDef, chosenState == null ? null : chosenState.getDefValue());

        String resolvedPropType = StringUtils.isNotBlank(req.getPropType())
                ? req.getPropType() : resolveCardPropDisplay(card);
        Boolean resolvedIsLr = req.getIsLr() != null
                ? req.getIsLr()
                : (card != null && Objects.equals(card.getRarity(), CardRarityEnum.LR.getRarity()));

        boolean cannotAttack = isPassiveCannotAttack(chosenState == null ? null : chosenState.getPassiveSkillDesc());
        if (req.getCardId() != null) {
            applyResolvedSuperDefaults(req, chosenState, Boolean.TRUE.equals(resolvedIsLr));
        }

        return ResolvedCardStatsVO.builder()
                .cardId(card == null ? req.getCardId() : card.getCardId())
                .cardName(card == null ? null : card.getCardName())
                .stateKey(chosenState == null ? req.getStateKey() : chosenState.getStateKey())
                .potentialPercent(card == null ? null : potentialPct)
                .propType(resolvedPropType)
                .rarity(card == null ? null : card.getRarity())
                .isLr(resolvedIsLr)
                .baseAtk(finalBaseAtk)
                .baseDef(finalBaseDef)
                .cannotAttack(cannotAttack)
                .build();
    }

    /**
     * 按 cardId 自动解析当前觉醒状态的 18 气/12 气必杀倍率、1~2 回合临时加攻防与永久/多回合叠攻防默认值（不覆盖调用方显式传参）。
     **/
    private void applyResolvedSuperDefaults(PanelCalcRequest req, CardStatePO chosenState, boolean isLr) {
        if (cardSkillRepository == null || req.getCardId() == null) {
            return;
        }
        List<CardSkillPO> allSkills = cardSkillRepository.queryByCardIds(List.of(req.getCardId()));
        if (allSkills == null || allSkills.isEmpty()) {
            return;
        }
        String targetState = chosenState != null && StringUtils.isNotBlank(chosenState.getStateKey())
                ? chosenState.getStateKey() : CardStateEnum.BASE.getKey();
        List<CardSkillPO> superSkills = allSkills.stream()
                .filter(s -> "super".equalsIgnoreCase(s.getSkillType()))
                .filter(s -> targetState.equalsIgnoreCase(s.getStateKey()))
                .toList();
        if (superSkills.isEmpty()) {
            superSkills = allSkills.stream()
                    .filter(s -> "super".equalsIgnoreCase(s.getSkillType()))
                    .filter(s -> CardStateEnum.BASE.getKey().equalsIgnoreCase(s.getStateKey()))
                    .toList();
        }
        if (superSkills.isEmpty()) {
            return;
        }
        int defaultSaMax = isLr
                ? (CardStateEnum.BASE.getKey().equalsIgnoreCase(targetState) ? 20 : 25)
                : (CardStateEnum.BASE.getKey().equalsIgnoreCase(targetState) ? 10 : 15);
        int saLvMax = chosenState != null && chosenState.getSaLvMax() != null ? chosenState.getSaLvMax() : defaultSaMax;
        CardSuperAttackParser.CardSuperProfile profile = CardSuperAttackParser.parse(superSkills, isLr, saLvMax);
        if (profile == null) {
            return;
        }

        CardSuperAttackParser.ParsedSuperAttack primary = profile.primarySuper();
        CardSuperAttackParser.ParsedSuperAttack followUp = profile.followUpSuper();
        if (req.getSaBaseMultiplierPct() == null && StringUtils.isBlank(req.getSaDamageTier())) {
            req.setSaBaseMultiplierPct(primary.baseMultiplierPct());
        }
        if (req.getSaTempAtkPct() == null) {
            req.setSaTempAtkPct(primary.tempAtkPct());
        }
        if (req.getSaStackAtkPerTurnPct() == null && isNonZero(primary.stackAtkPct())) {
            req.setSaStackAtkPerTurnPct(primary.stackAtkPct());
        }
        BigDecimal primaryDefRaise = primary.defRaisePerSuperPct();
        if (req.getSaDefBoostPcts() == null && isNonZero(primaryDefRaise)) {
            req.setSaDefBoostPcts(List.of(primaryDefRaise));
        }
        int stackCount = req.getSaStackCount() == null ? 0 : Math.max(0, req.getSaStackCount());
        if (req.getPreActionSaDefBoostPcts() == null && isNonZero(primary.stackDefPct()) && stackCount > 1) {
            BigDecimal priorDefStack = primary.stackDefPct().multiply(BigDecimal.valueOf(stackCount - 1L));
            req.setPreActionSaDefBoostPcts(List.of(priorDefStack));
        }

        TurnMultiActionConfig cfg = req.getTurnConfig();
        if (cfg == null) {
            return;
        }
        if (cfg.getPrimarySaDefRaisePct() == null && isNonZero(primaryDefRaise)) {
            cfg.setPrimarySaDefRaisePct(primaryDefRaise);
        }
        if (followUp != null) {
            if (cfg.getFollowUpSaBaseMultiplierPct() == null && StringUtils.isBlank(cfg.getFollowUpSaDamageTier())) {
                cfg.setFollowUpSaBaseMultiplierPct(followUp.baseMultiplierPct());
            }
            if (cfg.getFollowUpSaTempAtkPct() == null) {
                cfg.setFollowUpSaTempAtkPct(followUp.tempAtkPct());
            }
            if (cfg.getFollowUpSaStackAtkPct() == null && isNonZero(followUp.stackAtkPct())) {
                cfg.setFollowUpSaStackAtkPct(followUp.stackAtkPct());
            }
            BigDecimal followDefRaise = followUp.defRaisePerSuperPct();
            if (cfg.getFollowUpSaDefRaisePct() == null && isNonZero(followDefRaise)) {
                cfg.setFollowUpSaDefRaisePct(followDefRaise);
            }
        }
    }

    /**
     * 判断被动文本中是否包含角色自身「无法攻击」的限制（排除作用于敌方的无法攻击描述）。
     **/
    static boolean isPassiveCannotAttack(String passiveSkillDesc) {
        if (StringUtils.isBlank(passiveSkillDesc)) {
            return false;
        }
        String cleaned = passiveSkillDesc.replaceAll("\\{[^}]+}", "");
        for (String clause : cleaned.split("[\\r\\n，,。；;、]+")) {
            String trimmed = clause.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (CANNOT_ATTACK_CLAUSE_PATTERN.matcher(trimmed).find()
                    && !ENEMY_TARGET_PATTERN.matcher(trimmed).find()) {
                return true;
            }
        }
        return false;
    }

    private Long resolveBaseStat(Long directBase,
                                 Long manualMaxLv,
                                 Long manualLv1,
                                 boolean urEza,
                                 long potentialBonus,
                                 long skillOrbBonus,
                                 Long dbStateMaxLv) {
        if (directBase != null) {
            return directBase;
        }
        Long maxLv = manualMaxLv != null ? manualMaxLv : dbStateMaxLv;
        if (maxLv == null) {
            return null;
        }
        long ezaGrowth = 0L;
        if (urEza && manualLv1 != null) {
            ezaGrowth = floorLong(BigDecimal.valueOf(maxLv - manualLv1).multiply(DokkanCalcConstants.UR_EZA_GROWTH_FACTOR));
        }
        return maxLv + potentialBonus + skillOrbBonus + ezaGrowth;
    }

    private String resolvePlayerPropType(DamageCalcRequest request) {
        if (StringUtils.isNotBlank(request.getPlayerPropType())) {
            return request.getPlayerPropType();
        }
        if (request.getCardId() != null) {
            if (dokkanCardRepository == null) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "当前环境未初始化卡片仓储，无法按 cardId 补全属性");
            }
            CardPO card = dokkanCardRepository.queryByCardId(request.getCardId());
            if (card == null) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_CARD_NOT_FOUND, "未找到卡片 ID：" + request.getCardId());
            }
            return resolveCardPropDisplay(card);
        }
        throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "我方属性(playerPropType)与 cardId 不能同时为空");
    }

    private String resolveCardPropDisplay(CardPO card) {
        if (card == null) {
            return null;
        }
        if (StringUtils.isNotBlank(card.getPropType())) {
            return card.getPropType();
        }
        if (card.getElement() != null) {
            CardPropTypeEnum propEnum = CardPropTypeEnum.getCardPropEnumByType(card.getElement());
            if (propEnum != null) {
                return propEnum.getDescription();
            }
        }
        return null;
    }

    private CardStatePO pickCardState(List<CardStatePO> states, String requestedKey) {
        if (states == null || states.isEmpty()) {
            return null;
        }
        if (StringUtils.isNotBlank(requestedKey)) {
            for (CardStatePO state : states) {
                if (requestedKey.equalsIgnoreCase(state.getStateKey())) {
                    return state;
                }
            }
        }
        for (String preferred : List.of(CardStateEnum.SEZA.getKey(), CardStateEnum.EZA.getKey(), CardStateEnum.BASE.getKey())) {
            for (CardStatePO state : states) {
                if (preferred.equalsIgnoreCase(state.getStateKey())) {
                    return state;
                }
            }
        }
        return states.stream().max(Comparator.comparingInt(s -> s.getStep() == null ? 0 : s.getStep())).orElse(states.get(0));
    }

    private long[] extractPotentialBonus(String potentialJson, int targetPercentage) {
        List<Map<String, Object>> rows = JsonUtils.json2ListMap(potentialJson, String.class, Object.class);
        if (rows == null || rows.isEmpty()) {
            return new long[]{0L, 0L};
        }
        for (Map<String, Object> row : rows) {
            Object pctObj = row.get(CardSyncConstants.POTENTIAL_PERCENTAGE_FIELD);
            if (pctObj instanceof Number num && num.intValue() == targetPercentage) {
                long atk = row.get(DokkanCalcConstants.POTENTIAL_ATK_KEY) instanceof Number n ? n.longValue() : 0L;
                long def = row.get(DokkanCalcConstants.POTENTIAL_DEF_KEY) instanceof Number n ? n.longValue() : 0L;
                return new long[]{atk, def};
            }
        }
        return new long[]{0L, 0L};
    }

    private String buildDefenseSotDetail(BigDecimal sotListPct, BigDecimal preOnlyPct, BigDecimal hpPct, BigDecimal sotMult) {
        if (!isNonZero(preOnlyPct) && !isNonZero(hpPct)) {
            return String.format("1 + %s%% = %s", fmt(sotListPct), fmt(sotMult));
        }
        StringBuilder parts = new StringBuilder();
        parts.append(fmt(sotListPct)).append("%");
        if (isNonZero(preOnlyPct)) {
            parts.append(" + 仅动前 ").append(fmt(preOnlyPct)).append("%");
        }
        if (isNonZero(hpPct)) {
            parts.append(" + HP浮动 ").append(fmt(hpPct)).append("%");
        }
        return String.format("1 + (%s) = %s", parts, fmt(sotMult));
    }

    private DamageCalcModeEnum resolveDamageMode(DamageCalcRequest request) {
        if (StringUtils.isNotBlank(request.getMode())) {
            DamageCalcModeEnum parsed = DamageCalcModeEnum.parse(request.getMode());
            if (parsed == null) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "不支持的结算模式：" + request.getMode());
            }
            return parsed;
        }
        boolean hasDealt = request.getDealt() != null;
        boolean hasTaken = request.getTaken() != null || request.getPreActionTaken() != null;
        if (hasDealt && hasTaken) {
            return DamageCalcModeEnum.BOTH;
        }
        if (hasDealt) {
            return DamageCalcModeEnum.DEALT;
        }
        if (hasTaken) {
            return DamageCalcModeEnum.TAKEN;
        }
        throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "dealt 与 taken 不能同时为空");
    }

    private BigDecimal computeHpScalingPct(HpScalingParam param, String label) {
        if (param == null || param.getMaxPct() == null) {
            return BigDecimal.ZERO;
        }
        if (param.getCurrentHp() == null || param.getMaxHp() == null || param.getMaxHp().compareTo(BigDecimal.ZERO) <= 0) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, label + "必须提供有效的 currentHp 与 maxHp");
        }
        BigDecimal ratio = clampRate(param.getCurrentHp().divide(param.getMaxHp(), DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP));
        BigDecimal factor = Boolean.FALSE.equals(param.getHighHpStronger()) ? BigDecimal.ONE.subtract(ratio) : ratio;
        BigDecimal minPct = nz(param.getMinPct());
        return minPct.add(factor.multiply(param.getMaxPct().subtract(minPct)));
    }
}
