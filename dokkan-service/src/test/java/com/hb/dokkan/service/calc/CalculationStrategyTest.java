package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.DamageCalcRequest;
import com.hb.dokkan.common.domain.request.calc.DamageDealtInput;
import com.hb.dokkan.common.domain.request.calc.DamageTakenInput;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.domain.request.calc.PassiveFollowUpParam;
import com.hb.dokkan.common.domain.request.calc.TurnMultiActionConfig;
import com.hb.dokkan.common.domain.response.calc.CalcStepVO;
import com.hb.dokkan.common.domain.response.calc.DamageOutcomeVO;
import com.hb.dokkan.common.domain.response.calc.TurnActionItemVO;
import com.hb.dokkan.common.domain.response.calc.TurnScenarioSummaryVO;
import com.hb.dokkan.common.enums.calc.CalcAttackModeEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import org.junit.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

/**
 * @Description 固定各模式的乘区顺序、分支叠层和最低伤害边界。
 * @Author stargazer
 * @Date 2026/12/16
 */
public class CalculationStrategyTest {
    private final CardStatCalcService service = new CardStatCalcService(null, null);

    /** 同一份参数切换模式，主动增益位置和巨大化的排除项必须保持稳定。 */
    @Test
    public void attackModesKeepTheirStepOrder() {
        PanelCalcRequest request = new PanelCalcRequest();
        request.setCalcDef(false);
        request.setBaseAtk(1000L);
        BigDecimal base = BigDecimal.valueOf(500);
        BigDecimal flat = BigDecimal.valueOf(100);
        BigDecimal stack = BigDecimal.valueOf(30);
        BigDecimal party = BigDecimal.valueOf(50);
        var buffs = List.of(party);
        var boosts = List.of(BigDecimal.TEN);
        request.setSaBaseMultiplierPct(base);
        request.setActiveSkillBaseMultiplierPct(base);
        request.setWhenAttackingAtkFlat(flat);
        request.setSaStackAtkPerTurnPct(stack);
        request.setSaStackCount(2);
        request.setActiveBuffAtkPcts(buffs);
        request.setItemAtkPcts(boosts);
        request.setLinkAtkPcts(boosts);
        request.setDomainAtkPct(BigDecimal.TEN);

        assertAttack(request, CalcAttackModeEnum.SUPER, 16402, "BASE LEADER START_OF_TURN ITEM LINK ACTIVE_BUFF KI DOMAIN WHEN_ATTACKING SA");
        assertAttack(request, CalcAttackModeEnum.ACTIVE, 25158, "BASE LEADER START_OF_TURN ITEM LINK KI DOMAIN WHEN_ATTACKING SA_CARRY ACTIVE_SKILL ACTIVE_BUFF");
        assertAttack(request, CalcAttackModeEnum.GIANT, 8000, "BASE LEADER START_OF_TURN KI WHEN_ATTACKING SA");
    }

    /** 同一追击的两种结果不能相互污染，后一槽位才继承前一槽位的期望增益。 */
    @Test
    public void followUpBranchesShareOnlyPriorStacks() {
        PanelCalcRequest request = new PanelCalcRequest();
        request.setAttackMode("NORMAL");
        request.setCalcDef(false);
        request.setBaseAtk(1000L);
        TurnMultiActionConfig turn = new TurnMultiActionConfig();
        PassiveFollowUpParam slot = new PassiveFollowUpParam();
        BigDecimal chance = BigDecimal.valueOf(50);
        slot.setSuperChancePct(chance);
        slot.setCount(2);
        var slots = List.of(slot);
        turn.setPassiveFollowUps(slots);
        turn.setNormalCounterCount(1);
        BigDecimal base = BigDecimal.valueOf(400);
        BigDecimal extra = BigDecimal.valueOf(20);
        turn.setFollowUpSaBaseMultiplierPct(base);
        turn.setFollowUpSaTempAtkPct(extra);
        request.setTurnConfig(turn);

        var panel = service.calculatePanel(request);
        var summary = panel.getTurnSummary();
        var low = summary.getGuaranteedTurn();
        var average = summary.getExpectedTurn();
        var high = summary.getMaxTurn();
        var guaranteed = List.of(1500L, 1500L, 1500L, 4500L);
        var expected = List.of(1500L, 6300L, 1500L, 6450L, 1650L, 5400L);
        var maximum = List.of(1500L, 6300L, 6600L, 6300L);
        assertActions(low, guaranteed);
        assertActions(average, expected);
        assertActions(high, maximum);
    }

    /** 同时跨过最低伤害阈值时按档位替换，反击次数在单次取整后才乘入。 */
    @Test
    public void damageFloorIsAppliedPerRollBeforeCounterCount() {
        DamageCalcRequest request = sameTypeRequest();
        DamageDealtInput dealt = new DamageDealtInput();
        BigDecimal attack = BigDecimal.valueOf(49);
        BigDecimal counter = BigDecimal.valueOf(3);
        dealt.setPlayerAttackPanel(attack);
        dealt.setCounterMultiplier(counter);
        dealt.setCounterCount(3);
        request.setDealt(dealt);
        DamageTakenInput taken = new DamageTakenInput();
        BigDecimal enemy = BigDecimal.valueOf(149);
        taken.setEnemyAttackPanel(enemy);
        taken.setPlayerDefensePanel(BigDecimal.ZERO);
        request.setTaken(taken);

        var result = service.calculateDamage(request);
        String mode = result.getMode();
        var outgoing = result.getDealtResult();
        var incoming = result.getTakenResult();
        assertEquals("BOTH", mode);
        assertDamage(outgoing, 288, 360, 453);
        assertDamage(incoming, 9, 151, 153);
        var steps = outgoing.getSteps();
        String order = stepOrder(steps);
        assertEquals("DR TYPE DEF_GUARD RANDOM COUNTER_TOTAL", order);
    }

    /** 动前双攻击在同一请求对象上重复调用时不遗留攻击类型，旧版动前字段仍返回必杀结果。 */
    @Test
    public void bossPairKeepsInputAndLegacyResult() {
        DamageCalcRequest request = sameTypeRequest();
        DamageTakenInput before = new DamageTakenInput();
        before.setBossPreActionPair(true);
        before.setEnemyAttackType("NORMAL");
        before.setPlayerDefensePanel(BigDecimal.ZERO);
        BigDecimal normal = BigDecimal.valueOf(1000);
        BigDecimal special = BigDecimal.valueOf(3000);
        before.setEnemyBaseNormalAtk(normal);
        before.setEnemyBaseSuperAtk(special);
        request.setPreActionTaken(before);

        var first = service.calculateDamage(request);
        var second = service.calculateDamage(request);
        String type = before.getEnemyAttackType();
        boolean pair = before.getBossPreActionPair();
        var bossSuper = first.getBossSuperResult();
        var bossNormal = first.getBossNormalResult();
        var legacy = first.getPreActionTakenResult();
        long normalPanel = bossNormal.getResolvedEnemyAttackPanel();
        long superPanel = bossSuper.getResolvedEnemyAttackPanel();
        assertEquals("NORMAL", type);
        assertTrue(pair);
        assertEquals(first, second);
        assertSame(bossSuper, legacy);
        assertEquals(1000L, normalPanel);
        assertEquals(3000L, superPanel);
    }

    /** 显式单向模式只校验被选中的一侧，切换双向时恢复原业务异常。 */
    @Test
    public void explicitModeValidatesOnlySelectedDirection() {
        DamageCalcRequest request = sameTypeRequest();
        DamageDealtInput dealt = new DamageDealtInput();
        dealt.setPlayerAttackPanel(BigDecimal.TEN);
        DamageTakenInput incomplete = new DamageTakenInput();
        request.setDealt(dealt);
        request.setPreActionTaken(incomplete);
        request.setMode("DEALT");
        var response = service.calculateDamage(request);
        var skipped = response.getPreActionTakenResult();
        assertNull(skipped);
        request.setMode("BOTH");
        var failure = assertThrows(DokkanBizException.class, () -> service.calculateDamage(request));
        var code = failure.getError();
        String message = failure.getMessage();
        assertEquals(ExceptionErrorCode.CALC_PARAM_ERROR, code);
        assertEquals("我方防御面板(playerDefensePanel)不能为空且不能为负数", message);
    }

    /** 平属性且同阵营，使阈值测试不受属性倍率影响。 */
    private DamageCalcRequest sameTypeRequest() {
        DamageCalcRequest request = new DamageCalcRequest();
        request.setPlayerPropType("超力");
        request.setEnemyPropType("超力");
        return request;
    }

    /** 逐一检查面板最终值与前端展示的步骤编码。 */
    private void assertAttack(PanelCalcRequest request, CalcAttackModeEnum mode, long expected, String expectedSteps) {
        String name = mode.name();
        request.setAttackMode(name);
        var response = service.calculatePanel(request);
        var attack = response.getAttackResult();
        long value = attack.getFinalValue();
        var steps = attack.getSteps();
        String order = stepOrder(steps);
        assertEquals(expected, value);
        assertEquals(expectedSteps, order);
    }

    /** 将步骤编码按响应顺序拼接，便于定位步骤缺失或错序。 */
    private String stepOrder(List<CalcStepVO> steps) {
        List<String> codes = new ArrayList<>();
        for (CalcStepVO step : steps) {
            String code = step.getCode();
            codes.add(code);
        }
        String order = String.join(" ", codes);
        return order;
    }

    /** 比较逐动面板，避免总和一致掩盖分支错误。 */
    private void assertActions(TurnScenarioSummaryVO scenario, List<Long> expected) {
        List<Long> values = new ArrayList<>();
        var actions = scenario.getActions();
        for (TurnActionItemVO action : actions) {
            Long value = action.getRawValue();
            values.add(value);
        }
        assertEquals(expected, values);
    }

    /** 检查跨阈值区间的三个档位和最低伤害标记。 */
    private void assertDamage(DamageOutcomeVO outcome, long low, long middle, long high) {
        long min = outcome.getMinDamage();
        long avg = outcome.getAvgDamage();
        long max = outcome.getMaxDamage();
        boolean triggered = outcome.getMinDamageTriggered();
        assertEquals(low, min);
        assertEquals(middle, avg);
        assertEquals(high, max);
        assertTrue(triggered);
    }
}
