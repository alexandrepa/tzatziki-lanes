package com.decathlon.tzatziki.lanes;

/**
 * Called when the scenarios run in parallel, by declaring the implementation in
 * {@code META-INF/services/com.decathlon.tzatziki.lanes.LaneListener}.
 */
public interface LaneListener {

    /**
     * Called from the thread of the scenario, that has just been given its lane, before any other hook.
     */
    void scenarioStarting();
}
