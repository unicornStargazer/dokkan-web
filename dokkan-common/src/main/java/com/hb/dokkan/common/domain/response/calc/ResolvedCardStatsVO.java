package com.hb.dokkan.common.domain.response.calc;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 解析后的角色基础信息（含可选 cardId 查库补全结果）。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResolvedCardStatsVO implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long cardId;
    private String cardName;
    private String stateKey;
    private Integer potentialPercent;
    private String propType;
    private Integer rarity;
    private Boolean isLr;
    private Long baseAtk;
    private Long baseDef;
    /**
     * 该角色当前觉醒阶段被动是否包含「无法攻击」限制（为 true 时跳过攻击面板与多动计算）。
     **/
    private Boolean cannotAttack;
}
