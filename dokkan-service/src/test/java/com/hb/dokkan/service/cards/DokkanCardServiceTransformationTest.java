package com.hb.dokkan.service.cards;

import com.hb.dokkan.common.constants.CardSyncConstants;
import com.hb.dokkan.common.domain.dto.cards.CardQueryConditionDTO;
import com.hb.dokkan.common.domain.dto.cards.CardQueryOptionDTO;
import com.hb.dokkan.common.domain.po.es.cards.CardEsPO;
import com.hb.dokkan.common.domain.po.mysql.cards.CardLinkRelPO;
import com.hb.dokkan.common.domain.po.mysql.cards.CardPO;
import com.hb.dokkan.common.domain.po.mysql.link.DokkanLinkPO;
import com.hb.dokkan.common.domain.vo.cards.CardDetailVO;
import com.hb.dokkan.common.domain.vo.cards.CardFormVO;
import com.hb.dokkan.common.domain.vo.cards.CardLinkDetailVO;
import com.hb.dokkan.infrastructure.es.card.DokkanEsCardRepository;
import com.hb.dokkan.infrastructure.mysql.cards.CardLinkRelRepository;
import com.hb.dokkan.infrastructure.mysql.cards.DokkanCardRepository;
import com.hb.dokkan.infrastructure.mysql.links.DokkanLinkRepository;
import com.hb.dokkan.service.convert.DokkanCardConvert;
import org.dromara.easyes.core.biz.EsPageInfo;
import org.junit.Assert;
import org.junit.Test;
import org.mapstruct.factory.Mappers;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 卡片列表初始形态纯 ES 过滤与详情变身链路构建单元测试。
 **/
public class DokkanCardServiceTransformationTest {

    @Test
    public void testCardListFiltersOnlyBaseFormByDefault() throws Exception {
        StubEsCardRepository esRepo = new StubEsCardRepository();
        StubCardRepository cardRepo = new StubCardRepository();

        DokkanCardService service = createService(esRepo, cardRepo);

        CardQueryOptionDTO option = new CardQueryOptionDTO();
        option.setPageNum(1);
        option.setPageSize(20);
        service.cardList(option);

        Assert.assertNotNull(esRepo.lastListCondition);
        Assert.assertEquals(Boolean.TRUE, esRepo.lastListCondition.getOnlyBaseForm());
    }

    @Test
    public void testCardListDoesNotFilterWhenCardIdSpecified() throws Exception {
        StubEsCardRepository esRepo = new StubEsCardRepository();
        StubCardRepository cardRepo = new StubCardRepository();

        DokkanCardService service = createService(esRepo, cardRepo);

        CardQueryOptionDTO option = new CardQueryOptionDTO();
        option.setCardId(4010011L);
        service.cardList(option);

        Assert.assertNotNull(esRepo.lastListCondition);
        Assert.assertNull(esRepo.lastListCondition.getOnlyBaseForm());
    }

    @Test
    public void testCardDetailBuildsOrderedFormChainForBaseAndChildForms() throws Exception {
        StubEsCardRepository esRepo = new StubEsCardRepository();
        StubCardRepository cardRepo = new StubCardRepository();

        CardPO base = buildCardPo(1010011L, null, "孙悟空", "https://raw/base.png", null, null);
        CardPO form2 = buildCardPo(4010012L, 1010011L, "超级赛亚人蓝孙悟空", "https://raw/form2.png",
                CardSyncConstants.FORM_KIND_TRANSFORMATION, "第5回合变身");
        CardPO form1 = buildCardPo(4010011L, 1010011L, "超级赛亚人孙悟空", "https://raw/form1.png",
                CardSyncConstants.FORM_KIND_EXCHANGE, "第3回合交替");

        cardRepo.cardsById.put(base.getCardId(), base);
        cardRepo.cardsById.put(form1.getCardId(), form1);
        cardRepo.cardsById.put(form2.getCardId(), form2);
        cardRepo.formsByBaseId.put(base.getCardId(), Arrays.asList(form2, form1));

        esRepo.esCardsById.put(base.getCardId(), buildEsCard(base.getCardId(), "孙悟空", "https://minio/base.png"));
        esRepo.esCardsById.put(form1.getCardId(), buildEsCard(form1.getCardId(), "超级赛亚人孙悟空", "https://minio/form1.png"));
        esRepo.esCardsById.put(form2.getCardId(), buildEsCard(form2.getCardId(), "超级赛亚人蓝孙悟空", null));

        DokkanCardService service = createService(esRepo, cardRepo);

        CardQueryOptionDTO baseOpt = new CardQueryOptionDTO();
        baseOpt.setCardId(base.getCardId());
        CardDetailVO baseDetail = service.cardDetail(baseOpt);

        Assert.assertNotNull(baseDetail);
        Assert.assertNull(baseDetail.getBaseCardId());
        Assert.assertNotNull(baseDetail.getForms());
        Assert.assertEquals(3, baseDetail.getForms().size());

        CardFormVO node0 = baseDetail.getForms().get(0);
        CardFormVO node1 = baseDetail.getForms().get(1);
        CardFormVO node2 = baseDetail.getForms().get(2);

        Assert.assertEquals(Long.valueOf(1010011L), node0.getCardId());
        Assert.assertEquals("初始形态", node0.getFormKindDesc());
        Assert.assertEquals("https://minio/base.png", node0.getCardIcon());
        Assert.assertEquals(Boolean.TRUE, node0.getBaseForm());
        Assert.assertEquals(Boolean.TRUE, node0.getCurrent());

        Assert.assertEquals(Long.valueOf(4010011L), node1.getCardId());
        Assert.assertEquals("交替", node1.getFormKindDesc());
        Assert.assertEquals("https://minio/form1.png", node1.getCardIcon());
        Assert.assertEquals(Boolean.FALSE, node1.getBaseForm());
        Assert.assertEquals(Boolean.FALSE, node1.getCurrent());

        Assert.assertEquals(Long.valueOf(4010012L), node2.getCardId());
        Assert.assertEquals("变身", node2.getFormKindDesc());
        Assert.assertEquals("https://raw/form2.png", node2.getCardIcon());
        Assert.assertEquals(Boolean.FALSE, node2.getCurrent());

        CardQueryOptionDTO formOpt = new CardQueryOptionDTO();
        formOpt.setCardId(form2.getCardId());
        CardDetailVO formDetail = service.cardDetail(formOpt);

        Assert.assertNotNull(formDetail);
        Assert.assertEquals(Long.valueOf(1010011L), formDetail.getBaseCardId());
        Assert.assertEquals(3, formDetail.getForms().size());
        Assert.assertEquals(Boolean.FALSE, formDetail.getForms().get(0).getCurrent());
        Assert.assertEquals(Boolean.FALSE, formDetail.getForms().get(1).getCurrent());
        Assert.assertEquals(Boolean.TRUE, formDetail.getForms().get(2).getCurrent());
    }

    @Test
    public void testCardDetailLeavesFormsNullWhenNoTransformationsExist() throws Exception {
        StubEsCardRepository esRepo = new StubEsCardRepository();
        StubCardRepository cardRepo = new StubCardRepository();

        CardPO solo = buildCardPo(1020001L, null, "独立角色", "https://raw/solo.png", null, null);
        cardRepo.cardsById.put(solo.getCardId(), solo);
        esRepo.esCardsById.put(solo.getCardId(), buildEsCard(solo.getCardId(), "独立角色", "https://minio/solo.png"));

        DokkanCardService service = createService(esRepo, cardRepo);

        CardQueryOptionDTO opt = new CardQueryOptionDTO();
        opt.setCardId(solo.getCardId());
        CardDetailVO detail = service.cardDetail(opt);

        Assert.assertNotNull(detail);
        Assert.assertNull(detail.getForms());
    }

    @Test
    public void testCardDetailEnrichesOrderedLinkDetails() throws Exception {
        StubEsCardRepository esRepo = new StubEsCardRepository();
        StubCardRepository cardRepo = new StubCardRepository();
        StubLinkRelRepository linkRelRepo = new StubLinkRelRepository();
        StubLinkRepository linkRepo = new StubLinkRepository();

        CardEsPO esCard = buildEsCard(1030001L, "超赛亚人孙悟空", "https://minio/goku.png");
        esCard.setLinks("超激战,传说之力");
        esRepo.esCardsById.put(esCard.getCardId(), esCard);

        CardLinkRelPO rel2 = new CardLinkRelPO();
        rel2.setCardId(1030001L);
        rel2.setLinkId(125L);
        rel2.setSort(2);
        CardLinkRelPO rel1 = new CardLinkRelPO();
        rel1.setCardId(1030001L);
        rel1.setLinkId(109L);
        rel1.setSort(1);
        linkRelRepo.relsByCardId.put(1030001L, Arrays.asList(rel2, rel1));

        DokkanLinkPO link1 = new DokkanLinkPO();
        link1.setLinkId(109L);
        link1.setLinkName("超激战");
        link1.setLevel1Description("ATK提升15%");
        link1.setLevel10Description("ATK提升20%");
        DokkanLinkPO link2 = new DokkanLinkPO();
        link2.setLinkId(125L);
        link2.setLinkName("传说之力");
        link2.setLevel1Description("发动必杀技时，ATK提升10%");
        link2.setLevel10Description("发动必杀技时，ATK提升15%");
        linkRepo.linksById.put(109L, link1);
        linkRepo.linksById.put(125L, link2);

        DokkanCardService service = createService(esRepo, cardRepo);
        injectField(service, "cardLinkRelRepository", linkRelRepo);
        injectField(service, "linkRepository", linkRepo);

        CardQueryOptionDTO opt = new CardQueryOptionDTO();
        opt.setCardId(1030001L);
        CardDetailVO detail = service.cardDetail(opt);

        Assert.assertNotNull(detail);
        Assert.assertNotNull(detail.getLinkDetails());
        Assert.assertEquals(2, detail.getLinkDetails().size());
        CardLinkDetailVO first = detail.getLinkDetails().get(0);
        CardLinkDetailVO second = detail.getLinkDetails().get(1);
        Assert.assertEquals("超激战", first.getLinkName());
        Assert.assertEquals("ATK提升15%", first.getLevel1Description());
        Assert.assertEquals("ATK提升20%", first.getLevel10Description());
        Assert.assertEquals("传说之力", second.getLinkName());
        Assert.assertEquals("发动必杀技时，ATK提升15%", second.getLevel10Description());
    }

    private DokkanCardService createService(StubEsCardRepository esRepo, StubCardRepository cardRepo) throws Exception {
        DokkanCardService service = new DokkanCardService();
        injectField(service, "dokkanEsCardRepository", esRepo);
        injectField(service, "dokkanCardRepository", cardRepo);
        injectField(service, "cardConvert", Mappers.getMapper(DokkanCardConvert.class));
        return service;
    }

    private void injectField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private CardPO buildCardPo(Long cardId, Long baseCardId, String name, String thumbnail, String formKind, String trigger) {
        CardPO po = new CardPO();
        po.setCardId(cardId);
        po.setBaseCardId(baseCardId);
        po.setCardName(name);
        po.setThumbnail(thumbnail);
        po.setPropType("超速");
        po.setFormKind(formKind);
        po.setFormTrigger(trigger);
        return po;
    }

    private CardEsPO buildEsCard(Long cardId, String name, String icon) {
        CardEsPO es = new CardEsPO();
        es.setCardId(cardId);
        es.setCardName(name);
        es.setCardIcon(icon);
        return es;
    }

    private static class StubEsCardRepository extends DokkanEsCardRepository {
        CardQueryConditionDTO lastListCondition;
        Map<Long, CardEsPO> esCardsById = new HashMap<>();

        StubEsCardRepository() {
            super(null, null);
        }

        @Override
        public Optional<EsPageInfo<CardEsPO>> queryCardList(CardQueryConditionDTO queryOption) {
            this.lastListCondition = queryOption;
            EsPageInfo<CardEsPO> page = new EsPageInfo<>();
            page.setPageNum(1);
            page.setPageSize(20);
            page.setTotal(0);
            page.setList(Collections.emptyList());
            return Optional.of(page);
        }

        @Override
        public Optional<CardEsPO> queryCardDetail(CardQueryConditionDTO queryOption) {
            return Optional.ofNullable(esCardsById.get(queryOption.getCardId()));
        }

        @Override
        public List<CardEsPO> queryByCardIds(List<Long> cardIds) {
            return cardIds.stream()
                    .map(esCardsById::get)
                    .filter(item -> item != null)
                    .toList();
        }
    }

    private static class StubCardRepository extends DokkanCardRepository {
        Map<Long, CardPO> cardsById = new HashMap<>();
        Map<Long, List<CardPO>> formsByBaseId = new HashMap<>();

        @Override
        public CardPO queryByCardId(Long cardId) {
            return cardsById.get(cardId);
        }

        @Override
        public List<CardPO> listFormsByBaseCardId(Long baseCardId) {
            return formsByBaseId.getOrDefault(baseCardId, Collections.emptyList());
        }
    }

    private static class StubLinkRelRepository extends CardLinkRelRepository {
        Map<Long, List<CardLinkRelPO>> relsByCardId = new HashMap<>();

        @Override
        public List<CardLinkRelPO> queryByCardIds(List<Long> cardIds) {
            return cardIds.stream()
                    .flatMap(id -> relsByCardId.getOrDefault(id, Collections.emptyList()).stream())
                    .toList();
        }
    }

    private static class StubLinkRepository extends DokkanLinkRepository {
        Map<Long, DokkanLinkPO> linksById = new HashMap<>();

        @Override
        public List<DokkanLinkPO> queryLinksByLongIds(Collection<Long> linkIds) {
            return linkIds.stream()
                    .map(linksById::get)
                    .filter(item -> item != null)
                    .toList();
        }
    }
}
