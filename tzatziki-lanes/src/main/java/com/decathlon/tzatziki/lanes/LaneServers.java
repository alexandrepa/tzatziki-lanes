package com.decathlon.tzatziki.lanes;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.net.URI;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;

/**
 * The mock servers that exist once per {@link Lane}. The application only knows the port with which it has been configured, and
 * each scenario has its own mocks behind it:
 * <pre>{@code
 * static final LaneLocal<WireMockServer> MOCKS = new LaneLocal<>(() -> started(new WireMockServer(LaneServers.listeningPort(9800))));
 *
 * static {
 *     LaneServers.route(9800, () -> MOCKS.get().port());
 * }
 * }</pre>
 * The server receives the requests of some clients as a proxy would, with an absolute url: WireMock supports it.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class LaneServers {

    private static final Set<String> LOCALHOST = Set.of("localhost", "127.0.0.1");
    private static final Map<Integer, IntSupplier> PORTS = new ConcurrentHashMap<>();

    /**
     * Sends to the server of the lane the http requests that a scenario makes to a port of localhost.
     *
     * @param port          the one configured in the application
     * @param portOfTheLane called from the lane of the scenario
     */
    public static void route(int port, IntSupplier portOfTheLane) {
        PORTS.put(port, portOfTheLane);
        if (Lane.isParallel()) {
            LaneProxySelector.install();
        }
    }

    /**
     * @param port the one configured in the application
     * @return the port on which the server has to listen: any free one when there is a server per lane, otherwise the one of the
     * application, that calls it directly
     */
    public static int listeningPort(int port) {
        return Lane.isParallel() ? 0 : port;
    }

    /**
     * @return the port to call instead of the one of the uri, if it is the one of a server that exists once per lane
     */
    public static OptionalInt portFor(URI uri) {
        if (!Lane.isBound() || !"http".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || !LOCALHOST.contains(uri.getHost())) {
            return OptionalInt.empty();
        }
        IntSupplier portOfTheLane = PORTS.get(uri.getPort());
        return portOfTheLane == null ? OptionalInt.empty() : OptionalInt.of(portOfTheLane.getAsInt());
    }

    /**
     * @return the same uri, on the server of the lane if there is one
     */
    public static URI routed(URI uri) {
        OptionalInt port = portFor(uri);
        return port.isEmpty() ? uri : URI.create(uri.toString().replaceFirst(":" + uri.getPort(), ":" + port.getAsInt()));
    }
}
