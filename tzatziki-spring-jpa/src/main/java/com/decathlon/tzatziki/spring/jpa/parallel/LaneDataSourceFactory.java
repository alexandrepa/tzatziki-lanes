package com.decathlon.tzatziki.spring.jpa.parallel;

import javax.sql.DataSource;

/**
 * Declare a bean of this type in the configuration of your tests to give each lane its own database when Tzatziki can't
 * clone it, because it isn't a PostgreSQL one used through HikariCP: a container per lane, another schema, etc.
 */
@FunctionalInterface
public interface LaneDataSourceFactory {

    /**
     * Called once per lane and per datasource, the first time that a scenario of this lane uses it. The datasource created
     * is closed with the application if it can be.
     *
     * @param lane     from 1 to the number of lanes
     * @param beanName the name of the datasource in the application
     * @param original the datasource the application has used while starting, that can be returned for one of the lanes only
     * @return the datasource to use in this lane, whose database has the same content as the original one
     */
    DataSource create(int lane, String beanName, DataSource original);
}
