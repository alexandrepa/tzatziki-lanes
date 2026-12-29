package com.decathlon.tzatziki.steps;

import com.decathlon.tzatziki.app.ParallelConfiguration.ManualClock;
import com.decathlon.tzatziki.app.ParallelConfiguration.MemoryNotebook;
import com.decathlon.tzatziki.app.ParallelConfiguration.Notebook;
import io.cucumber.java.en.Then;
import lombok.RequiredArgsConstructor;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The bean is declared as a Notebook but, as with any other bean, it can be injected with its own class.
 */
@RequiredArgsConstructor
public class NotebookSteps {

    private final Notebook notebook;
    private final MemoryNotebook memory;
    private final Clock clock;
    private final ManualClock manualClock;

    @Then("the notebook only contains {string} once written")
    public void the_notebook_only_contains(String line) throws InterruptedException {
        memory.clear();
        notebook.write(line);
        Thread.sleep(50);
        assertThat(memory.lines()).containsExactly(line);
    }

    @Then("the clock gives the instant {string} once set")
    public void the_clock_gives(String instant) throws InterruptedException {
        manualClock.set(Instant.parse(instant));
        Thread.sleep(50);
        assertThat(clock.instant()).isEqualTo(instant);
    }
}
