# Stateful beans that create a filter or a function

**When:** a bean listed in `tzatziki.parallel.beans` is also a factory, called once when the application starts. For example, a filter
factory of Spring Cloud Gateway that keeps a state in its fields: the `GatewayFilter` it returns keeps a reference to the instance that
created it, so all the lanes share the state of that one.

**How:** copy [LaneFactories.java](../assets/factories/LaneFactories.java) in the test sources, adapt its package, and declare it in the
configuration of the tests, with the interface that the method of the factory returns and the names of the beans:

```java
@Bean
static LaneFactories laneFactories() {
    return new LaneFactories(GatewayFilter.class, "requestFilter");
}
```

The beans have to stay listed in `tzatziki.parallel.beans`, and their `@Bean` method, if any, has to return their class and not an interface.

**Check:** several scenarios that change the state of the bean, then go through the filter at the same time.
