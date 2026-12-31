package com.decathlon.tzatziki.steps;

import com.decathlon.tzatziki.kafka.CountService;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.listener.MessageListenerContainer;

import java.time.Duration;

import static org.awaitility.Awaitility.await;

@RequiredArgsConstructor
public class ListenerSteps {

    private final KafkaListenerEndpointRegistry listeners;
    private final CountService countService;

    @When("the {word} listener is {word}")
    public void the_listener_is(String id, String action) {
        MessageListenerContainer listener = listeners.getListenerContainer(id);
        switch (action) {
            case "started" -> listener.start();
            case "stopped" -> listener.stop();
            case "paused" -> listener.pause();
            case "resumed" -> listener.resume();
            default -> throw new IllegalArgumentException(action);
        }
    }

    @Then("the application stays at {int} message(s) received on the {word} topic")
    public void the_application_stays_at(int count, String topic) {
        await().until(() -> countService.messageCountsPerTopic().getOrDefault(topic, 0) == count);
        await().during(Duration.ofMillis(700)).until(() -> countService.messageCountsPerTopic().getOrDefault(topic, 0) == count);
    }
}
