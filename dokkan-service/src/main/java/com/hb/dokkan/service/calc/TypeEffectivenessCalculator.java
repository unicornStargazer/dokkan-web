package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.enums.CardPropTypeEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.math.BigDecimal;

/**
 * 属性克制环、阵营修正与攻守属性系数/格挡系数计算引擎（对应 Skill 第 3.2、3.3、4.4 节）。
 **/
public final class TypeEffectivenessCalculator {

    private static final BigDecimal ONE = BigDecimal.ONE;
    private static final BigDecimal HALF = DokkanCalcConstants.HALF;
    private static final BigDecimal ATK_NODE_STEP = DokkanCalcConstants.TYPE_ATK_NODE_STEP;
    private static final BigDecimal DEF_NODE_STEP = DokkanCalcConstants.TYPE_DEF_NODE_STEP;
    private static final BigDecimal CRIT_TYPE_BASE = DokkanCalcConstants.ALL_TYPES_FACTOR;
    private static final BigDecimal CRIT_BONUS_FACTOR = DokkanCalcConstants.CRIT_BONUS_FACTOR;
    private static final BigDecimal GUARD_ALL_TYPE_BASE = DokkanCalcConstants.GUARD_ALL_TYPE_BASE;

    private TypeEffectivenessCalculator() {
    }

    /**
     * 标准化后的属性与阵营组合。
     **/
    @Getter
    @AllArgsConstructor
    public static class ParsedProp {
        private final CardPropTypeEnum fullEnum;
        private final CardPropTypeEnum alignment;
        private final CardPropTypeEnum color;

        public String getDisplayName() {
            return fullEnum.getDescription();
        }
    }

    /**
     * 属性与格挡修正结果。
     **/
    @Getter
    @AllArgsConstructor
    public static class ModifierResult {
        private final BigDecimal typeModifier;
        private final BigDecimal guardModifier;
        private final boolean ignoreDefense;
        private final String relationDescription;
        private final String formulaDetail;
    }

    /**
     * 解析属性字符串：支持 "超力"、"SUPER_STR"、"13" 等完整超/极+五色格式。
     **/
    public static ParsedProp parsePropType(String raw, String fieldLabel) {
        if (raw == null || raw.isBlank()) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, fieldLabel + "不能为空");
        }
        String text = raw.trim();
        CardPropTypeEnum matched = null;
        try {
            int code = Integer.parseInt(text);
            matched = CardPropTypeEnum.getCardPropEnumByType(code);
        } catch (NumberFormatException ignored) {
            for (CardPropTypeEnum item : CardPropTypeEnum.values()) {
                if (item.getDescription().equals(text) || item.name().equalsIgnoreCase(text)) {
                    matched = item;
                    break;
                }
            }
        }
        if (matched == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, fieldLabel + "无效：" + raw);
        }
        Integer alignmentCode = CardPropTypeEnum.getProp(matched.getType());
        if (alignmentCode == null || alignmentCode.equals(CardPropTypeEnum.UNKNOWN.getType())) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR,
                    fieldLabel + "必须包含阵营与五色（例如 超力/极速），当前为：" + raw);
        }
        CardPropTypeEnum alignment = CardPropTypeEnum.getCardPropEnumByType(alignmentCode);
        CardPropTypeEnum color = CardPropTypeEnum.getCardPropEnumByType(matched.getType() % 10);
        return new ParsedProp(matched, alignment, color);
    }

    /**
     * 判断进攻方颜色是否天然克制防守方颜色：力(STR) -> 体(PHY) -> 知(INT) -> 技(TEQ) -> 速(AGL) -> 力(STR)。
     **/
    public static boolean hasNaturalAdvantage(CardPropTypeEnum attackerColor, CardPropTypeEnum defenderColor) {
        return (attackerColor == CardPropTypeEnum.STR && defenderColor == CardPropTypeEnum.PHY)
                || (attackerColor == CardPropTypeEnum.PHY && defenderColor == CardPropTypeEnum.INT)
                || (attackerColor == CardPropTypeEnum.INT && defenderColor == CardPropTypeEnum.TEQ)
                || (attackerColor == CardPropTypeEnum.TEQ && defenderColor == CardPropTypeEnum.AGL)
                || (attackerColor == CardPropTypeEnum.AGL && defenderColor == CardPropTypeEnum.STR);
    }

    /**
     * 计算我方攻击敌方时的属性系数与格挡系数（Skill 3.2 + 3.3）。
     **/
    public static ModifierResult resolvePlayerAttack(ParsedProp attacker,
                                                     ParsedProp defender,
                                                     int typeAtkBoostLevel,
                                                     boolean critical,
                                                     boolean effectiveAgainstAllTypes,
                                                     boolean disableGuard) {
        boolean sameAlignment = attacker.getAlignment() == defender.getAlignment();
        boolean naturalAdvantage = hasNaturalAdvantage(attacker.getColor(), defender.getColor());
        boolean naturalDisadvantage = hasNaturalAdvantage(defender.getColor(), attacker.getColor());
        String relation = buildRelationLabel(sameAlignment, naturalAdvantage, naturalDisadvantage, true);

        BigDecimal nodeBonus = naturalAdvantage
                ? ATK_NODE_STEP.multiply(BigDecimal.valueOf(typeAtkBoostLevel))
                : BigDecimal.ZERO;

        if (critical) {
            // 暴击：(1.5 + 天然克制属性攻击节点*0.05) * 1.25，格挡=1，无视防御
            BigDecimal typeMod = CRIT_TYPE_BASE.add(nodeBonus).multiply(CRIT_BONUS_FACTOR);
            String detail = naturalAdvantage && typeAtkBoostLevel > 0
                    ? String.format("暴击 + 天然克制(%d级属性攻)：(1.5 + 0.05×%d) × 1.25 = %s，无视防御与格挡",
                    typeAtkBoostLevel, typeAtkBoostLevel, typeMod.stripTrailingZeros().toPlainString())
                    : String.format("暴击：1.5 × 1.25 = %s，无视防御与格挡", typeMod.stripTrailingZeros().toPlainString());
            return new ModifierResult(typeMod, ONE, true, relation, detail);
        }

        if (effectiveAgainstAllTypes) {
            // 全属性克制：1.5 + 天然克制属性攻击节点*0.05，格挡=1
            BigDecimal typeMod = CRIT_TYPE_BASE.add(nodeBonus);
            String detail = naturalAdvantage && typeAtkBoostLevel > 0
                    ? String.format("全属性克制 + 天然克制(%d级属性攻)：1.5 + 0.05×%d = %s，格挡=1",
                    typeAtkBoostLevel, typeAtkBoostLevel, typeMod.stripTrailingZeros().toPlainString())
                    : "全属性克制：属性系数 1.5，格挡系数 1";
            return new ModifierResult(typeMod, ONE, false, relation, detail);
        }

        BigDecimal baseType = baseTypeModifier(sameAlignment, naturalAdvantage, naturalDisadvantage);
        BigDecimal guard = naturalDisadvantage ? HALF : ONE;
        if (naturalDisadvantage && disableGuard) {
            // 防御无效（格挡无效）：仅天然劣势时生效，属性系数保持原值，格挡系数变为 1
            String detail = String.format("%s + 防御无效（格挡无效）：属性系数保持 %s，格挡系数改为 1",
                    relation, baseType.stripTrailingZeros().toPlainString());
            return new ModifierResult(baseType, ONE, false, relation, detail);
        }

        BigDecimal finalType = baseType.add(nodeBonus);
        String detail = naturalAdvantage && typeAtkBoostLevel > 0
                ? String.format("%s + %d级属性攻：%s + 0.05×%d = %s，格挡=%s",
                relation, typeAtkBoostLevel, baseType.stripTrailingZeros().toPlainString(),
                typeAtkBoostLevel, finalType.stripTrailingZeros().toPlainString(),
                guard.stripTrailingZeros().toPlainString())
                : String.format("%s：属性系数 %s，格挡系数 %s",
                relation, finalType.stripTrailingZeros().toPlainString(), guard.stripTrailingZeros().toPlainString());
        return new ModifierResult(finalType, guard, false, relation, detail);
    }

    /**
     * 计算敌方攻击我方时的属性系数与格挡系数（Skill 3.2 + 4.4）。
     **/
    public static ModifierResult resolveEnemyAttack(ParsedProp enemyAttacker,
                                                    ParsedProp playerDefender,
                                                    int typeDefBoostLevel,
                                                    boolean guardAll,
                                                    boolean enemyCritical) {
        boolean sameAlignment = enemyAttacker.getAlignment() == playerDefender.getAlignment();
        // 受击方（我方）处于天然优势，即我方克制敌方
        boolean playerNaturalAdvantage = hasNaturalAdvantage(playerDefender.getColor(), enemyAttacker.getColor());
        boolean playerNaturalDisadvantage = hasNaturalAdvantage(enemyAttacker.getColor(), playerDefender.getColor());
        String relation = buildRelationLabel(sameAlignment, playerNaturalDisadvantage, playerNaturalAdvantage, false);

        BigDecimal defNodeReduction = DEF_NODE_STEP.multiply(BigDecimal.valueOf(typeDefBoostLevel));

        if (enemyCritical) {
            if (guardAll) {
                // 敌方暴击面对我方全属性格挡：属性系数 0.8 - 节点*0.01，格挡系数 0.5
                BigDecimal typeMod = GUARD_ALL_TYPE_BASE.subtract(defNodeReduction);
                String detail = String.format("敌方暴击 vs 我方全属性格挡(%d级属性防)：0.8 - 0.01×%d = %s，格挡=0.5",
                        typeDefBoostLevel, typeDefBoostLevel, typeMod.stripTrailingZeros().toPlainString());
                return new ModifierResult(typeMod, HALF, false, relation, detail);
            }
            // 敌方暴击且我方无全属性格挡：属性系数=1（天然优势时再减属性防节点），无视普通格挡(格挡=1)
            BigDecimal typeMod = playerNaturalAdvantage ? ONE.subtract(defNodeReduction) : ONE;
            String detail = playerNaturalAdvantage && typeDefBoostLevel > 0
                    ? String.format("敌方暴击 + 我方天然优势(%d级属性防)：1 - 0.01×%d = %s，无视普通格挡(格挡=1)",
                    typeDefBoostLevel, typeDefBoostLevel, typeMod.stripTrailingZeros().toPlainString())
                    : "敌方暴击：属性系数=1，无视普通格挡(格挡=1)";
            return new ModifierResult(typeMod, ONE, false, relation, detail);
        }

        if (guardAll) {
            // 全属性格挡：属性系数 0.8 - 属性防节点*0.01，格挡系数 0.5
            BigDecimal typeMod = GUARD_ALL_TYPE_BASE.subtract(defNodeReduction);
            String detail = String.format("全属性格挡(%d级属性防)：0.8 - 0.01×%d = %s，格挡=0.5",
                    typeDefBoostLevel, typeDefBoostLevel, typeMod.stripTrailingZeros().toPlainString());
            return new ModifierResult(typeMod, HALF, false, relation, detail);
        }

        BigDecimal baseType = baseTypeModifier(sameAlignment, playerNaturalDisadvantage, playerNaturalAdvantage);
        BigDecimal guard = playerNaturalAdvantage ? HALF : ONE;
        BigDecimal finalType = playerNaturalAdvantage ? baseType.subtract(defNodeReduction) : baseType;
        String detail = playerNaturalAdvantage && typeDefBoostLevel > 0
                ? String.format("%s + %d级属性防：%s - 0.01×%d = %s，格挡=0.5",
                relation, typeDefBoostLevel, baseType.stripTrailingZeros().toPlainString(),
                typeDefBoostLevel, finalType.stripTrailingZeros().toPlainString())
                : String.format("%s：属性系数 %s，格挡系数 %s",
                relation, finalType.stripTrailingZeros().toPlainString(), guard.stripTrailingZeros().toPlainString());
        return new ModifierResult(finalType, guard, false, relation, detail);
    }

    /**
     * 基础属性系数表（Skill 3.2）：attackerAdvantage=攻方优势（受击方劣势），attackerDisadvantage=攻方劣势（受击方优势）。
     **/
    private static BigDecimal baseTypeModifier(boolean sameAlignment,
                                               boolean attackerAdvantage,
                                               boolean attackerDisadvantage) {
        if (attackerAdvantage) {
            return sameAlignment ? new BigDecimal("1.25") : new BigDecimal("1.5");
        }
        if (attackerDisadvantage) {
            return sameAlignment ? new BigDecimal("0.9") : ONE;
        }
        return sameAlignment ? ONE : new BigDecimal("1.15");
    }

    private static String buildRelationLabel(boolean sameAlignment,
                                             boolean attackerAdvantage,
                                             boolean attackerDisadvantage,
                                             boolean playerIsAttacker) {
        String camp = sameAlignment ? "同阵营" : "敌对阵营";
        if (playerIsAttacker) {
            if (attackerAdvantage) {
                return camp + " · 我方属性克制";
            }
            if (attackerDisadvantage) {
                return camp + " · 敌方属性优势（格挡）";
            }
            return camp + " · 平属性";
        }
        if (attackerDisadvantage) {
            return camp + " · 我方属性优势（格挡）";
        }
        if (attackerAdvantage) {
            return camp + " · 我方属性劣势（被克制）";
        }
        return camp + " · 平属性";
    }
}
