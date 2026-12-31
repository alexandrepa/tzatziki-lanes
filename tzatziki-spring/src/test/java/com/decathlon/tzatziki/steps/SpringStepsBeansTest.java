package com.decathlon.tzatziki.steps;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class SpringStepsBeansTest {

    /**
     * It is the case of an application with virtual threads and a WebSocket broker.
     */
    @Test
    void the_application_can_have_several_executors_and_mappers() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext(SeveralBeans.class)) {
            SpringSteps steps = new SpringSteps(null, null);

            assertDoesNotThrow(() -> context.getAutowireCapableBeanFactory().autowireBean(steps));
        }
    }

    @Configuration
    static class SeveralBeans {

        @Bean
        ThreadPoolTaskExecutor inboundExecutor() {
            return new ThreadPoolTaskExecutor();
        }

        @Bean
        ThreadPoolTaskExecutor outboundExecutor() {
            return new ThreadPoolTaskExecutor();
        }

        @Bean
        ObjectMapper restMapper() {
            return new ObjectMapper();
        }

        @Bean
        ObjectMapper eventMapper() {
            return new ObjectMapper();
        }
    }
}
