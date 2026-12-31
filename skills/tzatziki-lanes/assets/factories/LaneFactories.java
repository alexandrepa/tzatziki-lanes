package lanes.factories;

import com.decathlon.tzatziki.lanes.Lane;
import com.decathlon.tzatziki.lanes.LaneLocal;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.scope.ScopedProxyUtils;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * A bean listed in tzatziki.parallel.beans can also be a factory, called only once when the application starts: the filter it
 * returns keeps a reference to the instance that created it, whatever the lane it is executed in.
 * What such a call returns therefore delegates to the one created by the instance of the current lane.
 */
public class LaneFactories implements BeanFactoryPostProcessor {

    private final Class<?> createdType;
    private final String[] factories;

    /**
     * @param createdType the interface returned by the factories, such as GatewayFilter
     * @param factories   the names of their beans, also listed in tzatziki.parallel.beans
     */
    public LaneFactories(Class<?> createdType, String... factories) {
        this.createdType = createdType;
        this.factories = factories;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        if (Lane.isParallel()) {
            for (String factory : factories) {
                String instances = ScopedProxyUtils.getTargetBeanName(factory);
                ((Advised) beanFactory.getBean(factory)).addAdvice((MethodInterceptor) invocation -> perLane(invocation, beanFactory, instances));
            }
        }
    }

    private Object perLane(MethodInvocation invocation, ConfigurableListableBeanFactory beanFactory, String instances) throws Throwable {
        Object created = invocation.proceed();
        Method method = invocation.getMethod();
        if (created == null || Lane.isBound() || method.getReturnType() != createdType) {
            return created;
        }
        Object[] arguments = invocation.getArguments().clone();
        LaneLocal<Object> ofTheLanes = new LaneLocal<>(() -> create(beanFactory.getBean(instances), method, arguments));
        // all the interfaces, such as the Ordered of a filter
        return Proxy.newProxyInstance(beanFactory.getBeanClassLoader(), ClassUtils.getAllInterfaces(created), (proxy, called, args) -> {
            if (ReflectionUtils.isEqualsMethod(called)) {
                return proxy == args[0];
            }
            boolean ofObject = called.getDeclaringClass() == Object.class;
            return AopUtils.invokeJoinpointUsingReflection(Lane.isBound() && !ofObject ? ofTheLanes.get() : created, called, args);
        });
    }

    private static Object create(Object factory, Method method, Object[] arguments) {
        try {
            return AopUtils.invokeJoinpointUsingReflection(factory, method, arguments);
        } catch (Throwable e) {
            throw new IllegalStateException("couldn't call " + method + " for this lane", e);
        }
    }
}
