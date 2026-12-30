package com.decathlon.tzatziki.lanes.spring.kafka;

import com.decathlon.tzatziki.lanes.Lane;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Creates the producers with a copy of the original factory connected to the broker of the current lane.
 */
class LaneProducerFactory implements MethodInterceptor {

    private final DefaultKafkaProducerFactory<?, ?> original;
    private final String bootstrapServers;
    private final Map<Integer, DefaultKafkaProducerFactory<?, ?>> lanes = new ConcurrentHashMap<>();

    private LaneProducerFactory(DefaultKafkaProducerFactory<?, ?> original) {
        this.original = original;
        this.bootstrapServers = LaneBrokers.bootstrapServersOf(original.getConfigurationProperties());
    }

    static DefaultKafkaProducerFactory<?, ?> proxyOf(DefaultKafkaProducerFactory<?, ?> original) {
        ProxyFactory proxy = new ProxyFactory(original);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new LaneProducerFactory(original));
        return (DefaultKafkaProducerFactory<?, ?>) proxy.getProxy(original.getClass().getClassLoader());
    }

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        if (invocation.getMethod().getName().startsWith("create")) {
            return AopUtils.invokeJoinpointUsingReflection(current(), invocation.getMethod(), invocation.getArguments());
        }
        if (invocation.getMethod().getReturnType() == void.class) {
            // such as addListener, reset or destroy
            for (DefaultKafkaProducerFactory<?, ?> lane : lanes.values()) {
                AopUtils.invokeJoinpointUsingReflection(lane, invocation.getMethod(), invocation.getArguments());
            }
        }
        Object result = invocation.proceed();
        return result instanceof DefaultKafkaProducerFactory<?, ?> copy ? proxyOf(copy) : result;
    }

    private DefaultKafkaProducerFactory<?, ?> current() {
        if (Lane.isBound()) {
            return lanes.computeIfAbsent(Lane.current(), lane -> (DefaultKafkaProducerFactory<?, ?>) original.copyWithConfigurationOverride(
                    Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, LaneBrokers.of(bootstrapServers))));
        }
        if (!lanes.isEmpty()) {
            throw LaneBrokers.noScenario("a Kafka message was sent");
        }
        return original;
    }
}
