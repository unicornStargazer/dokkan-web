package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CalcValidationMessages;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.DamageCalcRequest;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.domain.request.calc.TurnMultiActionConfig;
import com.hb.dokkan.common.domain.response.calc.DamageCalcResponse;
import com.hb.dokkan.common.domain.response.calc.DefenseBreakdownVO;
import com.hb.dokkan.common.domain.response.calc.PanelCalcResponse;
import com.hb.dokkan.common.domain.response.calc.PanelSideResultVO;
import com.hb.dokkan.common.domain.response.calc.ResolvedCardStatsVO;
import com.hb.dokkan.common.domain.response.calc.TurnSummaryVO;
import com.hb.dokkan.common.enums.calc.CalcAttackModeEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.infrastructure.mysql.cards.CardSkillRepository;
import com.hb.dokkan.infrastructure.mysql.cards.CardStateRepository;
import com.hb.dokkan.infrastructure.mysql.cards.DokkanCardRepository;
import com.hb.dokkan.service.calc.TurnMultiActionCalculator.SuperCounts;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * @Description 面板与伤害服务入口。只负责编排请求，所有动作和结算状态都限于当次调用。
 * @Author stargazer
 * @Date 2026/12/16
 */
@Service
public class CardStatCalcService {
    private final CardStatsResolver resolver;

    /** 兼容无需自动补全必杀技能的调用方。 */
    public CardStatCalcService(DokkanCardRepository cards, CardStateRepository states) {
        this(cards, states, null);
    }

    /** 仓储可选，允许离线传入白值与属性。 */
    @Autowired
    public CardStatCalcService(@Autowired(required = false) DokkanCardRepository cards, @Autowired(required = false) CardStateRepository states, @Autowired(required = false) CardSkillRepository skills) {
        resolver = new CardStatsResolver(cards, states, skills);
    }

    /**
     * 计算角色面板与可选的回合多动汇总。
     * @param request 面板和多动参数，百分比按百分数输入
     * @return 单动攻击、四档防御与回合明细
     */
    public PanelCalcResponse calculatePanel(PanelCalcRequest request) {
        String requested = request.getAttackMode();
        CalcAttackModeEnum mode = CalcAttackModeEnum.parse(requested);
        if (mode == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_ATTACK_MODE + requested);
        }
        Boolean atk = request.getCalcAtk();
        Boolean def = request.getCalcDef();
        boolean calcAtk = atk == null || atk;
        boolean calcDef = def == null || def;
        if (!calcAtk && !calcDef) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.EMPTY_PANEL);
        }

        // 先补齐白值与技能。自身无法攻击时仍可计算防御，但不能累计必杀次数。
        ResolvedCardStatsVO card = resolver.resolve(request);
        boolean blocked = card.getCannotAttack();
        String name = mode.name();
        PanelCalcResponse response = new PanelCalcResponse();
        response.setAttackMode(name);
        response.setResolvedCard(card);
        AttackPanelCalculator attack = null;
        if (calcAtk && !blocked) {
            attack = new AttackPanelCalculator(request, card, mode);
            PanelSideResultVO single = attack.calculate();
            response.setAttackResult(single);
        }

        // 防御和回合汇总共享同一批追击槽位，单档防御继续返回动后保底值。
        TurnMultiActionConfig config = request.getTurnConfig();
        var slots = TurnMultiActionCalculator.expandSlots(blocked ? null : config);
        DefenseBreakdownVO defense = null;
        if (calcDef) {
            DefensePanelCalculator calculator = new DefensePanelCalculator(request, card);
            SuperCounts counts;
            if (blocked) {
                counts = new SuperCounts(0, 0);
            } else {
                counts = TurnMultiActionCalculator.superCounts(mode, slots, config);
            }
            defense = calculator.calculate(mode, counts);
            PanelSideResultVO guaranteed = defense.getPostActionGuaranteed();
            response.setDefenseBreakdown(defense);
            response.setDefenseResult(guaranteed);
        }
        boolean multi = TurnMultiActionCalculator.shouldComputeTurnSummary(request, mode);
        if (attack != null && multi) {
            boolean lr = card.getIsLr();
            TurnMultiActionCalculator turns = new TurnMultiActionCalculator(request, mode, lr, slots);
            TurnSummaryVO summary = turns.calculate(attack, defense);
            response.setTurnSummary(summary);
        }
        return response;
    }

    /**
     * 按请求方向结算造成伤害和动前、动后承伤。
     * @param request 伤害方向、双方属性与面板
     * @return 请求方向对应的区间和步骤
     */
    public DamageCalcResponse calculateDamage(DamageCalcRequest request) {
        DamageCalculation calculation = new DamageCalculation(request, resolver);
        DamageCalcResponse response = calculation.calculate();
        return response;
    }

    /** 保留包内被动限制判定入口。 */
    static boolean isPassiveCannotAttack(String description) {
        boolean blocked = CardStatsResolver.isPassiveCannotAttack(description);
        return blocked;
    }
}
