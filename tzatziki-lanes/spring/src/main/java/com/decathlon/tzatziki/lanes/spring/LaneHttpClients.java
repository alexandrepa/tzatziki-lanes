package com.decathlon.tzatziki.lanes.spring;

import com.decathlon.tzatziki.lanes.Lane;
import com.decathlon.tzatziki.lanes.LaneProxySelector;
import com.decathlon.tzatziki.lanes.LaneServers;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.SneakyThrows;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.implementation.bytecode.assign.Assigner;
import net.bytebuddy.matcher.ElementMatchers;
import org.springframework.http.HttpMessage;
import org.springframework.http.client.reactive.ClientHttpRequest;

import java.net.InetAddress;
import java.net.URI;
import java.util.OptionalInt;
import java.util.function.Function;

/**
 * Does what {@link LaneProxySelector} does, for the clients that ignore the default proxy selector: the HttpClient of
 * Apache (4 and 5), which is the default one of Spring since WireMock brings it, and Reactor Netty when used by Spring.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LaneHttpClients {

    private static boolean installed = false;

    static synchronized void install() {
        if (installed) {
            return;
        }
        new AgentBuilder.Default()
                .disableClassFormatChanges()
                .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
                .with(AgentBuilder.RedefinitionStrategy.Listener.ErrorEscalating.FAIL_FAST)
                .type(ElementMatchers.namedOneOf(
                        "org.apache.hc.client5.http.impl.routing.DefaultRoutePlanner",
                        "org.apache.http.impl.conn.DefaultRoutePlanner"))
                .transform((builder, type, classLoader, module, domain) -> builder.visit(Advice.to(ApacheAdvice.class)
                        .on(ElementMatchers.named("determineProxy"))))
                .type(ElementMatchers.named("org.springframework.http.client.reactive.ReactorClientHttpConnector"))
                .transform((builder, type, classLoader, module, domain) -> builder.visit(Advice.to(WebClientAdvice.class)
                        .on(ElementMatchers.named("connect").and(ElementMatchers.takesArgument(1, URI.class)))))
                .type(ElementMatchers.named("org.springframework.http.client.ReactorClientHttpRequestFactory"))
                .transform((builder, type, classLoader, module, domain) -> builder.visit(Advice.to(RestClientAdvice.class)
                        .on(ElementMatchers.named("createRequest").and(ElementMatchers.takesArgument(0, URI.class)))))
                .installOn(ByteBuddyAgent.install());
        installed = true;
    }

    /**
     * @param target the HttpHost to reach, of the package of either version of the client of Apache
     * @return the HttpHost of the mocks of the lane, null if the request can be sent directly
     */
    @SneakyThrows
    public static Object proxyOf(Object target) {
        OptionalInt port = LaneServers.portFor(URI.create(target.toString()));
        return port.isEmpty() ? null : target.getClass().getConstructor(String.class, int.class)
                .newInstance(InetAddress.getLoopbackAddress().getHostName(), port.getAsInt());
    }

    /**
     * As {@link LaneRequests} does for the other clients. It is the default one of the WebTestClient.
     */
    public static Function<Object, Object> withLane(URI uri, Function<Object, Object> callback) {
        String lane = LaneRequests.laneOfRequestTo(uri.getHost(), uri.getPort());
        return lane == null ? callback : request -> {
            ((ClientHttpRequest) request).getHeaders().set(Lane.HEADER, lane);
            return callback.apply(request);
        };
    }

    /**
     * @param request the blocking request of Spring, null if it could not be created
     */
    public static void addLane(URI uri, Object request) {
        String lane = request == null ? null : LaneRequests.laneOfRequestTo(uri.getHost(), uri.getPort());
        if (lane != null) {
            ((HttpMessage) request).getHeaders().set(Lane.HEADER, lane);
        }
    }

    static class ApacheAdvice {
        @Advice.OnMethodExit
        static void determineProxy(@Advice.Argument(0) Object target,
                                   @Advice.Return(readOnly = false, typing = Assigner.Typing.DYNAMIC) Object proxy) {
            if (proxy == null) {
                proxy = LaneHttpClients.proxyOf(target);
            }
        }
    }

    static class WebClientAdvice {
        @Advice.OnMethodEnter
        static void connect(@Advice.Argument(value = 1, readOnly = false) URI uri,
                            @Advice.Argument(value = 2, readOnly = false) Function<Object, Object> callback) {
            uri = LaneServers.routed(uri);
            callback = LaneHttpClients.withLane(uri, callback);
        }
    }

    static class RestClientAdvice {
        @Advice.OnMethodEnter
        static void createRequest(@Advice.Argument(value = 0, readOnly = false) URI uri) {
            uri = LaneServers.routed(uri);
        }

        @Advice.OnMethodExit
        static void createRequest(@Advice.Argument(0) URI uri, @Advice.Return Object request) {
            LaneHttpClients.addLane(uri, request);
        }
    }
}
