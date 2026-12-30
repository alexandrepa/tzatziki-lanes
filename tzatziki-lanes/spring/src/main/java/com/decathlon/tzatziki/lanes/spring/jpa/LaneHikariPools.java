package com.decathlon.tzatziki.lanes.spring.jpa;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import javax.sql.DataSource;
import java.util.Map;

/**
 * Creates a HikariCP pool per lane. It is the only one to have HikariCP in its signatures, with {@link LaneDatabases}: Spring
 * inspects the methods of the beans, which has to be possible in an application that doesn't use HikariCP.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class LaneHikariPools {

    static LaneRoutingDataSource route(String beanName, DataSource dataSource, Map<String, LaneDatabases> databasesOfTheApplication) {
        HikariDataSource original = (HikariDataSource) dataSource;
        LaneDatabases databases = databasesOfTheApplication.computeIfAbsent(LaneDatabases.databaseOf(original), database -> new LaneDatabases(beanName, original));
        // PostgreSQL can't clone a database that is being used
        original.setMinimumIdle(0);
        return new LaneRoutingDataSource(original, lane -> createPool(original, databases, lane), databases::isCloned);
    }

    private static HikariDataSource createPool(HikariDataSource original, LaneDatabases databases, int lane) {
        HikariConfig config = new HikariConfig();
        original.copyStateTo(config);
        databases.configure(config, lane);
        config.setPoolName("%s-lane-%d".formatted(original.getPoolName() == null ? "HikariPool" : original.getPoolName(), lane));
        config.setMinimumIdle(1);
        return new HikariDataSource(config);
    }
}
