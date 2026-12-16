package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CalcValidationMessages;
import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.enums.calc.CalcAttackModeEnum;
import com.hb.dokkan.common.enums.calc.CalcStepEnum;
import com.hb.dokkan.common.enums.calc.SuperAttackTierEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.common.utils.StringUtils;
import com.hb.dokkan.service.calc.AttackPanelCalculator.Action;
import com.hb.dokkan.service.calc.AttackPanelCalculator.Bonus;

import java.math.BigDecimal;

import static com.hb.dokkan.service.calc.CalcMathHelper.*;

/**
 * @Description 攻击模板的末段策略。普攻与反击共用显示公式，攻击型主动技额外处理继承和独立增益。
 * @Author stargazer
 * @Date 2026/12/16
 */
enum AttackModeStrategy {
    NORMAL {
        /** 普攻和反击以一倍为基准，继承临时加攻、叠攻与队友加成。 */
        @Override
        BigDecimal finish(PanelValue panel, PanelCalcRequest request, Action action, Skill skill) {
            Bonus bonus = action.bonus();
            BigDecimal temp = bonus.temp();
            BigDecimal stack = bonus.stack();
            BigDecimal own = temp.add(stack);
            BigDecimal total = own.add(skill.external);
            BigDecimal multiplier = pctToMultiplier(total);
            CalcAttackModeEnum mode = action.mode();
            CalcStepEnum step = mode == CalcAttackModeEnum.COUNTER ? CalcStepEnum.COUNTER : CalcStepEnum.NORMAL;
            boolean tracing = panel.tracing();
            String detail = null;
            if (tracing) {
                String tempPct = fmt(temp);
                String stackPct = fmt(stack);
                String external = fmt(skill.external);
                String factor = fmt(multiplier);
                detail = String.format("1 + (临时 %s%% + 叠攻 %s%% + 队友 %s%%) = %s", tempPct, stackPct, external, factor);
            }
            panel.apply(step, multiplier, null, detail);
            return multiplier;
        }
    },
    SUPER {
        /** 必杀将节点、临时、叠攻和外部加成加算后扣除两类惩罚。 */
        @Override
        BigDecimal finish(PanelValue panel, PanelCalcRequest request, Action action, Skill skill) {
            BigDecimal base = action.baseOverride();
            if (base == null) {
                base = superBase(request);
            }
            Bonus bonus = action.bonus();
            BigDecimal temp = bonus.temp();
            BigDecimal stack = bonus.stack();
            BigDecimal penalty = bonus.penalty();
            BigDecimal selfBuff = request.getSaSelfBuffPenaltyPct();
            BigDecimal selfPenalty = nz(selfBuff);
            BigDecimal total = base.add(skill.nodePct);
            total = total.add(temp);
            total = total.add(stack);
            total = total.add(skill.external);
            total = total.subtract(penalty);
            total = total.subtract(selfPenalty);
            BigDecimal multiplier = fraction(total);
            boolean tracing = panel.tracing();
            String detail = null;
            if (tracing) {
                String basePct = fmt(base);
                String nodePct = fmt(skill.nodePct);
                String tempPct = fmt(temp);
                String stackPct = fmt(stack);
                String external = fmt(skill.external);
                String stackPenalty = fmt(penalty);
                String self = fmt(selfPenalty);
                String factor = fmt(multiplier);
                detail = String.format("基础 %s%% + %d级节点 %s%% + 临时 %s%% + 叠攻 %s%% + 队友 %s%% - 惩罚(%s%%+%s%%) = %s", basePct, skill.nodes, nodePct, tempPct, stackPct, external, stackPenalty, self, factor);
            }
            panel.apply(CalcStepEnum.SUPER, multiplier, null, detail);
            return multiplier;
        }
    },
    GIANT {
        /** 巨大化只保留基础、节点与当次临时提升。 */
        @Override
        BigDecimal finish(PanelValue panel, PanelCalcRequest request, Action action, Skill skill) {
            BigDecimal base = superBase(request);
            Bonus bonus = action.bonus();
            BigDecimal temp = bonus.temp();
            BigDecimal total = base.add(skill.nodePct);
            total = total.add(temp);
            BigDecimal multiplier = fraction(total);
            String basePct = fmt(base);
            String tempPct = fmt(temp);
            String nodePct = fmt(skill.nodePct);
            String factor = fmt(multiplier);
            String detail = String.format("基础 %s%% + 临时 %s%% + %d级节点 %s%% = %s", basePct, tempPct, skill.nodes, nodePct, factor);
            panel.apply(CalcStepEnum.GIANT, multiplier, null, detail);
            return multiplier;
        }
    },
    ACTIVE {
        /** 攻击型主动技先承接已有叠攻，最后单独乘群体增益。 */
        @Override
        BigDecimal finish(PanelValue panel, PanelCalcRequest request, Action action, Skill skill) {
            Bonus bonus = action.bonus();
            BigDecimal stack = bonus.stack();
            applyCarry(panel, stack, skill.external);
            BigDecimal base = request.getActiveSkillBaseMultiplierPct();
            boolean valid = isPositive(base);
            if (!valid) {
                base = DokkanCalcConstants.DEFAULT_ACTIVE_BASE_PCT;
            }
            BigDecimal extraPct = request.getActiveSkillExtraAtkPct();
            BigDecimal penaltyPct = request.getActiveSkillSelfBuffPenaltyPct();
            BigDecimal extra = nz(extraPct);
            BigDecimal penalty = nz(penaltyPct);
            BigDecimal total = base.add(extra);
            total = total.add(skill.nodePct);
            total = total.subtract(penalty);
            BigDecimal multiplier = fraction(total);
            boolean tracing = panel.tracing();
            String detail = null;
            if (tracing) {
                String baseText = fmt(base);
                String extraText = fmt(extra);
                String nodeText = fmt(skill.nodePct);
                String penaltyText = fmt(penalty);
                String factor = fmt(multiplier);
                detail = String.format("(%s%% + 额外 %s%% + %d级节点 %s%% - 惩罚 %s%%) = %s", baseText, extraText, skill.nodes, nodeText, penaltyText, factor);
            }
            panel.apply(CalcStepEnum.ACTIVE_SKILL, multiplier, null, detail);
            panel.optional(CalcStepEnum.PARTY_BUFF, skill.activeBuff, null);
            return multiplier;
        }
    };

    /** 必杀节点与独立来源的增益。 */
    record Skill(int nodes, BigDecimal nodePct, BigDecimal external, BigDecimal activeBuff) {
    }

    /** 显式映射所有攻击模式，新增枚举时编译器会提示补齐策略。 */
    static AttackModeStrategy forMode(CalcAttackModeEnum mode) {
        return switch (mode) {
            case NORMAL, COUNTER -> NORMAL;
            case SUPER -> SUPER;
            case GIANT -> GIANT;
            case ACTIVE -> ACTIVE;
        };
    }

    /** 所有模式都校验节点等级，再按当前策略执行末段乘区。 */
    final BigDecimal apply(PanelValue panel, PanelCalcRequest request, Action action, BigDecimal buff) {
        Integer level = request.getSaBoostNodes();
        int nodes = validatePotentialLevel(level, "必杀威力节点数(saBoostNodes)");
        BigDecimal count = BigDecimal.valueOf(nodes);
        BigDecimal perNode = DokkanCalcConstants.SA_BOOST_PER_NODE_PCT;
        BigDecimal nodePct = perNode.multiply(count);
        var externalPcts = request.getSaExternalAtkPcts();
        BigDecimal external = sumPcts(externalPcts);
        Skill skill = new Skill(nodes, nodePct, external, buff);
        BigDecimal multiplier = finish(panel, request, action, skill);
        return multiplier;
    }

    /** 应用当前模式的独有规则，返回动作明细所用技能倍率。 */
    abstract BigDecimal finish(PanelValue panel, PanelCalcRequest request, Action action, Skill skill);

    /** 明确指定的必杀倍率优先，否则按档位和等级查表。 */
    static BigDecimal superBase(PanelCalcRequest request) {
        BigDecimal direct = request.getSaBaseMultiplierPct();
        if (direct != null) {
            boolean valid = isPositive(direct);
            if (!valid) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_SUPER_MULTIPLIER);
            }
            return direct;
        }
        String code = request.getSaDamageTier();
        boolean present = StringUtils.isNotBlank(code);
        Integer level = request.getSaLevel();
        if (!present || level == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.MISSING_SUPER_MULTIPLIER);
        }
        SuperAttackTierEnum tier = SuperAttackTierEnum.parse(code);
        BigDecimal base = DokkanMultiplierTable.getSuperAttackBaseMultiplierPct(tier, level);
        return base;
    }

    /** 主动技不继承本次必杀临时加攻。 */
    private static void applyCarry(PanelValue panel, BigDecimal stack, BigDecimal external) {
        BigDecimal carry = stack.add(external);
        boolean enabled = isNonZero(carry);
        if (!enabled) {
            return;
        }
        BigDecimal multiplier = pctToMultiplier(carry);
        boolean tracing = panel.tracing();
        String detail = null;
        if (tracing) {
            String stackPct = fmt(stack);
            String externalPct = fmt(external);
            String factor = fmt(multiplier);
            detail = String.format("1 + (已叠攻 %s%% + 队友 %s%%) = %s", stackPct, externalPct, factor);
        }
        panel.apply(CalcStepEnum.SA_CARRY, multiplier, null, detail);
    }
}
