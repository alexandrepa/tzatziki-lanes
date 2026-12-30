# HTTP mocks

The mocks of `tzatziki-http` are already isolated. For any other library, start one server per lane and declare the port that the
application calls:

```java
public class Mocks {

    private static final LaneLocal<WireMockServer> SERVERS = new LaneLocal<>(() -> {
        WireMockServer server = new WireMockServer(LaneServers.listeningPort(4554));
        server.start();
        return server;
    });

    static {
        // the application is still configured with http://localhost:4554
        LaneServers.route(4554, () -> SERVERS.get().port());
    }

    public static WireMockServer server() {
        return SERVERS.get();
    }
}
```

- The calls to this port go to the server of the lane, and the configuration of the application doesn't change. `listeningPort` gives
  a free port to each lane, or this port when the scenarios run one by one.
- Replace every use of the previous server, or of the static methods of WireMock (`stubFor`, `verify`, `reset`), by the one of the
  lane: `Mocks.server().stubFor(...)`. If the static methods are everywhere, call
  `WireMock.configureFor("localhost", Mocks.server().port())` in the first `@Before`: this setting belongs to the thread.
- If the project uses a random port, choose a fixed one, or call `LaneServers.route` once the port is known.
- With `@WireMockTest`, `@AutoConfigureWireMock` or `@EnableWireMock`, the server is managed by the library: replace it by the class above.
- The routing works with the clients of Spring, Apache HttpClient 4 and 5, OkHttp, the JDK client and `HttpURLConnection`. For another
  one, make its url come from a bean listed in `tzatziki.parallel.beans`.
- WireMock brings Apache HttpClient 5, that `RestTestClient` then prefers and that keeps the cookies between scenarios. If a project
  that had no WireMock begins to share its sessions, choose the client explicitly: `new JdkClientHttpRequestFactory()`.
- A call to the application made with another client than those has no lane: add the header
  `Lane.HEADER: String.valueOf(Lane.current())`.
