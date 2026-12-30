package com.decathlon.tzatziki.lanes;

import io.cucumber.core.backend.TestCaseState;
import io.cucumber.plugin.event.PickleStepTestStep;
import io.cucumber.plugin.event.TestCase;
import io.cucumber.plugin.event.TestStep;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class SharedResources {

    private static final Map<String, Boolean> SHARED_CLASSES = new ConcurrentHashMap<>();

    /**
     * The steps have to be known before running the first one, since the application might use the resource before them.
     */
    static boolean areUsedBy(TestCaseState scenario) {
        TestCase testCase;
        try {
            // Cucumber doesn't expose the steps to the hooks
            Field field = scenario.getClass().getDeclaredField("testCase");
            field.setAccessible(true);
            testCase = (TestCase) field.get(scenario);
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.warn("couldn't read the steps of the scenario '{}', it will wait for the shared resources", scenario.getName(), e);
            return true;
        }
        // not the hooks, which are executed for every scenario
        return testCase.getTestSteps().stream()
                .filter(PickleStepTestStep.class::isInstance)
                .map(TestStep::getCodeLocation)
                .anyMatch(SharedResources::isShared);
    }

    // the location is the one of a method, such as: com.decathlon.Steps.a_step(java.lang.String)
    private static boolean isShared(String location) {
        int arguments = location == null ? -1 : location.indexOf('(');
        int method = arguments < 0 ? -1 : location.lastIndexOf('.', arguments);
        return method > 0 && SHARED_CLASSES.computeIfAbsent(location.substring(0, method), className -> {
            try {
                SharedResource sharedResource = Class.forName(className, false, Thread.currentThread().getContextClassLoader())
                        .getAnnotation(SharedResource.class);
                return sharedResource != null
                        && (sharedResource.unless().isEmpty() || !Boolean.parseBoolean(Lane.configuration(sharedResource.unless(), "false")));
            } catch (ClassNotFoundException e) {
                return false;
            }
        });
    }
}
