package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.domain.response.calc.TurnActionItemVO;
import com.hb.dokkan.common.domain.response.calc.TurnScenarioSummaryVO;
import com.hb.dokkan.common.enums.calc.CalcAttackModeEnum;
import com.hb.dokkan.service.calc.AttackPanelCalculator.Action;
import com.hb.dokkan.service.calc.AttackPanelCalculator.Bonus;
import com.hb.dokkan.service.calc.AttackPanelCalculator.Evaluation;
import com.hb.dokkan.service.calc.TurnMultiActionCalculator.Slot;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import static com.hb.dokkan.service.calc.CalcMathHelper.*;
import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.ZERO;

/**
 * @Description 单个回合场景的动作模板。临时加攻、叠攻、动作序号均只在本场景累积。
 * @Author stargazer
 * @Date 2026/12/16
 */
final class TurnScenarioCalculator {
    /** 同一追击槽在不同场景下的必杀和普攻贡献。 */
    private record Weights(BigDecimal supers, BigDecimal normals) {
    }

    /** 只有期望场景允许同一追击槽位拆为两条概率分支。 */
    enum Scenario {
        GUARANTEED, EXPECTED, MAX;

        /** 保底只取必定发动的追击，极限优先可发动的必杀。 */
        Weights weights(Slot slot) {
            BigDecimal trigger = slot.trigger();
            BigDecimal superRate = slot.superRate();
            boolean possible = isPositive(trigger);
            int certain = trigger.compareTo(ONE);
            if (!possible || (this == GUARANTEED && certain < 0)) {
                Weights skipped = new Weights(ZERO, ZERO);
                return skipped;
            }
            if (this == EXPECTED) {
                BigDecimal normalRate = ONE.subtract(superRate);
                BigDecimal supers = trigger.multiply(superRate);
                BigDecimal normals = trigger.multiply(normalRate);
                Weights expected = new Weights(supers, normals);
                return expected;
            }
            int guaranteed = superRate.compareTo(ONE);
            boolean canSuper = isPositive(superRate);
            boolean useSuper = this == MAX ? canSuper : guaranteed >= 0;
            Weights fixed = new Weights(useSuper ? ONE : ZERO, useSuper ? ZERO : ONE);
            return fixed;
        }
    }

    /** 对外动作编码，主动技从序号零开始。 */
    private enum Type { ACTIVE, PRIMARY_SUPER, PRIMARY_NORMAL, PASSIVE_SUPER, PASSIVE_NORMAL, POTENTIAL_SUPER, POTENTIAL_NORMAL, NORMAL_COUNTER }

    /** 展示信息与计算权重分开传递。 */
    private record Label(Type type, String title, String note) {
    }

    private final TurnMultiActionCalculator plan;
    private final AttackPanelCalculator attack;
    private final Scenario scenario;
    private final boolean activeBuff;
    private final boolean counterOnly;
    private final List<TurnActionItemVO> actions = new ArrayList<>();
    private int order = 1;
    private BigDecimal temp;
    private BigDecimal stack;
    private BigDecimal superCount = ZERO;
    private long counterDisplay;
    private long counterEffective;

    /** 每个场景从同一份回合前叠攻开始，纯反击还继承请求中的临时加攻。 */
    TurnScenarioCalculator(TurnMultiActionCalculator plan, AttackPanelCalculator attack, Scenario scenario) {
        this.plan = plan;
        this.attack = attack;
        this.scenario = scenario;
        activeBuff = scenario == Scenario.MAX || !plan.includeActive;
        counterOnly = plan.mode == CalcAttackModeEnum.COUNTER;
        stack = plan.priorStack;
        temp = ZERO;
        if (counterOnly) {
            Bonus primary = plan.primary;
            temp = primary.temp();
        }
    }

    /** 执行一次完整回合。反击消费所有前序增益，不触发新的追击分支。 */
    TurnScenarioSummaryVO calculate(Long postDefense) {
        if (scenario == Scenario.MAX && plan.includeActive) {
            appendActive();
        }
        if (!counterOnly) {
            appendPrimary();
            appendPassiveFollowUps();
            appendPotential();
        }
        if (plan.counters > 0) {
            appendCounters();
        }
        TurnScenarioSummaryVO summary = summarize(postDefense);
        return summary;
    }

    /** 返回保底场景反击的显示攻击。 */
    long counterDisplay() {
        return counterDisplay;
    }

    /** 返回保底场景单次乘算后反击攻击。 */
    long counterEffective() {
        return counterEffective;
    }

    /** 主动技在首动之前释放，仅吃回合前已有的叠攻。 */
    private void appendActive() {
        Bonus bonus = new Bonus(ZERO, stack, ZERO);
        Action action = new Action(CalcAttackModeEnum.ACTIVE, bonus, null, null);
        Evaluation evaluation = attack.evaluateTurn(action, false, activeBuff);
        String note = counterOnly ? "最高气力系数；释放后主动Buff作用于本回合反击" : "最高气力系数；吃回合前已有叠攻，释放后主动Buff作用于后续多动";
        Label label = new Label(Type.ACTIVE, "行动前 · 攻击型主动技", note);
        append(label, evaluation, ONE);
    }

    /** 首动普通攻击仍使用当次临时加成，只有首动必杀会向后续动作传递增益。 */
    private void appendPrimary() {
        boolean isSuper = plan.mode == CalcAttackModeEnum.SUPER;
        Bonus primary = plan.primary;
        BigDecimal currentTemp = primary.temp();
        BigDecimal totalStack = stack;
        BigDecimal penalty = ZERO;
        if (isSuper) {
            BigDecimal gain = primary.stack();
            totalStack = stack.add(gain);
            penalty = primary.penalty();
        }
        Bonus bonus = new Bonus(currentTemp, totalStack, penalty);
        Action action = new Action(plan.mode, bonus, null, null);
        Evaluation evaluation = attack.evaluateTurn(action, true, activeBuff);
        String note = switch (scenario) {
            case GUARANTEED -> isSuper ? "100% 常规首动" : "首动普通攻击";
            case EXPECTED -> "100% 常规首动";
            case MAX -> plan.includeActive ? "享受主动技Buff（如有）" : "首动攻击";
        };
        Type type = isSuper ? Type.PRIMARY_SUPER : Type.PRIMARY_NORMAL;
        Label label = new Label(type, isSuper ? "第 1 动 · 首动必杀" : "第 1 动 · 首动普攻", note);
        append(label, evaluation, ONE);
        if (isSuper) {
            accumulate(primary, ONE);
        }
    }

    /** 同一槽位的必杀和普攻都读取槽位开始时的叠层，计算完两支再累计。 */
    private void appendPassiveFollowUps() {
        int index = 0;
        for (Slot slot : plan.slots) {
            Weights weights = scenario.weights(slot);
            boolean withSuper = isPositive(weights.supers);
            boolean withNormal = isPositive(weights.normals);
            if (!withSuper && !withNormal) {
                continue;
            }
            index++;
            if (withSuper) {
                Label label = passiveLabel(index, true);
                Evaluation evaluation = evaluateSuper();
                append(label, evaluation, weights.supers);
            }
            if (withNormal) {
                Label label = passiveLabel(index, false);
                Evaluation evaluation = evaluateNormal();
                append(label, evaluation, weights.normals);
            }
            if (withSuper) {
                var follow = plan.followUp;
                Bonus bonus = follow.bonus();
                accumulate(bonus, weights.supers);
            }
        }
    }

    /** 期望潜力追击只计入必杀次数，不将概率分支的增益带入反击。 */
    private void appendPotential() {
        if (scenario == Scenario.GUARANTEED || !plan.hasPotential) {
            return;
        }
        var follow = plan.followUp;
        int ki = follow.ki();
        if (scenario == Scenario.MAX) {
            String title = String.format("第 %d 动 · 潜力追击必杀(%d气)", order, ki);
            String note = carryNote(ki);
            Label label = new Label(Type.POTENTIAL_SUPER, title, note);
            Evaluation evaluation = evaluateSuper();
            append(label, evaluation, ONE);
            Bonus bonus = follow.bonus();
            accumulate(bonus, ONE);
            return;
        }
        BigDecimal probability = plan.aaNormal;
        boolean possible = isPositive(probability);
        if (!possible) {
            return;
        }
        BigDecimal weight = probability.multiply(DokkanCalcConstants.HALF);
        BigDecimal pct = probability.multiply(DokkanCalcConstants.HUNDRED);
        BigDecimal shown = pct.setScale(DokkanCalcConstants.CHANCE_NOTE_SCALE, RoundingMode.HALF_UP);
        String note = String.format("潜力追击总触发率 %s%% 的 50%%", shown);
        String title = String.format("潜力追击 · 必杀(%d气)", ki);
        Label superLabel = new Label(Type.POTENTIAL_SUPER, title, note);
        Label normalLabel = new Label(Type.POTENTIAL_NORMAL, "潜力追击 · 普攻(维持当前气力)", note);
        Evaluation superAttack = evaluateSuper();
        Evaluation normal = evaluateNormal();
        append(superLabel, superAttack, weight);
        append(normalLabel, normal, weight);
        superCount = superCount.add(weight);
    }

    /** 反击共用一次未取整的普攻面板，各次贡献单独取整。 */
    private void appendCounters() {
        Evaluation normal = evaluateNormal();
        BigDecimal display = normal.attack();
        BigDecimal skill = normal.skillMultiplier();
        BigDecimal ki = normal.kiMultiplier();
        var tier = plan.tier;
        BigDecimal multiplier = tier.getMultiplier();
        BigDecimal exact = display.multiply(multiplier);
        BigDecimal adjusted = skill.multiply(multiplier);
        Evaluation counter = new Evaluation(exact, ki, adjusted);
        counterDisplay = floorLong(display);
        counterEffective = floorLong(exact);
        String description = tier.getDescription();
        String factor = fmt(multiplier);
        String note = String.format("单次显示 ATK %,d × %s反击 %sx（共 %d 次）", counterDisplay, description, factor, plan.counters);
        for (int i = 1; i <= plan.counters; i++) {
            String title = String.format("普攻反击 #%d（%s %sx）", i, description, factor);
            Label label = new Label(Type.NORMAL_COUNTER, title, note);
            append(label, counter, ONE);
        }
    }

    /** 追击必杀使用独立气力、倍率和当次增益。 */
    private Evaluation evaluateSuper() {
        var follow = plan.followUp;
        Bonus bonus = follow.bonus();
        BigDecimal extra = bonus.temp();
        BigDecimal gain = bonus.stack();
        BigDecimal penalty = bonus.penalty();
        BigDecimal totalTemp = temp.add(extra);
        BigDecimal totalStack = stack.add(gain);
        Bonus combined = new Bonus(totalTemp, totalStack, penalty);
        int ki = follow.ki();
        BigDecimal base = follow.base();
        Action action = new Action(CalcAttackModeEnum.SUPER, combined, ki, base);
        Evaluation evaluation = attack.evaluateTurn(action, false, activeBuff);
        return evaluation;
    }

    /** 追击普攻与反击均维持原气力，不再触发首动专属加攻。 */
    private Evaluation evaluateNormal() {
        Bonus bonus = new Bonus(temp, stack, ZERO);
        Action action = new Action(CalcAttackModeEnum.NORMAL, bonus, null, null);
        Evaluation evaluation = attack.evaluateTurn(action, false, activeBuff);
        return evaluation;
    }

    /** 仅必杀分支增加后续可继承的临时加攻和叠攻。 */
    private void accumulate(Bonus bonus, BigDecimal weight) {
        BigDecimal extra = bonus.temp();
        BigDecimal gain = bonus.stack();
        BigDecimal weightedTemp = extra.multiply(weight);
        BigDecimal weightedStack = gain.multiply(weight);
        temp = temp.add(weightedTemp);
        stack = stack.add(weightedStack);
        superCount = superCount.add(weight);
    }

    /** 动作标签中的序号按场景分别表示动作顺序或被动追击槽位。 */
    private Label passiveLabel(int index, boolean isSuper) {
        var follow = plan.followUp;
        int ki = follow.ki();
        String title = switch (scenario) {
            case GUARANTEED -> isSuper ? "第 " + order + " 动 · 必中被动追击必杀(" + ki + "气)" : "第 " + order + " 动 · 必中被动追击普攻(保底)";
            case EXPECTED -> isSuper ? "被动追击#" + index + " · 必杀(" + ki + "气)" : "被动追击#" + index + " · 普攻";
            case MAX -> isSuper ? "第 " + order + " 动 · 被动追击必杀(" + ki + "气)" : "第 " + order + " 动 · 被动追击普攻";
        };
        String note = carryNote(isSuper ? ki : null);
        Label label = new Label(isSuper ? Type.PASSIVE_SUPER : Type.PASSIVE_NORMAL, title, note);
        return label;
    }

    /** 动作说明保留累计加成原精度。 */
    private String carryNote(Integer ki) {
        String note = ki == null ? "追击普攻维持当前气力" : "追击必杀降至 " + ki + " 气";
        boolean hasTemp = isPositive(temp);
        boolean hasStack = isPositive(stack);
        if (hasTemp || hasStack) {
            note += "，承接前序累计 ";
        }
        if (hasTemp) {
            BigDecimal stripped = temp.stripTrailingZeros();
            String amount = stripped.toPlainString();
            note += "临时+" + amount + "%";
        }
        if (hasStack) {
            BigDecimal stripped = stack.stripTrailingZeros();
            String amount = stripped.toPlainString();
            note += (hasTemp ? " " : "") + "叠攻+" + amount + "%";
        }
        return note;
    }

    /** 用未取整面板分别计算原始、全克、暴击和期望贡献。 */
    private void append(Label label, Evaluation evaluation, BigDecimal weight) {
        Type type = label.type;
        boolean active = type == Type.ACTIVE;
        BigDecimal factor = active ? plan.activeFactor : plan.expectedFactor;
        BigDecimal raw = evaluation.attack();
        BigDecimal allTypes = raw.multiply(DokkanCalcConstants.ALL_TYPES_FACTOR);
        BigDecimal crit = raw.multiply(DokkanCalcConstants.CRIT_EFFECTIVE_FACTOR);
        BigDecimal expected = raw.multiply(factor);
        BigDecimal ki = evaluation.kiMultiplier();
        BigDecimal skill = evaluation.skillMultiplier();
        BigDecimal shownKi = displayMultiplier(ki);
        BigDecimal shownSkill = displayMultiplier(skill);
        BigDecimal probability = TurnMultiActionCalculator.percent(weight);
        String code = type.name();
        TurnActionItemVO item = new TurnActionItemVO();
        item.setOrder(active ? 0 : order++);
        item.setActionType(code);
        item.setLabel(label.title);
        item.setProbabilityPct(probability);
        item.setKiMultiplier(shownKi);
        item.setSaOrActiveMultiplier(shownSkill);
        item.setNote(label.note);
        long rawValue = floorLong(raw);
        long allValue = floorLong(allTypes);
        long critValue = floorLong(crit);
        long expectedValue = floorLong(expected);
        long weightedRaw = scaledFloor(raw, weight);
        long weightedAll = scaledFloor(allTypes, weight);
        long weightedCrit = scaledFloor(crit, weight);
        long weightedExpected = scaledFloor(expected, weight);
        item.setRawValue(rawValue);
        item.setEffectiveAllTypesValue(allValue);
        item.setCriticalValue(critValue);
        item.setExpectedEffectiveValue(expectedValue);
        item.setWeightedRawContribution(weightedRaw);
        item.setWeightedEffectiveAllTypesContribution(weightedAll);
        item.setWeightedCriticalContribution(weightedCrit);
        item.setWeightedExpectedEffectiveContribution(weightedExpected);
        actions.add(item);
    }

    /** 汇总已经逐动取整的贡献，避免先累加后取整的误差。 */
    private TurnScenarioSummaryVO summarize(Long defense) {
        long raw = 0;
        long all = 0;
        long crit = 0;
        long expected = 0;
        for (TurnActionItemVO item : actions) {
            long rawValue = item.getWeightedRawContribution();
            long allValue = item.getWeightedEffectiveAllTypesContribution();
            long critValue = item.getWeightedCriticalContribution();
            long expectedValue = item.getWeightedExpectedEffectiveContribution();
            raw += rawValue;
            all += allValue;
            crit += critValue;
            expected += expectedValue;
        }
        if (scenario == Scenario.EXPECTED && !counterOnly) {
            superCount = display(superCount);
        }
        String name = switch (scenario) {
            case GUARANTEED -> counterOnly ? "保底一回合（反击汇总）" : "保底一回合（非极限）";
            case EXPECTED -> counterOnly ? "通常期望一回合（反击汇总）" : "通常期望一回合（非极限 · APT）";
            case MAX -> "极限一回合（峰值上限）";
        };
        String description = description();
        TurnScenarioSummaryVO summary = new TurnScenarioSummaryVO();
        summary.setScenarioName(name);
        summary.setDescription(description);
        summary.setTotalRawAtk(raw);
        summary.setTotalEffectiveAllTypesAtk(all);
        summary.setTotalCriticalAtk(crit);
        summary.setTotalExpectedEffectiveAtk(expected);
        summary.setSuperAttackCount(superCount);
        summary.setPostActionDefense(defense);
        summary.setActions(actions);
        return summary;
    }

    /** 保持回合汇总的场景说明与前端展示一致。 */
    private String description() {
        var tier = plan.tier;
        BigDecimal multiplier = tier.getMultiplier();
        if (counterOnly) {
            String prefix = scenario == Scenario.MAX && plan.includeActive ? "攻击型主动技 + " : "";
            String factor = fmt(multiplier);
            return prefix + "反击实际面板（显示 ATK × " + factor + "x）× " + plan.counters + " 次";
        }
        String tierLabel = tier.getDescription();
        String counters = plan.counters + " 次普攻反击（" + tierLabel + " " + multiplier + "x）";
        String peak = plan.includeActive ? "攻击型主动技 + 首动 + 全部被动追击必杀 + 潜力追击必杀" : "首动 + 全部被动追击必杀 + 潜力追击必杀（未开启主动技）";
        return switch (scenario) {
            case GUARANTEED -> plan.counters > 0 ? "不含主动技、概率追击与潜力追击，含 " + counters : "不含主动技、概率追击与潜力追击，仅统计 100% 必中动作";
            case EXPECTED -> plan.counters > 0 ? "不含主动技，按追击/潜力/暴击率加权，含 " + counters : "不含主动技，按被动追击概率、潜力追击概率与暴击率加权期望";
            case MAX -> plan.counters > 0 ? peak + " + " + counters : peak;
        };
    }
}
