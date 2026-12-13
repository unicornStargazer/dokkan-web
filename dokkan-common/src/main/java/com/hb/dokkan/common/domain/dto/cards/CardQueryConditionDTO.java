package com.hb.dokkan.common.domain.dto.cards;

import lombok.Data;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * @Description 查询条件类
 * @Author stargazer
 * @Date 2025/12/14 1:03
 **/
@Data
public class CardQueryConditionDTO implements Serializable {
    /**
     * 页码
     **/
    private Integer pageNum;

    /**
     * 每页数量
     **/
    private Integer pageSize;
    /**
     * 卡片名称
     **/
    private String cardName;
    /**
     * 卡片id
     **/
    private Long cardId;
    /**
     * 属性名称
     **/
    private String propType;
    /**
     * 超系或极系
     **/
    private String type;

    /**
     * 稀有度
     **/
    private String rarity;

    /**
     * cost 精确筛选条件。
     **/
    private Integer cost;
    /**
     * 限定标记精确筛选条件。
     **/
    private Boolean dokkanFesFlag;
    /**
     * 祭限定标记精确筛选条件。
     **/
    private Boolean carnivalFlag;
    /**
     * 免费卡标记精确筛选条件。
     **/
    private Boolean freeCardFlag;


    /**
     * 链接id列表
     **/
    private List<String> links;

    /**
     * 分类id列表
     **/
    private List<String> categories;

    /**
     * 链接匹配类型 0: and 1: or
     **/
    private String linkMatchType;


    /**
     * 分类匹配类型 0: and 1: or
     **/
    private String categoryMatchType;

    /**
     * 排序字段
     * key: 排序字段名
     * value: true: 降序, false: 升序（与 ES 查询实现保持一致）
     **/
    private Map<String, Boolean> orderBy;

    /**
     * 是否仅查询初始形态卡片（走 ES 原生 must_not exists base_card_id 过滤）。
     **/
    private Boolean onlyBaseForm;
}
