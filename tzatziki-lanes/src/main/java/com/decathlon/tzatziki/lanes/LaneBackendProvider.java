package com.decathlon.tzatziki.lanes;

import io.cucumber.core.backend.Backend;
import io.cucumber.core.backend.BackendProviderService;
import io.cucumber.core.backend.Container;
import io.cucumber.core.backend.Glue;
import io.cucumber.core.backend.HookDefinition;
import io.cucumber.core.backend.Lookup;
import io.cucumber.core.backend.Snippet;
import io.cucumber.core.backend.TestCaseState;

import java.net.URI;
import java.util.List;
import java.util.ServiceLoader;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Runs each scenario in a {@link Lane}. Cucumber finds this backend on the classpath: the hooks are added even if the glue of
 * the project contains nothing of Tzatziki.
 */
public class LaneBackendProvider implements BackendProviderService {

    @Override
    public Backend create(Lookup lookup, Container container, Supplier<ClassLoader> classLoader) {
        return new LaneBackend(classLoader);
    }

    private record LaneBackend(Supplier<ClassLoader> classLoader) implements Backend {

        // the other method, that calls this one, doesn't exist in Cucumber 7
        @Override
        @SuppressWarnings({"deprecation", "RedundantSuppression"})
        public void loadGlue(Glue glue, List<URI> gluePaths) {
            if (!Lane.isParallel()) {
                return;
            }
            List<LaneListener> listeners = ServiceLoader.load(LaneListener.class, classLoader.get()).stream()
                    .map(ServiceLoader.Provider::get)
                    .toList();
            glue.addBeforeHook(new LaneHook("Acquire Tzatziki lane", scenario -> {
                Lane.acquire(scenario.getSourceTagNames().contains(Lane.ISOLATED_TAG));
                if (SharedResources.areUsedBy(scenario)) {
                    Lane.lockSharedResources();
                }
                listeners.forEach(LaneListener::scenarioStarting);
            }));
            glue.addAfterHook(new LaneHook("Release Tzatziki lane", scenario -> Lane.releaseAfterHooks()));
        }

        // abstract in Cucumber 7

        @Override
        public void buildWorld() {
            // the lane is acquired by a hook, which knows the scenario
        }

        @Override
        public void disposeWorld() {
            // see buildWorld
        }

        @Override
        public Snippet getSnippet() {
            return null;
        }
    }

    private record LaneHook(String location, Consumer<TestCaseState> action) implements HookDefinition {

        @Override
        public void execute(TestCaseState state) {
            action.accept(state);
        }

        @Override
        public String getTagExpression() {
            return "";
        }

        // the lane has to be acquired before and released after any other hook
        @Override
        public int getOrder() {
            return Integer.MIN_VALUE;
        }

        @Override
        public boolean isDefinedAt(StackTraceElement stackTraceElement) {
            return LaneBackendProvider.class.getName().equals(stackTraceElement.getClassName());
        }

        @Override
        public String getLocation() {
            return location;
        }
    }
}
