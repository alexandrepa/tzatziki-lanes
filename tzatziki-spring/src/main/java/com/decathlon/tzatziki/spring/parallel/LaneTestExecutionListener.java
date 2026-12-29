package com.decathlon.tzatziki.spring.parallel;

import com.decathlon.tzatziki.utils.Lane;
import org.springframework.core.Ordered;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.TestExecutionListener;

/**
 * Cucumber destroys the beans of a scenario after its last hook: their {@code @PreDestroy} methods, that typically clean the
 * database, still have to be executed in its lane. For Cucumber, each scenario is a test class.
 */
public class LaneTestExecutionListener implements TestExecutionListener, Ordered {

    @Override
    public void beforeTestClass(TestContext testContext) {
        if (LaneContextCustomizerFactory.concerns(testContext.getTestClass())) {
            Lane.keepAfterHooks();
        }
    }

    @Override
    public void afterTestClass(TestContext testContext) {
        if (LaneContextCustomizerFactory.concerns(testContext.getTestClass())) {
            Lane.release();
        }
    }

    // the first one before the scenario is the last one after it
    @Override
    public int getOrder() {
        return HIGHEST_PRECEDENCE;
    }
}
