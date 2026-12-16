package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CalcValidationMessages;
import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.DamageCalcRequest;
import com.hb.dokkan.common.domain.request.calc.DamageDealtInput;
import com.hb.dokkan.common.domain.request.calc.DamageTakenInput;
import com.hb.dokkan.common.domain.response.calc.DamageCalcResponse;
import com.hb.dokkan.common.domain.response.calc.DamageOutcomeVO;
import com.hb.dokkan.common.enums.calc.DamageCalcModeEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.common.utils.StringUtils;
import com.hb.dokkan.service.calc.TypeEffectivenessCalculator.ParsedProp;

/**
 * @Description 解析一次请求的双方属性，按模式组合造成伤害、动前承伤和动后承伤。
 * @Author stargazer
 * @Date 2026/12/16
 */
final class DamageCalculation {
    private final DamageCalcRequest request;
    private final DamageCalcModeEnum mode;
    private final ParsedProp player;
    private final ParsedProp enemy;

    /** 保持模式校验、我方属性补全、敌方属性解析的报错顺序。 */
    DamageCalculation(DamageCalcRequest request, CardStatsResolver resolver) {
        this.request = request;
        mode = resolveMode(request);
        String playerProp = resolver.playerProp(request);
        player = TypeEffectivenessCalculator.parsePropType(playerProp, "我方属性(playerPropType)");
        String enemyProp = request.getEnemyPropType();
        enemy = TypeEffectivenessCalculator.parsePropType(enemyProp, "敌方属性(enemyPropType)");
    }

    /** 双向模式先结算造成伤害，再处理可独立存在的动前、动后承伤。 */
    DamageCalcResponse calculate() {
        DamageCalcResponse response = new DamageCalcResponse();
        String name = mode.name();
        String playerName = player.getDisplayName();
        String enemyName = enemy.getDisplayName();
        response.setMode(name);
        response.setPlayerPropType(playerName);
        response.setEnemyPropType(enemyName);
        if (mode == DamageCalcModeEnum.DEALT || mode == DamageCalcModeEnum.BOTH) {
            DamageDealtInput dealt = request.getDealt();
            if (dealt == null) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.MISSING_DEALT);
            }
            DamageOutcomeVO outcome = DamageSettlementCalculator.calculateDamageDealt(dealt, player, enemy);
            response.setDealtResult(outcome);
        }
        if (mode == DamageCalcModeEnum.TAKEN || mode == DamageCalcModeEnum.BOTH) {
            calculateTaken(response);
        }
        return response;
    }

    /** 双攻击仅改变当前结算的攻击类型，不修改请求，也不需要 JSON 深拷贝。 */
    private void calculateTaken(DamageCalcResponse response) {
        DamageTakenInput before = request.getPreActionTaken();
        DamageTakenInput after = request.getTaken();
        if (before == null && after == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.MISSING_TAKEN);
        }
        if (before != null) {
            Boolean pair = before.getBossPreActionPair();
            DamageOutcomeVO outcome;
            if (pair != null && pair) {
                var direct = before.getEnemyAttackPanel();
                if (direct != null) {
                    throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.DIRECT_BOSS_PAIR);
                }
                DamageOutcomeVO normal = DamageSettlementCalculator.calculateDamageTaken(before, player, enemy, DokkanCalcConstants.ENEMY_ATTACK_NORMAL);
                outcome = DamageSettlementCalculator.calculateDamageTaken(before, player, enemy, DokkanCalcConstants.ENEMY_ATTACK_SUPER);
                response.setBossNormalResult(normal);
                response.setBossSuperResult(outcome);
            } else {
                outcome = DamageSettlementCalculator.calculateDamageTaken(before, player, enemy);
            }
            // 旧版单档动前字段在双攻击模式下仍指向必杀承伤。
            response.setPreActionTakenResult(outcome);
        }
        if (after != null) {
            DamageOutcomeVO outcome = DamageSettlementCalculator.calculateDamageTaken(after, player, enemy);
            response.setTakenResult(outcome);
        }
    }

    /** 显式模式优先，未指定时按输入方向推断。 */
    private static DamageCalcModeEnum resolveMode(DamageCalcRequest request) {
        String code = request.getMode();
        boolean explicit = StringUtils.isNotBlank(code);
        if (explicit) {
            DamageCalcModeEnum parsed = DamageCalcModeEnum.parse(code);
            if (parsed == null) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_DAMAGE_MODE + code);
            }
            return parsed;
        }
        DamageDealtInput dealt = request.getDealt();
        DamageTakenInput pre = request.getPreActionTaken();
        DamageTakenInput post = request.getTaken();
        boolean hasTaken = pre != null || post != null;
        if (dealt != null) {
            return hasTaken ? DamageCalcModeEnum.BOTH : DamageCalcModeEnum.DEALT;
        }
        if (hasTaken) {
            return DamageCalcModeEnum.TAKEN;
        }
        throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.MISSING_DAMAGE_INPUT);
    }
}
