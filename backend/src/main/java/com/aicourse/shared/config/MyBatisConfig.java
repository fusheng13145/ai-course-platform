package com.aicourse.shared.config;

import org.mybatis.spring.annotation.MapperScan;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;

/**
 * MyBatis-Plus Mapper 扫描配置。
 *
 * <p>单独抽离自 {@code Application}，避免在 {@code @WebMvcTest} 切片测试中触发 Mapper 接口
 * 的 Bean 注册（Mapper 需要 sqlSessionFactory，而 web 切片不加载数据源，会导致上下文加载失败）。
 * 运行时该配置仍随组件扫描正常生效。
 */
@Configuration
@MapperScan({"com.aicourse.mapper", "com.aicourse.course.infrastructure", "com.aicourse.knowledge.infrastructure", "com.aicourse.assessment.infrastructure", "com.aicourse.enrollment.infrastructure", "com.aicourse.learning.infrastructure", "com.aicourse.identity.infrastructure", "com.aicourse.communication.infrastructure", "com.aicourse.analytics.infrastructure", "com.aicourse.ai.infrastructure", "com.aicourse.governance.infrastructure", "com.aicourse.storage.infrastructure", "com.aicourse.openapi.infrastructure"})
public class MyBatisConfig {

    private static final Logger log = LoggerFactory.getLogger(MyBatisConfig.class);

    public MyBatisConfig() {
        log.debug("MyBatisConfig 已加载，Mapper 扫描包: com.aicourse.mapper + course/knowledge/assessment 域 infrastructure");
    }
}

