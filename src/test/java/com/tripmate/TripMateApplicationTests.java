package com.tripmate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class TripMateApplicationTests {

    // ALTER TABLE IF EXISTS trip ADD COLUMN IF NOT EXISTS mart_x double precision;
    private static final Pattern ADDED_COLUMN =
            Pattern.compile("ALTER TABLE IF EXISTS (\\w+) ADD COLUMN IF NOT EXISTS (\\w+)");

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void contextLoads() {
    }

    // 시험 DB 는 엔티티대로 새로 만들어져, 운영에 더하는 열 이름이 엔티티와 달라도 모르고 지나간다
    // (martX 를 mart_x 로 더했는데 Hibernate 는 martx 를 찾아 배포가 멈췄다)
    @Test
    void 운영에_더하는_열_이름은_엔티티가_찾는_이름과_같다() throws IOException {
        var script = new ClassPathResource("schema-postgres.sql").getContentAsString(StandardCharsets.UTF_8);
        var addedColumns = ADDED_COLUMN.matcher(script).results()
                .map(match -> match.group(1) + "." + match.group(2))
                .toList();
        var entityColumns = jdbc.queryForList(
                "select lower(table_name) || '.' || lower(column_name) from information_schema.columns", String.class);

        assertThat(addedColumns).isNotEmpty();
        assertThat(entityColumns).containsAll(addedColumns);
    }
}
