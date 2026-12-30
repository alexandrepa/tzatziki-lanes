package com.decathlon.tzatziki.lanes.spring;

import com.decathlon.tzatziki.lanes.Lane;
import com.decathlon.tzatziki.lanes.LaneProxySelector;
import io.cucumber.spring.CucumberContextConfiguration;
import lombok.extern.slf4j.Slf4j;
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
@Slf4j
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
            if (ClassUtils.isPresent("net.bytebuddy.agent.ByteBuddyAgent", context.getClassLoader())) {
                requireSupportedJava();
                LanePools.install();
                if (LaneBeanPostProcessor.REDIS) {
                    LaneRedisConnections.install();
                }
                if (ClassUtils.isPresent("org.springframework.amqp.rabbit.core.RabbitAdmin", context.getClassLoader())) {
                    LaneRabbit.install();
                }
                LaneHttpClients.install();
                LaneRequests.install(context.getEnvironment());
                if (ClassUtils.isPresent("org.mockito.Mockito", context.getClassLoader())) {
                    LaneMocks.install(context);
                }
            } else {
                log.warn("add net.bytebuddy:byte-buddy-agent (or Mockito) to the test classpath if your scenarios running in parallel use thread pools that are not beans");
            }
            if (ClassUtils.isPresent("org.springframework.batch.core.scope.context.StepSynchronizationManager", context.getClassLoader())) {
                LaneBatch.install();
            }
            BeanDefinitionRegistry registry = (BeanDefinitionRegistry) context.getBeanFactory();
            registry.registerBeanDefinition("tzatzikiLaneBeanPostProcessor", new RootBeanDefinition(LaneBeanPostProcessor.class));
            registry.registerBeanDefinition("tzatzikiLaneBeans", new RootBeanDefinition(LaneBeans.class));
            if (ClassUtils.isPresent("jakarta.servlet.Filter", context.getClassLoader())
                    && ClassUtils.isPresent("org.springframework.web.filter.OncePerRequestFilter", context.getClassLoader())) {
                registry.registerBeanDefinition("tzatzikiLaneFilter", new RootBeanDefinition(LaneFilter.class));
            }
            if (ClassUtils.isPresent("reactor.core.publisher.Hooks", context.getClassLoader())) {
                if (ClassUtils.isPresent("org.springframework.web.server.WebFilter", context.getClassLoader())) {
                    registry.registerBeanDefinition("tzatzikiLaneWebFilter", new RootBeanDefinition(LaneWebFilter.class));
                }
                LaneThreadLocalAccessor.register();
            }
        }

        /**
         * The errors of the agents are ignored by the JVM: the scenarios would fail later, without any lane in their requests.
         */
        private static void requireSupportedJava() {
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
