package com.decathlon.tzatziki.lanes.spring.mongodb;

import com.mongodb.client.MongoDatabase;

/**
 * Declare a bean of this type in the configuration of your tests to complete the Mongo database of each lane with what
 * isn't copied from the original one, which are its documents and its indexes.
 */
@FunctionalInterface
public interface LaneMongoInitializer {

    /**
     * Called once per lane and per database, just after the copy, the first time that a scenario of this lane uses it.
     *
     * @param lane      from 1 to the number of lanes
     * @param original  the database that the application has used while starting
     * @param ofTheLane the one of the lane
     */
    void initialize(int lane, MongoDatabase original, MongoDatabase ofTheLane);
}
