package lanes.rabbitmq;

import com.decathlon.tzatziki.lanes.spring.LaneContextCustomizerFactory;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

import java.util.List;

/**
 * Installs {@link LaneRabbit} before the beans are created, when the scenarios run in parallel. To be declared in
 * META-INF/spring.factories, in the test resources.
 */
public class LaneRabbitContextCustomizerFactory implements ContextCustomizerFactory {

    @Override
    public ContextCustomizer createContextCustomizer(Class<?> testClass, List<ContextConfigurationAttributes> configAttributes) {
        return LaneContextCustomizerFactory.concerns(testClass) ? new LaneRabbitContextCustomizer() : null;
    }

    // a record, since the customizers are part of the key used to cache the application context
    record LaneRabbitContextCustomizer() implements ContextCustomizer {

        @Override
        public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration mergedConfig) {
            LaneRabbit.install();
        }
    }
}
