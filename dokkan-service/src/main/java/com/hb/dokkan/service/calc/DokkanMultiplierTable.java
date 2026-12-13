package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.enums.calc.SuperAttackTierEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.Map;

/**
 * Dokkan 固定查表数据：Lv1-25 必杀基础倍率表、气力 0-24 最低伤害表、Dokkan Mode 节点倍率与气力线性插值。
 **/
public final class DokkanMultiplierTable {

    private static final BigDecimal ELEVEN = new BigDecimal("11");
    private static final BigDecimal TWELVE = new BigDecimal("12");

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

    private static final BigDecimal[] DOKKAN_NODE_MULTIPLIERS = new BigDecimal[]{
            new BigDecimal("1.0"),
            new BigDecimal("1.3"),
            new BigDecimal("1.5"),
            new BigDecimal("1.7"),
            new BigDecimal("1.8"),
            new BigDecimal("2.0"),
            new BigDecimal("2.1")
    };

    static {
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.LOW, new int[]{
                130, 140, 150, 160, 170, 180, 190, 200, 210, 220
        });
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.HUGE, new int[]{
                170, 180, 190, 200, 210, 220, 230, 240, 250, 260
        });
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.DESTRUCTIVE, new int[]{
                200, 210, 220, 230, 240, 250, 260, 270, 280, 290,
                300, 310, 320, 330, 340, 350, 360, 370, 380, 420,
                430, 440, 450, 460, 470
        });
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.EXTREME, new int[]{
                220, 235, 250, 265, 280, 295, 310, 325, 340, 355,
                370, 385, 400, 415, 430
        });
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.SUPREME, new int[]{
                250, 270, 290, 310, 330, 350, 370, 390, 410, 430,
                450, 470, 490, 510, 530, 550, 570, 590, 610, 630
        });
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.IMMENSE, new int[]{
                280, 305, 330, 355, 380, 405, 430, 455, 480, 505,
                530, 555, 580, 605, 630
        });
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.COLOSSAL, new int[]{
                300, 305, 310, 315, 320, 325, 330, 335, 340, 345,
                350, 355, 360, 365, 370, 375, 380, 385, 390, 425,
                430, 435, 440, 445, 450
        });
        SA_MULTIPLIER_TABLE.put(SuperAttackTierEnum.MEGA_COLOSSAL, new int[]{
                350, 360, 370, 380, 390, 400, 410, 420, 430, 440,
                450, 460, 470, 480, 490, 500, 510, 520, 530, 570,
                580, 590, 600, 610, 620
        });
    }

    private DokkanMultiplierTable() {
    }

    /**
     * 查询必杀基础倍率百分比（例如超绝特大 10 技返回 505）。
     **/
    public static BigDecimal getSuperAttackBaseMultiplierPct(SuperAttackTierEnum tier, int level) {
        if (tier == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "必杀倍率档位无效");
        }
        int[] values = SA_MULTIPLIER_TABLE.get(tier);
        if (values == null || level < 1 || level > values.length) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR,
                    String.format("必杀档位 %s 仅支持 Lv1-%d，当前传入 Lv%d", tier.getDescription(), values == null ? 0 : values.length, level));
        }
        return BigDecimal.valueOf(values[level - 1]);
    }

    /**
     * 按 Skill 第 7 节公式计算气力系数（返回倍率小数，如 1.5、1.666667、2.0）。
     **/
    public static BigDecimal resolveKiMultiplier(BigDecimal directKiMultiplierPct,
                                                 Integer ki,
                                                 boolean isLr,
                                                 BigDecimal ki12MultiplierPct,
                                                 BigDecimal ki1MultiplierPct,
                                                 boolean forceMaxKi) {
        BigDecimal ki12 = ki12MultiplierPct == null ? DokkanCalcConstants.DEFAULT_KI_12_PCT : ki12MultiplierPct;
        if (forceMaxKi) {
            BigDecimal maxPct = isLr ? DokkanCalcConstants.LR_MAX_KI_PCT : ki12;
            return maxPct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
        }
        if (directKiMultiplierPct != null) {
            return directKiMultiplierPct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
        }
        if (ki == null) {
            // 未指定具体气力时默认按满气处理（UR 12 气，LR 24 气）。
            BigDecimal defaultPct = isLr ? DokkanCalcConstants.LR_MAX_KI_PCT : ki12;
            return defaultPct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
        }
        int maxKi = isLr ? DokkanCalcConstants.LR_MAX_KI : DokkanCalcConstants.UR_MAX_KI;
        if (ki < DokkanCalcConstants.MIN_KI || ki > maxKi) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR,
                    String.format("气力值必须在 %d-%d 之间，当前为 %d", DokkanCalcConstants.MIN_KI, maxKi, ki));
        }
        if (ki == DokkanCalcConstants.UR_MAX_KI) {
            return ki12.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
        }
        if (ki > DokkanCalcConstants.UR_MAX_KI) {
            // LR 12-24 气线性插值：(200 - ki12) / 12 * (ki - 12) + ki12
            BigDecimal pct = DokkanCalcConstants.LR_MAX_KI_PCT.subtract(ki12)
                    .multiply(BigDecimal.valueOf(ki - DokkanCalcConstants.UR_MAX_KI))
                    .divide(TWELVE, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP)
                    .add(ki12);
            return pct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
        }
        if (ki1MultiplierPct == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "气力小于 12 时必须提供 1 气最小气力系数（ki1MultiplierPct）");
        }
        // 气力 <= 12 线性插值：(ki12 - ki1) / 11 * (ki - 1) + ki1
        BigDecimal pct = ki12.subtract(ki1MultiplierPct)
                .multiply(BigDecimal.valueOf(ki - DokkanCalcConstants.MIN_KI))
                .divide(ELEVEN, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP)
                .add(ki1MultiplierPct);
        return pct.divide(DokkanCalcConstants.HUNDRED, DokkanCalcConstants.CALC_SCALE, RoundingMode.HALF_UP);
    }

    /**
     * 查询最低伤害区间 [min, max]，进攻方为 Boss 时传 0。
     **/
    public static long[] getMinDamageRange(int attackerKi) {
        int clamped = Math.max(DokkanCalcConstants.BOSS_DEFAULT_KI, Math.min(DokkanCalcConstants.LR_MAX_KI, attackerKi));
        return MIN_DAMAGE_RANGE[clamped];
    }

    /**
     * 查询 Dokkan Mode QTE 命中节点倍率（0-6 节点）。
     **/
    public static BigDecimal getDokkanModeMultiplier(int nodes) {
        if (nodes < 0 || nodes >= DOKKAN_NODE_MULTIPLIERS.length) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, "Dokkan Mode QTE 节点数必须在 0-6 之间");
        }
        return DOKKAN_NODE_MULTIPLIERS[nodes];
    }
}
