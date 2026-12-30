# Build and JVM

## Versions

- Check that the dependency hasn't upgraded Spring, JUnit or Cucumber (`mvn dependency:tree`, `gradle dependencies`). With Maven,
  the BOM of the project wins. With Gradle and no BOM on the test configuration, add the one of the project's Spring Boot version, or
  exclude the groups that change.
- Cucumber 8 needs JUnit 6.1 to run in parallel, even if the project works with an older one when it is serial. Upgrade it for the
  tests, for example with `ext['junit-jupiter.version'] = '6.1.3'` in Gradle or the property `junit-jupiter.version` in Maven when
  Spring Boot manages the versions.
- `byte-buddy-agent` is needed for the threads and the HTTP clients. It comes with Mockito, hence with `spring-boot-starter-test`.
  Byte Buddy has to support the version of Java that runs the tests.

## Where to set the number of lanes

- `src/test/resources/junit-platform.properties`, or a system property of the **test** JVM, which wins: `systemPropertyVariables` of
  Surefire or Failsafe, `systemProperty` in the `test` task of Gradle. `-D` on the command line of Gradle isn't forwarded to it.
- Remove `cucumber.execution.parallel.enabled=false` if the project sets it. The rest of the parallel execution is configured by
  the library.
- With TestNG, use `@DataProvider(parallel = true)`.
- If the build already splits the suite in several processes (forks, sharding), go back to one: the lanes replace them.

## Memory

All the lanes share a JVM. Give it more memory than for a serial execution. If the build has `-XX:TieredStopAtLevel=1`, add
`-XX:ReservedCodeCacheSize=256m`: the default becomes 48 MB, and the JVM then spends its time in full garbage collections. Check
with `jstat -gccause <pid> 1000`: `FGC` should hardly increase.

## A database that limits the gain

When each scenario empties many tables, the disk is often the limit: put the data of the test container in memory, for example
`withTmpFs(Map.of("/var/lib/mysql", "rw"))`.
