package com.hb.dokkan.service.challenges;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.hb.dokkan.infrastructure.mysql.challenges.ChallengeRepository;
import com.hb.dokkan.infrastructure.mysql.challenges.mapper.ChallengeMapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.junit.Assert.*;

/**
 * 使用 H2(MySQL 模式) 验证 ChallengeMapper.xml 与 ChallengeRepository 的目录写入、战斗快照替换与查询。
 **/
public class ChallengeMapperXmlTest {

    /**
     * 完整验证活动目录 upsert、地图快照替换、分页统计、详情查询及缺失记录异常语义。
     **/
    @Test
    public void challengeXmlMapperShouldSupportDirectorySnapshotAndQueries() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=FALSE;DB_CLOSE_DELAY=-1");
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE ALIAS IF NOT EXISTS UTC_TIMESTAMP AS $$ java.sql.Timestamp utcNow() { return new java.sql.Timestamp(System.currentTimeMillis()); } $$");
        Path ddl = Path.of("..", "dokkan-starter", "src", "main", "resources", "db", "challenge-boss-data.sql")
                .toAbsolutePath().normalize();
        new ResourceDatabasePopulator(new FileSystemResource(ddl)).execute(dataSource);

        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setCallSettersOnNulls(true);
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setConfiguration(configuration);
        factory.setMapperLocations(new PathMatchingResourcePatternResolver()
                .getResources("classpath*:mapper/challenges/ChallengeMapper.xml"));
        SqlSessionFactory sessionFactory = Objects.requireNonNull(factory.getObject());
        ChallengeMapper mapper = new SqlSessionTemplate(sessionFactory).getMapper(ChallengeMapper.class);
        ChallengeRepository repository = new ChallengeRepository(mapper);

        try {
            Map<String, Object> event = Map.of("id", 1705L, "name", "极限战斗之路", "group", 5);
            Map<String, Object> detail = Map.of("event", Map.of(
                    "id", 1705L,
                    "name", "极限战斗之路",
                    "group", 5,
                    "stage_count", 1,
                    "banner_list", "https://example.test/list.png",
                    "banner_top", "https://example.test/top.png",
                    "stages", List.of(Map.of(
                            "id", 17051L,
                            "name", "第1关",
                            "maps", List.of(Map.of(
                                    "id", 170511L,
                                    "difficulty", 3,
                                    "difficulty_name", "SUPER",
                                    "act", 0,
                                    "enemy_data", true
                            ))
                    ))
            ));
            repository.saveDirectory("global", "zh", event, detail);

            Map<String, Object> mapSnapshot = Map.of(
                    "available", true,
                    "partial", false,
                    "capture_status", "captured",
                    "phase_grouping_confirmed", true,
                    "display_type", "standard",
                    "battles", List.of(Map.of(
                            "number", 1,
                            "space", "boss",
                            "boss", true,
                            "rounds", List.of(Map.of(
                                    "number", 1,
                                    "comment", "第一阶段",
                                    "enemies", List.of(Map.of(
                                            "id", 9001L,
                                            "name", "布罗利",
                                            "rarity", 5,
                                            "element", 21,
                                            "hp", 1000000L,
                                            "atk", 500000L,
                                            "def", 100000L,
                                            "skills", List.of(Map.of("name", "免疫气绝"))
                                    ))
                            ))
                    ))
            );
            assertTrue(repository.replaceMapSnapshot("global", "zh", 170511L, mapSnapshot));
            // 相同内容重复替换应识别未变更并返回 false。
            assertFalse(repository.replaceMapSnapshot("global", "zh", 170511L, mapSnapshot));

            assertEquals(1L, repository.countEvents("global", "zh", "极限", null));
            assertEquals(1L, repository.countEvents("global", "zh", "极限", "captured"));
            assertEquals(0L, repository.countEvents("global", "zh", "极限", "partial"));

            List<Map<String, Object>> page = repository.listEvents("global", "zh", "极限", "captured", 0, 10);
            assertEquals(1, page.size());
            assertEquals(1705L, ((Number) page.getFirst().get("eventId")).longValue());
            assertEquals("https://example.test/list.png", page.getFirst().get("bannerList"));

            Map<String, Object> eventDetail = repository.getEventDetail("global", "zh", 1705L);
            assertEquals("https://example.test/top.png", eventDetail.get("bannerTop"));
            List<?> stages = (List<?>) eventDetail.get("stages");
            assertEquals(1, stages.size());

            Map<String, Object> mapDetail = repository.getMapDetail("global", "zh", 170511L);
            List<?> battles = (List<?>) mapDetail.get("battles");
            assertEquals(1, battles.size());
            Map<?, ?> firstBattle = (Map<?, ?>) battles.getFirst();
            List<?> rounds = (List<?>) firstBattle.get("rounds");
            Map<?, ?> firstRound = (Map<?, ?>) rounds.getFirst();
            List<?> enemies = (List<?>) firstRound.get("enemies");
            Map<?, ?> firstEnemy = (Map<?, ?>) enemies.getFirst();
            assertEquals("布罗利", firstEnemy.get("name"));
            assertNotNull(firstEnemy.get("skills"));
            assertTrue("Expected List or JSON string, got: " + firstEnemy.get("skills").getClass() + "=" + firstEnemy.get("skills"),
                    firstEnemy.get("skills") instanceof List<?>
                            || (firstEnemy.get("skills") instanceof String text && text.contains("免疫气绝")));

            repository.recordMapFailure("global", "zh", 170511L, "timeout");
            assertEquals("timeout", repository.getMapDetail("global", "zh", 170511L).get("lastError"));

            assertThrows(EmptyResultDataAccessException.class,
                    () -> repository.getEventDetail("global", "zh", 999999L));
            assertThrows(EmptyResultDataAccessException.class,
                    () -> repository.getMapDetail("global", "zh", 999999L));
        } finally {
            jdbc.execute("SHUTDOWN");
        }
    }
}
