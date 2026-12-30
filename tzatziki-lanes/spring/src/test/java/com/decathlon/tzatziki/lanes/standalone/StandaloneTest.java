package com.decathlon.tzatziki.lanes.standalone;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;

/**
 * A project that only has its own steps: nothing of Tzatziki may be needed in its glue.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("standalone")
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = "com.decathlon.tzatziki.lanes.standalone")
public class StandaloneTest {
}
