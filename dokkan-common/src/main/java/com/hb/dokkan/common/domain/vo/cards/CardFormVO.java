package com.hb.dokkan.common.domain.vo.cards;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 卡片变身链中的单个形态节点（初始形态或变身后形态）。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CardFormVO implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 形态卡片 ID。
     **/
    private Long cardId;

    /**
     * 形态角色名。
     **/
    private String cardName;

    /**
     * 形态头像可访问地址。
     **/
    private String cardIcon;

    /**
     * 形态属性（如 超力、极速）。
     **/
    private String propType;

    /**
     * 形态类型编码（如 transformation / exchange / giant_rage，初始形态为空）。
     **/
    private String formKind;

    /**
     * 形态类型中文展示标签（如 初始、变身、交替、巨大化）。
     **/
    private String formKindDesc;

    /**
     * 形态触发条件描述。
     **/
    private String formTrigger;

    /**
     * 是否为初始形态（本体卡）。
     **/
    private Boolean baseForm;

    /**
     * 是否为当前正在查看的形态。
     **/
    private Boolean current;
}
