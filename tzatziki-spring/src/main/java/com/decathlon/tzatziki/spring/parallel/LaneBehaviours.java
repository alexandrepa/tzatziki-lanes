package com.decathlon.tzatziki.spring.parallel;

import com.decathlon.tzatziki.utils.Lane;
import com.decathlon.tzatziki.utils.LaneLocal;
import lombok.RequiredArgsConstructor;
import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * A bean instantiated once per lane can also be a factory, called only once when the application starts: the filter or the
 * function it returns keeps a reference to the instance that created it, whatever the lane it is executed in.
 * What such a call returns therefore delegates to the one created by the instance of the current lane.
 */
@RequiredArgsConstructor
class LaneBehaviours implements MethodInterceptor {

    private final ConfigurableBeanFactory beanFactory;
    private final String targetBeanName;

    @Override
    public Object invoke(MethodInvocation invocation) throws Throwable {
        Object created = invocation.proceed();
        Method method = invocation.getMethod();
        if (created == null || created == invocation.getThis() || Lane.isBound() || !isBehaviour(method.getReturnType())) {
            return created;
        }
        Object[] arguments = invocation.getArguments().clone();
        LaneLocal<Object> ofTheLanes = new LaneLocal<>(() -> invoke(beanFactory.getBean(targetBeanName), method, arguments));
        return Proxy.newProxyInstance(beanFactory.getBeanClassLoader(), interfacesOf(created, method.getReturnType()),
                (proxy, called, args) -> {
                    if (ReflectionUtils.isEqualsMethod(called)) {
                        return proxy == args[0];
                    }
                    boolean ofObject = called.getDeclaringClass() == Object.class;
                    return AopUtils.invokeJoinpointUsingReflection(Lane.isBound() && !ofObject ? ofTheLanes.get() : created, called, args);
                });
    }

    private static Object invoke(Object target, Method method, Object[] arguments) {
        try {
            return AopUtils.invokeJoinpointUsingReflection(target, method, arguments);
        } catch (Throwable e) {
            ReflectionUtils.rethrowRuntimeException(e);
            return null;
        }
    }

    /**
     * An interface with a single method to implement, annotated with FunctionalInterface or not: anything else, such as a
     * collection, is a value.
     */
    private static boolean isBehaviour(Class<?> type) {
        return type.isInterface() && !type.isSealed() && Arrays.stream(type.getMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .filter(method -> !ReflectionUtils.isObjectMethod(method))
                .map(method -> method.getName() + method.getParameterCount())
                .distinct().count() == 1;
    }

    private Class<?>[] interfacesOf(Object created, Class<?> returnType) {
        Set<Class<?>> interfaces = new LinkedHashSet<>();
        interfaces.add(returnType);
        // such as the Ordered of a filter
        Arrays.stream(ClassUtils.getAllInterfacesForClass(created.getClass(), beanFactory.getBeanClassLoader()))
                .filter(type -> Modifier.isPublic(type.getModifiers()) && !type.isSealed())
                .forEach(interfaces::add);
        return interfaces.toArray(Class<?>[]::new);
    }
}
