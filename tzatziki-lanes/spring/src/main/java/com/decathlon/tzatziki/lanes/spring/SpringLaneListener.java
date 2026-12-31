package com.decathlon.tzatziki.lanes.spring;

import com.decathlon.tzatziki.lanes.LaneListener;

/**
 * Prepares the application before the scenario uses it in its lane.
 */
public class SpringLaneListener implements LaneListener {

    @Override
    public void scenarioStarting() {
        if (LaneTestExecutionListener.current() != null) {
            // they could otherwise fill again the caches and the database once cleaned
            LaneTasks.awaitPrevious();
        }
    }
}
