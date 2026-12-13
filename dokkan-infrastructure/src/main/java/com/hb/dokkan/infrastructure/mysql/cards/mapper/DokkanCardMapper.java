package com.hb.dokkan.infrastructure.mysql.cards.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hb.dokkan.common.domain.po.mysql.cards.CardPO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Map;

/**
 * @Description DokkanCardMapper
 * @Author stargazer
 * @Date 2025/3/9 19:36
 **/
@Mapper
public interface DokkanCardMapper extends BaseMapper<CardPO> {
    /**
     * 更新 artwork_url 单列，不触碰 update_time 或其他卡片字段。
     **/
    int updateArtworkUrlIfMissing(@Param("cardId") Long cardId, @Param("artworkUrl") String artworkUrl);

    /**
     * 按批次单条 SQL 更新缺失的 artwork_url，不覆盖已有值，也不触碰 update_time。
     **/
    int batchUpdateArtworkUrlsIfMissing(@Param("artworkUrls") Map<Long, String> artworkUrls);
}
