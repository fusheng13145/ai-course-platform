package com.aicourse.architecture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 完成态退役护栏（V47，2026-12-05）。
 *
 * <p><b>为什么要有这条</b>：「学习完成态统一到 {@code chapter_item_progress}」这条裁定如果只靠
 * 「本批删干净了」来保证，下一个人很容易把旧表读写路径接回来——旧表还在库里、实体也还在迁移脚本里，
 * 接回去不会立刻报错，只会让完成度口径悄悄分叉（同一门课两套完成数）。因此把它变成机械约束。</p>
 *
 * <p>钉住三件事：</p>
 * <ol>
 *   <li>退役的旧组件 / 实体 / Mapper 不得重新出现；</li>
 *   <li>主源码不得再引用旧完成态实体（{@code TaskCompletion}）；</li>
 *   <li>控制器不得再挂回那 6 个已下线的完成度 / 完成态端点。</li>
 * </ol>
 */
@DisplayName("完成态退役护栏（V47）")
class RetiredCompletionStateGuardTest {

    /** 源码根（测试工作目录是 backend/）。 */
    private static final Path SOURCE_ROOT = Path.of("src", "main", "java");

    /** 已退役的主源码文件（相对 SOURCE_ROOT）。 */
    private static final List<String> RETIRED_FILES = List.of(
            "com/aicourse/service/component/student/StudentTaskComponent.java",
            "com/aicourse/service/component/student/StudentTaskCompletionComponent.java",
            "com/aicourse/service/component/student/StudentLearningCenterComponent.java",
            "com/aicourse/mapper/TaskCompletionMapper.java",
            "com/aicourse/entity/TaskCompletion.java");

    /** 旧完成态实体的引用形态（不含 TaskCompletionStatsVO 这类同前缀的统计 VO）。 */
    private static final Pattern LEGACY_ENTITY_REFERENCE = Pattern.compile(
            "TaskCompletionMapper|entity\\.TaskCompletion|TaskCompletion::|TaskCompletion\\b");

    /** 已下线的端点路径片段。 */
    private static final List<String> RETIRED_PATHS = List.of(
            "/learning-center",
            "/progress-summary",
            "tasks/{taskId}/complete",
            "tasks/{taskId}/video-state",
            "tasks/{taskId}/video-heartbeat",
            "tasks/{taskId}/quiz-submit");

    @Test
    @DisplayName("退役的旧组件 / 实体 / Mapper 不得重新出现")
    void retiredFilesStayGone() {
        List<String> revived = new ArrayList<>();
        for (String relative : RETIRED_FILES) {
            if (Files.exists(SOURCE_ROOT.resolve(relative))) {
                revived.add(relative);
            }
        }
        assertTrue(revived.isEmpty(),
                "完成态已统一到 chapter_item_progress，这些旧文件不得复活：\n" + String.join("\n", revived));
    }

    @Test
    @DisplayName("主源码不得再引用旧完成态实体")
    void mainSourcesDoNotUseLegacyEntity() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path file : javaFiles()) {
            // 只扫真正会被编译的代码：注释里提到旧表名不算违规
            String source = stripComments(Files.readString(file, StandardCharsets.UTF_8));
            Matcher matcher = LEGACY_ENTITY_REFERENCE.matcher(source);
            if (matcher.find()) {
                violations.add(SOURCE_ROOT.relativize(file) + " 仍引用旧完成态实体：" + matcher.group());
            }
        }
        assertTrue(violations.isEmpty(),
                "完成态只认 chapter_item_progress，旧实体不得再被主源码引用：\n" + String.join("\n", violations));
    }

    @Test
    @DisplayName("控制器不得挂回已下线的 6 个端点")
    void retiredEndpointsStayOffline() throws IOException {
        Path controllerDir = SOURCE_ROOT.resolve("com/aicourse/controller");
        assertTrue(Files.isDirectory(controllerDir), "控制器目录不存在：" + controllerDir.toAbsolutePath());
        List<String> violations = new ArrayList<>();
        try (Stream<Path> files = Files.list(controllerDir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                // 先剥掉注释：下线说明里本来就要写清「这些路径已经不存在」，不该被判成违规
                String source = stripComments(Files.readString(file, StandardCharsets.UTF_8));
                for (String path : RETIRED_PATHS) {
                    if (source.contains(path)) {
                        violations.add(file.getFileName() + " 又挂回了 " + path);
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(),
                "已下线的完成度 / 完成态端点不得被挂回来：\n" + String.join("\n", violations));
    }

    @Test
    @DisplayName("护栏扫描面非空（口径失效时立刻报红）")
    void scannerFindsSources() throws IOException {
        List<Path> files = javaFiles();
        assertTrue(files.size() > 50, "扫到的 java 文件过少（" + files.size() + "），扫描口径可能失效");
        assertFalse(Files.exists(SOURCE_ROOT.resolve("com/aicourse/entity/TaskCompletion.java")),
                "旧实体仍在，退役护栏的第一条用例应当先失败");
    }

    /** 去掉行注释与块注释，只留下真正会被编译的代码。 */
    private static String stripComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)//.*$", "");
    }

    private List<Path> javaFiles() throws IOException {
        try (Stream<Path> files = Files.walk(SOURCE_ROOT)) {
            return files.filter(p -> p.toString().endsWith(".java")).toList();
        }
    }
}
