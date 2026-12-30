package com.decathlon.tzatziki.steps;

import com.decathlon.tzatziki.lanes.Lane;
import io.cucumber.java.AfterAll;
import io.cucumber.java.en.When;
import jakarta.annotation.PreDestroy;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

public class ScenarioScopeSteps {

    private static final List<Integer> EXPECTED = new CopyOnWriteArrayList<>();
    private static final List<Integer> DESTROYED = new CopyOnWriteArrayList<>();

    private boolean used;

    @When("the beans of the scenario are destroyed in its lane")
    public void the_beans_of_the_scenario_are_destroyed_in_its_lane() {
        used = true;
        EXPECTED.add(Lane.current());
    }

    @PreDestroy
    public void destroy() {
        if (used) {
            DESTROYED.add(Lane.current());
        }
    }

    @AfterAll
    public static void the_lanes_were_the_expected_ones() {
        assertThat(DESTROYED).containsExactlyInAnyOrderElementsOf(EXPECTED);
    }
}
