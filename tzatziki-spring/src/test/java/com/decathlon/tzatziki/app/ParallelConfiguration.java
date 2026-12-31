package com.decathlon.tzatziki.app;

import com.decathlon.tzatziki.steps.HttpSteps;
import com.decathlon.tzatziki.utils.HttpUtils;
import lanes.factories.LaneFactories;
import lombok.RequiredArgsConstructor;
import org.mockito.Mockito;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.springframework.util.Assert;
import org.springframework.core.Ordered;
import org.springframework.aop.support.AopUtils;
import java.nio.charset.StandardCharsets;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.FanoutExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.config.DirectRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.AbstractMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.DirectMessageListenerContainer;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.quartz.QuartzJobBean;
import org.springframework.test.context.bean.override.mockito.MockReset;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Stack;
import java.util.concurrent.CompletableFuture;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;

/**
 * The parts of the application only needed by SpringParallelTest
 */
@Configuration
@EnableScheduling
@EnableRabbit
@ConditionalOnProperty("tzatziki.parallel.lanes")
public class ParallelConfiguration {

    @Bean
    public RestClient restClient() {
        return RestClient.create(HttpUtils.url());
    }

    // not a default candidate, otherwise Spring Boot doesn't create the applicationTaskExecutor
    @Bean(defaultCandidate = false)
    public ExecutorService jdkExecutor() {
        return Executors.newFixedThreadPool(2);
    }

    @Bean(initMethod = "start")
    public GenericContainer<?> valkey() {
        return new GenericContainer<>("valkey/valkey:8.0.6").withExposedPorts(6379);
    }

    @Bean
    public LettuceConnectionFactory redisConnectionFactory(@Qualifier("valkey") GenericContainer<?> valkey) {
        return new LettuceConnectionFactory(valkey.getHost(), valkey.getFirstMappedPort());
    }

    @Bean
    public StringRedisTemplate stringRedisTemplate(RedisConnectionFactory redisConnectionFactory) {
        return new StringRedisTemplate(redisConnectionFactory);
    }

    // like what a library would do: its connection factory is not a bean
    @Bean
    public UnmanagedRedis unmanagedRedis(@Qualifier("valkey") GenericContainer<?> valkey) {
        LettuceConnectionFactory connectionFactory = new LettuceConnectionFactory(valkey.getHost(), valkey.getFirstMappedPort());
        connectionFactory.afterPropertiesSet();
        connectionFactory.start();
        return new UnmanagedRedis(new StringRedisTemplate(connectionFactory));
    }

    public record UnmanagedRedis(StringRedisTemplate template) {
    }

    @Bean(initMethod = "start")
    public GenericContainer<?> rabbit() {
        return new GenericContainer<>("rabbitmq:4-alpine").withExposedPorts(5672).waitingFor(Wait.forLogMessage(".*Server startup complete.*", 1));
    }

    @Bean
    public CachingConnectionFactory rabbitConnectionFactory(@Qualifier("rabbit") GenericContainer<?> rabbit) {
        return new CachingConnectionFactory(rabbit.getHost(), rabbit.getFirstMappedPort());
    }

    @Bean
    public RabbitAdmin rabbitAdmin(CachingConnectionFactory rabbitConnectionFactory) {
        return new RabbitAdmin(rabbitConnectionFactory);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(CachingConnectionFactory rabbitConnectionFactory) {
        return new RabbitTemplate(rabbitConnectionFactory);
    }

    @Bean
    public SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(CachingConnectionFactory rabbitConnectionFactory) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(rabbitConnectionFactory);
        factory.setDefaultRequeueRejected(false);
        return factory;
    }

    @Bean
    public DirectRabbitListenerContainerFactory directRabbitListenerContainerFactory(CachingConnectionFactory rabbitConnectionFactory) {
        DirectRabbitListenerContainerFactory factory = new DirectRabbitListenerContainerFactory();
        factory.setConnectionFactory(rabbitConnectionFactory);
        return factory;
    }

    @Bean
    public Declarables visitorQueues() {
        TopicExchange visitors = new TopicExchange("visitors");
        Queue simple = new Queue("visitors.simple");
        Queue direct = new Queue("visitors.direct");
        Queue rejected = QueueBuilder.durable("visitors.rejected").deadLetterExchange("visitors.dead").build();
        Queue dead = new Queue("visitors.dead");
        FanoutExchange deadLetters = new FanoutExchange("visitors.dead");
        return new Declarables(visitors, deadLetters, simple, direct, rejected, dead,
                BindingBuilder.bind(simple).to(visitors).with("simple"),
                BindingBuilder.bind(direct).to(visitors).with("direct"),
                BindingBuilder.bind(rejected).to(visitors).with("rejected"),
                BindingBuilder.bind(dead).to(deadLetters));
    }

    @Bean
    public VisitorListener visitorListener(Visitor visitor) {
        return new VisitorListener(visitor);
    }

    @RequiredArgsConstructor
    public static class VisitorListener {
        private final Visitor visitor;

        @RabbitListener(queues = {"visitors.simple", "visitors.dead"})
        public void simple(Message message) {
            receive(message);
        }

        @RabbitListener(queues = "visitors.direct", containerFactory = "directRabbitListenerContainerFactory")
        public void direct(Message message) {
            receive(message);
        }

        @RabbitListener(queues = "visitors.rejected", concurrency = "1-2")
        public void reject(Message message) {
            throw new AmqpRejectAndDontRequeueException("to the dead letters");
        }

        private void receive(Message message) {
            String exchange = message.getMessageProperties().getReceivedExchange();
            Assert.isTrue(List.of("", "visitors", "visitors.dead").contains(exchange), () -> "the application should not see the lane in " + exchange);
            visitor.setName(new String(message.getBody(), StandardCharsets.UTF_8));
        }
    }

    // a class of the JDK
    @Bean
    public Stack<String> visits() {
        return new Stack<>();
    }

    @Bean
    public Clock notebookClock() {
        return new ManualClock();
    }

    @Bean
    public Notebook notebook() {
        return new MemoryNotebook();
    }

    @Bean
    public Visitor visitor() {
        return new Visitor();
    }

    // created once, when the application starts, such as the filters of the routes of a gateway
    @Bean
    public NameReader nameReader(Visitor visitor) {
        return visitor.reader("name: ");
    }

    @Bean
    public static LaneFactories nameReaders() {
        return new LaneFactories(NameReader.class, "visitor");
    }

    public interface NameReader {
        String read();
    }

    @Bean
    public static BeanPostProcessor visitorPostProcessor() {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (bean instanceof Visitor && AopUtils.isAopProxy(bean)) {
                    throw new IllegalStateException("the fields of this proxy are empty");
                }
                return bean;
            }
        };
    }

    @Bean
    public JobDetail greetingJob() {
        return JobBuilder.newJob(GreetingJob.class).withIdentity("greeting").storeDurably().build();
    }

    @Bean
    public Trigger greetingTrigger(JobDetail greetingJob) {
        return TriggerBuilder.newTrigger().forJob(greetingJob)
                .withSchedule(SimpleScheduleBuilder.simpleSchedule().withIntervalInMilliseconds(50).repeatForever())
                .build();
    }

    @RequiredArgsConstructor
    public static class GreetingJob extends QuartzJobBean {

        private final ParallelController controller;

        @Override
        protected void executeInternal(JobExecutionContext context) {
            controller.refresh("quartz");
        }
    }

    // what @MockitoSpyBean does, without restarting the application for the other tests
    @Bean
    public Greeter spiedGreeter() {
        return Mockito.spy(new Greeter());
    }

    @Bean
    public Greeter mockedGreeter() {
        return Mockito.mock(Greeter.class);
    }

    // reset by Spring between two scenarios, like the ones declared with @MockitoBean
    @Bean
    public Greeter resetGreeter() {
        return Mockito.mock(Greeter.class, MockReset.before());
    }

    @Bean
    public Greeter stubbedGreeter() {
        Greeter greeter = Mockito.mock(Greeter.class);
        Mockito.when(greeter.greet("Vader")).thenReturn("stubbed at startup");
        return greeter;
    }

    public static class Greeter {
        public String greet(String name) {
            return "Hello " + name;
        }
    }

    public static class ManualClock extends Clock {
        private Instant now = Instant.EPOCH;

        public void set(Instant now) {
            this.now = now;
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    public interface Notebook {
        void write(String line);
    }

    public static class MemoryNotebook implements Notebook {
        private final List<String> lines = new java.util.ArrayList<>();

        @Override
        public void write(String line) {
            lines.add(line);
        }

        public List<String> lines() {
            return lines;
        }

        public void clear() {
            lines.clear();
        }
    }

    public static class Visitor {
        private String name;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public NameReader reader(String prefix) {
            class OrderedReader implements NameReader, Ordered {
                @Override
                public String read() {
                    return prefix + name;
                }

                @Override
                public int getOrder() {
                    return 3;
                }
            }
            return new OrderedReader();
        }
    }

    @RestController
    @ConditionalOnProperty("tzatziki.parallel.lanes")
    public static class ParallelController {

        private static final String BACKEND = "http://backend/greeting";
        private static final HttpClient JDK_CLIENT = HttpClient.newHttpClient();
        private static final HttpComponentsClientHttpRequestFactory APACHE_CLIENT = new HttpComponentsClientHttpRequestFactory();
        private static final Map<String, ExecutorService> PRIVATE_POOLS = Map.of(
                "fixed", Executors.newFixedThreadPool(2),
                "fork-join", new ForkJoinPool(2));

        @Autowired
        private RestClient restClient;
        @Autowired
        private RestTemplate restTemplate;
        @Autowired
        @Qualifier("webClient")
        private WebClient webClient;
        @Autowired
        @Qualifier("jdkExecutor")
        private ExecutorService jdkExecutor;
        @Autowired
        private CacheManager cacheManager;
        @Autowired
        private StringRedisTemplate redisTemplate;
        @Autowired
        private UnmanagedRedis unmanagedRedis;
        @Autowired
        private RabbitTemplate rabbitTemplate;
        @Autowired
        private RabbitAdmin rabbitAdmin;
        @Autowired
        private Visitor visitor;
        @Autowired
        private NameReader nameReader;
        @Autowired
        private Stack<String> visits;
        @Autowired
        private Map<String, Greeter> greeters;
        @Autowired
        private Scheduler scheduler;

        @Autowired
        private WebServerApplicationContext applicationContext;

        @GetMapping("/parallel/server")
        public String server() {
            return applicationContext.getWebServer().getClass().getSimpleName();
        }

        @GetMapping("/parallel/rest-client")
        public String restClient() {
            return restClient.get().uri("/greeting").retrieve().body(String.class);
        }

        // like what a library would do, i.e. Spring Security to fetch the keys of the JWTs
        @GetMapping("/parallel/unmanaged/{client}")
        public String unmanagedClient(@PathVariable String client) throws Exception {
            String url = "http://localhost:" + HttpSteps.localPort + "/greeting";
            return switch (client) {
                case "jdk" -> JDK_CLIENT.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofString()).body();
                case "apache" -> new RestTemplate(APACHE_CLIENT).getForObject(url, String.class);
                case "reactor" -> WebClient.create(url).get().retrieve().bodyToMono(String.class).toFuture().get();
                default -> new RestTemplate().getForObject(url, String.class);
            };
        }

        @GetMapping("/parallel/executor-service")
        public String executorService() throws Exception {
            return jdkExecutor.submit(() -> restTemplate.getForObject(BACKEND, String.class)).get();
        }

        @GetMapping("/parallel/private-pool/{pool}")
        public String privatePool(@PathVariable String pool) {
            return CompletableFuture.supplyAsync(() -> restTemplate.getForObject(BACKEND, String.class), PRIVATE_POOLS.get(pool)).join();
        }

        @PutMapping("/parallel/state/{store}")
        public void write(@PathVariable String store, @RequestBody String name) {
            if ("redis".equals(store)) {
                redisTemplate.opsForValue().set("name", name);
            } else if ("unmanaged-redis".equals(store)) {
                unmanagedRedis.template().opsForValue().set("unmanaged-name", name);
            } else if ("stack".equals(store)) {
                visits.push(name);
            } else {
                visitor.setName(name);
            }
        }

        // like what an application started by a scenario would do
        @PutMapping("/parallel/listeners/{type}/{greeting}")
        public Mono<Void> listen(@PathVariable String type, @PathVariable String greeting, @RequestBody String name) {
            // it blocks: with WebFlux, it would hold back the requests of the other scenarios
            return Mono.<Void>fromCallable(() -> {
                startAListener(type, greeting, name);
                return null;
            }).subscribeOn(Schedulers.boundedElastic());
        }

        private void startAListener(String type, String greeting, String name) throws InterruptedException {
            rabbitAdmin.declareQueue(new Queue("late"));
            AbstractMessageListenerContainer container = "direct".equals(type)
                    ? new DirectMessageListenerContainer(rabbitTemplate.getConnectionFactory())
                    : new SimpleMessageListenerContainer(rabbitTemplate.getConnectionFactory());
            container.setQueueNames("late");
            // several messages, since a listener of another scenario would only take some of them
            Set<String> received = ConcurrentHashMap.newKeySet();
            CountDownLatch remaining = new CountDownLatch(50);
            container.setMessageListener(message -> {
                received.add(greeting + " " + new String(message.getBody(), StandardCharsets.UTF_8));
                remaining.countDown();
            });
            container.start();
            try {
                for (long i = remaining.getCount(); i > 0; i--) {
                    rabbitTemplate.convertAndSend("late", name);
                    Thread.sleep(10);
                }
                Assert.isTrue(remaining.await(5, TimeUnit.SECONDS), "messages are missing");
                visitor.setName(String.join(", ", received));
            } finally {
                container.stop();
            }
        }

        @PutMapping("/parallel/messages/{routingKey}")
        public void send(@PathVariable String routingKey, @RequestBody String name) {
            if ("queue".equals(routingKey)) {
                rabbitTemplate.convertAndSend("visitors.simple", name);
            } else {
                rabbitTemplate.convertAndSend("visitors", routingKey, name);
            }
        }

        @GetMapping("/parallel/state/{store}")
        public String read(@PathVariable String store) {
            return switch (store) {
                case "redis" -> redisTemplate.opsForValue().get("name");
                case "unmanaged-redis" -> unmanagedRedis.template().opsForValue().get("unmanaged-name");
                case "stack" -> visits.peek();
                case "bean-and-its-reader" -> {
                    Assert.isTrue(((Ordered) nameReader).getOrder() == 3, "the other interfaces are kept");
                    yield nameReader.read().substring("name: ".length());
                }
                default -> visitor.getName();
            };
        }

        @GetMapping("/parallel/greeter/{greeter}/{name}")
        public String greet(@PathVariable String greeter, @PathVariable String name) {
            return greeters.get(greeter).greet(name);
        }

        @GetMapping("/parallel/reactor")
        public Mono<String> reactor() {
            return remoteGreeting()
                    .delayElement(Duration.ofMillis(10))
                    .flatMap(first -> remoteGreeting().filter(first::equals));
        }

        private Mono<String> remoteGreeting() {
            return webClient.get().uri(BACKEND).retrieve().bodyToMono(String.class);
        }

        @PutMapping("/parallel/quartz/pause")
        public void pauseQuartz() throws SchedulerException {
            scheduler.standby();
        }

        @GetMapping("/parallel/periodically/{cacheName}")
        public String periodically(@PathVariable String cacheName) {
            Cache cache = cacheManager.getCache(cacheName);
            String greeting = cache.get("greeting", String.class);
            if (greeting == null) {
                cache.put("requested", true);
            }
            return greeting;
        }

        // only calls the backend when the scenario asked for it, since most of them don't mock it
        @Scheduled(fixedDelay = 50)
        public void refresh() {
            refresh("scheduled");
        }

        void refresh(String cacheName) {
            Cache cache = cacheManager.getCache(cacheName);
            // it might have been requested again while being refreshed: calling the backend would then disturb the next scenario
            if (cache.get("greeting") == null && cache.evictIfPresent("requested")) {
                cache.put("greeting", restTemplate.getForObject(BACKEND, String.class));
            }
        }
    }
}
