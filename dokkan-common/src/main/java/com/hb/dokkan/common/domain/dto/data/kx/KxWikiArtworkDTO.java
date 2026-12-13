package com.hb.dokkan.common.domain.dto.data.kx;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * KX Wiki 原画资源元数据。
 **/
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class KxWikiArtworkDTO implements Serializable {
    /**
     * 序列化版本标识。
     **/
    private static final long serialVersionUID = 1L;

    /**
     * 形态原画所属的卡片 ID，本体原画中为空。
     **/
    private Long cardId;

    /**
     * 原画图片 URL。
     **/
    private String url;

    /**
     * 按 API 原字段名读取大图地址，兼容 artwork_url 响应。
     **/
    @JsonAlias("artwork_url")
    private String artworkUrl;

    /**
     * 原画图片宽度。
     **/
    private Integer width;

    /**
     * 原画图片高度。
     **/
    private Integer height;

    /**
     * 变身、待机等形态卡片的原画列表，按 card_id 与形态卡对应。
     **/
    private List<KxWikiArtworkDTO> forms;
}
