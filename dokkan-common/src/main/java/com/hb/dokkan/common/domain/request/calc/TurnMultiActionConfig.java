package com.hb.dokkan.common.domain.request.calc;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 回合多动、主动技联动、潜力追击、暴击率与等效面板配置。
 **/
@Data
public class TurnMultiActionConfig implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 是否启用回合多动汇总计算（默认 false；配置了追击/潜力连击/主动技开关时自动生效）。
     **/
    private Boolean enabled = false;

    /**
     * 极限一回合是否计入攻击型主动技（默认 false）。
     * 开启后：极限一回合 = 攻击型主动技 + 首动 + 全部被动追击必杀 + 潜力追击必杀；
     * 若同时配置了 activeBuffAtkPcts / activeBuffDefPcts，主动技释放后本回合后续多动将吃到主动 Buff。
     **/
    private Boolean includeActiveSkillInMaxTurn = false;

    /**
     * 追击必杀基础倍率 %（如 LR 12 气极大 425%；留空时查 followUpSaDamageTier 或沿用主必杀基础倍率）。
     **/
    private BigDecimal followUpSaBaseMultiplierPct;

    /**
     * 追击必杀基础倍率档位（如 LR 常见 COLOSSAL；留空则沿用主必杀档位）。
     **/
    private String followUpSaDamageTier;

    /**
     * 追击必杀等级（留空则沿用主必杀 saLevel）。
     **/
    private Integer followUpSaLevel;

    /**
     * 追击必杀气力（遵循追击必杀下调至最低必杀气力规则：默认 12 气，支持 9 气 UR 自定义）。
     **/
    private Integer followUpSaKi = 12;

    /**
     * 追击必杀临时攻击提升 %（留空时沿用主必杀 saTempAtkPct）。
     **/
    private BigDecimal followUpSaTempAtkPct;

    /**
     * 追击必杀每层叠攻 %（留空时沿用主必杀 saStackAtkPerTurnPct）。
     **/
    private BigDecimal followUpSaStackAtkPct;

    /**
     * 首动必杀附带的防御提升 %（例如 1 回合大幅加防传 50；用于动后防御随必杀次数精确叠加）。
     **/
    private BigDecimal primarySaDefRaisePct;

    /**
     * 每发追击必杀附带的防御提升 %（留空时沿用 primarySaDefRaisePct）。
     **/
    private BigDecimal followUpSaDefRaisePct;

    /**
     * 被动追击词条列表（支持配置多条不同触发率与必杀率的追击）。
     **/
    private List<PassiveFollowUpParam> passiveFollowUps;

    /**
     * 潜力「连续攻击（追击）」等级（0-35，每级 +2% 单次行动触发率；触发后 50% 必杀 / 50% 普攻）。
     **/
    private Integer potentialAaLevel = 0;

    /* ==================== 等效面板（全属性克制 / 暴击率） ==================== */

    /**
     * 角色是否具备全属性克制（等效 ×1.5）。
     **/
    private Boolean effectiveAgainstAllTypes = false;

    /**
     * 被动暴击率 %（0-100）。
     **/
    private BigDecimal passiveCritChancePct = BigDecimal.ZERO;

    /**
     * 潜力「奋力一击（暴击）」等级（0-35，每级 +2%）。
     **/
    private Integer potentialCritLevel = 0;

    /**
     * 链接暴击率 %（0-100）。
     **/
    private BigDecimal linkCritChancePct = BigDecimal.ZERO;

    /**
     * 主动技是否必定暴击（默认 false；true 时主动技期望有效面板直接按 ×1.875）。
     **/
    private Boolean activeSkillGuaranteedCrit = false;

    /* ==================== 普攻反击配置 ==================== */

    /**
     * 本回合普攻反击次数（0 表示不计反击；支持用户按实战Boss普攻段数指定，例如 1~20 次）。
     **/
    private Integer normalCounterCount = 0;

    /**
     * 普攻反击威力档位（ENORMOUS=2.0x / TREMENDOUS=3.0x / FEROCIOUS=4.0x / SUPER_FEROCIOUS=5.0x；留空沿用主请求 counterTier 或默认 TREMENDOUS）。
     **/
    private String normalCounterTier;
}
