package com.decathlon.tzatziki.lanes.spring.kafka;

import com.decathlon.tzatziki.lanes.spring.LaneContextCustomizerFactory;
import com.decathlon.tzatziki.lanes.Lane;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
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
 * Gives each {@link Lane} its own broker when the scenarios are executed in parallel, does nothing otherwise.
 */
public class LaneKafkaContextCustomizerFactory implements ContextCustomizerFactory {

    @Override
    public ContextCustomizer createContextCustomizer(Class<?> testClass, List<ContextConfigurationAttributes> configAttributes) {
        return LaneContextCustomizerFactory.concerns(testClass)
                && ClassUtils.isPresent("org.springframework.kafka.core.KafkaTemplate", testClass.getClassLoader()) ? new LaneKafkaContextCustomizer() : null;
    }

    // a record, since the customizers are part of the key used to cache the application context
    record LaneKafkaContextCustomizer() implements ContextCustomizer {

        @Override
        public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration mergedConfig) {
            if (ClassUtils.isPresent("net.bytebuddy.agent.ByteBuddyAgent", context.getClassLoader())) {
                LaneSeeks.install();
                LaneListeners.install();
            }
            BeanDefinitionRegistry registry = (BeanDefinitionRegistry) context.getBeanFactory();
            registry.registerBeanDefinition("tzatzikiLaneKafkaBeanPostProcessor", new RootBeanDefinition(LaneKafkaBeanPostProcessor.class));
            registry.registerBeanDefinition("tzatzikiLaneKafkaTopics",
                    new RootBeanDefinition(LaneKafkaTopics.class, AutowireCapableBeanFactory.AUTOWIRE_CONSTRUCTOR, false));
        }
    }
}
