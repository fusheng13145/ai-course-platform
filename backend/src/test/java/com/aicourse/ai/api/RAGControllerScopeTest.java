package com.aicourse.ai.api;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.course.domain.CourseKnowledgeBaseService;
import com.aicourse.ai.domain.RAGService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 知识库（RAG）端点的对象级授权接线测试（2026-11-06 验收批，B-05）。
 * <p>
 * 改前事实：{@code GET /rag/documents} 无任何注解与归属校验（学生 200 可达，不带 courseId 时
 * 更是全量列举），{@code /rag/ask}、{@code /rag/retrieve} 接受任意 courseId，
 * {@code POST/DELETE /index/**} 只判角色不判归属 —— 甲课教师可清空乙课索引。
 * 归属判定复用 {@link CourseAccessControl}，本类只验证「有没有调到、调到的是哪个课程」。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("知识库授权：RAGController")
class RAGControllerScopeTest {

    @Mock private RAGService ragService;
    @Mock private CourseAccessControl courseAccessControl;
    @Mock private CourseKnowledgeBaseService courseKnowledgeBaseService;

    private static Authentication as(String role) {
        return new UsernamePasswordAuthenticationToken(
                5001L, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private RAGController controller() {
        return new RAGController(ragService, courseAccessControl);
    }

    private RAGController controllerWithKnowledgeBase() {
        return new RAGController(ragService, courseAccessControl, courseKnowledgeBaseService);
    }

    private static BusinessException forbidden() {
        return new BusinessException(ApiCode.FORBIDDEN, "无权操作其他教师的课程");
    }

    @Test
    @DisplayName("文档列举必须先过课程归属（他课教师 403，且不落到引擎）")
    void listDocumentsChecksCourseOwnership() {
        doThrow(forbidden()).when(courseAccessControl).assertCanManageCourse(eq(4060L), any());

        assertThatThrownBy(() -> controller().listDocuments(4060L, as("TEACHER")))
                .isInstanceOf(BusinessException.class);

        verify(ragService, never()).listDocuments(any());
    }

    @Test
    @DisplayName("不带 courseId 的全量列举：教师 403，管理员放行")
    void fullListingIsAdminOnly() {
        assertThatThrownBy(() -> controller().listDocuments(null, as("TEACHER")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("仅管理员可用");

        when(ragService.listDocuments(null)).thenReturn("{}");
        controller().listDocuments(null, as("ADMIN"));
        verify(ragService).listDocuments(null);
    }

    @Test
    @DisplayName("问答与检索按 courseId 接地前必须判成员关系")
    void askAndRetrieveRequireMembership() {
        doThrow(forbidden()).when(courseAccessControl).assertCanReadCourse(anyLong(), any());

        assertThatThrownBy(() -> controller().ask("题", 4060L, 3, as("STUDENT")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> controller().retrieve("关键词", 4060L, 5, as("STUDENT")))
                .isInstanceOf(BusinessException.class);

        verify(courseAccessControl, times(2)).assertCanReadCourse(eq(4060L), any());
        verify(ragService, never()).ask(any(), any(), anyInt());
    }

    @Test
    @DisplayName("学生问答/检索：课程成员校验通过后仍按班级可见文档收窄，不能绕过 SC-03c 白名单")
    void studentAskAndRetrieveCarryDocumentAllowlist() {
        when(courseKnowledgeBaseService.studentVisibleDocumentNames(4060L, 5001L))
                .thenReturn(java.util.Set.of("[资源] 本班讲义.pdf"));
        when(ragService.ask("题", 4060L, 3, java.util.Set.of("[资源] 本班讲义.pdf"))).thenReturn("{}");
        when(ragService.retrieve("关键词", 4060L, 5, java.util.Set.of("[资源] 本班讲义.pdf")))
                .thenReturn("{}");

        controllerWithKnowledgeBase().ask("题", 4060L, 3, as("STUDENT"));
        controllerWithKnowledgeBase().retrieve("关键词", 4060L, 5, as("STUDENT"));

        verify(ragService).ask("题", 4060L, 3, java.util.Set.of("[资源] 本班讲义.pdf"));
        verify(ragService).retrieve("关键词", 4060L, 5, java.util.Set.of("[资源] 本班讲义.pdf"));
    }

    @Test
    @DisplayName("学生可见文档为空时 RAG 端点传空白名单，不得退化成课程全量召回")
    void studentEmptyAllowlistIsFailClosed() {
        when(courseKnowledgeBaseService.studentVisibleDocumentNames(4060L, 5001L))
                .thenReturn(java.util.Set.of());
        when(ragService.retrieve("关键词", 4060L, 5, java.util.Set.of())).thenReturn("{}");

        controllerWithKnowledgeBase().retrieve("关键词", 4060L, 5, as("STUDENT"));

        verify(ragService).retrieve("关键词", 4060L, 5, java.util.Set.of());
    }

    @Test
    @DisplayName("教师/管理员不按文档白名单收窄，不查学生可见性组件")
    void teacherBypassesDocumentAllowlist() {
        when(ragService.ask("题", 4060L, 3)).thenReturn("{}");

        controllerWithKnowledgeBase().ask("题", 4060L, 3, as("TEACHER"));

        verify(ragService).ask("题", 4060L, 3);
        verify(courseKnowledgeBaseService, never()).studentVisibleDocumentNames(anyLong(), anyLong());
    }

    @Test
    @DisplayName("学生可见性查询返回 null 时按空召回，不落全量")
    void nullAllowlistIsFailClosed() {
        when(courseKnowledgeBaseService.studentVisibleDocumentNames(4060L, 5001L)).thenReturn(null);
        when(ragService.retrieve("关键词", 4060L, 5, Set.of())).thenReturn("{}");

        controllerWithKnowledgeBase().retrieve("关键词", 4060L, 5, as("STUDENT"));

        verify(ragService).retrieve("关键词", 4060L, 5, Set.of());
    }

    @Test
    @DisplayName("学生可见性查询异常时按空召回，不落全量")
    void allowlistLookupFailureIsFailClosed() {
        when(courseKnowledgeBaseService.studentVisibleDocumentNames(4060L, 5001L))
                .thenThrow(new IllegalStateException("db down"));
        when(ragService.retrieve("关键词", 4060L, 5, Set.of())).thenReturn("{}");

        controllerWithKnowledgeBase().retrieve("关键词", 4060L, 5, as("STUDENT"));

        verify(ragService).retrieve("关键词", 4060L, 5, Set.of());
    }

    @Test
    @DisplayName("学生/教师不带 courseId 的 RAG 问答与检索：400，不得落到全库引擎")
    void askAndRetrieveWithoutCourseRejectedForNonAdmin() {
        assertThatThrownBy(() -> controller().ask("题", null, 3, as("STUDENT")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请指定课程ID");
        assertThatThrownBy(() -> controller().retrieve("关键词", null, 5, as("TEACHER")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("请指定课程ID");
        verify(ragService, never()).ask(any(), any(), anyInt());
        verify(ragService, never()).retrieve(any(), any(), anyInt());
    }

    @Test
    @DisplayName("管理员不带 courseId 显式全局：放行；带 courseId 仍走管理员课程作用域")
    void adminGlobalAllowedAndCourseScoped() {
        when(ragService.ask("题", null, 3)).thenReturn("{}");
        when(ragService.retrieve("关键词", null, 5)).thenReturn("{}");
        controller().ask("题", null, 3, as("ADMIN"));
        controller().retrieve("关键词", null, 5, as("ADMIN"));
        verify(ragService).ask("题", null, 3);
        verify(ragService).retrieve("关键词", null, 5);

        controller().ask("题", 4060L, 3, as("ADMIN"));
        verify(courseAccessControl).assertCanReadCourse(eq(4060L), any());
    }

    @Test
    @DisplayName("索引构建/清空判课程归属（甲课教师不能清乙课索引）")
    void indexOperationsRequireOwnership() {
        doThrow(forbidden()).when(courseAccessControl).assertCanManageCourseForWrite(eq(4060L), any());

        assertThatThrownBy(() -> controller().buildIndex(4060L, as("TEACHER")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> controller().clearIndex(4060L, as("TEACHER")))
                .isInstanceOf(BusinessException.class);

        verify(ragService, never()).buildIndex(anyLong());
        verify(ragService, never()).clearIndex(anyLong());
    }

    // ==================== 2026-11-13 对象级收口：update/deleteDocument 反查归属 ====================

    @Test
    @DisplayName("更新/删除文档前必须反查归属并过课程管理权（他课文档教师 403，且不落到引擎写接口）")
    void documentMutationChecksCourseOwnership() {
        // 反查到文档 7 属于课程 4060，而当前教师对该课程无管理权
        when(ragService.listDocuments(null))
                .thenReturn("{\"documents\":[{\"id\":7,\"document_name\":\"讲义\",\"course_id\":4060}]}");
        doThrow(forbidden()).when(courseAccessControl).assertCanManageCourseForWrite(eq(4060L), any());

        assertThatThrownBy(() -> controller().updateDocument(7L, "new content", as("TEACHER")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> controller().deleteDocument(7L, as("TEACHER")))
                .isInstanceOf(BusinessException.class);

        verify(courseAccessControl, times(2)).assertCanManageCourseForWrite(eq(4060L), any());
        verify(ragService, never()).updateDocument(anyLong(), anyString());
        verify(ragService, never()).deleteDocument(anyLong());
    }

    @Test
    @DisplayName("有权教师更新/删除本人课程文档：反查归属后放行到引擎")
    void documentMutationAllowedForCourseOwner() {
        when(ragService.listDocuments(null))
                .thenReturn("{\"documents\":[{\"id\":7,\"document_name\":\"讲义\",\"course_id\":4061}]}");
        when(ragService.updateDocument(7L, "new content")).thenReturn("{\"id\":7}");
        when(ragService.deleteDocument(7L)).thenReturn("{\"id\":7}");

        controller().updateDocument(7L, "new content", as("TEACHER"));
        controller().deleteDocument(7L, as("TEACHER"));

        verify(courseAccessControl, times(2)).assertCanManageCourseForWrite(eq(4061L), any());
        verify(ragService).updateDocument(eq(7L), eq("new content"));
        verify(ragService).deleteDocument(eq(7L));
    }

    @Test
    @DisplayName("反查不到归属时教师/院系管理员 fail-closed 403；校级管理员仍可治理全局文档")
    void documentMutationFailsClosedWhenOwnershipUnknown() {
        // 引擎不可用：listDocuments 返回 503 降级占位（无 documents 数组）
        when(ragService.listDocuments(null)).thenReturn("{\"documents\":null,\"code\":503}");

        assertThatThrownBy(() -> controller().updateDocument(7L, "x", as("TEACHER")))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无法确认该文档所属课程");
        assertThatThrownBy(() -> controller().deleteDocument(7L, as("TEACHER")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> controller().updateDocument(7L, "x", asCollegeAdmin()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("无法确认该文档所属课程");

        // 校级管理员不依赖反查，引擎不可用也保持原有放行行为
        when(ragService.updateDocument(7L, "x")).thenReturn("{\"id\":7}");
        when(ragService.deleteDocument(7L)).thenReturn("{\"id\":7}");
        controller().updateDocument(7L, "x", as("ADMIN"));
        controller().deleteDocument(7L, as("ADMIN"));
        verify(ragService).updateDocument(eq(7L), eq("x"));
        verify(ragService).deleteDocument(eq(7L));
    }

    @Test
    @DisplayName("院系管理员不带 courseId 列举文档：只返回本学院课程文档")
    void collegeAdminDocumentListingIsScoped() {
        when(courseAccessControl.readableCourseIds(any())).thenReturn(List.of(4060L, 4061L));
        when(ragService.listDocuments(null)).thenReturn("""
                {"documents":[
                  {"id":1,"document_name":"本院讲义","course_id":4060},
                  {"id":2,"document_name":"他院讲义","course_id":9999},
                  {"id":3,"document_name":"全局文档"}
                ]}
                """);

        var response = controller().listDocuments(null, asCollegeAdmin());

        var documents = response.getData().get("documents");
        assertThat(documents.size()).isEqualTo(1);
        assertThat(documents.get(0).get("id").asLong()).isEqualTo(1L);
    }

    @Test
    @DisplayName("院系管理员治理他院文档：按 courseId 走课程管理权并 403")
    void collegeAdminCannotMutateOtherCollegeDocument() {
        when(ragService.listDocuments(null))
                .thenReturn("{\"documents\":[{\"id\":7,\"course_id\":9999}]}");
        doThrow(forbidden()).when(courseAccessControl).assertCanManageCourseForWrite(eq(9999L), any());

        assertThatThrownBy(() -> controller().updateDocument(7L, "x", asCollegeAdmin()))
                .isInstanceOf(BusinessException.class);

        verify(ragService, never()).updateDocument(anyLong(), anyString());
    }

    private static Authentication asCollegeAdmin() {
        return new UsernamePasswordAuthenticationToken(
                5001L, null, List.of(
                        new SimpleGrantedAuthority("ROLE_ADMIN"),
                        new SimpleGrantedAuthority(com.aicourse.shared.security.AdminScope.AUTHORITY_COLLEGE)));
    }
}
