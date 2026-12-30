package com.decathlon.tzatziki.steps;

import io.cucumber.java.en.Then;
import io.restassured.RestAssured;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.http.client.ReactorClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The steps of a project that doesn't use the ones of tzatziki-http to call its application.
 */
public class OwnClientSteps {

    // shared by the lanes, with its connections
    private static final RestTemplate APACHE = new RestTemplate(new HttpComponentsClientHttpRequestFactory(HttpClients.createDefault()));
    private static final RestTemplate REACTOR = new RestTemplate(new ReactorClientHttpRequestFactory());
    private static final HttpClient JDK = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int port;

    @Then("^our ([a-z-]+) client gets \"([^\"]*)\" from \"([^\"]*)\"$")
    public void our_client_gets(String client, String expected, String path) throws Exception {
        String url = "http://localhost:" + port + path;
        assertEquals(expected, switch (client) {
            case "rest-assured" -> RestAssured.get(url).asString();
            case "apache" -> APACHE.getForObject(url, String.class);
            case "jdk" -> JDK.send(HttpRequest.newBuilder(URI.create(url)).build(), BodyHandlers.ofString()).body();
            case "url-connection" -> new RestTemplate(new SimpleClientHttpRequestFactory()).getForObject(url, String.class);
            case "reactor" -> REACTOR.getForObject(url, String.class);
            case "web-client" -> WebClient.create(url).get().retrieve().bodyToMono(String.class).toFuture().get();
            default -> new RestTemplate().getForObject(url, String.class);
        });
    }
}
