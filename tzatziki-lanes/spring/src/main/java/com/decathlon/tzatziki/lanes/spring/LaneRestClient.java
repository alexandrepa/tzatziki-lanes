package com.decathlon.tzatziki.lanes.spring;

import com.decathlon.tzatziki.lanes.LaneServers;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.support.HttpRequestWrapper;
import org.springframework.web.client.RestClient;

import java.net.URI;

/**
 * Sends to the mocks of the lane the requests of the RestClients configured with the url of the mocks. Unlike what is done
 * for the RestTemplate and the WebClient, the other urls are left untouched, as they are when running serially.
 */
final class LaneRestClient {

    private static final ClientHttpRequestInterceptor TO_THE_LANE = (request, body, execution) ->
            execution.execute(new HttpRequestWrapper(request) {
                @Override
                public URI getURI() {
                    return LaneServers.routed(request.getURI());
                }
            }, body);

    private LaneRestClient() {
    }

    static Object routed(Object bean) {
        // by name, to leave the mocks alone
        return switch (bean.getClass().getName()) {
            case "org.springframework.web.client.DefaultRestClient" -> ((RestClient) bean).mutate().requestInterceptor(TO_THE_LANE).build();
            case "org.springframework.web.client.DefaultRestClientBuilder" -> ((RestClient.Builder) bean).requestInterceptor(TO_THE_LANE);
            default -> bean;
        };
    }

}
