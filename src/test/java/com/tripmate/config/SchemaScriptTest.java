package com.tripmate.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

// 운영에서 뜰 때 먼저 도는 schema-postgres.sql(application-prod.yaml 의 spring.sql.init).
// Spring 이 표 검사(validate)보다 먼저 돌려 준다. 여기서는 옛 member 표에 열을 더하는지, 두 번 돌아도 되는지만 본다
class SchemaScriptTest {

    @Test
    void 옛_member_표에_kicked_열을_더하고_두_번_돌아도_된다() {
        var dataSource = new DriverManagerDataSource("jdbc:h2:mem:schema-script;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        var jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("create table member (id bigint primary key)");

        var script = new ResourceDatabasePopulator(new ClassPathResource("schema-postgres.sql"));
        script.execute(dataSource);
        script.execute(dataSource);

        var count = jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where lower(table_name) = 'member' and lower(column_name) = 'kicked'""", Integer.class);
        assertThat(count).isEqualTo(1);
    }

    @Test
    void 빈_DB_에서는_표가_없어도_멈추지_않는다() {
        var dataSource = new DriverManagerDataSource("jdbc:h2:mem:schema-empty;MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("schema-postgres.sql")).execute(dataSource);
    }
}
