package com.decathlon.tzatziki.spring.jpa.parallel;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Routes the datasources to the database of the current lane, and prevents Hibernate from sharing state between them.
 */
public class LaneDatabaseBeanPostProcessor implements BeanPostProcessor, DisposableBean {

    private static final String POOLED_OPTIMIZER = "hibernate.id.optimizer.pooled.preferred";

    private final ObjectProvider<LaneDataSourceFactory> factories;
    private final Map<String, LaneDatabases> databases = new ConcurrentHashMap<>();
    private final List<LaneRoutingDataSource> dataSources = new CopyOnWriteArrayList<>();

    public LaneDatabaseBeanPostProcessor(ObjectProvider<LaneDataSourceFactory> factories) {
        this.factories = factories;
    }

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof LocalContainerEntityManagerFactoryBean entityManagerFactory) {
            Map<String, Object> properties = entityManagerFactory.getJpaPropertyMap();
            Object optimizer = properties.putIfAbsent(POOLED_OPTIMIZER, LanePooledOptimizer.class.getName());
            if (optimizer != null && !"none".equals(optimizer)) {
                throw new IllegalStateException("%s=%s can't be used when running the scenarios in parallel: the ids reserved by a lane would be used by the others"
                        .formatted(POOLED_OPTIMIZER, optimizer));
            }
            properties.put("hibernate.cache.use_second_level_cache", "false");
            properties.put("hibernate.cache.use_query_cache", "false");
        }
        return bean;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (!(bean instanceof DataSource) || bean instanceof DelegatingDataSource) {
            return bean;
        }
        if (bean instanceof AbstractRoutingDataSource routing) {
            requireIsolatedTargets(beanName, routing);
            return bean;
        }
        LaneDataSourceFactory factory = factories.getIfAvailable();
        if (factory != null) {
            LaneRoutingDataSource dataSource = new LaneRoutingDataSource(beanName, (DataSource) bean, factory);
            dataSources.add(dataSource);
            return dataSource;
        }
        if (!(bean instanceof HikariDataSource hikari)) {
            throw new IllegalStateException("the datasource '%s' can't be isolated to run the scenarios in parallel: only HikariCP is supported but it is a %s. Declare a LaneDataSourceFactory to create one per lane"
                    .formatted(beanName, bean.getClass().getName()));
        }
        LaneRoutingDataSource dataSource = new LaneRoutingDataSource(hikari,
                databases.computeIfAbsent(LaneDatabases.databaseOf(hikari), database -> new LaneDatabases(beanName, hikari)));
        dataSources.add(dataSource);
        return dataSource;
    }

    private static void requireIsolatedTargets(String beanName, AbstractRoutingDataSource routing) {
        routing.getResolvedDataSources().forEach((key, target) -> {
            if (!(target instanceof DelegatingDataSource || target instanceof AbstractRoutingDataSource)) {
                throw new IllegalStateException("the datasource '%s' can't be isolated to run the scenarios in parallel: its target '%s' has to be a bean"
                        .formatted(beanName, key));
            }
        });
    }

    @Override
    public void destroy() {
        dataSources.forEach(LaneRoutingDataSource::closeLanes);
        databases.values().forEach(LaneDatabases::drop);
    }
}
