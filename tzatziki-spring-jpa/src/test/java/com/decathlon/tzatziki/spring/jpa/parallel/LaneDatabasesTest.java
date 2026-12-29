package com.decathlon.tzatziki.spring.jpa.parallel;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LaneDatabasesTest {

    @ParameterizedTest
    @ValueSource(strings = {"jdbc:postgresql://localhost:5432/test?a=b", "jdbc:p6spy:postgresql://localhost:5432/test",
            "jdbc:tc:postgresql:17://localhost/test", "jdbc:tc:postgis:17-3.5:///test?TC_DAEMON=true"})
    void supports_the_postgresql_urls_even_wrapped_by_another_driver(String url) {
        assertThatCode(() -> new LaneDatabases("dataSource", dataSource(url))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"jdbc:h2:mem:test", "jdbc:mysql://localhost/postgresql", "jdbc:tc:mysql:8:///test"})
    void rejects_the_other_databases(String url) {
        assertThatThrownBy(() -> new LaneDatabases("dataSource", dataSource(url))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void clones_the_database_of_a_testcontainers_url() throws SQLException {
        try (HikariDataSource original = dataSource("jdbc:tc:postgresql:17:///app-db?user=yoda&password=secret")) {
            execute(original, "CREATE TABLE users(name text)");
            LaneDatabases databases = new LaneDatabases("dataSource", original);
            try (HikariDataSource lane1 = lane(databases, original, 1); HikariDataSource lane2 = lane(databases, original, 2)) {
                // the driver stops the container without connection
                original.close();
                execute(lane1, "INSERT INTO users VALUES ('luke')");
                assertThat(countUsers(lane1)).isEqualTo(1);
                assertThat(countUsers(lane2)).isZero();
            }
            assertThatCode(databases::drop).doesNotThrowAnyException();
        }
    }

    private static HikariDataSource lane(LaneDatabases databases, HikariDataSource original, int lane) {
        HikariConfig config = new HikariConfig();
        original.copyStateTo(config);
        databases.configure(config, lane);
        return new HikariDataSource(config);
    }

    private static void execute(DataSource dataSource, String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static int countUsers(DataSource dataSource) throws SQLException {
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("SELECT count(*) FROM users")) {
            result.next();
            return result.getInt(1);
        }
    }

    private static HikariDataSource dataSource(String url) {
        HikariDataSource dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        return dataSource;
    }
}
