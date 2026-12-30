package com.decathlon.tzatziki.lanes.spring;

import com.decathlon.tzatziki.lanes.Lane;
import com.decathlon.tzatziki.lanes.LaneProxySelector;
import com.decathlon.tzatziki.lanes.spring.jpa.LaneDatabaseBeanPostProcessor;
import com.decathlon.tzatziki.lanes.spring.kafka.LaneKafkaBeanPostProcessor;
import com.decathlon.tzatziki.lanes.spring.mongodb.LaneMongoBeanPostProcessor;
import io.cucumber.spring.CucumberContextConfiguration;
import net.bytebuddy.ByteBuddy;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;
import org.springframework.test.context.TestContextManager;
import org.springframework.test.context.cache.DefaultCacheAwareContextLoaderDelegate;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Method;
import java.net.URLConnection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Makes the application aware of the {@link Lane}s when the scenarios are executed in parallel, does nothing otherwise.
 */
public class LaneContextCustomizerFactory implements ContextCustomizerFactory {

    private static final Set<Class<?>> BOOTSTRAPPED = new HashSet<>();

    @Override
    public ContextCustomizer createContextCustomizer(Class<?> testClass, List<ContextConfigurationAttributes> configAttributes) {
        if (!concerns(testClass)) {
            return null;
        }
        bootstrapOnce(testClass);
        return new LaneContextCustomizer();
    }

    /**
     * Before Cucumber 7.14, the first scenarios of the lanes bootstrap the same test class at the same time. Spring Boot remembers
     * the configuration that it finds, and fails if another thread has just remembered it: a first bootstrap, alone, avoids it.
     */
    private static synchronized void bootstrapOnce(Class<?> testClass) {
        // added first, since the bootstrap comes back here
        if (BOOTSTRAPPED.add(testClass)) {
            new TestContextManager(testClass);
        }
    }

    /**
     * The other tests of the project don't run in a lane, so their application has to be left untouched.
     */
    public static boolean concerns(Class<?> testClass) {
        return Lane.isParallel() && AnnotatedElementUtils.hasAnnotation(testClass, CucumberContextConfiguration.class);
    }

    // a record, since the customizers are part of the key used to cache the application context
    record LaneContextCustomizer() implements ContextCustomizer {

        @Override
        public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration mergedConfig) {
            neverPause(mergedConfig);
            // before the creation of the beans, since the HttpClient of the JDK reads the default selector when it is built
            LaneProxySelector.install();
            requireByteBuddy();
            LanePools.install();
            LaneHttpClients.install();
            LaneRequests.install(context.getEnvironment());
            if (LaneBeanPostProcessor.REDIS) {
                LaneRedis.install();
            }
            if (isPresent("org.mockito.Mockito", context)) {
                LaneMocks.install(context);
            }
            if (isPresent("org.springframework.batch.core.scope.context.StepSynchronizationManager", context)) {
                LaneBatch.install();
            }
            BeanDefinitionRegistry registry = (BeanDefinitionRegistry) context.getBeanFactory();
            registry.registerBeanDefinition("tzatzikiLaneBeanPostProcessor", new RootBeanDefinition(LaneBeanPostProcessor.class));
            registry.registerBeanDefinition("tzatzikiLaneBeans", new RootBeanDefinition(LaneBeans.class));
            if (isPresent("jakarta.servlet.Filter", context)
                    && isPresent("org.springframework.web.filter.OncePerRequestFilter", context)) {
                registry.registerBeanDefinition("tzatzikiLaneFilter", new RootBeanDefinition(LaneFilter.class));
            }
            if (isPresent("reactor.core.publisher.Hooks", context)) {
                if (isPresent("org.springframework.web.server.WebFilter", context)) {
                    registry.registerBeanDefinition("tzatzikiLaneWebFilter", new RootBeanDefinition(LaneWebFilter.class));
                }
                LaneThreadLocalAccessor.register();
            }
            if (isPresent("org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource", context)) {
                LaneDatabaseBeanPostProcessor.register(registry);
            }
            if (isPresent("org.springframework.data.mongodb.core.MongoTemplate", context) && isPresent("com.mongodb.client.MongoClient", context)) {
                registry.registerBeanDefinition("tzatzikiLaneMongoBeanPostProcessor", new RootBeanDefinition(LaneMongoBeanPostProcessor.class));
            }
            if (isPresent("org.springframework.kafka.core.KafkaTemplate", context)) {
                LaneKafkaBeanPostProcessor.register(registry);
            }
        }

        private static boolean isPresent(String className, ConfigurableApplicationContext context) {
            return ClassUtils.isPresent(className, context.getClassLoader());
        }

        /**
         * The errors of the agents are ignored by the JVM: the scenarios would fail later, without any lane in their requests.
         */
        private static void requireByteBuddy() {
            if (!ClassUtils.isPresent("net.bytebuddy.agent.ByteBuddyAgent", LaneContextCustomizer.class.getClassLoader())) {
                throw new IllegalStateException("tzatziki.parallel.lanes needs net.bytebuddy:byte-buddy-agent, that Mockito brings: add one of them to the test classpath");
            }
            try {
                new ByteBuddy().redefine(URLConnection.class).make();
            } catch (IllegalArgumentException e) {
                throw new IllegalStateException("tzatziki.parallel.lanes needs a version of net.bytebuddy:byte-buddy and byte-buddy-agent that supports Java %s: upgrade both, or add -Dnet.bytebuddy.experimental=true to the options of the test JVM"
                        .formatted(Runtime.version().feature()), e);
            }
        }

        /**
         * Spring 7 might pause the context at the end of each scenario, even if others are still using it, and then only
         * restarts the beans that it knows, not their copies in the lanes.
         */
        private static void neverPause(MergedContextConfiguration mergedConfig) {
            Method registerContextUsage = ReflectionUtils.findMethod(DefaultCacheAwareContextLoaderDelegate.class, "registerContextUsage", MergedContextConfiguration.class, Class.class);
            if (registerContextUsage != null) {
                // never unregistered
                ReflectionUtils.invokeMethod(registerContextUsage, new DefaultCacheAwareContextLoaderDelegate(), mergedConfig, LaneContextCustomizer.class);
            }
        }
    }
}
