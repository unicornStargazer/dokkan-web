package com.hb.dokkan.service.calc;

import com.hb.dokkan.common.constants.CalcValidationMessages;
import com.hb.dokkan.common.constants.CardSyncConstants;
import com.hb.dokkan.common.constants.DokkanCalcConstants;
import com.hb.dokkan.common.constants.ExceptionErrorCode;
import com.hb.dokkan.common.domain.po.mysql.cards.CardPO;
import com.hb.dokkan.common.domain.po.mysql.cards.CardSkillPO;
import com.hb.dokkan.common.domain.po.mysql.cards.CardStatePO;
import com.hb.dokkan.common.domain.request.calc.DamageCalcRequest;
import com.hb.dokkan.common.domain.request.calc.PanelCalcRequest;
import com.hb.dokkan.common.domain.request.calc.TurnMultiActionConfig;
import com.hb.dokkan.common.domain.response.calc.ResolvedCardStatsVO;
import com.hb.dokkan.common.enums.CardPropTypeEnum;
import com.hb.dokkan.common.enums.CardRarityEnum;
import com.hb.dokkan.common.enums.CardStateEnum;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.common.utils.JsonUtils;
import com.hb.dokkan.common.utils.StringUtils;
import com.hb.dokkan.infrastructure.mysql.cards.CardSkillRepository;
import com.hb.dokkan.infrastructure.mysql.cards.CardStateRepository;
import com.hb.dokkan.infrastructure.mysql.cards.DokkanCardRepository;
import com.hb.dokkan.service.calc.CardSuperAttackParser.ParsedSuperAttack;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import static com.hb.dokkan.service.calc.CalcMathHelper.isNonZero;
import static com.hb.dokkan.service.calc.CalcMathHelper.scaledFloor;

/**
 * @Description 面板与伤害入口共用的卡片属性补全，隔离仓储读取与数值计算。
 * @Author stargazer
 * @Date 2026/12/16
 */
@RequiredArgsConstructor
final class CardStatsResolver {
    /** 仅识别对角色自身生效的无法攻击限制。 */
    private static final Pattern CANNOT_ATTACK = Pattern.compile(DokkanCalcConstants.CANNOT_ATTACK_REGEX);
    /** 对敌方施加的攻击限制不影响自己。 */
    private static final Pattern ENEMY_TARGET = Pattern.compile(DokkanCalcConstants.ENEMY_TARGET_REGEX);

    private final DokkanCardRepository cards;
    private final CardStateRepository states;
    private final CardSkillRepository skills;

    /** 攻防成对的潜力或状态数值，缺省时不覆盖请求。 */
    private record Stats(Long attack, Long defense) {
    }

    /** 显式传入的白值、满级值和初始值。 */
    private record StatInput(Long direct, Long max, Long initial, Long orb) {
    }

    /** 伤害入口优先使用传入的我方属性，只在缺省时查卡片主表。 */
    String playerProp(DamageCalcRequest request) {
        String prop = request.getPlayerPropType();
        boolean specified = StringUtils.isNotBlank(prop);
        if (specified) {
            return prop;
        }
        Long id = request.getCardId();
        if (id == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.MISSING_PLAYER_PROP);
        }
        if (cards == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.MISSING_PROP_REPOSITORY);
        }
        CardPO card = findCard(id);
        String resolved = cardProp(card);
        return resolved;
    }

    /** 有卡片 ID 时补齐状态、潜力与未显式指定的技能参数，手工输入不依赖仓储。 */
    ResolvedCardStatsVO resolve(PanelCalcRequest request) {
        Long id = request.getCardId();
        String key = request.getStateKey();
        String prop = request.getPropType();
        Boolean lr = request.getIsLr();
        CardStatePO state = null;
        Stats potential = new Stats(0L, 0L);
        ResolvedCardStatsVO resolved = new ResolvedCardStatsVO();
        if (id != null) {
            if (cards == null || states == null) {
                throw new DokkanBizException(ExceptionErrorCode.CALC_PARAM_ERROR, CalcValidationMessages.MISSING_CARD_REPOSITORIES);
            }
            CardPO card = findCard(id);
            List<Long> ids = List.of(id);
            List<CardStatePO> variants = states.queryByCardIds(ids);
            state = selectState(variants, key);
            Integer percent = request.getPotentialPercent();
            int target = percent == null ? DokkanCalcConstants.DEFAULT_POTENTIAL_PERCENT : percent;
            String json = card.getPotential();
            potential = potentialBonus(json, target);
            Integer rarity = card.getRarity();
            Long cardId = card.getCardId();
            String name = card.getCardName();
            resolved.setCardId(cardId);
            resolved.setCardName(name);
            resolved.setRarity(rarity);
            resolved.setPotentialPercent(target);
            boolean missing = StringUtils.isBlank(prop);
            if (missing) {
                prop = cardProp(card);
            }
            if (lr == null) {
                CardRarityEnum legendary = CardRarityEnum.LR;
                Integer lrCode = legendary.getRarity();
                lr = Objects.equals(rarity, lrCode);
            }
        }

        // 先解析状态白值和攻击限制，再根据相同状态补全主必杀及追击。
        Stats max = new Stats(null, null);
        String passive = null;
        if (state != null) {
            key = state.getStateKey();
            passive = state.getPassiveSkillDesc();
            Long attack = state.getAtkValue();
            Long defense = state.getDefValue();
            max = new Stats(attack, defense);
        }
        boolean cannotAttack = isPassiveCannotAttack(passive);
        boolean isLr = lr != null && lr;
        boolean hasProp = StringUtils.isNotBlank(prop);
        resolved.setPropType(hasProp ? prop : null);
        resolved.setStateKey(key);
        resolved.setIsLr(isLr);
        resolved.setCannotAttack(cannotAttack);
        fillBase(request, resolved, max, potential);
        if (id != null && skills != null) {
            fillSuperDefaults(request, id, state, isLr);
        }
        return resolved;
    }

    /** 卡片不存在时沿用原业务错误码。 */
    private CardPO findCard(Long id) {
        CardPO card = cards.queryByCardId(id);
        if (card == null) {
            throw new DokkanBizException(ExceptionErrorCode.CALC_CARD_NOT_FOUND, CalcValidationMessages.CARD_NOT_FOUND + id);
        }
        return card;
    }

    /** 属性文本缺失时按数值枚举回填。 */
    private String cardProp(CardPO card) {
        String prop = card.getPropType();
        boolean present = StringUtils.isNotBlank(prop);
        if (present) {
            return prop;
        }
        Integer element = card.getElement();
        if (element == null) {
            return null;
        }
        CardPropTypeEnum type = CardPropTypeEnum.getCardPropEnumByType(element);
        if (type == null) {
            return null;
        }
        String display = type.getDescription();
        return display;
    }

    /** 按指定状态、超极限、极限、基础、最高阶段的顺序选择，保留同优先级的首个状态。 */
    private CardStatePO selectState(List<CardStatePO> variants, String requested) {
        if (variants == null) {
            return null;
        }
        List<String> preferred = new ArrayList<>();
        boolean explicit = StringUtils.isNotBlank(requested);
        if (explicit) {
            preferred.add(requested);
        }
        var priorities = List.of(CardStateEnum.SEZA, CardStateEnum.EZA, CardStateEnum.BASE);
        for (CardStateEnum priority : priorities) {
            String key = priority.getKey();
            preferred.add(key);
        }
        for (String key : preferred) {
            for (CardStatePO candidate : variants) {
                String state = candidate.getStateKey();
                boolean matches = key.equalsIgnoreCase(state);
                if (matches) {
                    return candidate;
                }
            }
        }
        CardStatePO selected = null;
        int highest = Integer.MIN_VALUE;
        for (CardStatePO candidate : variants) {
            Integer step = candidate.getStep();
            int rank = step == null ? 0 : step;
            if (selected == null || rank > highest) {
                selected = candidate;
                highest = rank;
            }
        }
        return selected;
    }

    /** 匹配潜力百分比对应的攻防加成，缺失时不增加白值。 */
    private Stats potentialBonus(String json, int target) {
        Stats empty = new Stats(0L, 0L);
        boolean blank = StringUtils.isBlank(json);
        if (target <= 0 || blank) {
            return empty;
        }
        var rows = JsonUtils.json2ListMap(json, String.class, Object.class);
        if (rows == null) {
            return empty;
        }
        for (Map<String, Object> row : rows) {
            Object pct = row.get(CardSyncConstants.POTENTIAL_PERCENTAGE_FIELD);
            if (pct instanceof Number number) {
                int percentage = number.intValue();
                if (percentage == target) {
                    long attack = potentialValue(row, DokkanCalcConstants.POTENTIAL_ATK_KEY);
                    long defense = potentialValue(row, DokkanCalcConstants.POTENTIAL_DEF_KEY);
                    Stats bonus = new Stats(attack, defense);
                    return bonus;
                }
            }
        }
        return empty;
    }

    /** 忽略潜力表中的非数字字段。 */
    private long potentialValue(Map<String, Object> row, String key) {
        Object value = row.get(key);
        if (value instanceof Number number) {
            long amount = number.longValue();
            return amount;
        }
        return 0L;
    }

    /** 攻防分别选取手动或数据库潜力，白值算法共用。 */
    private void fillBase(PanelCalcRequest request, ResolvedCardStatsVO resolved, Stats max, Stats potential) {
        Boolean eza = request.getUrEza();
        Long attack = request.getBaseAtk();
        Long maxAtk = request.getMaxLvAtk();
        Long initialAtk = request.getLv1Atk();
        Long orbAtk = request.getSkillOrbAtk();
        Long potentialAtk = request.getPotentialAtk();
        StatInput atk = new StatInput(attack, maxAtk, initialAtk, orbAtk);
        Long baseAtk = baseStat(atk, max.attack, potentialAtk == null ? potential.attack : potentialAtk, eza);
        Long defense = request.getBaseDef();
        Long maxDef = request.getMaxLvDef();
        Long initialDef = request.getLv1Def();
        Long orbDef = request.getSkillOrbDef();
        Long potentialDef = request.getPotentialDef();
        StatInput def = new StatInput(defense, maxDef, initialDef, orbDef);
        Long baseDef = baseStat(def, max.defense, potentialDef == null ? potential.defense : potentialDef, eza);
        resolved.setBaseAtk(baseAtk);
        resolved.setBaseDef(baseDef);
    }

    /** 直传白值不再累计技能珠、潜力和极限成长。 */
    private Long baseStat(StatInput input, Long stateMax, long potential, Boolean eza) {
        if (input.direct != null) {
            return input.direct;
        }
        Long max = input.max == null ? stateMax : input.max;
        if (max == null) {
            return null;
        }
        long growth = 0;
        if (eza != null && eza && input.initial != null) {
            BigDecimal delta = BigDecimal.valueOf(max - input.initial);
            growth = scaledFloor(delta, DokkanCalcConstants.UR_EZA_GROWTH_FACTOR);
        }
        return max + potential + (input.orb == null ? 0 : input.orb) + growth;
    }

    /** 仅匹配角色自身无法攻击的分句，排除对敌方施加的效果。 */
    static boolean isPassiveCannotAttack(String passive) {
        boolean empty = StringUtils.isBlank(passive);
        if (empty) {
            return false;
        }
        String cleaned = passive.replaceAll(DokkanCalcConstants.PASSIVE_MARKUP_REGEX, "");
        String[] clauses = cleaned.split(DokkanCalcConstants.PASSIVE_CLAUSE_REGEX);
        for (String clause : clauses) {
            String text = clause.trim();
            var restriction = CANNOT_ATTACK.matcher(text);
            boolean blocked = restriction.find();
            if (blocked) {
                var target = ENEMY_TARGET.matcher(text);
                boolean enemy = target.find();
                if (!enemy) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 优先选择当前觉醒状态的必杀，只有缺失时才回退到基础状态。 */
    private void fillSuperDefaults(PanelCalcRequest request, Long id, CardStatePO state, boolean lr) {
        List<Long> ids = List.of(id);
        List<CardSkillPO> all = skills.queryByCardIds(ids);
        if (all == null) {
            return;
        }
        CardStateEnum base = CardStateEnum.BASE;
        String baseKey = base.getKey();
        String target = null;
        Integer level = null;
        if (state != null) {
            target = state.getStateKey();
            level = state.getSaLvMax();
        }
        boolean blank = StringUtils.isBlank(target);
        if (blank) {
            target = baseKey;
        }
        List<CardSkillPO> matching = new ArrayList<>();
        List<CardSkillPO> fallback = new ArrayList<>();
        String superType = CardSyncConstants.CARD_SKILL_SUPER;
        for (CardSkillPO skill : all) {
            String type = skill.getSkillType();
            boolean isSuper = superType.equalsIgnoreCase(type);
            if (!isSuper) {
                continue;
            }
            String key = skill.getStateKey();
            boolean selected = target.equalsIgnoreCase(key);
            boolean original = baseKey.equalsIgnoreCase(key);
            if (selected) {
                matching.add(skill);
            } else if (original) {
                fallback.add(skill);
            }
        }
        boolean empty = matching.isEmpty();
        List<CardSkillPO> supers = empty ? fallback : matching;
        boolean missing = supers.isEmpty();
        if (missing) {
            return;
        }
        if (level == null) {
            boolean original = baseKey.equalsIgnoreCase(target);
            int initial = lr ? DokkanCalcConstants.LR_BASE_SA_LEVEL : DokkanCalcConstants.UR_BASE_SA_LEVEL;
            int awakened = lr ? DokkanCalcConstants.LR_EZA_SA_LEVEL : DokkanCalcConstants.UR_EZA_SA_LEVEL;
            level = original ? initial : awakened;
        }
        var profile = CardSuperAttackParser.parse(supers, lr, level);
        if (profile != null) {
            ParsedSuperAttack primary = profile.primarySuper();
            ParsedSuperAttack followUp = profile.followUpSuper();
            fillPrimary(request, primary);
            TurnMultiActionConfig config = request.getTurnConfig();
            if (config != null && followUp != null) {
                fillFollowUp(config, followUp);
            }
        }
    }

    /** 主必杀只补缺省字段。已叠防御不包含本回合的第一发必杀。 */
    private void fillPrimary(PanelCalcRequest request, ParsedSuperAttack primary) {
        BigDecimal base = request.getSaBaseMultiplierPct();
        String tier = request.getSaDamageTier();
        boolean noTier = StringUtils.isBlank(tier);
        if (base == null && noTier) {
            BigDecimal multiplier = primary.baseMultiplierPct();
            request.setSaBaseMultiplierPct(multiplier);
        }
        BigDecimal temp = request.getSaTempAtkPct();
        if (temp == null) {
            BigDecimal extra = primary.tempAtkPct();
            request.setSaTempAtkPct(extra);
        }
        BigDecimal stack = request.getSaStackAtkPerTurnPct();
        BigDecimal attack = primary.stackAtkPct();
        boolean stacksAttack = isNonZero(attack);
        if (stack == null && stacksAttack) {
            request.setSaStackAtkPerTurnPct(attack);
        }
        BigDecimal gain = primary.defRaisePerSuperPct();
        boolean raisesDefense = isNonZero(gain);
        var boosts = request.getSaDefBoostPcts();
        if (boosts == null && raisesDefense) {
            var gains = List.of(gain);
            request.setSaDefBoostPcts(gains);
        }
        var prior = request.getPreActionSaDefBoostPcts();
        BigDecimal defense = primary.stackDefPct();
        boolean stacksDefense = isNonZero(defense);
        Integer count = request.getSaStackCount();
        if (prior == null && stacksDefense && count != null && count > 1) {
            BigDecimal layers = BigDecimal.valueOf(count - 1L);
            BigDecimal accumulated = defense.multiply(layers);
            var previous = List.of(accumulated);
            request.setPreActionSaDefBoostPcts(previous);
        }
        TurnMultiActionConfig config = request.getTurnConfig();
        if (config != null && raisesDefense) {
            BigDecimal specified = config.getPrimarySaDefRaisePct();
            if (specified == null) {
                config.setPrimarySaDefRaisePct(gain);
            }
        }
    }

    /** 用追击必杀补齐独立倍率和攻防增益，保留显式零值。 */
    private void fillFollowUp(TurnMultiActionConfig config, ParsedSuperAttack follow) {
        BigDecimal base = config.getFollowUpSaBaseMultiplierPct();
        String tier = config.getFollowUpSaDamageTier();
        boolean noTier = StringUtils.isBlank(tier);
        if (base == null && noTier) {
            BigDecimal multiplier = follow.baseMultiplierPct();
            config.setFollowUpSaBaseMultiplierPct(multiplier);
        }
        BigDecimal temp = config.getFollowUpSaTempAtkPct();
        if (temp == null) {
            BigDecimal extra = follow.tempAtkPct();
            config.setFollowUpSaTempAtkPct(extra);
        }
        BigDecimal stack = config.getFollowUpSaStackAtkPct();
        BigDecimal attack = follow.stackAtkPct();
        boolean stacksAttack = isNonZero(attack);
        if (stack == null && stacksAttack) {
            config.setFollowUpSaStackAtkPct(attack);
        }
        BigDecimal raise = config.getFollowUpSaDefRaisePct();
        BigDecimal defense = follow.defRaisePerSuperPct();
        boolean raisesDefense = isNonZero(defense);
        if (raise == null && raisesDefense) {
            config.setFollowUpSaDefRaisePct(defense);
        }
    }
}
