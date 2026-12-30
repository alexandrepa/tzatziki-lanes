package com.decathlon.tzatziki.app;

import com.decathlon.tzatziki.lanes.Lane;
import liquibase.Liquibase;
import liquibase.Scope;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Creates a schema per tenant on demand, from the threads of a pool as a web server would do.
 */
@Service
public class TenantsService implements DisposableBean {

    private final DataSource dataSource;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(8, 8, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>());

    public TenantsService(DataSource dataSource) {
        this.dataSource = dataSource;
        // what the migrations executed at startup do
        Scope.getCurrentScope();
        executor.prestartAllCoreThreads();
    }

    public void create(String tenant) throws ExecutionException, InterruptedException {
        Callable<Void> migration = () -> {
            migrate(tenant);
            return null;
        };
        executor.submit(Lane.wrapCallable(migration)).get();
    }

    private void migrate(String schema) throws Exception {
        execute("create schema " + schema);
        try (Connection connection = dataSource.getConnection()) {
            String original = connection.getSchema();
            connection.setSchema(schema);
            try {
                new Liquibase("db/changelog/tenant.xml", new ClassLoaderResourceAccessor(), new JdbcConnection(connection)).update("");
            } finally {
                // the pool gives the connection to others afterwards
                connection.setAutoCommit(true);
                connection.setSchema(original);
            }
        }
    }

    public void execute(String sql) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            connection.createStatement().execute(sql);
        }
    }

    @Override
    public void destroy() {
        executor.shutdown();
    }
}
