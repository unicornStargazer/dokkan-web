package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.domain.po.mysql.cards.CardPO;
import com.hb.dokkan.common.domain.po.mysql.cards.CardStatePO;
import com.hb.dokkan.common.domain.request.calc.DamageCalcRequest;
import com.hb.dokkan.common.domain.request.calc.DamageDealtInput;
import com.hb.dokkan.common.domain.request.calc.DamageTakenInput;
import com.hb.dokkan.common.domain.request.calc.HpScalingParam;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.domain.request.calc.PassiveFollowUpParam;
import com.hb.dokkan.common.domain.request.calc.TurnMultiActionConfig;
import com.hb.dokkan.common.domain.response.calc.DamageCalcResponse;
import com.hb.dokkan.common.domain.response.calc.DefenseBreakdownVO;
import com.hb.dokkan.common.domain.response.calc.PanelCalcResponse;
import com.hb.dokkan.common.domain.response.calc.TurnSummaryVO;
import com.hb.dokkan.common.enums.CardRarityEnum;
import com.hb.dokkan.infrastructure.mysql.cards.CardStateRepository;
import com.hb.dokkan.infrastructure.mysql.cards.DokkanCardRepository;
import org.junit.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.Assert.*;

/**
 * 覆盖 dokkan-stat-calc Skill 全部 6 个实战示例与核心边界规则。
 **/
public class CardStatCalcServiceTest {

    private final CardStatCalcService service = new CardStatCalcService(null, null);

    /**
     * Skill 1.3 示例：体丑龙队贝比第一发必杀，理论值 36,520,029.51。
     **/
    @Test
    public void babySuperAttackPanelMatchesSkillExample() {
        PanelCalcRequest req = new PanelCalcRequest();
        req.setCalcDef(false);
        req.setBaseAtk(16498L);
        req.setLeaderAtkPct(new BigDecimal("220"));
        req.setFriendLeaderAtkPct(new BigDecimal("220"));
        req.setStartOfTurnAtkPcts(List.of(
                new BigDecimal("250"), new BigDecimal("60"),
                new BigDecimal("120"), new BigDecimal("120")));
        req.setKi(12);
        req.setIsLr(false);
        req.setKi12MultiplierPct(new BigDecimal("150"));
        req.setLinkAtkPcts(List.of(new BigDecimal("25"), new BigDecimal("10"), new BigDecimal("20")));
        req.setWhenAttackingAtkPcts(List.of(new BigDecimal("250")));
        req.setDomainAtkPct(new BigDecimal("25"));
        req.setSaDamageTier("IMMENSE");
        req.setSaLevel(10);
        req.setSaBoostNodes(15);
        req.setSaStackAtkPerTurnPct(new BigDecimal("20"));
        req.setSaStackCount(3);

        PanelCalcResponse res = service.calculatePanel(req);
        assertEquals(new BigDecimal("36520029.51"), res.getAttackResult().getExactValue());
        assertEquals(Long.valueOf(36520029L), res.getAttackResult().getFinalValue());
        assertFalse(res.getAttackResult().getUsedStepOrder());
    }

    /**
     * Skill 1.4 示例：力比克攻击叠加群体 buff 主动技，理论值 76,198,703.62。
     **/
    @Test
    public void piccoloActiveSkillWithPartyBuffMatchesSkillExample() {
        PanelCalcRequest req = new PanelCalcRequest();
        req.setCalcDef(false);
        req.setAttackMode("ACTIVE");
        req.setBaseAtk(17240L);
        req.setLeaderAtkPct(new BigDecimal("220"));
        req.setFriendLeaderAtkPct(new BigDecimal("220"));
        req.setStartOfTurnAtkPcts(List.of(new BigDecimal("250"), new BigDecimal("250"), new BigDecimal("40")));
        req.setIsLr(false);
        req.setKi12MultiplierPct(new BigDecimal("150"));
        req.setLinkAtkPcts(List.of(new BigDecimal("20")));
        req.setWhenAttackingAtkPcts(List.of(new BigDecimal("150")));
        req.setSaStackAtkPerTurnPct(new BigDecimal("30"));
        req.setSaStackCount(6);
        req.setActiveSkillBaseMultiplierPct(new BigDecimal("550"));
        req.setActiveSkillExtraAtkPct(new BigDecimal("100"));
        req.setSaBoostNodes(15);
        req.setActiveBuffAtkPcts(List.of(new BigDecimal("40")));

        PanelCalcResponse res = service.calculatePanel(req);
        assertEquals(new BigDecimal("76198703.62"), res.getAttackResult().getExactValue());
    }

    /**
     * Skill 1.6 示例：速巨大戈麻巨大化面板 15,935,240.02，且必须忽略链接/领域/道具/叠攻。
     **/
    @Test
    public void giantFormPanelMatchesSkillExampleAndIgnoresLinksDomainItems() {
        PanelCalcRequest req = new PanelCalcRequest();
        req.setCalcDef(false);
        req.setAttackMode("GIANT");
        req.setBaseAtk(65800L);
        req.setLeaderAtkPct(new BigDecimal("220"));
        req.setFriendLeaderAtkPct(new BigDecimal("150"));
        req.setStartOfTurnAtkPcts(List.of(new BigDecimal("333")));
        req.setIsLr(true);
        req.setKi(24);
        req.setSaDamageTier("DESTRUCTIVE");
        req.setSaLevel(20);
        req.setSaTempAtkPct(new BigDecimal("100"));
        req.setSaBoostNodes(15);
        // 故意塞入链接、领域、道具、叠攻，验证巨大化模式下被忽略
        req.setLinkAtkPcts(List.of(new BigDecimal("50")));
        req.setDomainAtkPct(new BigDecimal("30"));
        req.setItemAtkPcts(List.of(new BigDecimal("25")));
        req.setSaStackAtkPerTurnPct(new BigDecimal("30"));
        req.setSaStackCount(5);

        PanelCalcResponse res = service.calculatePanel(req);
        assertEquals(new BigDecimal("15935240.02"), res.getAttackResult().getExactValue());
    }

    /**
     * Skill 2.3 示例：极限交替速饭特防御面板 1,138,625.17，以及 Skill 2.4 敌方降防与暴击扣防。
     **/
    @Test
    public void defensePanelMatchesSkillExampleAndEnemyDefDown() {
        PanelCalcRequest req = new PanelCalcRequest();
        req.setCalcAtk(false);
        req.setBaseDef(15719L);
        req.setLeaderDefPct(new BigDecimal("220"));
        req.setFriendLeaderDefPct(new BigDecimal("220"));
        req.setStartOfTurnDefPcts(List.of(
                new BigDecimal("158"), new BigDecimal("258"), new BigDecimal("58"),
                new BigDecimal("258"), new BigDecimal("50")));
        req.setWhenAttackingDefPcts(List.of(new BigDecimal("15")));
        req.setSaDefBoostPcts(List.of(new BigDecimal("5"), new BigDecimal("5"), new BigDecimal("5")));
        req.setActiveBuffDefPcts(List.of(new BigDecimal("15")));

        PanelCalcResponse res = service.calculatePanel(req);
        assertEquals(new BigDecimal("1138625.17"), res.getDefenseResult().getExactValue());

        // 敌方暴击扣除 70% 防御：10,000,000 -> 3,000,000
        PanelCalcRequest critDefReq = new PanelCalcRequest();
        critDefReq.setCalcAtk(false);
        critDefReq.setBaseDef(10000000L);
        critDefReq.setEnemyCritDefIgnorePct(new BigDecimal("70"));
        PanelCalcResponse critDefRes = service.calculatePanel(critDefReq);
        assertEquals(Long.valueOf(10000000L), critDefRes.getDefenseResult().getPreCritDefense());
        assertEquals(Long.valueOf(3000000L), critDefRes.getDefenseResult().getFinalValue());
    }

    /**
     * Skill 3.8 示例：技 2 饭暴击红区布罗利，区间 66,478,900 ~ 68,473,267；以及防御无效与 Dokkan Mode。
     **/
    @Test
    public void damageDealtMatchesSkillExampleAndSpecialKeywords() {
        DamageCalcRequest req = new DamageCalcRequest();
        req.setMode("DEALT");
        req.setPlayerPropType("超技");
        req.setEnemyPropType("极速");
        DamageDealtInput dealt = new DamageDealtInput();
        dealt.setPlayerAttackPanel(new BigDecimal("66478900"));
        dealt.setEnemyDamageReductionPct(new BigDecimal("60"));
        dealt.setEnemyDefense(new BigDecimal("500000"));
        dealt.setTypeAtkBoostLevel(10);
        dealt.setCritical(true);
        req.setDealt(dealt);

        DamageCalcResponse res = service.calculateDamage(req);
        assertEquals(0, new BigDecimal("2.5").compareTo(res.getDealtResult().getTypeModifier()));
        assertEquals(0, BigDecimal.ZERO.compareTo(res.getDealtResult().getEffectiveDefense()));
        assertEquals(Long.valueOf(66478900L), res.getDealtResult().getMinDamage());
        assertEquals(Long.valueOf(68473267L), res.getDealtResult().getMaxDamage());

        // 防御无效（格挡无效）：超力打超速，属性系数保持 0.9，格挡系数由 0.5 变为 1
        DamageCalcRequest disableGuardReq = new DamageCalcRequest();
        disableGuardReq.setMode("DEALT");
        disableGuardReq.setPlayerPropType("超力");
        disableGuardReq.setEnemyPropType("超速");
        DamageDealtInput dg = new DamageDealtInput();
        dg.setPlayerAttackPanel(new BigDecimal("1000000"));
        dg.setDisableGuard(true);
        disableGuardReq.setDealt(dg);
        DamageCalcResponse dgRes = service.calculateDamage(disableGuardReq);
        assertEquals(0, new BigDecimal("0.9").compareTo(dgRes.getDealtResult().getTypeModifier()));
        assertEquals(0, BigDecimal.ONE.compareTo(dgRes.getDealtResult().getGuardModifier()));
        assertEquals(Long.valueOf(900000L), dgRes.getDealtResult().getMinDamage());

        // Dokkan Mode 6 节点（非克制）：2.1 * 1.5 * 1.25 = 3.9375 倍
        DamageCalcRequest dokkanReq = new DamageCalcRequest();
        dokkanReq.setMode("DEALT");
        dokkanReq.setPlayerPropType("超力");
        dokkanReq.setEnemyPropType("超力");
        DamageDealtInput dk = new DamageDealtInput();
        dk.setPlayerAttackPanel(new BigDecimal("1000000"));
        dk.setDokkanModeNodes(6);
        dokkanReq.setDealt(dk);
        DamageCalcResponse dkRes = service.calculateDamage(dokkanReq);
        assertEquals(Long.valueOf(3937500L), dkRes.getDealtResult().getMinDamage());
    }

    /**
     * Skill 4.1 + 4.2 + 4.5 + 4.6 示例：超蓝空敌方攻防推导、体超蓝贝吉特 80% 减伤承伤与 ≥100% 减伤不破防。
     **/
    @Test
    public void damageTakenMatchesSkillExamplesAndGuardAllAndEnemyCrit() {
        // 1. 体超蓝贝吉特承受伽马 2 号 100 万普攻（80% 减伤 -> 169,418 ~ 175,418）
        DamageCalcRequest req = new DamageCalcRequest();
        req.setMode("TAKEN");
        req.setPlayerPropType("超体");
        req.setEnemyPropType("超体");
        DamageTakenInput taken = new DamageTakenInput();
        taken.setEnemyAttackPanel(new BigDecimal("1000000"));
        taken.setPlayerDefensePanel(new BigDecimal("30582"));
        taken.setPlayerDamageReductionPcts(List.of(new BigDecimal("20"), new BigDecimal("60")));
        req.setTaken(taken);

        DamageCalcResponse res = service.calculateDamage(req);
        assertEquals(Long.valueOf(169418L), res.getTakenResult().getMinDamage());
        assertEquals(Long.valueOf(175418L), res.getTakenResult().getMaxDamage());
        assertFalse(res.getTakenResult().getMinDamageTriggered());

        // 叠加 40% 道具减伤后总减伤 120% -> 必然不破防 9 ~ 132
        taken.setPlayerDamageReductionPcts(List.of(new BigDecimal("20"), new BigDecimal("60"), new BigDecimal("40")));
        DamageCalcResponse noDamageRes = service.calculateDamage(req);
        assertTrue(noDamageRes.getTakenResult().getMinDamageTriggered());
        assertEquals(Long.valueOf(9L), noDamageRes.getTakenResult().getMinDamage());
        assertEquals(Long.valueOf(132L), noDamageRes.getTakenResult().getMaxDamage());

        // 2. 红区超蓝空敌方必杀面板推导：普攻 60 万，必杀 132 万，必杀+80%，两条独立机制各 +50% -> 4,050,000
        DamageCalcRequest bossReq = new DamageCalcRequest();
        bossReq.setMode("TAKEN");
        bossReq.setPlayerPropType("超技");
        bossReq.setEnemyPropType("超速");
        DamageTakenInput bossTaken = new DamageTakenInput();
        bossTaken.setEnemyAttackType("SUPER");
        bossTaken.setEnemyBaseNormalAtk(new BigDecimal("600000"));
        bossTaken.setEnemyBaseSuperAtk(new BigDecimal("1320000"));
        bossTaken.setEnemySuperAtkRaisePct(new BigDecimal("80"));
        bossTaken.setEnemyMechanismBoostPcts(List.of(new BigDecimal("50"), new BigDecimal("50")));
        bossTaken.setPlayerDefensePanel(new BigDecimal("1000000"));
        bossTaken.setTypeDefBoostLevel(10);
        bossTaken.setGuardAll(true);
        bossTaken.setEnemyCritical(true);
        bossTaken.setEnemyCritDefIgnorePct(new BigDecimal("50"));
        bossReq.setTaken(bossTaken);

        DamageCalcResponse bossRes = service.calculateDamage(bossReq);
        // 4,050,000 * 1.5(敌方暴击) = 6,075,000；全属性格挡 10 级属性防 -> 属性系数 0.7，格挡 0.5，防御扣 50% 剩 500,000
        assertEquals(Long.valueOf(6075000L), bossRes.getTakenResult().getResolvedEnemyAttackPanel());
        assertEquals(0, new BigDecimal("0.7").compareTo(bossRes.getTakenResult().getTypeModifier()));
        assertEquals(0, new BigDecimal("0.5").compareTo(bossRes.getTakenResult().getGuardModifier()));
        assertEquals(0, new BigDecimal("500000").compareTo(bossRes.getTakenResult().getEffectiveDefense()));
    }

    /**
     * Boss 动前双攻击场景：同一防御参数下同时返回普攻与必杀承伤结果。
     **/
    @Test
    public void bossPreActionPairReturnsNormalAndSuperOutcomes() {
        DamageCalcRequest req = new DamageCalcRequest();
        req.setMode("TAKEN");
        req.setPlayerPropType("超技");
        req.setEnemyPropType("超速");
        DamageTakenInput preActionTaken = new DamageTakenInput();
        preActionTaken.setBossPreActionPair(true);
        preActionTaken.setEnemyBaseNormalAtk(new BigDecimal("600000"));
        preActionTaken.setEnemyBaseSuperAtk(new BigDecimal("1320000"));
        preActionTaken.setEnemySuperAtkRaisePct(new BigDecimal("80"));
        preActionTaken.setEnemyMechanismBoostPcts(List.of(new BigDecimal("50"), new BigDecimal("50")));
        preActionTaken.setPlayerDefensePanel(new BigDecimal("1000000"));
        preActionTaken.setTypeDefBoostLevel(10);
        preActionTaken.setGuardAll(true);
        req.setPreActionTaken(preActionTaken);

        DamageCalcResponse res = service.calculateDamage(req);
        // 必杀：600,000 × (2.2 + 0.8) × 1.5 × 1.5 = 4,050,000；普攻：600,000 × 1.5 × 1.5 = 1,350,000
        assertEquals(Long.valueOf(4050000L), res.getBossSuperResult().getResolvedEnemyAttackPanel());
        assertEquals(Long.valueOf(1350000L), res.getBossNormalResult().getResolvedEnemyAttackPanel());
        // preActionTakenResult 与 bossSuperResult 一致（必杀作为主结果）
        assertSame(res.getBossSuperResult(), res.getPreActionTakenResult());
        // 两个结果共享相同防御参数
        assertEquals(res.getBossNormalResult().getEffectiveDefense(), res.getBossSuperResult().getEffectiveDefense());
        // 普攻伤害应远低于必杀
        assertTrue(res.getBossNormalResult().getMaxDamage() < res.getBossSuperResult().getMaxDamage());
    }

    /**
     * 验证固定数值严格分步顺序、UR 极限白值推导、HP 浮动被动与气力线性插值。
     **/
    @Test
    public void flatBonusStepOrderAndUrEzaAndHpScalingAndKiInterpolation() {
        // 极限技全力 4 白值推导：12086 + 5400 + floor((12086 - 3662) * 0.4839) = 21562
        PanelCalcRequest req = new PanelCalcRequest();
        req.setCalcDef(false);
        req.setAttackMode("NORMAL");
        req.setMaxLvAtk(12086L);
        req.setLv1Atk(3662L);
        req.setUrEza(true);
        req.setPotentialAtk(5400L);
        req.setLeaderAtkPct(new BigDecimal("100"));
        req.setLeaderAtkFlat(new BigDecimal("1000"));
        // 技魔人贝吉塔 HP 浮动被动：20万/50万，下限10%，上限60% -> 30%
        HpScalingParam hp = new HpScalingParam();
        hp.setHighHpStronger(true);
        hp.setMinPct(new BigDecimal("10"));
        hp.setMaxPct(new BigDecimal("60"));
        hp.setCurrentHp(new BigDecimal("200000"));
        hp.setMaxHp(new BigDecimal("500000"));
        req.setHpScalingAtk(hp);
        // UR 10 气线性插值：1气 81.25%，12气 150% -> 137.5% (1.375)
        req.setKi(10);
        req.setIsLr(false);
        req.setKi1MultiplierPct(new BigDecimal("81.25"));
        req.setKi12MultiplierPct(new BigDecimal("150"));

        PanelCalcResponse res = service.calculatePanel(req);
        assertEquals(Long.valueOf(21562L), res.getResolvedCard().getBaseAtk());
        assertTrue(res.getAttackResult().getUsedStepOrder());
        // (21562 * 2 + 1000) * 1.3 * 1.375 = 44124 * 1.3 * 1.375 = 78871.65
        assertEquals(new BigDecimal("78871.65"), res.getAttackResult().getExactValue());
    }

    /**
     * 验证可选 cardId 自动查库补全白值/属性，以及 BOTH 双向合并结算。
     **/
    @Test
    public void optionalCardIdLookupAndBothDamageMode() {
        DokkanCardRepository stubCardRepo = new DokkanCardRepository() {
            @Override
            public CardPO queryByCardId(Long cardId) {
                CardPO po = new CardPO();
                po.setCardId(cardId);
                po.setCardName("测试超赛悟空");
                po.setPropType("超力");
                po.setRarity(CardRarityEnum.LR.getRarity());
                po.setPotential("[{\"percentage\":55,\"atk\":2000,\"def\":2000},{\"percentage\":100,\"atk\":5400,\"def\":4600}]");
                return po;
            }
        };
        CardStateRepository stubStateRepo = new CardStateRepository() {
            @Override
            public List<CardStatePO> queryByCardIds(List<Long> cardIds) {
                CardStatePO eza = new CardStatePO();
                eza.setCardId(cardIds.get(0));
                eza.setStateKey("eza");
                eza.setAtkValue(15000L);
                eza.setDefValue(10000L);
                return List.of(eza);
            }
        };

        CardStatCalcService dbService = new CardStatCalcService(stubCardRepo, stubStateRepo);
        PanelCalcRequest panelReq = new PanelCalcRequest();
        panelReq.setCardId(1001L);
        panelReq.setPotentialPercent(100);
        panelReq.setSkillOrbAtk(600L);
        panelReq.setLeaderAtkPct(new BigDecimal("200"));
        panelReq.setFriendLeaderAtkPct(new BigDecimal("200"));
        panelReq.setLeaderDefPct(new BigDecimal("200"));
        panelReq.setFriendLeaderDefPct(new BigDecimal("200"));
        panelReq.setSaDamageTier("MEGA_COLOSSAL");
        panelReq.setSaLevel(25);

        PanelCalcResponse panelRes = dbService.calculatePanel(panelReq);
        // 15000 + 5400 + 600 = 21000；10000 + 4600 = 14600；LR 自动识别 24 气 2.0x
        assertEquals(Long.valueOf(21000L), panelRes.getResolvedCard().getBaseAtk());
        assertEquals(Long.valueOf(14600L), panelRes.getResolvedCard().getBaseDef());
        assertEquals("超力", panelRes.getResolvedCard().getPropType());
        assertTrue(panelRes.getResolvedCard().getIsLr());
        assertEquals(Long.valueOf(1302000L), panelRes.getAttackResult().getFinalValue());
        assertEquals(Long.valueOf(73000L), panelRes.getDefenseResult().getFinalValue());

        // BOTH 模式：使用 cardId 自动补全我方属性「超力」对比敌方「极体」
        DamageCalcRequest bothReq = new DamageCalcRequest();
        bothReq.setCardId(1001L);
        bothReq.setEnemyPropType("极体");
        DamageDealtInput dealt = new DamageDealtInput();
        dealt.setPlayerAttackPanel(BigDecimal.valueOf(panelRes.getAttackResult().getFinalValue()));
        DamageTakenInput taken = new DamageTakenInput();
        taken.setEnemyAttackPanel(new BigDecimal("500000"));
        taken.setPlayerDefensePanel(BigDecimal.valueOf(panelRes.getDefenseResult().getFinalValue()));
        bothReq.setDealt(dealt);
        bothReq.setTaken(taken);

        DamageCalcResponse bothRes = dbService.calculateDamage(bothReq);
        assertEquals("BOTH", bothRes.getMode());
        assertEquals("超力", bothRes.getPlayerPropType());
        assertNotNull(bothRes.getDealtResult());
        assertNotNull(bothRes.getTakenResult());
        // 敌对阵营 + 力克体 -> 攻方属性系数 1.5；防守方我方优势 -> 敌攻属性系数 1.0，格挡 0.5
        assertEquals(0, new BigDecimal("1.5").compareTo(bothRes.getDealtResult().getTypeModifier()));
        assertEquals(0, new BigDecimal("0.5").compareTo(bothRes.getTakenResult().getGuardModifier()));
    }

    /**
     * Skill 1.5 反击示例（力贝吉特显示 ATK 与超绝大 3.0x）及 Skill 4.2 混合降攻公式验证。
     **/
    @Test
    public void counterAttackAndMixedEnemyAtkDownMatchSkillRules() {
        PanelCalcRequest counterReq = new PanelCalcRequest();
        counterReq.setCalcDef(false);
        counterReq.setAttackMode("COUNTER");
        counterReq.setCounterTier("TREMENDOUS");
        counterReq.setBaseAtk(21650L);
        counterReq.setLeaderAtkPct(new BigDecimal("200"));
        counterReq.setFriendLeaderAtkPct(new BigDecimal("200"));
        counterReq.setStartOfTurnAtkPcts(List.of(new BigDecimal("150"), new BigDecimal("30")));
        counterReq.setLinkAtkPcts(List.of(new BigDecimal("40")));
        counterReq.setIsLr(true);
        counterReq.setKi(23);
        counterReq.setKi12MultiplierPct(new BigDecimal("150"));
        counterReq.setSaTempAtkPct(new BigDecimal("60")); // 自身 2 层 30%
        counterReq.setSaExternalAtkPcts(List.of(new BigDecimal("90"))); // 前位 3 层 30%

        PanelCalcResponse counterRes = service.calculatePanel(counterReq);
        // 显示 ATK = 2,077,497；实际反击面板 = 2,077,497.xx × 超绝大 3.0 = 6,232,493
        assertEquals(Long.valueOf(2077497L), counterRes.getAttackResult().getCounterDisplayAtk());
        assertEquals(0, new BigDecimal("3.0").compareTo(counterRes.getAttackResult().getCounterMultiplier()));
        assertEquals(Long.valueOf(6232493L), counterRes.getAttackResult().getFinalValue());
        assertEquals(Long.valueOf(6232493L), counterRes.getAttackResult().getCounterCritReferenceValue());
        assertEquals(Long.valueOf(9348740L), counterRes.getAttackResult().getEffectiveAllTypesValue());
        assertEquals(Long.valueOf(11685925L), counterRes.getAttackResult().getCriticalValue());

        // 纯反击模式指定 5 次反击：一回合极限伤害 = 实际面板(显示 ATK × 3.0) × 5 次
        TurnMultiActionConfig counterTurnCfg = new TurnMultiActionConfig();
        counterTurnCfg.setEnabled(true);
        counterTurnCfg.setNormalCounterCount(5);
        counterReq.setTurnConfig(counterTurnCfg);
        PanelCalcResponse multiCounterRes = service.calculatePanel(counterReq);
        assertNotNull(multiCounterRes.getTurnSummary());
        assertEquals(5, multiCounterRes.getTurnSummary().getMaxTurn().getActions().size());
        assertEquals(Long.valueOf(6232493L * 5L), multiCounterRes.getTurnSummary().getMaxTurn().getTotalRawAtk());

        // Skill 4.2 混合降攻：必杀降攻 20% + 护士琪琪主动 74% + 被动 30%
        // 敌方普攻 1,000,000，基础必杀 2,200,000（倍率 2.2）
        // 必杀最终面板 = 1,000,000 * (2.2 - 0.2) * (1 - 0.74) * (1 - 0.3) = 364,000
        DamageCalcRequest downReq = new DamageCalcRequest();
        downReq.setMode("TAKEN");
        downReq.setPlayerPropType("超力");
        downReq.setEnemyPropType("超力");
        DamageTakenInput taken = new DamageTakenInput();
        taken.setEnemyAttackType("SUPER");
        taken.setEnemyBaseNormalAtk(new BigDecimal("1000000"));
        taken.setEnemyBaseSuperAtk(new BigDecimal("2200000"));
        taken.setEnemySaAtkDownPcts(List.of(new BigDecimal("20")));
        taken.setEnemyOtherAtkDownSources(List.of(new BigDecimal("74"), new BigDecimal("30")));
        taken.setPlayerDefensePanel(BigDecimal.ZERO);
        downReq.setTaken(taken);

        DamageCalcResponse downRes = service.calculateDamage(downReq);
        assertEquals(Long.valueOf(364000L), downRes.getTakenResult().getResolvedEnemyAttackPanel());
    }

    /**
     * 验证动前/动前受击/动后保底/极限多动后防御精细拆分，以及 LR 主动技 + 24气超杀 + 12气追击必杀 + 潜力追击 + 暴击/全克等效面板。
     **/
    @Test
    public void prePostDefenseBreakdownAndMultiActionTurnSummary() {
        PanelCalcRequest req = new PanelCalcRequest();
        req.setBaseAtk(20000L);
        req.setBaseDef(10000L);
        req.setIsLr(true);
        req.setKi(24);
        req.setKi12MultiplierPct(new BigDecimal("150"));
        req.setLeaderAtkPct(new BigDecimal("200"));
        req.setFriendLeaderAtkPct(new BigDecimal("200"));
        req.setLeaderDefPct(new BigDecimal("200"));
        req.setFriendLeaderDefPct(new BigDecimal("200"));
        req.setStartOfTurnAtkPcts(List.of(new BigDecimal("200"))); // 3.0x
        req.setStartOfTurnDefPcts(List.of(new BigDecimal("200"))); // 3.0x
        req.setPreActionPostDefPcts(List.of(new BigDecimal("50"))); // 受击时 +50%
        req.setWhenAttackingAtkPcts(List.of(new BigDecimal("100"))); // 2.0x
        req.setWhenAttackingDefPcts(List.of(new BigDecimal("100"))); // 动后总后置 = 1 + 0.5 + 1.0 = 2.5x
        req.setPreActionSaDefBoostPcts(List.of(new BigDecimal("20"))); // 上回合已叠 20% 防
        req.setSaDamageTier("MEGA_COLOSSAL");
        req.setSaLevel(20); // 570%
        req.setSaBoostNodes(15); // +75%
        req.setSaTempAtkPct(new BigDecimal("50")); // 超杀 1回合 +50% 攻
        req.setActiveSkillBaseMultiplierPct(new BigDecimal("550"));
        req.setActiveSkillExtraAtkPct(new BigDecimal("100")); // 550+100+75 = 725%
        req.setActiveBuffAtkPcts(List.of(new BigDecimal("20"))); // 主动带群体 +20% 攻（极限回合后续多动也能吃到）
        req.setActiveBuffDefPcts(List.of(new BigDecimal("20"))); // 主动带群体 +20% 防（仅极限动后吃到）

        TurnMultiActionConfig turn = new TurnMultiActionConfig();
        turn.setEnabled(true);
        turn.setIncludeActiveSkillInMaxTurn(true);
        turn.setFollowUpSaDamageTier("COLOSSAL"); // 20级 425%
        turn.setFollowUpSaKi(12); // 12气 1.5x
        turn.setFollowUpSaTempAtkPct(new BigDecimal("30")); // 12气追击必杀 +30% 攻
        turn.setPrimarySaDefRaisePct(new BigDecimal("50")); // 超杀 +50% 防
        turn.setFollowUpSaDefRaisePct(new BigDecimal("30")); // 12气追击必杀 +30% 防
        PassiveFollowUpParam f1 = new PassiveFollowUpParam();
        f1.setTriggerChancePct(new BigDecimal("100"));
        f1.setSuperChancePct(new BigDecimal("100"));
        f1.setCount(1); // 1 次 100% 必定追击必杀
        turn.setPassiveFollowUps(List.of(f1));
        turn.setPotentialAaLevel(20); // 40% 单次触发 -> 常规 2 动 64%，含主动 3 动 78.4%
        turn.setPassiveCritChancePct(new BigDecimal("70"));
        turn.setPotentialCritLevel(20); // 40% -> 总暴击率 1 - 0.3 * 0.6 = 82%
        turn.setEffectiveAgainstAllTypes(true); // 非暴击全克 1.5x
        req.setTurnConfig(turn);

        PanelCalcResponse res = service.calculatePanel(req);

        // 1. 验证单次攻击等效面板（全克 1.5x，暴击 1.875x）
        long singleAtk = res.getAttackResult().getFinalValue();
        assertEquals(singleAtk * 15L / 10L, res.getAttackResult().getEffectiveAllTypesValue().longValue());
        assertEquals((long) Math.floor(res.getAttackResult().getExactValue().doubleValue() * 1.875),
                res.getAttackResult().getCriticalValue().longValue());

        // 2. 验证防御面板精细拆分（基础 10000 * 5(队长) * 3(前置) = 150,000）
        DefenseBreakdownVO def = res.getDefenseBreakdown();
        assertNotNull(def);
        // 动前防御：150,000 * 1.2(已有叠防20%) = 180,000
        assertEquals(Long.valueOf(180000L), def.getPreAction().getFinalValue());
        // 动前受击防御：150,000 * 1.5(受击时50%) * 1.2 = 270,000
        assertEquals(Long.valueOf(270000L), def.getPreActionOnHit().getFinalValue());
        // 动后保底防御（2发必杀：超杀50% + 12气30% + 已有20% = +100% -> 2.0x）：150,000 * 2.5(受击+动后) * 2.0 = 750,000
        assertEquals(Integer.valueOf(2), def.getGuaranteedSuperCount());
        assertEquals(Long.valueOf(750000L), def.getPostActionGuaranteed().getFinalValue());
        // 动后极限防御（3发必杀：+50+30+30+20 = +130% -> 2.3x，再乘主动Buff防 1.2x）：150,000 * 1.2 * 2.5 * 2.3 = 1,035,000
        assertEquals(Integer.valueOf(3), def.getMaxSuperCount());
        assertEquals(Long.valueOf(1035000L), def.getPostActionMax().getFinalValue());

        // 3. 验证回合多动汇总（PDF 4.2 & 4.3 概率公式 + 追击12气下调 + 连续叠加）
        TurnSummaryVO turnSummary = res.getTurnSummary();
        assertNotNull(turnSummary);
        assertEquals(0, new BigDecimal("82.00").compareTo(turnSummary.getTotalCritRatePct()));
        assertEquals(0, new BigDecimal("64.00").compareTo(turnSummary.getAaTriggerChanceNormalPct()));
        assertEquals(0, new BigDecimal("78.40").compareTo(turnSummary.getAaTriggerChanceWithActivePct()));

        // 保底一回合（不含主动Buff）：
        // 常规基础(无气力/必杀) = 20000 * 5 * 3 * 2 = 600,000
        // 第1动(24气 2.0x，超杀 570+75+50=695% -> 6.95)：600,000 * 2.0 * 6.95 = 8,340,000
        // 第2动(12气 1.5x，追击必杀 425+75+50(来自1动)+30=580% -> 5.80)：600,000 * 1.5 * 5.80 = 5,220,000
        assertEquals(Long.valueOf(13560000L), turnSummary.getGuaranteedTurn().getTotalRawAtk());
        assertEquals(Long.valueOf(20340000L), turnSummary.getGuaranteedTurn().getTotalEffectiveAllTypesAtk());
        assertEquals(Long.valueOf(25425000L), turnSummary.getGuaranteedTurn().getTotalCriticalAtk());

        // 通常期望一回合：在保底 2 动之上叠加 32% 潜力追击必杀(12气 6.10x = 5,490,000) + 32% 潜力追击普攻(24气 1.80x = 2,160,000)
        // 期望总原始 = 13,560,000 + 5,490,000*0.32 + 2,160,000*0.32 = 13,560,000 + 1,756,800 + 691,200 = 16,008,000
        assertEquals(Long.valueOf(16008000L), turnSummary.getExpectedTurn().getTotalRawAtk());
        assertTrue(turnSummary.getExpectedTurn().getTotalExpectedEffectiveAtk() > turnSummary.getExpectedTurn().getTotalEffectiveAllTypesAtk());

        // 极限一回合（含主动技 + 主动Buff 1.2x 作用于全回合 4 动）：
        // 基础含主动Buff(无气力/必杀) = 600,000 * 1.2 = 720,000
        // 0动主动(24气 2.0x，7.25x)：720,000 * 2.0 * 7.25 = 10,440,000
        // 1动超杀(24气 2.0x，6.95x)：720,000 * 2.0 * 6.95 = 10,008,000
        // 2动被动必杀(12气 1.5x，5.80x)：720,000 * 1.5 * 5.80 = 6,264,000
        // 3动潜力必杀(12气 1.5x，6.10x)：720,000 * 1.5 * 6.10 = 6,588,000
        // 极限总原始 = 33,300,000；全克 = 49,950,000；暴击 = 62,437,500
        assertEquals(4, turnSummary.getMaxTurn().getActions().size());
        assertEquals(Long.valueOf(33300000L), turnSummary.getMaxTurn().getTotalRawAtk());
        assertEquals(Long.valueOf(49950000L), turnSummary.getMaxTurn().getTotalEffectiveAllTypesAtk());
        assertEquals(Long.valueOf(62437500L), turnSummary.getMaxTurn().getTotalCriticalAtk());
    }

    /**
     * 被动包含「无法攻击」的卡片（如待机形态）应自动跳过攻击面板与回合多动计算，仅计算防御面板且不计动后必杀加防；
     * 同时不应误伤「使敌人无法攻击」等作用于敌方的描述。
     **/
    @Test
    public void passiveCannotAttackSkipsAttackPanelAndTurnSummary() {
        assertTrue(CardStatCalcService.isPassiveCannotAttack("*基本效果*\n‧无法攻击\n‧DEF200%↑"));
        assertTrue(CardStatCalcService.isPassiveCannotAttack("自身無法進行攻擊，但可防禦所有攻擊"));
        assertFalse(CardStatCalcService.isPassiveCannotAttack("高机率使攻击的敌人无法攻击，ATK与DEF150%↑"));

        CardPO standbyCard = new CardPO();
        standbyCard.setCardId(402001L);
        standbyCard.setCardName("贝吉塔（待机）");
        standbyCard.setRarity(5);
        standbyCard.setPropType("超力");

        CardStatePO baseState = new CardStatePO();
        baseState.setCardId(402001L);
        baseState.setStateKey("base");
        baseState.setAtkValue(15000L);
        baseState.setDefValue(12000L);
        baseState.setPassiveSkillDesc("*基本效果*\n‧无法攻击\n‧DEF300%↑\n‧可防御所有攻击");

        DokkanCardRepository cardRepo = new DokkanCardRepository() {
            @Override
            public CardPO queryByCardId(Long cardId) {
                return standbyCard;
            }
        };
        CardStateRepository stateRepo = new CardStateRepository() {
            @Override
            public List<CardStatePO> queryByCardIds(List<Long> cardIds) {
                return List.of(baseState);
            }
        };

        CardStatCalcService dbService = new CardStatCalcService(cardRepo, stateRepo);
        PanelCalcRequest req = new PanelCalcRequest();
        req.setCardId(402001L);
        req.setCalcAtk(true);
        req.setCalcDef(true);
        req.setLeaderDefPct(new BigDecimal("200"));
        req.setFriendLeaderDefPct(new BigDecimal("200"));
        req.setStartOfTurnDefPcts(List.of(new BigDecimal("300")));
        req.setWhenAttackingDefPcts(List.of(new BigDecimal("100")));
        req.setSaDefBoostPcts(List.of(new BigDecimal("50")));
        TurnMultiActionConfig turnConfig = new TurnMultiActionConfig();
        turnConfig.setEnabled(true);
        req.setTurnConfig(turnConfig);

        PanelCalcResponse res = dbService.calculatePanel(req);
        assertEquals(Boolean.TRUE, res.getResolvedCard().getCannotAttack());
        assertNull(res.getAttackResult());
        assertNull(res.getTurnSummary());
        assertNotNull(res.getDefenseBreakdown());
        assertEquals(Integer.valueOf(0), res.getDefenseBreakdown().getGuaranteedSuperCount());
        assertEquals(Integer.valueOf(0), res.getDefenseBreakdown().getMaxSuperCount());
        // 12000 * 5.0 * 4.0 = 240000，不叠加攻击时防御和必杀加防
        assertEquals(Long.valueOf(240000L), res.getDefenseBreakdown().getPreAction().getFinalValue());
        assertEquals(Long.valueOf(240000L), res.getDefenseBreakdown().getPostActionGuaranteed().getFinalValue());
    }

    /**
     * 验证普攻反击次数纳入回合多动（每次按显示 ATK × 反击倍率计入总面板）以及伤害结算按反击次数汇总总伤害。
     **/
    @Test
    public void normalAttackCountersIncludeCountAndMultiplierInPanelAndDamage() {
        PanelCalcRequest panelReq = new PanelCalcRequest();
        panelReq.setCalcDef(false);
        panelReq.setBaseAtk(20000L);
        panelReq.setIsLr(true);
        panelReq.setKi(24);
        panelReq.setKi12MultiplierPct(new BigDecimal("150"));
        panelReq.setLeaderAtkPct(new BigDecimal("200"));
        panelReq.setFriendLeaderAtkPct(new BigDecimal("200"));
        panelReq.setStartOfTurnAtkPcts(List.of(new BigDecimal("200")));
        panelReq.setSaDamageTier("MEGA_COLOSSAL");
        panelReq.setSaLevel(20);
        panelReq.setSaTempAtkPct(new BigDecimal("50"));

        TurnMultiActionConfig cfg = new TurnMultiActionConfig();
        cfg.setEnabled(true);
        cfg.setNormalCounterCount(3);
        cfg.setNormalCounterTier("TREMENDOUS");
        cfg.setPotentialAaLevel(10); // 每动 20% 潜力连击，首动 + 3次反击共 4 次掷骰：1 - 0.8^4 = 59.04%
        panelReq.setTurnConfig(cfg);

        PanelCalcResponse panelRes = service.calculatePanel(panelReq);
        TurnSummaryVO ts = panelRes.getTurnSummary();
        assertNotNull(ts);
        assertEquals(Integer.valueOf(3), ts.getNormalCounterCount());
        assertEquals(0, new BigDecimal("3.0").compareTo(ts.getSingleCounterMultiplier()));
        // 白值 20000 * 队长 5 * 前置 3 * 气力 2 = 600,000；首动 50% 临时加攻后普攻显示 ATK = 600,000 * 1.5 = 900,000
        assertEquals(Long.valueOf(900000L), ts.getSingleCounterDisplayAtk());
        // 单次超绝大反击等效面板 = 900,000 * 3.0 = 2,700,000
        assertEquals(Long.valueOf(2700000L), ts.getSingleCounterEffectiveAtk());
        // 4 次掷骰的潜力追击触发率 = 1 - 0.8^4 = 59.04%
        assertEquals(0, new BigDecimal("59.04").compareTo(ts.getAaTriggerChanceNormalPct()));
        // 保底一回合 = 首动必杀 (600,000 * 6.2 = 3,720,000) + 3 * 2,700,000 = 11,820,000
        assertEquals(4, ts.getGuaranteedTurn().getActions().size());
        assertEquals(Long.valueOf(11820000L), ts.getGuaranteedTurn().getTotalRawAtk());

        // 伤害结算：单次反击与 3 次反击总伤害对比
        DamageCalcRequest singleReq = new DamageCalcRequest();
        singleReq.setMode("DEALT");
        singleReq.setPlayerPropType("超力");
        singleReq.setEnemyPropType("极速");
        DamageDealtInput singleIn = new DamageDealtInput();
        singleIn.setPlayerAttackPanel(BigDecimal.valueOf(ts.getSingleCounterDisplayAtk()));
        singleIn.setEnemyDamageReductionPct(new BigDecimal("50"));
        singleIn.setEnemyDefense(new BigDecimal("100000"));
        singleIn.setCritical(true);
        singleIn.setCounterMultiplier(ts.getSingleCounterMultiplier());
        singleIn.setCounterCount(1);
        singleReq.setDealt(singleIn);

        DamageCalcRequest tripleReq = new DamageCalcRequest();
        tripleReq.setMode("DEALT");
        tripleReq.setPlayerPropType("超力");
        tripleReq.setEnemyPropType("极速");
        DamageDealtInput tripleIn = new DamageDealtInput();
        tripleIn.setPlayerAttackPanel(BigDecimal.valueOf(ts.getSingleCounterDisplayAtk()));
        tripleIn.setEnemyDamageReductionPct(new BigDecimal("50"));
        tripleIn.setEnemyDefense(new BigDecimal("100000"));
        tripleIn.setCritical(true);
        tripleIn.setCounterMultiplier(ts.getSingleCounterMultiplier());
        tripleIn.setCounterCount(3);
        tripleReq.setDealt(tripleIn);

        DamageCalcResponse singleRes = service.calculateDamage(singleReq);
        DamageCalcResponse tripleRes = service.calculateDamage(tripleReq);
        assertEquals(Long.valueOf(singleRes.getDealtResult().getMinDamage() * 3), tripleRes.getDealtResult().getMinDamage());
        assertEquals(Long.valueOf(singleRes.getDealtResult().getAvgDamage() * 3), tripleRes.getDealtResult().getAvgDamage());
        assertEquals(Long.valueOf(singleRes.getDealtResult().getMaxDamage() * 3), tripleRes.getDealtResult().getMaxDamage());
    }
}
