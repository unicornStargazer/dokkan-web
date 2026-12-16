package com.hb.dokkan.common.constants;

/**
 * @Description 数值计算入口与各策略共用的校验提示，保持接口错误信息稳定。
 * @Author stargazer
 * @Date 2026/12/16
 */
public final class CalcValidationMessages {
    /** 仅提供参数校验提示。 */
    private CalcValidationMessages() {
    }

    /** 面板模式错误，后接实际输入。 */
    public static final String INVALID_ATTACK_MODE = "不支持的攻击模式：";
    /** 没有启用任何面板。 */
    public static final String EMPTY_PANEL = "calcAtk 与 calcDef 不能同时为 false";
    /** 叠攻层数越界。 */
    public static final String INVALID_STACK_COUNT = "叠攻层数(saStackCount)不能为负数";
    /** 攻击侧白值缺失或无效。 */
    public static final String INVALID_BASE_ATTACK = "攻击白值必须大于 0（可传 baseAtk、maxLvAtk 或 cardId）";
    /** 防御侧白值缺失或无效。 */
    public static final String INVALID_BASE_DEFENSE = "防御白值必须大于 0（可传 baseDef、maxLvDef 或 cardId）";
    /** 血量浮动参数不全，前接对应的乘区。 */
    public static final String INVALID_HP = "必须提供有效的 currentHp 与 maxHp";
    /** 直传必杀倍率越界。 */
    public static final String INVALID_SUPER_MULTIPLIER = "必杀基础倍率必须大于 0";
    /** 必杀倍率缺少推导依据。 */
    public static final String MISSING_SUPER_MULTIPLIER = "计算必杀面板时必须提供 saBaseMultiplierPct 或 (saDamageTier + saLevel)";
    /** 查表必杀档位不存在。 */
    public static final String INVALID_SUPER_TIER = "必杀倍率档位无效";
    /** 按档位提示必杀等级范围。 */
    public static final String INVALID_SUPER_LEVEL = "必杀档位 %s 仅支持 Lv1-%d，当前传入 Lv%d";
    /** 按稀有度提示可用气力范围。 */
    public static final String INVALID_KI = "气力值必须在 %d-%d 之间，当前为 %d";
    /** 低气力插值缺少起点。 */
    public static final String MISSING_KI_ANCHOR = "气力小于 12 时必须提供 1 气最小气力系数（ki1MultiplierPct）";
    /** Dokkan 节点越界。 */
    public static final String INVALID_DOKKAN_NODES = "Dokkan Mode QTE 节点数必须在 0-6 之间";
    /** 请求补全卡片但无法查库。 */
    public static final String MISSING_CARD_REPOSITORIES = "当前环境未初始化卡片仓储，无法按 cardId 补全";
    /** 请求补全属性但无法查库。 */
    public static final String MISSING_PROP_REPOSITORY = "当前环境未初始化卡片仓储，无法按 cardId 补全属性";
    /** 卡片不存在，后接请求 ID。 */
    public static final String CARD_NOT_FOUND = "未找到卡片 ID：";
    /** 缺少我方属性及补全依据。 */
    public static final String MISSING_PLAYER_PROP = "我方属性(playerPropType)与 cardId 不能同时为空";
    /** 属性未提供完整的阵营和五色。 */
    public static final String INCOMPLETE_PROP = "必须包含阵营与五色（例如 超力/极速），当前为：";
    /** 结算模式错误，后接实际输入。 */
    public static final String INVALID_DAMAGE_MODE = "不支持的结算模式：";
    /** 未指定结算模式且没有可推断的方向。 */
    public static final String MISSING_DAMAGE_INPUT = "dealt 与 taken 不能同时为空";
    /** 缺少造成伤害的入参。 */
    public static final String MISSING_DEALT = "计算造成伤害时 dealt 参数不能为空";
    /** 未提供任何承伤时点。 */
    public static final String MISSING_TAKEN = "计算承受伤害时 preActionTaken 或 taken 至少填一项";
    /** 双攻击推导与直传互斥。 */
    public static final String DIRECT_BOSS_PAIR = "bossPreActionPair 模式不支持 enemyAttackPanel 直传，请改用 enemyBaseNormalAtk/enemyBaseSuperAtk 推导";
    /** 我方攻击面板无效。 */
    public static final String INVALID_ATTACK_PANEL = "我方攻击面板(playerAttackPanel)必须大于 0";
    /** 我方防御面板无效，允许零防御。 */
    public static final String INVALID_DEFENSE_PANEL = "我方防御面板(playerDefensePanel)不能为空且不能为负数";
    /** 直传敌方攻击面板无效。 */
    public static final String INVALID_ENEMY_PANEL = "敌方攻击面板(enemyAttackPanel)必须大于 0";
    /** 推导面板缺少有效普攻值。 */
    public static final String INVALID_ENEMY_NORMAL = "未传 enemyAttackPanel 时必须提供大于 0 的敌方基础普攻(enemyBaseNormalAtk)";
    /** 推导必杀缺少有效必杀值。 */
    public static final String INVALID_ENEMY_SUPER = "计算敌方必杀时必须提供基础必杀数值(enemyBaseSuperAtk)";
    /** 反击倍率越界。 */
    public static final String INVALID_COUNTER_MULTIPLIER = "反击倍率必须大于 0";
    /** 累计反击次数越界。 */
    public static final String INVALID_COUNTER_COUNT = "反击次数(counterCount)必须大于等于 1";
}
