package com.decathlon.tzatziki.lanes.spring;

import com.decathlon.tzatziki.lanes.Lane;
import com.decathlon.tzatziki.lanes.LaneLocal;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.implementation.bytecode.assign.Assigner;
import net.bytebuddy.matcher.ElementMatchers;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Gives each lane its own logical database of the Redis server, whether the {@link LettuceConnectionFactory} is a bean or not.
 * The threads without a lane use the one of the application.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LaneRedis {

    private static final Map<LettuceConnectionFactory, LaneLocal<LettuceConnectionFactory>> FACTORIES = new ConcurrentHashMap<>();
    static void install() {
        LaneInstrumentation.install(LaneRedis.class, agent -> agent
                .type(ElementMatchers.named("org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory"))
                .transform((builder, type, classLoader, module, domain) -> builder
                        .visit(Advice.to(ConnectionAdvice.class).on(ElementMatchers.named("getConnection").and(ElementMatchers.takesNoArguments())))
                        .visit(Advice.to(ReactiveConnectionAdvice.class).on(ElementMatchers.named("getReactiveConnection").and(ElementMatchers.takesNoArguments())))
                        .visit(Advice.to(DestroyAdvice.class).on(ElementMatchers.named("destroy").and(ElementMatchers.takesNoArguments())))));
    }

    /**
     * the factory to use instead of this one, or null to keep it. Public, since it is called from the instrumented class.
     */
    public static LettuceConnectionFactory ofTheLane(LettuceConnectionFactory factory) {
        if (!Lane.isBound() || factory instanceof LaneConnectionFactory || !isRoutable(factory)) {
            return null;
        }
        return FACTORIES.computeIfAbsent(factory, original -> new LaneLocal<>(() -> inDatabaseOfTheLane(original))).get();
    }

    public static void destroy(LettuceConnectionFactory factory) {
        LaneLocal<LettuceConnectionFactory> perLane = FACTORIES.remove(factory);
        if (perLane != null) {
            perLane.all().forEach(LettuceConnectionFactory::destroy);
        }
    }

    static boolean isRoutable(Object bean) {
        return bean instanceof LettuceConnectionFactory factory && isRoutable(factory);
    }

    static boolean isCacheManager(Object bean) {
        return bean instanceof RedisCacheManager;
    }

    private static boolean isRoutable(LettuceConnectionFactory factory) {
        return !factory.isClusterAware() && !factory.isRedisSentinelAware();
    }

    private static LettuceConnectionFactory inDatabaseOfTheLane(LettuceConnectionFactory factory) {
        RedisStandaloneConfiguration source = factory.getStandaloneConfiguration();
        RedisStandaloneConfiguration configuration = new RedisStandaloneConfiguration(source.getHostName(), source.getPort());
        configuration.setUsername(source.getUsername());
        configuration.setPassword(source.getPassword());
        configuration.setDatabase(source.getDatabase() + Lane.current());
        LettuceConnectionFactory result = new LaneConnectionFactory(configuration, factory.getClientConfiguration());
        result.setShareNativeConnection(factory.getShareNativeConnection());
        result.setValidateConnection(factory.getValidateConnection());
        result.setConvertPipelineAndTxResults(factory.getConvertPipelineAndTxResults());
        result.afterPropertiesSet();
        result.start();
        return result;
    }

    static class LaneConnectionFactory extends LettuceConnectionFactory {
        LaneConnectionFactory(RedisStandaloneConfiguration configuration, LettuceClientConfiguration clientConfiguration) {
            super(configuration, clientConfiguration);
        }
    }

    static class ConnectionAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        static LettuceConnectionFactory enter(@Advice.This LettuceConnectionFactory factory) {
            return LaneRedis.ofTheLane(factory);
        }

        @Advice.OnMethodExit
        static void exit(@Advice.Enter LettuceConnectionFactory ofTheLane,
                         @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object connection) {
            if (ofTheLane != null) {
                connection = ofTheLane.getConnection();
            }
        }
    }

    static class ReactiveConnectionAdvice {
        @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
        static LettuceConnectionFactory enter(@Advice.This LettuceConnectionFactory factory) {
            return LaneRedis.ofTheLane(factory);
        }

        @Advice.OnMethodExit
        static void exit(@Advice.Enter LettuceConnectionFactory ofTheLane,
                         @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object connection) {
            if (ofTheLane != null) {
                connection = ofTheLane.getReactiveConnection();
            }
        }
    }

    static class DestroyAdvice {
        @Advice.OnMethodEnter
        static void destroy(@Advice.This LettuceConnectionFactory factory) {
            LaneRedis.destroy(factory);
        }
    }
}
