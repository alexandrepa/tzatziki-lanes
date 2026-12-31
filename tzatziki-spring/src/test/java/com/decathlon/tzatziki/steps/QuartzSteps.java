package com.decathlon.tzatziki.steps;

import io.cucumber.java.Before;
import lombok.RequiredArgsConstructor;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;

@RequiredArgsConstructor
public class QuartzSteps {

    private final Scheduler scheduler;

    @Before
    public void startScheduler() throws SchedulerException {
        // the one of the lane is created by its first call, and the previous scenario might have paused it
        scheduler.start();
    }
}
