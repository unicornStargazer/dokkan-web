package com.hb.dokkan.common.domain.vo.cards;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 卡片关联的单条链接技能详情（含 Lv.1 与 Lv.10 效果描述，供详情页与面板计算器勾选触发）。
 **/
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CardLinkDetailVO implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 链接技能业务 ID。
     **/
    private Long linkId;

    /**
     * 链接技能名称。
     **/
    private String linkName;

    /**
     * Lv.1 效果描述。
     **/
    private String level1Description;

    /**
     * Lv.10（满级）效果描述。
     **/
    private String level10Description;
}
