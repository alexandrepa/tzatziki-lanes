package com.decathlon.tzatziki.spring.parallel;

import org.springframework.aop.framework.Advised;
import org.springframework.aop.framework.AopInfrastructureBean;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.scope.ScopedProxyFactoryBean;
import org.springframework.aop.target.SimpleBeanTargetSource;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.SmartFactoryBean;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.core.SmartClassLoader;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.security.ProtectionDomain;

/**
 * Supports the beans whose class is:
 * <ul>
 *     <li>one of the JDK, such as a java.util.Stack: Java forbids defining their proxy in the class loader of the
 *     application, unless the JVM is started with --add-opens</li>
 *     <li>more specific than the one declared by their {@code @Bean} method, such as an interface: as for any other bean, it
 *     can be injected with its own class once instantiated</li>
 * </ul>
 */
public class LaneProxyFactoryBean extends ScopedProxyFactoryBean implements SmartFactoryBean<Object> {

    private String targetBeanName;
    private ConfigurableBeanFactory beanFactory;
    private boolean moreSpecific;
    private Object proxy;

    @Override
    public void setTargetBeanName(String targetBeanName) {
        super.setTargetBeanName(targetBeanName);
        this.targetBeanName = targetBeanName;
    }

    @Override
    public void setBeanFactory(BeanFactory beanFactory) {
        this.beanFactory = (ConfigurableBeanFactory) beanFactory;
        Class<?> type = beanFactory.getType(targetBeanName);
        if (type != null && !type.isInterface() && type.getClassLoader() == null) {
            proxy = createProxyFactory(type).getProxy(new ProxyClassLoader(this.beanFactory.getBeanClassLoader()));
            return;
        }
        super.setBeanFactory(beanFactory);
        ((Advised) super.getObject()).addAdvice(new LaneBehaviours(this.beanFactory, targetBeanName));
        moreSpecific = type != null && Modifier.isAbstract(type.getModifiers());
    }

    @Override
    public synchronized Object getObject() {
        if (moreSpecific) {
            // only once, and not again if the bean depends on itself
            moreSpecific = false;
            Class<?> type = beanFactory.getBean(targetBeanName).getClass();
            if (isProxyable(type)) {
                ProxyFactory factory = createProxyFactory(ClassUtils.getUserClass(type));
                // prevents the auto proxying, as ScopedProxyFactoryBean does
                factory.addInterface(AopInfrastructureBean.class);
                factory.addAdvice(new LaneBehaviours(beanFactory, targetBeanName));
                proxy = factory.getProxy(beanFactory.getBeanClassLoader());
            }
        }
        return proxy == null ? super.getObject() : proxy;
    }

    @Override
    public Class<?> getObjectType() {
        return proxy == null ? super.getObjectType() : proxy.getClass();
    }

    @Override
    public boolean isEagerInit() {
        // the other beans are looked up by type
        return moreSpecific;
    }

    private static boolean isProxyable(Class<?> type) {
        return type.getClassLoader() != null && !Proxy.isProxyClass(type) && !type.isHidden()
                && !Modifier.isFinal(type.getModifiers()) && !Modifier.isPrivate(type.getModifiers());
    }

    private ProxyFactory createProxyFactory(Class<?> type) {
        SimpleBeanTargetSource instances = new SimpleBeanTargetSource();
        instances.setTargetBeanName(targetBeanName);
        instances.setTargetClass(type);
        instances.setBeanFactory(beanFactory);
        ProxyFactory factory = new ProxyFactory();
        factory.setProxyTargetClass(true);
        factory.setTargetSource(instances);
        return factory;
    }

    // public, since Spring calls it by reflection
    public static class ProxyClassLoader extends ClassLoader implements SmartClassLoader {

        ProxyClassLoader(ClassLoader parent) {
            super(parent);
        }

        @Override
        public Class<?> publicDefineClass(String name, byte[] bytecode, ProtectionDomain protectionDomain) {
            return defineClass(name, bytecode, 0, bytecode.length, protectionDomain);
        }
    }
}
