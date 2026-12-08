package com.learn.app.support;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.annotation.AnnotatedElementUtils;

/**
 * 在每个 {@code @SpringBootTest} 测试类开始前重建测试库。
 *
 * <p>通过 {@code META-INF/services/org.junit.jupiter.api.extension.Extension} 自动注册，测试类无需逐个加注解；不含
 * {@code @SpringBootTest} 的纯单测不会触碰数据库。
 */
public class DatabaseResetExtension implements BeforeAllCallback {

    @Override
    public void beforeAll(ExtensionContext context) {
        Class<?> testClass = context.getTestClass().orElse(null);
        if (testClass == null) {
            return;
        }
        if (AnnotatedElementUtils.hasAnnotation(testClass, SpringBootTest.class)) {
            DatabaseReset.reset();
        }
    }
}
