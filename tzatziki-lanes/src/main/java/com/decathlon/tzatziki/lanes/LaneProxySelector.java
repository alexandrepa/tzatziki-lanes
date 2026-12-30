package com.decathlon.tzatziki.lanes;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.util.List;
import java.util.OptionalInt;

/**
 * Sends to the mocks of the lane the requests made to a port of {@link LaneServers} by the http clients that we cannot customize,
 * typically those that a library instantiates by itself. It is effective for the clients that honor the default
 * {@link ProxySelector} from the calling thread: HttpURLConnection, the HttpClient of the JDK, OkHttp...
 * tzatziki-lanes-spring takes care of Apache HttpClient and of Reactor Netty, which don't by default.
 */
public final class LaneProxySelector extends ProxySelector {

    private final ProxySelector delegate;

    private LaneProxySelector(ProxySelector delegate) {
        this.delegate = delegate;
    }

    public static void install() {
        ProxySelector current = ProxySelector.getDefault();
        if (!(current instanceof LaneProxySelector)) {
            ProxySelector.setDefault(new LaneProxySelector(current));
        }
    }

    @Override
    public List<Proxy> select(URI uri) {
        OptionalInt port = LaneServers.portFor(uri);
        if (port.isPresent()) {
            // the mock server of the lane accepts the absolute urls sent to a proxy, and matches them on their path
            return List.of(new Proxy(Proxy.Type.HTTP, new InetSocketAddress(InetAddress.getLoopbackAddress(), port.getAsInt())));
        }
        return delegate == null ? List.of(Proxy.NO_PROXY) : delegate.select(uri);
    }

    @Override
    public void connectFailed(URI uri, SocketAddress address, IOException failure) {
        if (delegate != null) {
            delegate.connectFailed(uri, address, failure);
        }
    }
}
