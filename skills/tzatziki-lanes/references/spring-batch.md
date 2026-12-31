# Spring Batch

**Why:** Spring Batch holds the contexts of the running jobs and steps in static maps, by execution id. Each lane has its own database,
hence executions with the same ids as the other lanes: a job may get the `@StepScope` and `@JobScope` beans of another scenario.

If only a few scenarios launch a job, tag them `@isolated` and stop here.

Otherwise, copy [LaneBatch.java](../assets/spring-batch/LaneBatch.java) in the test sources, adapt its package, and install it in a class
of steps:

```java
@BeforeAll // io.cucumber.java.BeforeAll
public static void isolateSpringBatch() {
    LaneBatch.install();
}
```

A reader or a writer that keeps a state without `@StepScope` has to be listed in `tzatziki.parallel.beans`, see
[shared-state.md](shared-state.md#beans).

`LaneBatch` replaces private fields of Spring Batch. It is tested with the version of Spring Boot that Tzatziki uses: if a field isn't
found in the project's version, look for the maps in the source of its `SynchronizationManagerSupport`.

**Check:** several examples of a scenario outline that launch the same job at the same time with different data.
