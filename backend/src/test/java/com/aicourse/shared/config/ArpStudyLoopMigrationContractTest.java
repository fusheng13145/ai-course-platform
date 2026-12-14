package com.aicourse.shared.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * V48 ARP 试点数据契约。
 *
 * <p>该迁移直接面向真实课程 4178，测试只检查静态 SQL 的边界与幂等写法，
 * 不在单元测试阶段执行迁移或改动数据库。</p>
 */
@DisplayName("计算机网络 ARP 学习闭环迁移契约")
class ArpStudyLoopMigrationContractTest {

    private static final String MIGRATION =
            "db/migration/V48__arp_study_loop_foundation.sql";

    @Test
    @DisplayName("三道固定题号均限定 4178，已占用时不覆盖其他课程")
    void questionsAreScopedAndNeverOverwriteAnotherCourse() throws IOException {
        String sql = readMigration();

        assertThat(sql)
                .contains("47180001")
                .contains("47180002")
                .contains("47180003")
                .contains("course_row.id = 4178")
                .contains("existing.id = 47180001")
                .contains("existing.id = 47180002")
                .contains("existing.id = 47180003");
        assertThat(normalize(sql))
                .contains("where id = 47180001 and course_id = 4178")
                .contains("where id = 47180002 and course_id = 4178")
                .contains("where id = 47180003 and course_id = 4178");
    }

    @Test
    @DisplayName("先修方向为 IP/MAC → ARP，并显式挂接平台第 4 章")
    void prerequisiteDirectionAndChapterAttachmentAreFixed() throws IOException {
        String sql = normalize(readMigration());

        assertThat(sql)
                .contains("prerequisite.id = 7100042")
                .contains("arp.id = 7100045")
                .contains("from knowledge_points prerequisite")
                .contains("join knowledge_points arp")
                .contains("platform_chapter.id = 7003004")
                .contains("knowledge_point_id");
    }

    @Test
    @DisplayName("ARP 证据记录教材文件名与行号，且迁移不含破坏性语句")
    void evidenceIsTraceableAndMigrationIsNonDestructive() throws IOException {
        String sql = normalize(readMigration());

        assertThat(sql)
                .contains("计算机网络第八版谢希仁-第八版（1）.docx")
                .contains("8748、8853、8855、8857、8867、8871、13141")
                .doesNotContain("delete from")
                .doesNotContain("truncate")
                .doesNotContain("drop table")
                .contains("on duplicate key update");
    }

    private String readMigration() throws IOException {
        try (var input = new ClassPathResource(MIGRATION).getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String normalize(String sql) {
        return sql.toLowerCase().replaceAll("\\s+", " ");
    }
}
