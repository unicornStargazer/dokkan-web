package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CalcValidationMessages;
import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.enums.calc.SuperAttackTierEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.Map;

/**
 * @Description 必杀基础倍率、最低伤害与 Dokkan 节点倍率查表及气力插值。
 * @Author stargazer
 * @Date 2026/12/16
 **/
public final class DokkanMultiplierTable {

    /** 1 气到 12 气的插值跨度。 */
    private static final BigDecimal LOWER_KI_SPAN = BigDecimal.valueOf(DokkanCalcConstants.UR_MAX_KI - DokkanCalcConstants.MIN_KI);
    /** 12 气到 24 气的插值跨度。 */
    private static final BigDecimal UPPER_KI_SPAN = BigDecimal.valueOf(DokkanCalcConstants.LR_MAX_KI - DokkanCalcConstants.UR_MAX_KI);

    /** 按档位保存各个必杀等级的百分比，数组下标从零开始。 */
    private static final Map<SuperAttackTierEnum, int[]> SA_MULTIPLIER_TABLE = new EnumMap<>(SuperAttackTierEnum.class);

    /**
     * 下标为进攻方气力（0 为 Boss 默认，1-24 为我方气力），值为 [最低伤害, 最高伤害]。
     **/
    private static final long[][] MIN_DAMAGE_RANGE = new long[][]{
            {9, 132},
            {8, 12},
            {16, 24},
            {25, 36},
            {32, 48},
            {40, 60},
            {48, 72},
            {56, 84},
            {64, 96},
            {73, 108},
            {81, 120},
            {88, 132},
            {96, 144},
            {105, 156},
            {113, 168},
            {121, 180},
            {128, 192},
            {137, 204},
            {144, 216},
            {152, 228},
            {160, 240},
            {168, 252},
            {177, 264},
            {185, 276},
            {192, 288}
    };

    /** 从未命中节点到全部命中的 Dokkan 倍率，按命中数索引。 */
    private static final BigDecimal[] DOKKAN_NODE_MULTIPLIERS = dokkanMultipliers();

    /** 保留查表倍率的小数精度，确保零节点仍以 1.0 返回。 */
    private static BigDecimal[] dokkanMultipliers() {
        String[] values = {"1.0", "1.3", "1.5", "1.7", "1.8", "2.0", "2.1"};
        BigDecimal[] multipliers = new BigDecimal[values.length];
        for (int index = 0; index < values.length; index++) {
            multipliers[index] = new BigDecimal(values[index]);
        }
        return multipliers;
    }

    static {
        int[] low = {
                130, 140, 150, 160, 170, 180, 190, 200, 210, 220
        };
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.LOW, low);
        int[] huge = {
                170, 180, 190, 200, 210, 220, 230, 240, 250, 260
        };
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.HUGE, huge);
        int[] destructive = {
                200, 210, 220, 230, 240, 250, 260, 270, 280, 290,
                300, 310, 320, 330, 340, 350, 360, 370, 380, 420,
                430, 440, 450, 460, 470
        };
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.DESTRUCTIVE, destructive);
        int[] extreme = {
                220, 235, 250, 265, 280, 295, 310, 325, 340, 355,
                370, 385, 400, 415, 430
        };
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.EXTREME, extreme);
        int[] supreme = {
                250, 270, 290, 310, 330, 350, 370, 390, 410, 430,
                450, 470, 490, 510, 530, 550, 570, 590, 610, 630
        };
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.SUPREME, supreme);
        int[] immense = {
                280, 305, 330, 355, 380, 405, 430, 455, 480, 505,
                530, 555, 580, 605, 630
        };
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.IMMENSE, immense);
        int[] colossal = {
                300, 305, 310, 315, 320, 325, 330, 335, 340, 345,
                350, 355, 360, 365, 370, 375, 380, 385, 390, 425,
                430, 435, 440, 445, 450
        };
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.COLOSSAL, colossal);
        int[] megaColossal = {
                350, 360, 370, 380, 390, 400, 410, 420, 430, 440,
                450, 460, 470, 480, 490, 500, 510, 520, 530, 570,
                580, 590, 600, 610, 620
        };
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.MEGA_COLOSSAL, megaColossal);
    }

    /** 固定查表工具无需实例化。 */
    private DokkanMultiplierTable() {
    }

    /**
     * 查询必杀基础倍率百分比。
     * @param tier 伤害档位
     * @param level 必杀等级，从一级起
     * @return 该等级的百分数倍率
     **/
    public static BigDecimal getSuperAttackBaseMultiplierPct(SuperAttackTierEnum tier, int level) {
        if (tier == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_SUPER_TIER);
        }
        int[] values = SA_MULTIPLIER_TABLE.get(tier);
        if (values == null || level < 1 || level > values.length) {
            String name = tier.getDescription();
            String message = String.format(CalcValidationMessages.INVALID_SUPER_LEVEL, name, values == null ? 0 : values.length, level);
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, message);
        }
        BigDecimal pct = BigDecimal.valueOf(values[level - 1]);
        return pct;
    }

    /**
     * 按主动技、直传倍率或实际气力确定攻击系数。
     * @param request 面板请求中的气力及倍率锚点
     * @param override 追击气力，指定后忽略首动直传倍率
     * @param isLr 是否使用 LR 气力上限
     * @param forceMaxKi 主动技强制满气
     * @return 气力倍率小数
     */
    public static BigDecimal resolveKiMultiplier(PanelCalcRequest request, Integer override, boolean isLr, boolean forceMaxKi) {
        BigDecimal anchor = request.getKi12MultiplierPct();
        BigDecimal ki12 = anchor == null ? DokkanCalcConstants.DEFAULT_KI_12_PCT : anchor;
        BigDecimal pct = isLr ? DokkanCalcConstants.LR_MAX_KI_PCT : ki12;
        if (!forceMaxKi) {
            BigDecimal direct = request.getKiMultiplierPct();
            Integer ki = request.getKi();
            if (override != null) {
                ki = override;
                direct = null;
            }
            if (direct != null) {
                pct = direct;
            } else if (ki != null) {
                BigDecimal ki1 = request.getKi1MultiplierPct();
                pct = interpolateKi(ki, isLr, ki12, ki1);
            }
        }
        BigDecimal multiplier = CalcMathHelper.fraction(pct);
        return multiplier;
    }

    /** 按 1、12、24 气锚点分段插值，先舍入插值增量，再折算百分比。 */
    private static BigDecimal interpolateKi(int ki, boolean isLr, BigDecimal ki12, BigDecimal ki1) {
        int maxKi = isLr ? DokkanCalcConstants.LR_MAX_KI : DokkanCalcConstants.UR_MAX_KI;
        if (ki < DokkanCalcConstants.MIN_KI || ki > maxKi) {
            String message = String.format(CalcValidationMessages.INVALID_KI, DokkanCalcConstants.MIN_KI, maxKi, ki);
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, message);
        }
        if (ki == DokkanCalcConstants.UR_MAX_KI) {
            return ki12;
        }
        boolean upper = ki > DokkanCalcConstants.UR_MAX_KI;
        if (!upper && ki1 == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.MISSING_KI_ANCHOR);
        }
        BigDecimal low = upper ? ki12 : ki1;
        BigDecimal high = upper ? DokkanCalcConstants.LR_MAX_KI_PCT : ki12;
        BigDecimal range = high.subtract(low);
        BigDecimal offset = BigDecimal.valueOf(ki - (upper ? DokkanCalcConstants.UR_MAX_KI : DokkanCalcConstants.MIN_KI));
        BigDecimal weighted = range.multiply(offset);
        BigDecimal gain = weighted.divide(upper ? UPPER_KI_SPAN : LOWER_KI_SPAN, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
        BigDecimal pct = gain.add(low);
        return pct;
    }

    /**
     * 查询最低伤害区间。
     * @param attackerKi 进攻方气力，Boss 传零
     * @return 对应的下限与上限
     **/
    public static long[] getMinDamageRange(int attackerKi) {
        int capped = Math.min(DokkanCalcConstants.LR_MAX_KI, attackerKi);
        int clamped = Math.max(DokkanCalcConstants.BOSS_DEFAULT_KI, capped);
        return MIN_DAMAGE_RANGE[clamped];
    }

    /**
     * 查询 Dokkan Mode QTE 命中节点倍率。
     * @param nodes 命中节点数
     * @return 对应的独立倍率
     **/
    public static BigDecimal getDokkanModeMultiplier(int nodes) {
        if (nodes < 0 || nodes >= DOKKAN_NODE_MULTIPLIERS.length) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.INVALID_DOKKAN_NODES);
        }
        return DOKKAN_NODE_MULTIPLIERS[nodes];
    }
}
