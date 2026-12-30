package com.decathlon.tzatziki.lanes.spring.jpa;

import com.decathlon.tzatziki.lanes.spring.LaneContextCustomizerFactory;
import com.decathlon.tzatziki.lanes.Lane;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;
import org.springframework.util.ClassUtils;

import java.util.List;

/**
 * Gives each {@link Lane} its own database when the scenarios are executed in parallel, does nothing otherwise.
 */
public class LaneDatabaseContextCustomizerFactory implements ContextCustomizerFactory {

    @Override
    public ContextCustomizer createContextCustomizer(Class<?> testClass, List<ContextConfigurationAttributes> configAttributes) {
        return LaneContextCustomizerFactory.concerns(testClass)
                && ClassUtils.isPresent("org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource", testClass.getClassLoader()) ? new LaneDatabaseContextCustomizer() : null;
    }

    // a record, since the customizers are part of the key used to cache the application context
    record LaneDatabaseContextCustomizer() implements ContextCustomizer {

        @Override
        public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration mergedConfig) {
            if (ClassUtils.isPresent("liquibase.ThreadLocalScopeManager", context.getClassLoader())) {
                LaneLiquibase.useOneScopePerThread();
            }
            RootBeanDefinition definition = new RootBeanDefinition(LaneDatabaseBeanPostProcessor.class);
            definition.setAutowireMode(AbstractBeanDefinition.AUTOWIRE_CONSTRUCTOR);
            ((BeanDefinitionRegistry) context.getBeanFactory()).registerBeanDefinition("tzatzikiLaneDatabaseBeanPostProcessor", definition);
        }
    }
}
