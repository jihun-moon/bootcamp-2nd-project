package com.tripmate;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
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

    // 새 표도 같은 까닭으로 배포가 멈춘다. 빈 DB 에 스크립트만 돌려 생긴 표를 엔티티가 만든 표와 견준다
    @Test
    void 운영에_새로_만드는_표는_엔티티와_열이_같다() {
        var emptyDb = new DriverManagerDataSource("jdbc:h2:mem:new-tables;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("schema-postgres.sql")).execute(emptyDb);
        var scriptDb = new JdbcTemplate(emptyDb);
        var newTables = scriptDb.queryForList("""
                select lower(table_name) from information_schema.tables
                where lower(table_schema) = 'public'""", String.class);

        assertThat(newTables).contains("visit_count", "course_stop");
        for (var table : newTables) {
            assertThat(columnsOf(scriptDb, table)).as(table).isEqualTo(columnsOf(jdbc, table));
        }
    }

    private static List<String> columnsOf(JdbcTemplate db, String table) {
        return db.queryForList("""
                select lower(column_name) from information_schema.columns
                where lower(table_name) = ? order by 1""", String.class, table);
    }
}
