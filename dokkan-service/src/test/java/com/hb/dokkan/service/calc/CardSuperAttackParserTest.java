package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.domain.po.mysql.cards.CardSkillPO;
import com.hb.dokkan.common.enums.calc.SuperAttackTierEnum;
import org.junit.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class CardSuperAttackParserTest {

    @Test
    public void shouldDistinguishLrHyperAndNormalSuperAndTurnDuration() {
        CardSkillPO normalSa = new CardSkillPO();
        normalSa.setSkillType("super");
        normalSa.setStyle("Normal");
        normalSa.setKi(12);
        normalSa.setEffectDesc("1回合内ATK与DEF大幅提升，并对敌人造成极大伤害");

        CardSkillPO hyperSa = new CardSkillPO();
        hyperSa.setSkillType("super");
        hyperSa.setStyle("Hyper");
        hyperSa.setKi(18);
        hyperSa.setEffectDesc("ATK与DEF大幅提升，并对敌人造成超极大伤害");

        CardSuperAttackParser.CardSuperProfile profile = CardSuperAttackParser.parse(List.of(normalSa, hyperSa), true, 25);
        assertNotNull(profile);

        // 18气超必杀：超极大 Lv25 = 620%，无回合限制 -> 永久叠攻防 +50%
        assertEquals(SuperAttackTierEnum.MEGA_COLOSSAL, profile.primarySuper().tier());
        assertEquals(0, new BigDecimal("620").compareTo(profile.primarySuper().baseMultiplierPct()));
        assertEquals(0, BigDecimal.ZERO.compareTo(profile.primarySuper().tempAtkPct()));
        assertEquals(0, new BigDecimal("50").compareTo(profile.primarySuper().stackAtkPct()));
        assertEquals(0, new BigDecimal("50").compareTo(profile.primarySuper().stackDefPct()));

        // 12气追击必杀：极大 Lv25 = 450%，1回合内 -> 仅当回合临时 +50%，不进入跨回合叠层
        assertEquals(SuperAttackTierEnum.COLOSSAL, profile.followUpSuper().tier());
        assertEquals(0, new BigDecimal("450").compareTo(profile.followUpSuper().baseMultiplierPct()));
        assertEquals(0, new BigDecimal("50").compareTo(profile.followUpSuper().tempAtkPct()));
        assertEquals(0, new BigDecimal("50").compareTo(profile.followUpSuper().tempDefPct()));
        assertEquals(0, BigDecimal.ZERO.compareTo(profile.followUpSuper().stackAtkPct()));
        assertEquals(0, BigDecimal.ZERO.compareTo(profile.followUpSuper().stackDefPct()));
    }

    @Test
    public void shouldTreatMoreThanTwoTurnsAsCrossTurnStack() {
        CardSuperAttackParser.BoostSummary twoTurn = CardSuperAttackParser.parseBoosts("2回合内ATK大幅提升");
        assertEquals(0, new BigDecimal("50").compareTo(twoTurn.tempAtkPct()));
        assertEquals(0, BigDecimal.ZERO.compareTo(twoTurn.stackAtkPct()));

        CardSuperAttackParser.BoostSummary threeTurn = CardSuperAttackParser.parseBoosts("3回合内ATK超大幅提升，1回合内DEF大幅提升");
        assertEquals(0, BigDecimal.ZERO.compareTo(threeTurn.tempAtkPct()));
        assertEquals(0, new BigDecimal("100").compareTo(threeTurn.stackAtkPct()));
        assertEquals(0, new BigDecimal("50").compareTo(threeTurn.tempDefPct()));
        assertEquals(0, BigDecimal.ZERO.compareTo(threeTurn.stackDefPct()));
    }
}
