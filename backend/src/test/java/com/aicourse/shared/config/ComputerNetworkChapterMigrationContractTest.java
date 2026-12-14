package com.aicourse.shared.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * V44 的单课数据修复契约。
 *
 * <p>该迁移处理真实课程 4178 的教材章映射，必须同时满足三项机械约束：
 * 只改该课、不删除历史语义关系、重复执行不新增重复行。</p>
 */
@DisplayName("计算机网络教材章统一迁移契约")
class ComputerNetworkChapterMigrationContractTest {

    private static final String MIGRATION =
            "db/migration/V44__unify_computer_network_textbook_chapters.sql";

    @Test
    @DisplayName("只作用于 4178，且保留教材第 4 章路由子层和第 8、9 章承接章")
    void migrationIsScopedAndPreservesTextbookStructure() throws IOException {
        String sql = readMigration();

        assertThat(sql)
                .contains("course_id = 4178")
                .contains("7100004 THEN 7100003")
                .contains("'第4章 网络层'")
                .contains("'路由算法与协议'")
                .contains("'第8章 互联网上的音频/视频服务'")
                .contains("'第9章 无线网络和移动网络'")
                .contains("7003009")
                .contains("7003010");
    }

    @Test
    @DisplayName("不删除语义关系，并用唯一键冲突更新保证迁移幂等")
    void migrationDoesNotDeleteKnowledgeRelationsAndIsIdempotent() throws IOException {
        String sql = readMigration().toUpperCase();

        assertThat(sql)
                .doesNotContain("DELETE FROM KNOWLEDGE_POINT_RELATIONS")
                .doesNotContain("TRUNCATE")
                .doesNotContain("DROP TABLE")
                .contains("ON DUPLICATE KEY UPDATE")
                .contains("WITH RECURSIVE CHAPTER_8_POINTS")
                .contains("WITH RECURSIVE CHAPTER_9_POINTS");
    }

    private String readMigration() throws IOException {
        try (var input = new ClassPathResource(MIGRATION).getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
