package com.hb.dokkan.service.cards;

import cn.hutool.core.util.NumberUtil;
import com.google.common.collect.Lists;
import com.hb.dokkan.common.constants.CardSyncConstants;
import com.hb.dokkan.common.domain.dto.cards.CardQueryConditionDTO;
import com.hb.dokkan.common.domain.request.cards.CardAliasUpdateRequest;
import com.hb.dokkan.common.domain.request.cards.CardTagBatchRequest;
import com.hb.dokkan.common.domain.dto.cards.CardQueryOptionDTO;
import com.hb.dokkan.common.domain.po.es.cards.CardEsPO;
import com.hb.dokkan.common.domain.po.mysql.cards.CardLinkRelPO;
import com.hb.dokkan.common.domain.po.mysql.cards.CardPO;
import com.hb.dokkan.common.domain.po.mysql.category.DokkanCategoryPO;
import com.hb.dokkan.common.domain.po.mysql.link.DokkanLinkPO;
import com.hb.dokkan.common.domain.response.base.PageResponse;
import com.hb.dokkan.common.domain.vo.cards.CardDetailVO;
import com.hb.dokkan.common.domain.vo.cards.CardFormVO;
import com.hb.dokkan.common.domain.vo.cards.CardLinkDetailVO;
import com.hb.dokkan.common.domain.vo.cards.CardListVO;
import com.hb.dokkan.common.enums.CardRarityEnum;
import com.hb.dokkan.common.utils.CollectionUtils;
import com.hb.dokkan.common.utils.StringUtils;
import com.hb.dokkan.infrastructure.es.card.DokkanEsCardRepository;
import com.hb.dokkan.infrastructure.mysql.cards.CardLinkRelRepository;
import com.hb.dokkan.infrastructure.mysql.cards.DokkanCardRepository;
import com.hb.dokkan.infrastructure.mysql.categories.DokkanCategoryRepository;
import com.hb.dokkan.infrastructure.mysql.links.DokkanLinkRepository;
import com.hb.dokkan.service.convert.DokkanCardConvert;
import com.hb.dokkan.service.job.sync.SyncDataService;
import jakarta.annotation.Resource;
import org.dromara.easyes.core.biz.EsPageInfo;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * @Description 卡片服务实现类
 * @Author stargazer
 * @Date 2025/12/10 22:32
 **/
@Service
public class DokkanCardService{

    /**
     * 卡片 ES 查询与文档写入仓储。
     **/
    @Resource
    private DokkanEsCardRepository dokkanEsCardRepository;

    /**
     * 卡片 MySQL 主表仓储（用于过滤形态卡及构建完整变身链）。
     **/
    @Resource
    private DokkanCardRepository dokkanCardRepository;

    /**
     * 分类字典访问仓储。
     **/
    @Resource
    private DokkanCategoryRepository categoryRepository;

    /**
     * 链接技能字典访问仓储。
     **/
    @Resource
    private DokkanLinkRepository linkRepository;

    /**
     * 卡片与链接关联关系仓储（用于详情页与计算器补全 Lv.1/Lv.10 链接描述）。
     **/
    @Resource
    private CardLinkRelRepository cardLinkRelRepository;

    /**
     * 卡片查询参数及展示视图转换器。
     **/
    @Resource
    private DokkanCardConvert cardConvert;

    /**
     * KX Wiki 与 MySQL、ES 的同步编排服务。
     **/
    @Resource
    private SyncDataService syncDataService;


    /**
     * 查询卡片列表
     *
     **/
    public PageResponse<CardListVO> cardList(CardQueryOptionDTO queryOption) {
        List<String> categories = Lists.newArrayList();
        List<String> links = Lists.newArrayList();
        if (CollectionUtils.isNotEmpty(queryOption.getCategoryIds())) {
            List<DokkanCategoryPO> categoryPOS = categoryRepository.queryCategoriesByIds(queryOption.getCategoryIds());
            categories = categoryPOS.stream().map(DokkanCategoryPO::getCategoryName).toList();
        }
        if (CollectionUtils.isNotEmpty(queryOption.getLinkIds())) {
            List<DokkanLinkPO> dokkanLinkPOS = linkRepository.queryLinksByIds(queryOption.getLinkIds());
            links = dokkanLinkPOS.stream().map(DokkanLinkPO::getLinkName).toList();
        }
        Optional<EsPageInfo<CardEsPO>> optional = dokkanEsCardRepository.queryCardList(buildCondition(queryOption, categories, links));
        if (optional.isEmpty()) {
            return PageResponse.<CardListVO>builder()
                    .currentPage(queryOption.getPageNum())
                    .pageSize(queryOption.getPageSize())
                    .total(0)
                    .data(null)
                    .build();
        }
        EsPageInfo<CardEsPO> esPageInfo = optional.get();
        List<CardListVO> cardListVOS = cardConvert.convertToCardListVO(esPageInfo.getList());
        return PageResponse.<CardListVO>builder()
                .currentPage(esPageInfo.getPageNum())
                .pageSize(esPageInfo.getPageSize())
                .total(esPageInfo.getTotal())
                .data(cardListVOS)
                .build();
    }

    /**
     * 合并分类/链接名称及稀有度，保留新标签精确筛选条件。
     **/
    private CardQueryConditionDTO buildCondition(CardQueryOptionDTO queryOption, List<String> categories, List<String> links) {
        CardQueryConditionDTO cardQueryConditionDTO = cardConvert.convertToEsQueryCondition(queryOption);
        if (StringUtils.isNotBlank(cardQueryConditionDTO.getPropType())) {
            cardQueryConditionDTO.setType(null);
        }
        if (!NumberUtil.isNumber(cardQueryConditionDTO.getRarity())) {
            cardQueryConditionDTO.setRarity(CardRarityEnum.getEnumByRarity(cardQueryConditionDTO.getRarity()));
        }
        cardQueryConditionDTO.setCategories(categories);
        cardQueryConditionDTO.setLinks(links);
        // 列表浏览时仅展示初始形态，走 ES 原生 must_not exists(base_card_id) 过滤（精确按 cardId 查询时不过滤）。
        if (Objects.isNull(cardQueryConditionDTO.getCardId())) {
            cardQueryConditionDTO.setOnlyBaseForm(Boolean.TRUE);
        }
        return cardQueryConditionDTO;
    }

    /**
     * 查询卡片详情，并自动补全该卡片所属的完整变身形态链（按初始 -> 变身顺序排列）。
     **/
    public CardDetailVO cardDetail(CardQueryOptionDTO queryOption) {
        CardQueryConditionDTO cardQueryConditionDTO = cardConvert.convertToEsQueryCondition(queryOption);
        if (Objects.isNull(cardQueryConditionDTO)) {
            return null;
        }
        Optional<CardEsPO> optional = dokkanEsCardRepository.queryCardDetail(cardQueryConditionDTO);
        if (optional.isEmpty()) {
            return null;
        }
        CardEsPO cardEsPO = optional.get();
        CardDetailVO detailVO = cardConvert.convertToCardDetailVO(cardEsPO);
        enrichTransformationForms(detailVO);
        enrichLinkDetails(detailVO);
        return detailVO;
    }

    /**
     * 按卡片链接顺序补全每条链接的 Lv.1 / Lv.10 效果描述，供计算器自选触发。
     **/
    private void enrichLinkDetails(CardDetailVO detailVO) {
        if (detailVO == null || detailVO.getCardId() == null || linkRepository == null) {
            return;
        }
        List<CardLinkRelPO> rels = cardLinkRelRepository == null
                ? List.of()
                : cardLinkRelRepository.queryByCardIds(List.of(detailVO.getCardId()));
        if (CollectionUtils.isNotEmpty(rels)) {
            List<CardLinkRelPO> sortedRels = rels.stream()
                    .filter(rel -> rel != null && rel.getLinkId() != null)
                    .sorted(Comparator.comparingInt(rel -> rel.getSort() == null ? Integer.MAX_VALUE : rel.getSort()))
                    .toList();
            List<Long> linkIds = sortedRels.stream().map(CardLinkRelPO::getLinkId).distinct().toList();
            Map<Long, DokkanLinkPO> linkById = new HashMap<>();
            for (DokkanLinkPO po : linkRepository.queryLinksByLongIds(linkIds)) {
                if (po != null && po.getLinkId() != null) {
                    linkById.put(po.getLinkId(), po);
                }
            }
            List<CardLinkDetailVO> details = new ArrayList<>(sortedRels.size());
            for (CardLinkRelPO rel : sortedRels) {
                DokkanLinkPO po = linkById.get(rel.getLinkId());
                if (po != null) {
                    details.add(toLinkDetailVO(po));
                }
            }
            if (!details.isEmpty()) {
                detailVO.setLinkDetails(details);
                return;
            }
        }
        if (StringUtils.isBlank(detailVO.getLinks())) {
            return;
        }
        List<String> names = java.util.Arrays.stream(detailVO.getLinks().split(","))
                .map(String::trim)
                .filter(StringUtils::isNotBlank)
                .toList();
        if (names.isEmpty()) {
            return;
        }
        Map<String, DokkanLinkPO> linkByName = new HashMap<>();
        for (DokkanLinkPO po : linkRepository.queryLinksByNames(names)) {
            if (po != null && StringUtils.isNotBlank(po.getLinkName())) {
                linkByName.putIfAbsent(po.getLinkName(), po);
            }
        }
        List<CardLinkDetailVO> details = new ArrayList<>(names.size());
        for (String name : names) {
            DokkanLinkPO po = linkByName.get(name);
            if (po != null) {
                details.add(toLinkDetailVO(po));
            } else {
                details.add(CardLinkDetailVO.builder().linkName(name).build());
            }
        }
        detailVO.setLinkDetails(details);
    }

    private CardLinkDetailVO toLinkDetailVO(DokkanLinkPO po) {
        return CardLinkDetailVO.builder()
                .linkId(po.getLinkId())
                .linkName(po.getLinkName())
                .level1Description(po.getLevel1Description())
                .level10Description(po.getLevel10Description())
                .build();
    }

    /**
     * 基于 MySQL base_card_id 关系构建完整有序变身链，并优先复用 ES 缓存头像地址。
     **/
    private void enrichTransformationForms(CardDetailVO detailVO) {
        if (detailVO == null || detailVO.getCardId() == null || dokkanCardRepository == null) {
            return;
        }
        CardPO currentCard = dokkanCardRepository.queryByCardId(detailVO.getCardId());
        if (currentCard == null) {
            return;
        }
        Long rootCardId = currentCard.getBaseCardId() != null ? currentCard.getBaseCardId() : currentCard.getCardId();
        detailVO.setBaseCardId(currentCard.getBaseCardId());

        CardPO rootCard = Objects.equals(rootCardId, currentCard.getCardId())
                ? currentCard
                : dokkanCardRepository.queryByCardId(rootCardId);
        List<CardPO> childForms = dokkanCardRepository.listFormsByBaseCardId(rootCardId);
        if (rootCard == null || CollectionUtils.isEmpty(childForms)) {
            return;
        }

        List<CardPO> chain = new ArrayList<>(childForms.size() + 1);
        chain.add(rootCard);
        childForms.stream()
                .sorted(Comparator.comparing(CardPO::getCardId))
                .forEach(chain::add);

        List<Long> chainIds = chain.stream().map(CardPO::getCardId).toList();
        Map<Long, String> esIcons = new HashMap<>();
        for (CardEsPO esCard : dokkanEsCardRepository.queryByCardIds(chainIds)) {
            if (esCard != null && esCard.getCardId() != null && StringUtils.isNotBlank(esCard.getCardIcon())) {
                esIcons.put(esCard.getCardId(), esCard.getCardIcon());
            }
        }

        List<CardFormVO> forms = new ArrayList<>(chain.size());
        for (CardPO item : chain) {
            boolean isBase = item.getBaseCardId() == null;
            String icon = esIcons.getOrDefault(item.getCardId(), item.getThumbnail());
            forms.add(CardFormVO.builder()
                    .cardId(item.getCardId())
                    .cardName(item.getCardName())
                    .cardIcon(icon)
                    .propType(item.getPropType())
                    .formKind(item.getFormKind())
                    .formKindDesc(resolveFormKindLabel(item.getFormKind(), isBase))
                    .formTrigger(item.getFormTrigger())
                    .baseForm(isBase)
                    .current(Objects.equals(item.getCardId(), detailVO.getCardId()))
                    .build());
        }
        detailVO.setForms(forms);
    }

    private String resolveFormKindLabel(String formKind, boolean isBase) {
        if (isBase) {
            return "初始形态";
        }
        if (CardSyncConstants.FORM_KIND_EXCHANGE.equalsIgnoreCase(formKind)) {
            return "交替";
        }
        if (CardSyncConstants.FORM_KIND_GIANT_RAGE.equalsIgnoreCase(formKind)) {
            return "巨大化 / 激怒";
        }
        return "变身";
    }
    /**
     * 执行人工批量标签更新，提交 MySQL 后刷新对应 ES。
     **/
    public int batchUpdateTags(CardTagBatchRequest request) {
        return syncDataService.batchUpdateTags(request);
    }

    /**
     * 更新单张卡片社区外号/别名，提交 MySQL 后刷新对应 ES。
     **/
    public String updateAliases(CardAliasUpdateRequest request) {
        return syncDataService.updateAliases(request);
    }
}
