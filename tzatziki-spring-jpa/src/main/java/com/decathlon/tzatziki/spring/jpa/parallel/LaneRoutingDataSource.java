package com.decathlon.tzatziki.spring.jpa.parallel;

import com.decathlon.tzatziki.utils.Lane;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.SneakyThrows;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

/**
 * Uses the original database while the application starts, then the one of the lane bound to the current thread.
 */
class LaneRoutingDataSource extends DelegatingDataSource {

    private final DataSource original;
    private final IntFunction<DataSource> factory;
    private final BooleanSupplier split;
    private final Map<Integer, DataSource> lanes = new ConcurrentHashMap<>();

    LaneRoutingDataSource(HikariDataSource original, LaneDatabases databases) {
        this(original, lane -> createPool(original, databases, lane), databases::isCloned);
        // PostgreSQL can't clone a database that is being used
        original.setMinimumIdle(0);
    }

    LaneRoutingDataSource(String beanName, DataSource original, LaneDataSourceFactory factory) {
        super(original);
        this.original = original;
        this.factory = lane -> factory.create(lane, beanName, original);
        this.split = () -> !lanes.isEmpty();
    }

    private LaneRoutingDataSource(DataSource original, IntFunction<DataSource> factory, BooleanSupplier split) {
        super(original);
        this.original = original;
        this.factory = factory;
        this.split = split;
    }

    @Override
    public Connection getConnection() throws SQLException {
        return current().getConnection();
    }

    @Override
    @SuppressWarnings("deprecation") // the HikariCP pools don't support it either
    public Connection getConnection(String username, String password) throws SQLException {
        return current().getConnection(username, password);
    }

    private DataSource current() {
        if (Lane.isBound()) {
            return lanes.computeIfAbsent(Lane.current(), factory::apply);
        }
        if (split.getAsBoolean()) {
            throw new IllegalStateException("the database was accessed from the thread '%s' which belongs to no scenario: it can't be routed to the right one. Propagate the lane with Lane.wrap(...) or run this scenario serially"
                    .formatted(Thread.currentThread().getName()));
        }
        return original;
    }

    private static HikariDataSource createPool(HikariDataSource original, LaneDatabases databases, int lane) {
        HikariConfig config = new HikariConfig();
        original.copyStateTo(config);
        databases.configure(config, lane);
        config.setPoolName("%s-lane-%d".formatted(original.getPoolName() == null ? "HikariPool" : original.getPoolName(), lane));
        config.setMinimumIdle(1);
        return new HikariDataSource(config);
    }

    @SneakyThrows
    void closeLanes() {
        for (DataSource lane : lanes.values()) {
            if (lane instanceof AutoCloseable closeable) {
                closeable.close();
            }
        }
    }
}
