package com.decathlon.tzatziki.lanes.spring;

import com.decathlon.tzatziki.lanes.LaneListener;
import org.springframework.test.context.TestContext;

/**
 * Prepares the application before the scenario uses it in its lane.
 */
public class SpringLaneListener implements LaneListener {

    @Override
    public void scenarioStarting() {
        TestContext testContext = LaneTestExecutionListener.current();
        if (testContext == null) {
            return;
        }
        // they could otherwise fill again the caches and the database once cleaned
        LaneTasks.awaitPrevious();
        testContext.getApplicationContext().getBeanProvider(LaneBeans.class).ifAvailable(LaneBeans::startSchedulers);
    }
}
