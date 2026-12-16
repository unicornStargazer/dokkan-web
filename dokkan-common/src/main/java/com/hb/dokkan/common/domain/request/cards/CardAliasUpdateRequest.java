package com.hb.dokkan.common.domain.request.cards;

import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * 卡片社区外号/别名更新请求。
 **/
@Data
public class CardAliasUpdateRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 卡片 ID。
     **/
    private Long cardId;

    /**
     * 外号/别名列表（服务端自动去重、裁剪并按逗号拼接保存）。
     **/
    private List<String> aliases;
}
