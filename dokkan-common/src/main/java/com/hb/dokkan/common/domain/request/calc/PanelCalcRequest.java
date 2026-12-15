package com.hb.dokkan.common.domain.request.calc;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/**
 * 角色攻击面板与防御面板计算请求。
 * 所有百分比字段均以百分数数值传入（例如 220 表示 +220%，150 表示 150%）。
 **/
@Data
public class PanelCalcRequest implements Serializable {
    private static final long serialVersionUID = 1L;

    /* ==================== 可选卡片查库与白值配置 ==================== */

    /**
     * 可选卡片 ID；传入后自动从数据库补全未显式指定的白值、属性和稀有度。
     **/
    private Long cardId;

    /**
     * 卡片觉醒状态：base、eza 或 seza；不传时优先取卡片最高可用状态。
     **/
    private String stateKey;

    /**
     * 查库时使用的潜力解放百分比预设（如 0、55、100），默认 100。
     **/
    private Integer potentialPercent = 100;

    /**
     * 角色属性（如 "超力"、"SUPER_STR" 或枚举码 "13"）；传 cardId 时自动补全。
     **/
    private String propType;

    /**
     * 最终攻击白值（优先级最高；未传时按满级+潜力+技能珠或 cardId 自动推导）。
     **/
    private Long baseAtk;

    /**
     * 最终防御白值（优先级最高；未传时按满级+潜力+技能珠或 cardId 自动推导）。
     **/
    private Long baseDef;

    /**
     * 满级基础攻击值（未极限或极限前满级值），用于白值推导。
     **/
    private Long maxLvAtk;

    /**
     * 满级基础防御值（未极限或极限前满级值），用于白值推导。
     **/
    private Long maxLvDef;

    /**
     * 1 级基础攻击值，仅用于 UR 极限白值推导。
     **/
    private Long lv1Atk;

    /**
     * 1 级基础防御值，仅用于 UR 极限白值推导。
     **/
    private Long lv1Def;

    /**
     * 是否使用 UR 极限白值公式推导：满级 + 潜力 + (满级 - 1级) * 0.4839。
     **/
    private Boolean urEza = false;

    /**
     * 手动指定的潜力攻击加成值。
     **/
    private Long potentialAtk;

    /**
     * 手动指定的潜力防御加成值。
     **/
    private Long potentialDef;

    /**
     * 技能珠攻击加成值（白值推导或 cardId 补全时叠加）。
     **/
    private Long skillOrbAtk = 0L;

    /**
     * 技能珠防御加成值（白值推导或 cardId 补全时叠加）。
     **/
    private Long skillOrbDef = 0L;

    /* ==================== 计算开关与攻击模式 ==================== */

    /**
     * 是否计算攻击面板，默认 true。
     **/
    private Boolean calcAtk = true;

    /**
     * 是否计算防御面板，默认 true。
     **/
    private Boolean calcDef = true;

    /**
     * 攻击计算模式：SUPER（必杀，默认）、NORMAL（普攻）、ACTIVE（攻击型主动技）、COUNTER（反击）、GIANT（巨大化/激怒）。
     **/
    private String attackMode = "SUPER";

    /* ==================== 队长技乘区 ==================== */

    /**
     * 主队长攻击加成 %（如 220）。
     **/
    private BigDecimal leaderAtkPct = BigDecimal.ZERO;

    /**
     * 副队长攻击加成 %（如 220）。
     **/
    private BigDecimal friendLeaderAtkPct = BigDecimal.ZERO;

    /**
     * 队长技攻击固定数值加成。
     **/
    private BigDecimal leaderAtkFlat = BigDecimal.ZERO;

    /**
     * 按吃珠加成的队长技吃珠数量（例如知贝比每珠 +35% ATK）。
     **/
    private Integer leaderNukeOrbCount;

    /**
     * 按吃珠加成的队长技每颗气珠攻击加成 %。
     **/
    private BigDecimal leaderNukeAtkPerOrbPct;

    /**
     * 主队长防御加成 %。
     **/
    private BigDecimal leaderDefPct = BigDecimal.ZERO;

    /**
     * 副队长防御加成 %。
     **/
    private BigDecimal friendLeaderDefPct = BigDecimal.ZERO;

    /**
     * 队长技防御固定数值加成。
     **/
    private BigDecimal leaderDefFlat = BigDecimal.ZERO;

    /* ==================== 前置被动乘区（含队友辅助） ==================== */

    /**
     * 前置被动与队友辅助攻击加成列表 %。
     **/
    private List<BigDecimal> startOfTurnAtkPcts;

    /**
     * 前置被动攻击固定数值加成。
     **/
    private BigDecimal startOfTurnAtkFlat = BigDecimal.ZERO;

    /**
     * 基于 HP 的前置攻击被动配置。
     **/
    private HpScalingParam hpScalingAtk;

    /**
     * 前置被动与队友辅助防御加成列表 %。
     **/
    private List<BigDecimal> startOfTurnDefPcts;

    /**
     * 仅行动前生效的 DEF 被动加成列表 %（如「攻击前 DEF +150%」；仅动前与动前受击生效，行动后自动剔除）。
     **/
    private List<BigDecimal> preActionOnlyDefPcts;

    /**
     * 前置被动防御固定数值加成。
     **/
    private BigDecimal startOfTurnDefFlat = BigDecimal.ZERO;

    /**
     * 基于 HP 的前置防御被动配置。
     **/
    private HpScalingParam hpScalingDef;

    /* ==================== 道具乘区 ==================== */

    /**
     * 道具攻击加成列表 %。
     **/
    private List<BigDecimal> itemAtkPcts;

    /**
     * 道具攻击固定数值加成。
     **/
    private BigDecimal itemAtkFlat = BigDecimal.ZERO;

    /**
     * 道具防御加成列表 %。
     **/
    private List<BigDecimal> itemDefPcts;

    /**
     * 道具防御固定数值加成。
     **/
    private BigDecimal itemDefFlat = BigDecimal.ZERO;

    /* ==================== 链接乘区 ==================== */

    /**
     * 生效链接攻击加成列表 %。
     **/
    private List<BigDecimal> linkAtkPcts;

    /**
     * 生效链接防御加成列表 %。
     **/
    private List<BigDecimal> linkDefPcts;

    /* ==================== 主动技乘区 ==================== */

    /**
     * Buff 型主动技攻击加成列表 %；在攻击叠加群体 buff 型主动技中作为独立「主动 buff 乘区」。
     **/
    private List<BigDecimal> activeBuffAtkPcts;

    /**
     * Buff 型主动技防御加成列表 %。
     **/
    private List<BigDecimal> activeBuffDefPcts;

    /**
     * 攻击型主动技基础倍率 %（如究极 550、国际服知小悟空 650、超极大 440、特定 800）。
     **/
    private BigDecimal activeSkillBaseMultiplierPct;

    /**
     * 攻击型主动技附带的额外攻击提升 %（如临时大幅 50、临时超大幅 100）。
     **/
    private BigDecimal activeSkillExtraAtkPct = BigDecimal.ZERO;

    /**
     * 攻击型主动技自身 buff 惩罚扣除 %（旧特例力界王蓝为 30，默认 0）。
     **/
    private BigDecimal activeSkillSelfBuffPenaltyPct = BigDecimal.ZERO;

    /* ==================== 气力乘区（仅攻击） ==================== */

    /**
     * 直接指定气力系数 %（如 150、200）；传入时优先使用（攻击型主动技按最高气力规则覆盖）。
     **/
    private BigDecimal kiMultiplierPct;

    /**
     * 当前气力值（1 ~ 24）。
     **/
    private Integer ki;

    /**
     * 是否为 LR 角色（决定满气是否为 24 气 / 200%）；传 cardId 时自动补全。
     **/
    private Boolean isLr;

    /**
     * 12 气力系数 %（UR 默认 150，LR 默认 150）。
     **/
    private BigDecimal ki12MultiplierPct = new BigDecimal("150");

    /**
     * 1 气最小气力系数 %（仅当气力 < 12 时用于线性插值）。
     **/
    private BigDecimal ki1MultiplierPct;

    /* ==================== 领域乘区 ==================== */

    /**
     * 领域对该角色生效的攻击加成 %。
     **/
    private BigDecimal domainAtkPct = BigDecimal.ZERO;

    /**
     * 领域对该角色生效的防御加成 %。
     **/
    private BigDecimal domainDefPct = BigDecimal.ZERO;

    /* ==================== 后置被动乘区（攻击时 / 受击时生效） ==================== */

    /**
     * 后置被动攻击加成列表 %。
     **/
    private List<BigDecimal> whenAttackingAtkPcts;

    /**
     * 仅单次攻击生效的「暂时使 ATK +X%」被动列表（如「[!1] 若攻击时只有1名敌人，暂时使ATK500%」；
     * 仅计入触发该被动的单次攻击/多动首动，同回合后续追击与反击自动剔除）。
     **/
    private List<BigDecimal> singleAttackOnlyAtkPcts;

    /**
     * 后置被动攻击固定数值加成（如极限 LR 知天津饭）。
     **/
    private BigDecimal whenAttackingAtkFlat = BigDecimal.ZERO;

    /**
     * 行动前已生效的后置防御加成列表 %（如「受到攻击时 DEF +X%」或跨回合后置辅助；计入动前受击防御，并与攻击时后置同区加算）。
     **/
    private List<BigDecimal> preActionPostDefPcts;

    /**
     * 行动前已生效的后置防御固定数值加成。
     **/
    private BigDecimal preActionPostDefFlat = BigDecimal.ZERO;

    /**
     * 后置被动防御加成列表 %（攻击/发动必杀时生效，仅计入动后防御）。
     **/
    private List<BigDecimal> whenAttackingDefPcts;

    /**
     * 后置被动防御固定数值加成（攻击时生效，仅计入动后防御）。
     **/
    private BigDecimal whenAttackingDefFlat = BigDecimal.ZERO;

    /* ==================== 必杀乘区 ==================== */

    /**
     * 直接指定的必杀基础倍率 %（如 505、420）；未传时按 saDamageTier + saLevel 查表。
     **/
    private BigDecimal saBaseMultiplierPct;

    /**
     * 必杀基础倍率档位（LOW / HUGE / DESTRUCTIVE / EXTREME / SUPREME / IMMENSE / COLOSSAL / MEGA_COLOSSAL）。
     **/
    private String saDamageTier;

    /**
     * 必杀技能等级（1 ~ 25）。
     **/
    private Integer saLevel;

    /**
     * 潜力必杀威力提升节点数（0 ~ 15，每级 +5%）。
     **/
    private Integer saBoostNodes = 0;

    /**
     * 本次必杀临时攻击提升 %（如 1 回合 30 / 50 / 100；未传且传了 cardId 时自动从必杀文本解析）。
     **/
    private BigDecimal saTempAtkPct;

    /**
     * 自身每层必杀叠攻 %（永久或 > 2 回合跨回合叠攻，如 20 / 30 / 50 / 100；未传且传了 cardId 时自动从必杀文本解析）。
     **/
    private BigDecimal saStackAtkPerTurnPct;

    /**
     * 必杀叠攻层数（普通必杀传含本次在内的总层数；主动技 / 普攻 / 反击传已释放的层数）。
     **/
    private Integer saStackCount = 0;

    /**
     * 自身叠攻惩罚 %（可选，不传且 saStackCount > 0 时默认等于 saStackAtkPerTurnPct；未极限技未来悟饭等特例可传 50）。
     **/
    private BigDecimal saStackPenaltyPct;

    /**
     * 必杀 buff 含自身时的惩罚 %（如力 17 号传 17；「除自身以外」传 0）。
     **/
    private BigDecimal saSelfBuffPenaltyPct = BigDecimal.ZERO;

    /**
     * 队友必杀提供的跨回合或本回合攻击提升列表 %（无惩罚，直接与必杀乘区相加）。
     **/
    private List<BigDecimal> saExternalAtkPcts;

    /**
     * 行动前已存在的必杀叠防列表 %（如上回合无限叠防或前位队友必杀加防；动前与动后均生效）。
     **/
    private List<BigDecimal> preActionSaDefBoostPcts;

    /**
     * 本回合常规必杀防御提升列表 %（动后生效；不开启多动时与原逻辑完全一致）。
     **/
    private List<BigDecimal> saDefBoostPcts;

    /**
     * 敌方必杀对我方施加的降防 %（在必杀防御乘区中扣除：1 + Σ防御提升 - 敌方降防）。
     **/
    private BigDecimal enemyDefDownPct = BigDecimal.ZERO;

    /**
     * 敌方暴击对我方最终防御的直接扣除 %（不参与乘区，例如 70 表示扣掉 70%）。
     **/
    private BigDecimal enemyCritDefIgnorePct = BigDecimal.ZERO;

    /* ==================== 反击参考 ==================== */

    /**
     * 反击档位（仅 attackMode = COUNTER 时生效）：ENORMOUS(2.0) / TREMENDOUS(3.0) / FEROCIOUS(4.0) / SUPER_FEROCIOUS(5.0)。
     **/
    private String counterTier;

    /* ==================== 回合多动与等效面板配置 ==================== */

    /**
     * 可选：回合多动（主动技 + 首动 + 被动追击 + 潜力追击）及暴击/全克等效面板配置。
     **/
    private TurnMultiActionConfig turnConfig;
}
