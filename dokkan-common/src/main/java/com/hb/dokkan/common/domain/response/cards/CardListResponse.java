package com.hb.dokkan.common.domain.response.cards;

import lombok.Data;

import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * @Description 卡片列表响应类
 * @Author stargazer
 * @Date 2025/12/10 22:08
 **/
@Data
public class CardListResponse implements Serializable {
    private static final long serialVersionUID = -4038210358736048697L;

/******************* 基础信息-start *******************/
    /**
     * 卡片id
     */
    private Long cardId;
    private String cardIcon;
    /**
     * 卡片name
     */
    private String cardName;
    /**
     * 卡片社区外号/别名（逗号分隔）
     */
    private String aliases;
    /**
     * 卡片描述
     */
    private String title;
    /**
     * 属性（超 极）
     */
    private Integer type;
    /**
     *  具体属性
     */
    private String propType;
    /**
     * cost
     */
    private Integer cost;
    /**
     * 稀有度
     */
    private String rarity;

    /**
     * 发布时间
     */
    private Date publishTime;

    /**
     * 查询排序时间，EZA 卡优先使用最新极限发布时间。
     */
    private Date orderByTime;

    /**
     * 免费标志
     */
    private Boolean freeCardFlag;
    /**
     * 限定标志
     */
    private Boolean dokkanFesFlag;
    /**
     * 祭限定
     */
    private Boolean carnivalFlag;

    /**
     * 极限标志
     */
    private Boolean ezaFlag;

    /**
     * 超极限标志
     */
    private Boolean superEzaFlag;

    /**
     * 分类 逗号分割
     */
    private List<String> categoryList;

    /**
     * 链接
     */
    private List<String> linkList;


}
