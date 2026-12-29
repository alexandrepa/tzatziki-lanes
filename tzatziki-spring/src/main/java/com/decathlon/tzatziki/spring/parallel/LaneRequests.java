package com.decathlon.tzatziki.spring.parallel;

import com.decathlon.tzatziki.utils.Lane;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.matcher.ElementMatchers;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpRequest;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Stream;

/**
 * Tells the application which scenario is calling when the steps of the project use their own http client, typically
 * RestAssured or the TestRestTemplate, as {@link com.decathlon.tzatziki.steps.HttpSteps} does for its own calls.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LaneRequests {

    private static final Set<String> LOCALHOST = Set.of("localhost", "127.0.0.1", "[::1]", "::1");

    private static volatile Environment application;
    private static boolean installed = false;

    static synchronized void install(Environment environment) {
        application = environment;
        if (installed) {
            return;
        }
        // exposes the bridge
        LanePools.install();
        LanePools.setInBridge("laneOfRequests", (BiFunction<String, Integer, String>) LaneRequests::laneOfRequestTo);
        new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(AgentBuilder.RedefinitionStrategy.Listener.ErrorEscalating.FAIL_FAST)
                .ignore(ElementMatchers.none())
                .type(ElementMatchers.namedOneOf(
                        "org.apache.hc.client5.http.impl.classic.InternalHttpClient",
                        "org.apache.http.impl.client.InternalHttpClient",
                        // still the one of RestAssured
                        "org.apache.http.impl.client.AbstractHttpClient"))
                .transform((builder, type, classLoader, module, domain) -> builder.visit(Advice.to(ApacheAdvice.class)
                        .on(ElementMatchers.named("doExecute").and(ElementMatchers.takesArguments(3)))))
                .type(ElementMatchers.named("jdk.internal.net.http.HttpRequestBuilderImpl"))
                .transform((builder, type, classLoader, module, domain) -> builder.visit(Advice.to(JdkClientAdvice.class)
                        .on(ElementMatchers.named("build"))))
                .type(ElementMatchers.named("sun.net.www.protocol.http.HttpURLConnection"))
                .transform((builder, type, classLoader, module, domain) -> builder.visit(Advice.to(UrlConnectionAdvice.class)
                        // the other constructors call this one
                        .on(ElementMatchers.isConstructor().and(ElementMatchers.takesArguments(3))
                                .and(ElementMatchers.takesArgument(0, URL.class))
                                .and(ElementMatchers.takesArgument(1, Proxy.class)))))
                .installOn(ByteBuddyAgent.install());
        installed = true;
    }

    /**
     * @return the lane to send, null if the request isn't for the application or if there is no lane
     */
    static String laneOfRequestTo(String host, int port) {
        Environment environment = application;
        return Lane.isBound() && environment != null && host != null && LOCALHOST.contains(host.toLowerCase())
                && Stream.of("local.server.port", "local.management.port")
                .anyMatch(property -> String.valueOf(port).equals(environment.getProperty(property)))
                ? String.valueOf(Lane.current())
                : null;
    }

    /**
     * @param target  the HttpHost to reach, of the package of either version of the client of Apache. The version 5 accepts
     *                null, to use the one of the request
     * @param request the HttpRequest of the same version
     */
    public static void addLane(Object target, Object request) {
        if (request == null) {
            return;
        }
        String uri = String.valueOf(target != null ? target : call(request, "getUri"));
        String lane = laneOfRequestTo(URI.create(uri).getHost(), URI.create(uri).getPort());
        if (lane != null) {
            call(request, "setHeader", Lane.HEADER, lane);
        }
    }

    private static Object call(Object request, String name, Object... args) {
        return Stream.of(request.getClass().getMethods())
                .filter(method -> name.equals(method.getName()) && method.getParameterCount() == args.length)
                .findFirst()
                // the class of the request might not be public
                .map(method -> ReflectionUtils.invokeMethod(ClassUtils.getInterfaceMethodIfPossible(method, request.getClass()), request, args))
                .orElse(null);
    }

    static class ApacheAdvice {
        @Advice.OnMethodEnter
        static void doExecute(@Advice.Argument(0) Object target, @Advice.Argument(1) Object request) {
            LaneRequests.addLane(target, request);
        }
    }

    // the next ones are executed by classes of the JDK, that only see the bridge

    static class JdkClientAdvice {
        @Advice.OnMethodEnter
        static void build(@Advice.This HttpRequest.Builder request, @Advice.FieldValue("uri") URI uri) {
            String lane = uri == null ? null : LanePoolBridge.laneOfRequestTo(uri.getHost(), uri.getPort());
            if (lane != null) {
                request.setHeader("X-Tzatziki-Lane", lane);
            }
        }
    }

    static class UrlConnectionAdvice {
        @Advice.OnMethodExit
        static void constructor(@Advice.This HttpURLConnection connection, @Advice.Argument(0) URL url) {
            String lane = LanePoolBridge.laneOfRequestTo(url.getHost(), url.getPort());
            if (lane != null) {
                connection.setRequestProperty("X-Tzatziki-Lane", lane);
            }
        }
    }
}
