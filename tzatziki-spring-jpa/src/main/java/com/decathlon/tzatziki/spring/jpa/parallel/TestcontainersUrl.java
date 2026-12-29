package com.decathlon.tzatziki.spring.jpa.parallel;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The urls like jdbc:tc:postgresql:17:///database, whose driver starts a container and hides where it is.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class TestcontainersUrl {

    // these images are the ones of PostgreSQL with extensions
    private static final Pattern URL = Pattern.compile("jdbc:tc:(?:postgresql|postgis|timescaledb|pgvector)(?::[^/]+)?://.*");
    private static final String DEFAULT_CREDENTIAL = "test";

    static boolean matches(String url) {
        return URL.matcher(url).matches();
    }

    /**
     * The driver stops the container when all its connections are closed, even though the lanes are still using it: this one
     * has to be kept. It doesn't matter if the server terminates it.
     */
    static Database open(String url) {
        try {
            Connection connection = DriverManager.getConnection(url);
            return new Database(connection.getMetaData().getURL(), credential(url, "user"), credential(url, "password"), connection);
        } catch (SQLException e) {
            throw new IllegalStateException("couldn't connect to the database of Testcontainers", e);
        }
    }

    private static String credential(String url, String name) {
        Matcher matcher = Pattern.compile("[?&]%s=([^&]*)".formatted(name)).matcher(url);
        return matcher.find() ? matcher.group(1) : DEFAULT_CREDENTIAL;
    }

    record Database(String url, String username, String password, Connection connection) {
    }
}
