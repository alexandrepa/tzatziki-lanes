package com.decathlon.tzatziki.spring.jpa.parallel;

import com.decathlon.tzatziki.utils.Lane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;
import java.io.Closeable;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

class LaneDataSourceFactoryTest {

    private static final DataSource ORIGINAL = dataSource("original");
    private static final DataSource SECOND = dataSource("second");
    private static final List<String> CREATED = new CopyOnWriteArrayList<>();

    private AnnotationConfigApplicationContext context;

    @BeforeEach
    void start() {
        CREATED.clear();
        context = new AnnotationConfigApplicationContext();
        new LaneDatabaseContextCustomizerFactory.LaneDatabaseContextCustomizer().customizeContext(context, null);
        context.register(Config.class);
        context.refresh();
    }

    @AfterEach
    void stop() {
        context.close();
    }

    @Test
    void the_project_gives_the_datasource_of_each_lane() throws Exception {
        DataSource dataSource = context.getBean(DataSource.class);

        assertThat(schemaOf(dataSource)).isEqualTo("original");
        try (Lane.Binding ignored = Lane.bind(1)) {
            assertThat(schemaOf(dataSource)).isEqualTo("original");
        }
        try (Lane.Binding ignored = Lane.bind(2)) {
            assertThat(schemaOf(dataSource)).isEqualTo("second");
            assertThat(schemaOf(dataSource)).isEqualTo("second");
        }
        assertThat(CREATED).containsExactly("myDatabase 1", "myDatabase 2");
        assertThatThrownBy(dataSource::getConnection).hasMessageContaining("belongs to no scenario");

        context.close();
        verify((Closeable) SECOND).close();
    }

    private static String schemaOf(DataSource dataSource) throws SQLException {
        return dataSource.getConnection().getSchema();
    }

    private static DataSource dataSource(String schema) {
        try {
            Connection connection = mock(Connection.class);
            when(connection.getSchema()).thenReturn(schema);
            DataSource dataSource = mock(DataSource.class, withSettings().extraInterfaces(Closeable.class));
            when(dataSource.getConnection()).thenReturn(connection);
            return dataSource;
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    @Configuration
    static class Config {

        @Bean
        DataSource myDatabase() {
            return ORIGINAL;
        }

        @Bean
        LaneDataSourceFactory laneDataSourceFactory() {
            return (lane, beanName, original) -> {
                CREATED.add(beanName + " " + lane);
                return lane == 1 ? original : SECOND;
            };
        }
    }
}
