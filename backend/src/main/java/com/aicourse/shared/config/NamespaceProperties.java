package com.aicourse.shared.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 项目级命名空间：多个项目共用一套 MySQL / Redis / MinIO / Neo4j 时，用这里的标识隔离。
 *
 * <p>默认值保持单项目现状（{@code aicourse-platform}、Redis DB 0、无对象前缀），
 * 第二个项目只需在它自己的 .env 里改这组键，不需要改代码。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.namespace")
public class NamespaceProperties {

    /** 项目标识；引擎健康探针用它“认主”，避免接管到隔壁项目的引擎。 */
    private String project = "aicourse-platform";

    /** Redis 键前缀；所有 RedisTemplate 键在序列化时自动加上，业务代码无需逐个改。 */
    private String redisPrefix = "aicourse-platform:";

    /** MinIO 对象名前缀；新上传写在此前缀下，历史无前缀对象读取时自动回退。 */
    private String objectPrefix = "aicourse-platform/";
}
