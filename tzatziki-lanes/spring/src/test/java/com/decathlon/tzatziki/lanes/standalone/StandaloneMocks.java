package com.decathlon.tzatziki.lanes.standalone;

import com.decathlon.tzatziki.lanes.LaneLocal;
import com.decathlon.tzatziki.lanes.LaneServers;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/**
 * The mock server of the project, that doesn't use the one of Tzatziki.
 */
final class StandaloneMocks {

    /**
     * the port configured in the application, on which nothing is listening
     */
    static final int PORT = 9;

    private static final LaneLocal<StandaloneMocks> OF_THE_LANE = new LaneLocal<>(StandaloneMocks::new);

    static {
        LaneServers.route(PORT, () -> ofTheLane().server.getAddress().getPort());
    }

    private final HttpServer server;
    private volatile String response;

    private StandaloneMocks() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), LaneServers.listeningPort(PORT)), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/greeting", exchange -> {
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    static StandaloneMocks ofTheLane() {
        return OF_THE_LANE.get();
    }

    void willAnswer(String response) {
        this.response = response;
    }
}
