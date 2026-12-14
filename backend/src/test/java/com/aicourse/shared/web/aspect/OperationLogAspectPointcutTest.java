package com.aicourse.shared.web.aspect;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.AspectJExpressionPointcut;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 审计切点守卫：防止包结构迁移后切点静默失配。
 *
 * <p>背景：原切点写死 {@code com.aicourse.controller..*}，B4 把控制器迁到
 * {@code com.aicourse.<域>.api} 后不再匹配；编译/测试/接口都正常，
 * 只有操作日志不再落库。这里用正样本（*Controller）与负样本（非 Controller）
 * 钉住“切点必须真的能选中控制器”。</p>
 */
@DisplayName("操作日志切点：结构迁移后仍能命中控制器")
class OperationLogAspectPointcutTest {

    static class SampleController {
        public void save() {
        }
    }

    static class SampleService {
        public void save() {
        }
    }

    private boolean matches(Class<?> type) throws NoSuchMethodException {
        Method method = type.getDeclaredMethod("save");
        AspectJExpressionPointcut pointcut = new AspectJExpressionPointcut();
        pointcut.setExpression(OperationLogAspect.CONTROLLER_POINTCUT);
        return pointcut.matches(method, type);
    }

    @Test
    @DisplayName("Controller 命中")
    void controllerMatches() throws Exception {
        assertTrue(matches(SampleController.class));
    }

    @Test
    @DisplayName("非 Controller 不命中（阴性对照）")
    void serviceDoesNotMatch() throws Exception {
        assertFalse(matches(SampleService.class));
    }
}