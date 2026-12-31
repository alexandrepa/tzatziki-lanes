# Quartz with Spring

**Why:** a single scheduler executes the jobs of all the scenarios, and its threads belong to no lane, so their access to the database
is refused.

If the scenarios never rely on a scheduled job, disable the scheduler in the tests with `spring.quartz.auto-startup=false` and stop
here.

## Otherwise: a scheduler per lane

1. Copy [LaneThreadPool.java](../assets/quartz/LaneThreadPool.java) and
   [LaneThreadExecutor.java](../assets/quartz/LaneThreadExecutor.java) in the test sources, and adapt their package.
2. Declare them in the configuration of the tests, with their package:
   ```yaml
   spring:
     quartz:
       properties:
         org.quartz.threadPool.class: lanes.quartz.LaneThreadPool
         org.quartz.threadExecutor.class: lanes.quartz.LaneThreadExecutor
   ```
   A `SchedulerFactoryBean` that isn't the one of Spring Boot gets them with `setQuartzProperties`.
3. List the scheduler in `junit-platform.properties`. `quartzScheduler` is the name of the one of Spring Boot:
   ```properties
   tzatziki.parallel.beans=quartzScheduler
   ```
4. Start it in the steps. The scheduler of a lane is only created when it is first called:
   ```java
   @Autowired
   private Scheduler scheduler;

   @Before
   public void startScheduler() throws SchedulerException {
       scheduler.start();
   }
   ```

Each scheduler only knows the jobs of its lane, and can be paused or cleared without any effect on the others. It isn't cleaned between
two scenarios: delete in the same `@Before` the jobs that the scenarios add.

**Check:** several examples of a scenario outline that wait for the effect of a job at the same time, each reading only its own.
