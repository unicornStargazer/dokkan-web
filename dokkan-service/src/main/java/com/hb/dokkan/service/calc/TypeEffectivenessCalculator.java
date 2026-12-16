package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CalcValidationMessages;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.DamageDealtInput;
import com.hb.dokkan.common.domain.request.calc.DamageTakenInput;
import com.hb.dokkan.common.enums.CardPropTypeEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;

import static com.hb.dokkan.common.constants.DokkanCalcConstants.*;
import static com.hb.dokkan.service.calc.CalcMathHelper.fmt;
import static java.math.BigDecimal.ONE;

/**
 * @Description 双方阵营、五色克制与属性格挡规则。
 * @Author stargazer
 * @Date 2026/12/16
 */
public final class TypeEffectivenessCalculator {
    /** 只提供无状态属性运算。 */
    private TypeEffectivenessCalculator() {
    }

    /** 标准化后的属性与阵营组合。 */
    @Getter
    @RequiredArgsConstructor
    public static class ParsedProp {
        private final CardPropTypeEnum fullEnum;
        private final CardPropTypeEnum alignment;
        private final CardPropTypeEnum color;

        /** 返回响应和明细使用的中文属性名称。 */
        public String getDisplayName() {
            String display = fullEnum.getDescription();
            return display;
        }
    }

    /** 属性系数、格挡系数与是否跳过防御。 */
    private record Factors(BigDecimal type, BigDecimal guard, boolean ignoreDefense) {
    }

    /** 属性与格挡修正结果。 */
    @Getter
    public static class ModifierResult {
        private final BigDecimal typeModifier;
        private final BigDecimal guardModifier;
        private final boolean ignoreDefense;
        private final String relationDescription;
        private final String formulaDetail;

        /** 将实际生效的修正与基础克制关系分别保留。 */
        private ModifierResult(Factors factors, String relation, String detail) {
            typeModifier = factors.type;
            guardModifier = factors.guard;
            ignoreDefense = factors.ignoreDefense;
            relationDescription = relation;
            formulaDetail = detail;
        }
    }

    /**
     * 支持中文名称、枚举名和完整属性数值编码。
     * @param raw 原始属性
     * @param fieldLabel 异常信息所用字段名
     * @return 包含阵营与五色的属性
     */
    public static ParsedProp parsePropType(String raw, String fieldLabel) {
        boolean blank = raw == null;
        if (raw != null) {
            blank = raw.isBlank();
        }
        if (blank) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, fieldLabel + "不能为空");
        }
        String text = raw.trim();
        CardPropTypeEnum matched = null;
        try {
            int code = Integer.parseInt(text);
            matched = CardPropTypeEnum.getCardPropEnumByType(code);
        } catch (NumberFormatException ignored) {
            CardPropTypeEnum[] properties = CardPropTypeEnum.values();
            for (CardPropTypeEnum item : properties) {
                String description = item.getDescription();
                String name = item.name();
                boolean chinese = description.equals(text);
                boolean english = name.equalsIgnoreCase(text);
                if (chinese || english) {
                    matched = item;
                    break;
                }
            }
        }
        if (matched == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, fieldLabel + "无效：" + raw);
        }
        int code = matched.getType();
        Integer alignmentCode = CardPropTypeEnum.getProp(code);
        CardPropTypeEnum unknown = CardPropTypeEnum.UNKNOWN;
        int unknownCode = unknown.getType();
        if (alignmentCode == null || alignmentCode == unknownCode) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, fieldLabel + CalcValidationMessages.INCOMPLETE_PROP + raw);
        }
        CardPropTypeEnum alignment = CardPropTypeEnum.getCardPropEnumByType(alignmentCode);
        CardPropTypeEnum color = CardPropTypeEnum.getCardPropEnumByType(code % PROP_COLOR_RADIX);
        ParsedProp prop = new ParsedProp(matched, alignment, color);
        return prop;
    }

    /**
     * 判断力、体、知、技、速的天然克制环。
     * @param attackerColor 攻击方五色
     * @param defenderColor 防守方五色
     * @return 攻方是否克制守方
     */
    public static boolean hasNaturalAdvantage(CardPropTypeEnum attackerColor, CardPropTypeEnum defenderColor) {
        return (attackerColor == CardPropTypeEnum.STR && defenderColor == CardPropTypeEnum.PHY)
                || (attackerColor == CardPropTypeEnum.PHY && defenderColor == CardPropTypeEnum.INT)
                || (attackerColor == CardPropTypeEnum.INT && defenderColor == CardPropTypeEnum.TEQ)
                || (attackerColor == CardPropTypeEnum.TEQ && defenderColor == CardPropTypeEnum.AGL)
                || (attackerColor == CardPropTypeEnum.AGL && defenderColor == CardPropTypeEnum.STR);
    }

    /**
     * 暴击优先于全克，全克优先于普通属性关系。
     * @param attacker 我方属性
     * @param defender 敌方属性
     * @param nodes 已校验的属性攻击节点等级
     * @param input 暴击、Dokkan、全克与格挡无效开关
     * @return 进攻修正及说明
     */
    public static ModifierResult resolvePlayerAttack(ParsedProp attacker, ParsedProp defender, int nodes, DamageDealtInput input) {
        boolean same = attacker.alignment == defender.alignment;
        boolean advantage = hasNaturalAdvantage(attacker.color, defender.color);
        boolean disadvantage = hasNaturalAdvantage(defender.color, attacker.color);
        String relation = buildRelationLabel(same, advantage, disadvantage, true);
        BigDecimal level = BigDecimal.valueOf(nodes);
        BigDecimal bonus = BigDecimal.ZERO;
        if (advantage) {
            bonus = TYPE_ATK_NODE_STEP.multiply(level);
        }
        Integer dokkan = input.getDokkanModeNodes();
        Boolean crit = input.getCritical();
        Boolean all = input.getEffectiveAgainstAllTypes();
        Boolean disabled = input.getDisableGuard();
        boolean critical = dokkan != null || (crit != null && crit);
        boolean boosted = advantage && nodes > 0;
        Factors factors;
        String detail;
        if (critical || (all != null && all)) {
            // 暴击和全克都只在天然克制时享受攻击节点。
            BigDecimal type = ALL_TYPES_FACTOR.add(bonus);
            if (critical) {
                type = type.multiply(CRIT_BONUS_FACTOR);
            }
            String value = fmt(type);
            if (critical) {
                detail = String.format("暴击：1.5 × 1.25 = %s，无视防御与格挡", value);
                if (boosted) {
                    detail = String.format("暴击 + 天然克制(%d级属性攻)：(1.5 + 0.05×%d) × 1.25 = %s，无视防御与格挡", nodes, nodes, value);
                }
            } else {
                detail = "全属性克制：属性系数 1.5，格挡系数 1";
                if (boosted) {
                    detail = String.format("全属性克制 + 天然克制(%d级属性攻)：1.5 + 0.05×%d = %s，格挡=1", nodes, nodes, value);
                }
            }
            factors = new Factors(type, ONE, critical);
        } else {
            BigDecimal base = baseTypeModifier(same, advantage, disadvantage);
            BigDecimal guard = disadvantage ? HALF : ONE;
            BigDecimal type = base.add(bonus);
            String baseText = fmt(base);
            String finalText = fmt(type);
            String guardText = fmt(guard);
            if (disadvantage && disabled != null && disabled) {
                guard = ONE;
                detail = String.format("%s + 防御无效（格挡无效）：属性系数保持 %s，格挡系数改为 1", relation, baseText);
            } else if (boosted) {
                detail = String.format("%s + %d级属性攻：%s + 0.05×%d = %s，格挡=%s", relation, nodes, baseText, nodes, finalText, guardText);
            } else {
                detail = String.format("%s：属性系数 %s，格挡系数 %s", relation, finalText, guardText);
            }
            factors = new Factors(type, guard, false);
        }
        ModifierResult result = new ModifierResult(factors, relation, detail);
        return result;
    }

    /**
     * 我方全属性格挡优先于敌方暴击，普通格挡在敌方暴击时失效。
     * @param enemy 敌方属性
     * @param player 我方属性
     * @param nodes 已校验的属性防御节点等级
     * @param input 全属性格挡与敌方暴击开关
     * @return 承伤修正及说明
     */
    public static ModifierResult resolveEnemyAttack(ParsedProp enemy, ParsedProp player, int nodes, DamageTakenInput input) {
        boolean same = enemy.alignment == player.alignment;
        boolean advantage = hasNaturalAdvantage(player.color, enemy.color);
        boolean disadvantage = hasNaturalAdvantage(enemy.color, player.color);
        String relation = buildRelationLabel(same, disadvantage, advantage, false);
        BigDecimal level = BigDecimal.valueOf(nodes);
        BigDecimal reduction = TYPE_DEF_NODE_STEP.multiply(level);
        Boolean all = input.getGuardAll();
        Boolean crit = input.getEnemyCritical();
        boolean critical = crit != null && crit;
        boolean boosted = advantage && nodes > 0;
        Factors factors;
        String detail;
        if (all != null && all) {
            BigDecimal type = GUARD_ALL_TYPE_BASE.subtract(reduction);
            String value = fmt(type);
            String prefix = critical ? "敌方暴击 vs 我方全属性格挡" : "全属性格挡";
            detail = String.format("%s(%d级属性防)：0.8 - 0.01×%d = %s，格挡=0.5", prefix, nodes, nodes, value);
            factors = new Factors(type, HALF, false);
        } else if (critical) {
            BigDecimal type = ONE;
            if (advantage) {
                type = ONE.subtract(reduction);
            }
            detail = "敌方暴击：属性系数=1，无视普通格挡(格挡=1)";
            if (boosted) {
                String value = fmt(type);
                detail = String.format("敌方暴击 + 我方天然优势(%d级属性防)：1 - 0.01×%d = %s，无视普通格挡(格挡=1)", nodes, nodes, value);
            }
            factors = new Factors(type, ONE, false);
        } else {
            BigDecimal base = baseTypeModifier(same, disadvantage, advantage);
            BigDecimal guard = advantage ? HALF : ONE;
            BigDecimal type = base;
            if (advantage) {
                type = base.subtract(reduction);
            }
            String value = fmt(type);
            if (boosted) {
                String original = fmt(base);
                detail = String.format("%s + %d级属性防：%s - 0.01×%d = %s，格挡=0.5", relation, nodes, original, nodes, value);
            } else {
                String factor = fmt(guard);
                detail = String.format("%s：属性系数 %s，格挡系数 %s", relation, value, factor);
            }
            factors = new Factors(type, guard, false);
        }
        ModifierResult result = new ModifierResult(factors, relation, detail);
        return result;
    }

    /** 基础倍率只依赖攻击方的阵营和天然克制关系。 */
    private static BigDecimal baseTypeModifier(boolean same, boolean advantage, boolean disadvantage) {
        if (advantage) {
            return same ? SAME_CAMP_ADVANTAGE : ALL_TYPES_FACTOR;
        }
        if (disadvantage) {
            return same ? SAME_CAMP_DISADVANTAGE : ONE;
        }
        return same ? ONE : OPPOSING_CAMP_NEUTRAL;
    }

    /** 克制关系始终以我方为展示视角。 */
    private static String buildRelationLabel(boolean same, boolean advantage, boolean disadvantage, boolean playerAttacks) {
        String camp = same ? "同阵营" : "敌对阵营";
        if (advantage) {
            return camp + (playerAttacks ? " · 我方属性克制" : " · 我方属性劣势（被克制）");
        }
        if (disadvantage) {
            return camp + (playerAttacks ? " · 敌方属性优势（格挡）" : " · 我方属性优势（格挡）");
        }
        return camp + " · 平属性";
    }
}
