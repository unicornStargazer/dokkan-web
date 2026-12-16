package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.domain.po.mysql.cards.CardSkillPO;
import com.hb.dokkan.common.enums.calc.SuperAttackTierEnum;
import com.hb.dokkan.common.utils.StringUtils;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 按卡片必杀技能表（card_skill）自动解析 18 气超必杀与 12 气普通必杀的倍率、1~2 回合临时加攻防，
 * 以及永久或跨回合（> 2 回合）每层叠攻防幅度，避免调用方手填固定必杀数值。
 **/
public final class CardSuperAttackParser {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal PCT_20 = new BigDecimal("20");
    private static final BigDecimal PCT_30 = new BigDecimal("30");
    private static final BigDecimal PCT_50 = new BigDecimal("50");
    private static final BigDecimal PCT_100 = new BigDecimal("100");
    private static final int CROSS_TURN_MIN_TURNS = 3;

    private static final Pattern TIMED_CLAUSE_PATTERN = Pattern.compile("(\\d+)回合[內内](.+)");
    private static final Pattern ATK_AND_DEF_PATTERN = Pattern.compile("(超大幅|大幅|[極极]大)?提升(?:ATK[與与和]DEF|DEF[與与和]ATK)|(?:ATK[與与和]DEF|DEF[與与和]ATK)(超大幅|大幅|[極极]大)?提升");
    private static final Pattern ATK_ONLY_PATTERN = Pattern.compile("(超大幅|大幅|[極极]大)?提升ATK|ATK(超大幅|大幅|[極极]大)?提升");
    private static final Pattern DEF_ONLY_PATTERN = Pattern.compile("(超大幅|大幅|[極极]大)?提升DEF|DEF(超大幅|大幅|[極极]大)?提升");
    private static final Pattern CLAUSE_SPLIT_PATTERN = Pattern.compile("[，,。；;\\r\\n]+|[並并]且|[並并]");

    private CardSuperAttackParser() {
    }

    /**
     * 单条必杀解析结果。
     **/
    public record ParsedSuperAttack(
            SuperAttackTierEnum tier,
            BigDecimal baseMultiplierPct,
            BigDecimal tempAtkPct,
            BigDecimal tempDefPct,
            BigDecimal stackAtkPct,
            BigDecimal stackDefPct,
            Integer ki
    ) {
        /**
         * 单次发动该必杀在当回合内新增的总 DEF 提升 %（1~2 回合临时 + 永久/多回合本层）。
         **/
        public BigDecimal defRaisePerSuperPct() {
            return tempDefPct.add(stackDefPct);
        }
    }

    /**
     * 卡片必杀配置：首动必杀（LR 为 18 气超必杀）与追击必杀（LR 为 12 气普通必杀）。
     **/
    public record CardSuperProfile(
            ParsedSuperAttack primarySuper,
            ParsedSuperAttack followUpSuper
    ) {
    }

    /**
     * 解析卡片当前觉醒状态下的首动必杀与追击必杀参数。
     **/
    public static CardSuperProfile parse(List<CardSkillPO> skills, boolean isLr, int saLvMax) {
        if (skills == null || skills.isEmpty()) {
            return null;
        }
        List<CardSkillPO> sorted = skills.stream()
                .sorted(Comparator.comparingInt(s -> s.getKi() == null ? 12 : s.getKi()))
                .toList();
        CardSkillPO primarySkill = sorted.stream()
                .filter(s -> "Hyper".equalsIgnoreCase(s.getStyle()))
                .findFirst()
                .orElse(sorted.get(sorted.size() - 1));
        CardSkillPO followUpSkill = null;
        if (sorted.size() > 1) {
            followUpSkill = sorted.stream()
                    .filter(s -> s != primarySkill && (s.getKi() == null || s.getKi() <= 12))
                    .findFirst()
                    .orElse(sorted.get(0));
        }

        SuperAttackTierEnum primaryFallback = isLr ? SuperAttackTierEnum.MEGA_COLOSSAL : SuperAttackTierEnum.IMMENSE;
        SuperAttackTierEnum followUpFallback = isLr ? SuperAttackTierEnum.COLOSSAL : SuperAttackTierEnum.IMMENSE;
        ParsedSuperAttack primary = parseSingle(primarySkill, primaryFallback, saLvMax);
        ParsedSuperAttack followUp = followUpSkill != null
                ? parseSingle(followUpSkill, followUpFallback, saLvMax)
                : (isLr ? buildFallbackColossal(saLvMax) : primary);
        return new CardSuperProfile(primary, followUp);
    }

    static ParsedSuperAttack parseSingle(CardSkillPO skill, SuperAttackTierEnum fallbackTier, int saLvMax) {
        String cleaned = cleanDesc(skill.getEffectDesc());
        SuperAttackTierEnum tier = detectTier(cleaned);
        if (tier == null) {
            tier = fallbackTier;
        }
        BigDecimal basePct = resolveBaseMultiplierPct(tier, saLvMax);
        BoostSummary boosts = parseBoosts(cleaned);
        return new ParsedSuperAttack(
                tier,
                basePct,
                boosts.tempAtkPct,
                boosts.tempDefPct,
                boosts.stackAtkPct,
                boosts.stackDefPct,
                skill.getKi()
        );
    }

    private static ParsedSuperAttack buildFallbackColossal(int saLvMax) {
        BigDecimal basePct = resolveBaseMultiplierPct(SuperAttackTierEnum.COLOSSAL, saLvMax);
        return new ParsedSuperAttack(SuperAttackTierEnum.COLOSSAL, basePct, ZERO, ZERO, ZERO, ZERO, 12);
    }

    private static BigDecimal resolveBaseMultiplierPct(SuperAttackTierEnum tier, int saLvMax) {
        int clampedLevel = Math.max(1, saLvMax);
        try {
            return DokkanMultiplierTable.getSuperAttackBaseMultiplierPct(tier, clampedLevel);
        } catch (RuntimeException ignored) {
            return DokkanMultiplierTable.getSuperAttackBaseMultiplierPct(tier, 10);
        }
    }

    static SuperAttackTierEnum detectTier(String text) {
        if (StringUtils.isBlank(text)) {
            return null;
        }
        if (text.contains("超极大") || text.contains("超極大")) {
            return SuperAttackTierEnum.MEGA_COLOSSAL;
        }
        if (text.contains("超绝特大") || text.contains("超絕特大")) {
            return SuperAttackTierEnum.IMMENSE;
        }
        if (text.contains("超特大")) {
            return SuperAttackTierEnum.SUPREME;
        }
        if (text.contains("极大") || text.contains("極大")) {
            return SuperAttackTierEnum.COLOSSAL;
        }
        if (text.contains("特大") || text.contains("大规模") || text.contains("大規模")) {
            return SuperAttackTierEnum.EXTREME;
        }
        if (text.contains("破坏性") || text.contains("破壞性") || text.contains("大伤害") || text.contains("大傷害")) {
            return SuperAttackTierEnum.DESTRUCTIVE;
        }
        if (text.contains("中等伤害") || text.contains("中等傷害")) {
            return SuperAttackTierEnum.HUGE;
        }
        if (text.contains("低伤害") || text.contains("低傷害")) {
            return SuperAttackTierEnum.LOW;
        }
        return null;
    }

    /**
     * 解析必杀描述中的 ATK/DEF 加成：
     * - 1~2 回合内：归入当回合临时加成（tempAtkPct / tempDefPct），无需外部传层数；
     * - 永久（未写回合数）或 > 2 回合（如 3/4/6/99 回合）：归入可跨回合叠加项（stackAtkPct / stackDefPct）。
     **/
    static BoostSummary parseBoosts(String text) {
        if (StringUtils.isBlank(text)) {
            return new BoostSummary(ZERO, ZERO, ZERO, ZERO);
        }
        String compact = text.replaceAll("\\s+", "");
        BigDecimal tempAtk = ZERO;
        BigDecimal tempDef = ZERO;
        BigDecimal stackAtk = ZERO;
        BigDecimal stackDef = ZERO;

        String[] clauses = CLAUSE_SPLIT_PATTERN.split(compact);
        for (String rawClause : clauses) {
            String clause = rawClause.trim();
            if (clause.isEmpty() || clause.contains("敌人") || clause.contains("敵人") || clause.contains("伙伴") || clause.contains("夥伴")) {
                continue;
            }
            if (!clause.contains("提升")) {
                continue;
            }
            Matcher timed = TIMED_CLAUSE_PATTERN.matcher(clause);
            boolean crossTurnStack;
            String body;
            if (timed.find()) {
                int turns = Integer.parseInt(timed.group(1));
                crossTurnStack = turns >= CROSS_TURN_MIN_TURNS;
                body = timed.group(2);
            } else {
                crossTurnStack = true;
                body = clause;
            }

            Matcher bothMatcher = ATK_AND_DEF_PATTERN.matcher(body);
            if (bothMatcher.find()) {
                BigDecimal val = resolveMagnitude(bothMatcher.group(0), crossTurnStack);
                if (crossTurnStack) {
                    stackAtk = stackAtk.add(val);
                    stackDef = stackDef.add(val);
                } else {
                    tempAtk = tempAtk.add(val);
                    tempDef = tempDef.add(val);
                }
                continue;
            }

            Matcher atkMatcher = ATK_ONLY_PATTERN.matcher(body);
            if (atkMatcher.find()) {
                BigDecimal val = resolveMagnitude(atkMatcher.group(0), false);
                if (crossTurnStack) {
                    stackAtk = stackAtk.add(val);
                } else {
                    tempAtk = tempAtk.add(val);
                }
            }
            Matcher defMatcher = DEF_ONLY_PATTERN.matcher(body);
            if (defMatcher.find()) {
                BigDecimal val = resolveMagnitude(defMatcher.group(0), false);
                if (crossTurnStack) {
                    stackDef = stackDef.add(val);
                } else {
                    tempDef = tempDef.add(val);
                }
            }
        }
        return new BoostSummary(tempAtk, tempDef, stackAtk, stackDef);
    }

    private static BigDecimal resolveMagnitude(String phrase, boolean isCrossTurnBoth) {
        if (phrase.contains("超大幅") || phrase.contains("极大") || phrase.contains("極大")) {
            return PCT_100;
        }
        if (phrase.contains("大幅")) {
            return PCT_50;
        }
        return isCrossTurnBoth ? PCT_20 : PCT_30;
    }

    private static String cleanDesc(String desc) {
        if (StringUtils.isBlank(desc)) {
            return "";
        }
        return desc.replaceAll("\\{[^}]+}", "").trim();
    }

    record BoostSummary(BigDecimal tempAtkPct, BigDecimal tempDefPct, BigDecimal stackAtkPct, BigDecimal stackDefPct) {
    }
}
