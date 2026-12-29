package com.decathlon.tzatziki.spring.jpa.parallel;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The clones of a PostgreSQL database, created on demand from its state at the end of the startup of the application.
 */
@Slf4j
class LaneDatabases {

    private static final Pattern URL = Pattern.compile("(jdbc:(?:[^:/]+:)*postgresql://[^/]+/)([^?]+)(\\?.*)?");
    private static final String OBJECT_IN_USE = "55006";
    private static final int MAX_ATTEMPTS = 10;

    private final HikariDataSource original;
    private final boolean testcontainers;
    private Target target;
    // unique, since several JVMs could be using the same server
    private final String suffix = UUID.randomUUID().toString().substring(0, 8);
    private final Map<Integer, String> clones = new HashMap<>();
    private volatile boolean cloned;

    LaneDatabases(String beanName, HikariDataSource original) {
        String url = String.valueOf(original.getJdbcUrl());
        this.testcontainers = TestcontainersUrl.matches(url);
        if (!testcontainers && !URL.matcher(url).matches()) {
            throw new IllegalStateException("the datasource '%s' can't be isolated to run the scenarios in parallel: only the urls like jdbc:postgresql://host/database are supported. Declare a LaneDataSourceFactory to create one per lane"
                    .formatted(beanName));
        }
        this.original = original;
    }

    /**
     * @return what identifies the database of a pool: several of them can use the same one with different parameters
     */
    static String databaseOf(HikariDataSource dataSource) {
        String url = String.valueOf(dataSource.getJdbcUrl());
        // Testcontainers starts a container per url, whose parameters count
        return TestcontainersUrl.matches(url) ? url : url.split("\\?", 2)[0];
    }

    boolean isCloned() {
        return cloned;
    }

    /**
     * @param config the configuration of a pool that uses the original database, to use the one of the lane
     */
    synchronized void configure(HikariConfig config, int lane) {
        cloned = true;
        if (target == null) {
            target = testcontainers
                    ? Target.of(TestcontainersUrl.open(original.getJdbcUrl()))
                    : Target.of(original.getJdbcUrl(), original.getUsername(), original.getPassword(), null);
        }
        String clone = clones.computeIfAbsent(lane, this::createClone);
        if (testcontainers) {
            // its driver only knows the original database
            config.setDriverClassName("org.postgresql.Driver");
            config.setUsername(target.username());
            config.setPassword(target.password());
            config.setJdbcUrl(target.server() + clone + target.parameters());
        } else {
            // several pools can use the same database with different parameters
            config.setJdbcUrl(target.server() + clone + Target.parametersOf(config.getJdbcUrl()));
        }
    }

    private String createClone(int lane) {
        String database = target.database();
        // PostgreSQL truncates the names after 63 characters
        String clone = "%s_lane%d_%s".formatted(database.substring(0, Math.min(database.length(), 40)), lane, suffix);
        try (Connection connection = connectToServer()) {
            for (int attempt = 1; ; attempt++) {
                disconnectFromOriginal(connection);
                try {
                    execute(connection, "CREATE DATABASE %s TEMPLATE %s".formatted(quote(clone), quote(database)));
                    return clone;
                } catch (SQLException e) {
                    if (!OBJECT_IN_USE.equals(e.getSQLState()) || attempt == MAX_ATTEMPTS) {
                        throw e;
                    }
                    log.debug("the database {} is still being used, retrying to clone it", database);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("couldn't clone the database '%s' for the lane %d".formatted(database, lane), e);
        }
    }

    private void disconnectFromOriginal(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE datname = ?")) {
            statement.setString(1, target.database());
            statement.execute();
        }
    }

    synchronized void drop() {
        if (target == null) {
            return;
        }
        // stops the container of Testcontainers once closed
        try (Connection ignored = target.keepAlive();
             Connection connection = connectToServer()) {
            for (String clone : clones.values()) {
                execute(connection, "DROP DATABASE IF EXISTS %s WITH (FORCE)".formatted(quote(clone)));
            }
        } catch (SQLException e) {
            log.debug("couldn't drop the databases of the lanes, the server is probably already stopped", e);
        }
    }

    private Connection connectToServer() throws SQLException {
        return DriverManager.getConnection(target.server() + "postgres" + target.parameters(), target.username(), target.password());
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static String quote(String identifier) {
        return '"' + identifier.replace("\"", "\"\"") + '"';
    }

    /**
     * @param keepAlive the connection that has to stay open as long as the database is used, if any
     */
    private record Target(String server, String database, String parameters, String username, String password, Connection keepAlive) {

        static Target of(TestcontainersUrl.Database database) {
            return of(database.url(), database.username(), database.password(), database.connection());
        }

        static Target of(String url, String username, String password, Connection keepAlive) {
            Matcher matcher = URL.matcher(url);
            if (!matcher.matches()) {
                throw new IllegalStateException("not the url of a PostgreSQL database: " + url);
            }
            return new Target(matcher.group(1), matcher.group(2), parametersOf(url), username, password, keepAlive);
        }

        static String parametersOf(String url) {
            return url.contains("?") ? url.substring(url.indexOf('?')) : "";
        }
    }
}
