package com.hb.dokkan.service.job.sync;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.hb.dokkan.common.domain.bo.data.KxWikiCardBO;
import com.hb.dokkan.common.domain.dto.data.kx.KxWikiCardDetailDTO;
import com.hb.dokkan.common.domain.dto.data.kx.KxWikiEnrichmentDTO;
import com.hb.dokkan.common.domain.po.es.cards.CardEsPO;
import com.hb.dokkan.common.domain.po.mysql.cards.CardPO;
import com.hb.dokkan.common.domain.response.cards.CardDetailResponse;
import com.hb.dokkan.common.exception.domain.DokkanBizException;
import com.hb.dokkan.common.utils.JsonUtils;
import com.hb.dokkan.config.kx.KxWikiProperties;
import com.hb.dokkan.infrastructure.es.card.DokkanEsCardRepository;
import com.hb.dokkan.infrastructure.mysql.cards.DokkanCardRepository;
import com.hb.dokkan.infrastructure.mysql.cards.mapper.DokkanCardMapper;
import com.hb.dokkan.service.client.KxWikiClient;
import com.hb.dokkan.service.convert.DokkanCardConvert;
import com.hb.dokkan.service.convert.KxWikiCardConvert;
import com.hb.dokkan.service.convert.KxWikiEsConvert;
import com.sun.net.httpserver.HttpServer;
import org.apache.http.HttpHost;
import org.apache.ibatis.session.SqlSessionFactory;
import org.elasticsearch.client.RestClient;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.Test;
import org.mapstruct.factory.Mappers;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.reactive.function.client.WebClient;

import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

/**
 * 验证本体与形态卡原画在同步链路、客户端提取、分组回填及 ES 局部更新中的行为。
 **/
public class ArtworkUrlBackfillAndSyncTest {

    /**
     * 后续同步链路应从 artwork.forms 提取形态卡原画，并穿透到 ES 与详情响应。
     **/
    @Test
    public void syncConvertShouldMapBaseAndFormArtworkToDetailResponse() {
        String detailJson = """
                {
                  "id": 1017421,
                  "name": "超级赛亚人2贝吉达",
                  "unit_name": "超级赛亚人2贝吉达",
                  "title": "不顾一切的斗志",
                  "rarity": 4,
                  "element": 11,
                  "cost": 58,
                  "resource_id": 1017420,
                  "thumbnail": "https://assets.kx-dokkan.com/thumb/base.png",
                  "artwork": {
                    "url": "https://assets.kx-dokkan.com/art/base.png",
                    "width": 426,
                    "height": 568,
                    "forms": [
                      {
                        "card_id": 4018781,
                        "kind": "transformation",
                        "url": "https://assets.kx-dokkan.com/art/form.png",
                        "width": 426,
                        "height": 568
                      }
                    ]
                  },
                  "states": [
                    {
                      "key": "base",
                      "step": 0,
                      "level": 120,
                      "super_attack_level": 10,
                      "stats": {"hp": 10000, "atk": 11000, "def": 6000},
                      "leader": {"id": 1, "name": "队长", "description": "全属性+3"}
                    }
                  ],
                  "forms": [
                    {
                      "card_id": 4018781,
                      "kind": "transformation",
                      "name": "魔人贝吉达",
                      "unit_name": "魔人贝吉达",
                      "rarity": 4,
                      "element": 21,
                      "cost": 58,
                      "resource_id": 4018780,
                      "thumbnail": "https://assets.kx-dokkan.com/thumb/form.png",
                      "states": [
                        {
                          "key": "base",
                          "step": 0,
                          "level": 120,
                          "super_attack_level": 10,
                          "stats": {"hp": 10000, "atk": 11000, "def": 6000}
                        }
                      ]
                    }
                  ]
                }
                """;
        KxWikiCardDetailDTO detail = JsonUtils.json2Object(detailJson, KxWikiCardDetailDTO.class);
        detail.setSourceJson(detailJson);
        KxWikiEnrichmentDTO enrichment = new KxWikiEnrichmentDTO();
        enrichment.setCardId(1017421L);
        enrichment.setSourceJson("{\"card_id\":1017421}");

        KxWikiCardBO aggregate = new KxWikiCardConvert().toAggregate(detail, enrichment, null);
        assertEquals(2, aggregate.getCards().size());
        CardPO baseCard = aggregate.getCards().get(0);
        CardPO formCard = aggregate.getCards().get(1);
        assertEquals("https://assets.kx-dokkan.com/art/base.png", baseCard.getArtworkUrl());
        assertEquals("https://assets.kx-dokkan.com/art/form.png", formCard.getArtworkUrl());

        KxWikiEsConvert esConvert = Mappers.getMapper(KxWikiEsConvert.class);
        DokkanCardConvert cardConvert = Mappers.getMapper(DokkanCardConvert.class);
        CardEsPO formEs = esConvert.cardToEs(formCard);
        assertEquals("https://assets.kx-dokkan.com/art/form.png", formEs.getArtworkUrl());
        CardDetailResponse response = cardConvert.detailVoToResponse(cardConvert.convertToCardDetailVO(formEs));
        assertEquals("https://assets.kx-dokkan.com/art/form.png", response.getArtworkUrl());
    }

    /**
     * 客户端单次请求本体详情应提取本体及所有形态原画，兼容 artwork_url 键名。
     **/
    @Test
    public void clientShouldExtractBaseAndFormArtworkUrlsInOneRequest() throws Exception {
        List<String> requestedPaths = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            requestedPaths.add(exchange.getRequestURI().getPath());
            byte[] body = """
                    {
                      "id": 1017421,
                      "artwork": {
                        "artwork_url": "https://assets.kx-dokkan.com/art/base.png",
                        "forms": [
                          {"card_id": 4018781, "url": "https://assets.kx-dokkan.com/art/form1.png"},
                          {"card_id": 4018782, "artwork_url": "https://assets.kx-dokkan.com/art/form2.png"}
                        ]
                      }
                    }
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
        try {
            KxWikiProperties properties = new KxWikiProperties();
            properties.setPermitsPerSecond(100D);
            properties.setRetryTimes(0);
            WebClient webClient = WebClient.builder()
                    .baseUrl("http://127.0.0.1:" + server.getAddress().getPort()).build();
            KxWikiClient client = new KxWikiClient(webClient, properties);

            Map<Long, String> urls = client.getCardArtworkUrls(1017421L);
            assertEquals(1, requestedPaths.size());
            assertEquals("/api/wiki/cards/1017421", requestedPaths.getFirst());
            assertEquals("https://assets.kx-dokkan.com/art/base.png", urls.get(1017421L));
            assertEquals("https://assets.kx-dokkan.com/art/form1.png", urls.get(4018781L));
            assertEquals("https://assets.kx-dokkan.com/art/form2.png", urls.get(4018782L));
        } finally {
            server.stop(0);
        }
    }

    /**
     * 回填按本体分组抓取，绝不请求形态 ID，不重复写 MySQL，单卡失败不阻断其余卡落库。
     **/
    @Test
    public void backfillShouldGroupByRootAvoidDuplicateWritesAndIsolateFailures() throws Exception {
        List<CardPO> metadata = List.of(
                card(1017421L, null, null),
                card(4018781L, 1017421L, null),
                card(1020001L, null, "https://assets.kx-dokkan.com/art/already.png"),
                card(4020001L, 1020001L, "https://assets.kx-dokkan.com/art/already-form.png"),
                card(1099991L, null, null)
        );
        AtomicInteger mysqlBatchCalls = new AtomicInteger();
        Map<Long, String> mysqlWritten = new LinkedHashMap<>();
        DokkanCardRepository cardRepository = new DokkanCardRepository() {
            @Override
            public List<CardPO> listArtworkMetadata() {
                return metadata;
            }

            @Override
            public int batchUpdateArtworkUrlsIfMissing(Map<Long, String> artworkUrls) {
                mysqlBatchCalls.incrementAndGet();
                mysqlWritten.putAll(artworkUrls);
                return artworkUrls.size();
            }
        };

        List<Long> fetchedRoots = Collections.synchronizedList(new ArrayList<>());
        KxWikiProperties properties = new KxWikiProperties();
        properties.setPermitsPerSecond(100D);
        properties.setRetryTimes(0);
        KxWikiClient client = new KxWikiClient(WebClient.builder().baseUrl("http://localhost").build(), properties) {
            @Override
            public Map<Long, String> getCardArtworkUrls(long baseCardId) {
                fetchedRoots.add(baseCardId);
                if (baseCardId == 1099991L) {
                    throw new DokkanBizException("upstream failure");
                }
                return Map.of(
                        1017421L, "https://assets.kx-dokkan.com/art/base.png",
                        4018781L, "https://assets.kx-dokkan.com/art/form.png"
                );
            }
        };

        Map<Long, String> esWritten = new LinkedHashMap<>();
        boolean[] mappingEnsured = {false};
        DokkanEsCardRepository esRepository = new DokkanEsCardRepository(null, null) {
            @Override
            public void ensureArtworkUrlMapping() {
                mappingEnsured[0] = true;
            }

            @Override
            public Set<Long> findCardIdsMissingArtworkUrl(Collection<Long> cardIds) {
                // 模拟 1020001 在 ES 已有原画（应跳过），4020001 在 ES 缺失原画（应幂等补齐），其余两张为新补齐卡。
                Set<Long> missing = new java.util.LinkedHashSet<>(cardIds);
                missing.remove(1020001L);
                return missing;
            }

            @Override
            public int updateArtworkUrls(Map<Long, String> artworkUrls) {
                esWritten.putAll(artworkUrls);
                return artworkUrls.size();
            }
        };

        ArtworkUrlBackfillService service = new ArtworkUrlBackfillService();
        inject(service, "cardRepository", cardRepository);
        inject(service, "kxWikiClient", client);
        inject(service, "esCardRepository", esRepository);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            inject(service, "dokkanExecutor", executor);
            DokkanBizException error = assertThrows(DokkanBizException.class, service::backfill);
            assertTrue(error.getMessage().contains("失败本体卡数=1"));
        }
        assertTrue(mappingEnsured[0]);
        // 只请求缺失原画的本体卡，不请求形态卡 4018781，也不请求已全部补齐的 1020001。
        assertEquals(2, fetchedRoots.size());
        assertTrue(fetchedRoots.containsAll(List.of(1017421L, 1099991L)));
        // 整批合并为单次 MySQL 批量写库，仅包含原本缺失的两张卡。
        assertEquals(1, mysqlBatchCalls.get());
        assertEquals(2, mysqlWritten.size());
        assertEquals("https://assets.kx-dokkan.com/art/base.png", mysqlWritten.get(1017421L));
        assertEquals("https://assets.kx-dokkan.com/art/form.png", mysqlWritten.get(4018781L));
        // ES 只更新真正缺少 artwork_url 的文档：跳过已有值的 1020001，补齐缺失的 1017421/4018781/4020001。
        assertEquals(3, esWritten.size());
        assertFalse(esWritten.containsKey(1020001L));
        assertEquals("https://assets.kx-dokkan.com/art/already-form.png", esWritten.get(4020001L));
    }

    /**
     * ES _mget 幂等检查应仅返回文档存在且缺少有效 artwork_url 的卡片 ID。
     **/
    @Test
    public void esMissingArtworkCheckShouldFilterExistingAndNotFoundDocuments() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/dokkan_card/_mget", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = """
                    {
                      "docs": [
                        {"_index":"dokkan_card","_id":"101","found":true,"_source":{"artwork_url":"https://assets.kx-dokkan.com/a.png"}},
                        {"_index":"dokkan_card","_id":"102","found":true,"_source":{}},
                        {"_index":"dokkan_card","_id":"103","found":true,"_source":{"artwork_url":"  "}},
                        {"_index":"dokkan_card","_id":"104","found":false}
                      ]
                    }
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("X-Elastic-Product", "Elasticsearch");
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.start();
        try (RestClient rest = RestClient.builder(new HttpHost("127.0.0.1", server.getAddress().getPort())).build();
             RestClientTransport transport = new RestClientTransport(rest, new JacksonJsonpMapper())) {
            DokkanEsCardRepository repository = new DokkanEsCardRepository(null, new ElasticsearchClient(transport));
            Set<Long> missing = repository.findCardIdsMissingArtworkUrl(List.of(101L, 102L, 103L, 104L));
            assertEquals(Set.of(102L, 103L), missing);
        } finally {
            server.stop(0);
        }
    }

    /**
     * 验证 MyBatis 批量更新 SQL 仅补齐 NULL/空串记录，不覆盖已有原画也不改动 update_time。
     **/
    @Test
    public void mapperBatchUpdateShouldFillOnlyMissingArtworkWithoutTouchingUpdateTime() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("""
                CREATE TABLE card (
                  id varchar(36) NOT NULL,
                  card_id bigint NOT NULL,
                  artwork_url varchar(1024) DEFAULT NULL,
                  update_time timestamp NOT NULL,
                  PRIMARY KEY (id)
                )
                """);
        Timestamp originalTime = Timestamp.valueOf("2025-01-01 00:00:00");
        jdbc.update("INSERT INTO card (id, card_id, artwork_url, update_time) VALUES (?, ?, ?, ?)",
                "1", 1017421L, null, originalTime);
        jdbc.update("INSERT INTO card (id, card_id, artwork_url, update_time) VALUES (?, ?, ?, ?)",
                "2", 4018781L, "", originalTime);
        jdbc.update("INSERT INTO card (id, card_id, artwork_url, update_time) VALUES (?, ?, ?, ?)",
                "3", 1020001L, "https://assets.kx-dokkan.com/art/keep.png", originalTime);

        MybatisConfiguration configuration = new MybatisConfiguration();
        MybatisSqlSessionFactoryBean factoryBean = new MybatisSqlSessionFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setConfiguration(configuration);
        factoryBean.setMapperLocations(new PathMatchingResourcePatternResolver()
                .getResources("classpath*:mapper/cards/DokkanCardMapper.xml"));
        SqlSessionFactory sessionFactory = factoryBean.getObject();
        DokkanCardMapper mapper = new SqlSessionTemplate(sessionFactory).getMapper(DokkanCardMapper.class);

        Map<Long, String> updates = new LinkedHashMap<>();
        updates.put(1017421L, "https://assets.kx-dokkan.com/art/base.png");
        updates.put(4018781L, "https://assets.kx-dokkan.com/art/form.png");
        updates.put(1020001L, "https://assets.kx-dokkan.com/art/should-not-overwrite.png");
        try {
            assertEquals(2, mapper.batchUpdateArtworkUrlsIfMissing(updates));
            assertEquals("https://assets.kx-dokkan.com/art/base.png",
                    jdbc.queryForObject("SELECT artwork_url FROM card WHERE card_id = 1017421", String.class));
            assertEquals("https://assets.kx-dokkan.com/art/form.png",
                    jdbc.queryForObject("SELECT artwork_url FROM card WHERE card_id = 4018781", String.class));
            assertEquals("https://assets.kx-dokkan.com/art/keep.png",
                    jdbc.queryForObject("SELECT artwork_url FROM card WHERE card_id = 1020001", String.class));
            assertEquals(originalTime,
                    jdbc.queryForObject("SELECT update_time FROM card WHERE card_id = 1017421", Timestamp.class));
        } finally {
            jdbc.execute("SHUTDOWN");
        }
    }

    /**
     * ES 局部更新遇到 404 文档缺失时应告警跳过而不打断批次，遇到真实错误仍抛异常。
     **/
    @Test
    public void esArtworkUpdateShouldSkipMissingDocumentsAndFailOnHardErrors() throws Exception {
        int[] mode = {0};
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/_bulk", exchange -> {
            exchange.getRequestBody().readAllBytes();
            String response = mode[0] == 0
                    ? """
                    {"took":1,"errors":true,"items":[
                      {"update":{"_index":"dokkan_card","_id":"1017421","status":200,"result":"updated"}},
                      {"update":{"_index":"dokkan_card","_id":"4018781","status":404,"error":{"type":"document_missing_exception","reason":"missing"}}}
                    ]}
                    """
                    : """
                    {"took":1,"errors":true,"items":[
                      {"update":{"_index":"dokkan_card","_id":"1017421","status":400,"error":{"type":"mapper_parsing_exception","reason":"bad"}}}
                    ]}
                    """;
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("X-Elastic-Product", "Elasticsearch");
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) {
                output.write(bytes);
            }
        });
        server.start();
        try (RestClient rest = RestClient.builder(new HttpHost("127.0.0.1", server.getAddress().getPort())).build();
             RestClientTransport transport = new RestClientTransport(rest, new JacksonJsonpMapper())) {
            DokkanEsCardRepository repository = new DokkanEsCardRepository(null, new ElasticsearchClient(transport));
            Map<Long, String> urls = new LinkedHashMap<>();
            urls.put(1017421L, "https://assets.kx-dokkan.com/art/base.png");
            urls.put(4018781L, "https://assets.kx-dokkan.com/art/form.png");
            assertEquals(1, repository.updateArtworkUrls(urls));

            mode[0] = 1;
            assertThrows(DokkanBizException.class,
                    () -> repository.updateArtworkUrls(Map.of(1017421L, "https://assets.kx-dokkan.com/art/base.png")));
        } finally {
            server.stop(0);
        }
    }

    /**
     * 构造仅包含回填元数据的测试卡片。
     **/
    private CardPO card(Long cardId, Long baseCardId, String artworkUrl) {
        CardPO card = new CardPO();
        card.setCardId(cardId);
        card.setBaseCardId(baseCardId);
        card.setArtworkUrl(artworkUrl);
        return card;
    }

    /**
     * 反射注入私有依赖，保持单元测试不启动 Spring 容器。
     **/
    private void inject(Object target, String fieldName, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }
}
