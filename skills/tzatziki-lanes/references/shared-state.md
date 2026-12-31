# State shared by the scenarios

## Static fields

Search the test sources for `static` fields that aren't constants, collections included. Replace them by a `LaneLocal`:

```java
private static final LaneLocal<String> TOKEN = new LaneLocal<>(() -> null);
```

`TOKEN.get()` and `TOKEN.set(...)` then use the value of the lane, or a single one when the scenarios run one by one. Reset it in a
`@Before`, as the previous scenario of the lane has left its value.

## Beans

- A test bean that holds the state of a scenario (last response, active user, context): annotate it with `@ScenarioScope`. It is then
  created again for each scenario.
- A bean of the application, or a fake adapter, that keeps something in its fields (in-memory repository, cache, registry, `Clock` that
  the steps change): list its name in `junit-platform.properties`. Each lane then has its own instance:
  ```properties
  tzatziki.parallel.beans=fakePriceAdapter,testClock
  ```

About these beans:

- The class can't be final, and what is injected is a proxy whose fields are empty: call its methods, or use
  `AopTestUtils.getTargetObject(bean)`.
- They keep their state from one scenario to the next: reset them in a `@Before`.
- Don't list a bean with `@Scheduled` methods.
- If the bean creates a filter or a function when the application starts, see also [factories.md](factories.md).
- A name that doesn't exist is only logged as a warning: check the log of the startup.

To find them, look at each `@Component`, `@Service`, `@Bean` and test double for fields that aren't final, or that are collections, maps or
atomics.

## Data left by another scenario

The next scenario of a file may run in another lane. Each scenario has to create its own data, and the data has to be cleaned **before**
each one: a scenario that fails doesn't clean anything. Run a suspicious scenario alone to check it.

Sequences and generated ids differ from a serial run: don't assert a hard-coded generated id.

## Files and directories

Use a directory per lane: `Path.of("target", "lane-" + Lane.current())`, or a temporary one held by a `LaneLocal`. If the application
writes in a directory of its configuration, see [other-resources.md](other-resources.md).

## Metrics

They are shared: assert how much a counter has increased only in an `@isolated` scenario.
