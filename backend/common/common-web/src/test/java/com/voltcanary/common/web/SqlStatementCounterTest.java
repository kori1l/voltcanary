package com.voltcanary.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.voltcanary.common.test.SqlStatementCounter;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class SqlStatementCounterTest {

    @Test
    void countsStatementsOfOneOperationAndABatchOnce() throws Exception {
        var jdbc = new JdbcTemplate(
            SqlStatementCounter.counting(
                new DriverManagerDataSource(
                    "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1"
                )
            )
        );
        jdbc.execute("create table item(id int)");
        assertThat(
            SqlStatementCounter.statementsOf(() -> {
                jdbc.batchUpdate(
                    "insert into item values(?)",
                    List.of(new Object[] { 1 }, new Object[] { 2 })
                );
                jdbc.queryForList("select id from item where id=?", 1);
            })
        ).containsExactly("insert into item values(?)", "select id from item where id=?");
    }
}
