package com.decathlon.tzatziki.spring.parallel;

import org.springframework.aop.framework.Advised;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.scope.ScopedProxyFactoryBean;
import org.springframework.aop.target.SimpleBeanTargetSource;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.core.SmartClassLoader;

import java.security.ProtectionDomain;

/**
 * Supports the beans whose class is one of the JDK too, such as a java.util.Stack: Java forbids defining their proxy in the
 * class loader of the application, unless the JVM is started with --add-opens.
 */
public class LaneProxyFactoryBean extends ScopedProxyFactoryBean {

    private String targetBeanName;
    private Object proxy;

    @Override
    public void setTargetBeanName(String targetBeanName) {
        super.setTargetBeanName(targetBeanName);
        this.targetBeanName = targetBeanName;
    }

    @Override
    public void setBeanFactory(BeanFactory beanFactory) {
        Class<?> type = beanFactory.getType(targetBeanName);
        if (type == null || type.isInterface() || type.getClassLoader() != null) {
            super.setBeanFactory(beanFactory);
            ((Advised) super.getObject()).addAdvice(new LaneBehaviours((ConfigurableBeanFactory) beanFactory, targetBeanName));
            return;
        }
        SimpleBeanTargetSource instances = new SimpleBeanTargetSource();
        instances.setTargetBeanName(targetBeanName);
        instances.setBeanFactory(beanFactory);
        ProxyFactory factory = new ProxyFactory();
        factory.setProxyTargetClass(true);
        factory.setTargetSource(instances);
        proxy = factory.getProxy(new ProxyClassLoader(((ConfigurableBeanFactory) beanFactory).getBeanClassLoader()));
    }

    @Override
    public Object getObject() {
        return proxy == null ? super.getObject() : proxy;
    }

    @Override
    public Class<?> getObjectType() {
        return proxy == null ? super.getObjectType() : proxy.getClass();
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
