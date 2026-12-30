package com.decathlon.tzatziki.lanes.spring;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.matcher.ElementMatchers;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * Changes classes of the JDK and of the libraries, whose instances aren't always beans.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LaneInstrumentation {

    private static final Set<Class<?>> INSTALLED = ConcurrentHashMap.newKeySet();

    /**
     * @param owner  what the changes belong to, that are only made once per JVM
     * @param advice adds the types to change and their advice
     */
    public static synchronized void install(Class<?> owner, UnaryOperator<AgentBuilder> advice) {
        if (INSTALLED.add(owner)) {
            advice.apply(new AgentBuilder.Default()
                            .disableClassFormatChanges()
                            .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                            .with(AgentBuilder.RedefinitionStrategy.Listener.ErrorEscalating.FAIL_FAST)
                            // by default, the classes of the JDK are
                            .ignore(ElementMatchers.none()))
                    .installOn(ByteBuddyAgent.install());
        }
    }
}
