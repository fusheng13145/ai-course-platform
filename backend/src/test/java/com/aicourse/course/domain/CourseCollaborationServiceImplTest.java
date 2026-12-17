package com.aicourse.course.domain;

import com.aicourse.course.infrastructure.CourseCollaboratorMapper;
import com.aicourse.course.infrastructure.CourseHandoverRecordMapper;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseCollaborator;
import com.aicourse.course.model.CourseHandoverRecord;
import com.aicourse.enrollment.infrastructure.TeachingClassMapper;
import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.shared.security.CourseTeacherPolicy;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link CourseCollaborationServiceImpl} 单测（V80 / SC-09）。
 *
 * <p>钉住五组口径：协作者判定的空参短路与幂等添加、负责人不可加自己为协作者、
 * 移交四步同事务（改课程负责人 / 转教学班主讲 / 清协作者行 / 写流水）、
 * 原因归一化（空白→null、超 500 字 400）、以及空 ID 查询返回空集合而非报错。</p>
 */
@ExtendWith(MockitoExtension.class)
class CourseCollaborationServiceImplTest {

    @Mock
    private CourseCollaboratorMapper collaboratorMapper;
    @Mock
    private CourseHandoverRecordMapper handoverRecordMapper;
    @Mock
    private CourseMapper courseMapper;
    @Mock
    private TeachingClassMapper teachingClassMapper;
    @Mock
    private CourseTeacherPolicy courseTeacherPolicy;

    @InjectMocks
    private CourseCollaborationServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MybatisConfiguration configuration = new MybatisConfiguration();
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(configuration, "");
        for (Class<?> entity : List.of(CourseCollaborator.class, CourseHandoverRecord.class, TeachingClass.class)) {
            TableInfoHelper.initTableInfo(assistant, entity);
        }
    }

    private Course course(long id, Long teacherId, Long collegeId) {
        Course course = new Course();
        course.setId(id);
        course.setTeacherId(teacherId);
        course.setCollegeId(collegeId);
        return course;
    }

    private CourseCollaborator collaborator(long id, long courseId, long userId) {
        CourseCollaborator row = new CourseCollaborator();
        row.setId(id);
        row.setCourseId(courseId);
        row.setUserId(userId);
        return row;
    }

    // ---------- isCollaborator / collaboratedCourseIds / list ----------

    @Test
    @DisplayName("isCollaborator：空参短路不查库；查库按计数 > 0 判定")
    void isCollaborator_nullShortCircuitAndCount() {
        assertEquals(false, service.isCollaborator(null, 8L));
        assertEquals(false, service.isCollaborator(1L, null));
        verifyNoInteractions(collaboratorMapper);

        when(collaboratorMapper.selectCount(any())).thenReturn(0L, 1L);
        assertEquals(false, service.isCollaborator(1L, 8L));
        assertEquals(true, service.isCollaborator(1L, 8L));
    }

    @Test
    @DisplayName("collaboratedCourseIds：空用户返回空集合；结果去重并过滤空值")
    void collaboratedCourseIds_distinctAndNullSafe() {
        assertEquals(List.of(), service.collaboratedCourseIds(null));
        verifyNoInteractions(collaboratorMapper);

        when(collaboratorMapper.selectList(any())).thenReturn(Arrays.asList(
                collaborator(1L, 10L, 7L),
                collaborator(2L, 10L, 7L),
                collaborator(3L, 20L, 7L),
                collaborator(4L, 30L, 7L)));
        assertEquals(List.of(10L, 20L, 30L), service.collaboratedCourseIds(7L));
    }

    @Test
    @DisplayName("listCollaborators / listHandoverRecords：空课程ID返回空集合")
    void list_nullCourseReturnsEmpty() {
        assertEquals(List.of(), service.listCollaborators(null));
        assertEquals(List.of(), service.listHandoverRecords(null));
        verifyNoInteractions(collaboratorMapper, handoverRecordMapper);
    }

    @Test
    @DisplayName("listCollaborators / listHandoverRecords：委托 mapper 查询")
    void list_delegatesToMapper() {
        CourseCollaborator row = collaborator(1L, 10L, 8L);
        CourseHandoverRecord record = new CourseHandoverRecord();
        record.setId(5L);
        when(collaboratorMapper.selectList(any())).thenReturn(List.of(row));
        when(handoverRecordMapper.selectList(any())).thenReturn(List.of(record));

        assertEquals(List.of(row), service.listCollaborators(10L));
        assertEquals(List.of(record), service.listHandoverRecords(10L));
    }

    // ---------- addCollaborator ----------

    @Test
    @DisplayName("addCollaborator：课程不存在 404、教师为空 400、负责人自身 400")
    void addCollaborator_rejectsInvalidInputs() {
        when(courseMapper.selectById(99L)).thenReturn(null);
        BusinessException missing = assertThrows(BusinessException.class,
                () -> service.addCollaborator(99L, 8L, 7L));
        assertEquals(ApiCode.NOT_FOUND, missing.getCode());

        when(courseMapper.selectById(10L)).thenReturn(course(10L, 7L, 1L));
        BusinessException nullTeacher = assertThrows(BusinessException.class,
                () -> service.addCollaborator(10L, null, 7L));
        assertEquals(ApiCode.BAD_REQUEST, nullTeacher.getCode());
        assertTrue(nullTeacher.getMessage().contains("协作者不能为空"));

        BusinessException owner = assertThrows(BusinessException.class,
                () -> service.addCollaborator(10L, 7L, 7L));
        assertEquals(ApiCode.BAD_REQUEST, owner.getCode());
        assertTrue(owner.getMessage().contains("无需添加"));
        verifyNoInteractions(courseTeacherPolicy, collaboratorMapper);
    }

    @Test
    @DisplayName("addCollaborator：课程ID为空 400")
    void addCollaborator_nullCourseId() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.addCollaborator(null, 8L, 7L));
        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
    }

    @Test
    @DisplayName("addCollaborator：已存在返回原行（幂等），不重复插入")
    void addCollaborator_existingIsIdempotent() {
        Course course = course(10L, 7L, 1L);
        CourseCollaborator existing = collaborator(3L, 10L, 8L);
        when(courseMapper.selectById(10L)).thenReturn(course);
        when(collaboratorMapper.selectOne(any())).thenReturn(existing);

        CourseCollaborator result = service.addCollaborator(10L, 8L, 7L);

        assertSame(existing, result);
        verify(courseTeacherPolicy).assertTeacherInCourseCollege(course, 8L, "协作者");
        verify(collaboratorMapper, never()).insert(any(CourseCollaborator.class));
    }

    @Test
    @DisplayName("addCollaborator：新协作者落库带 courseId/userId/grantedBy")
    void addCollaborator_insertsNewRow() {
        when(courseMapper.selectById(10L)).thenReturn(course(10L, 7L, 1L));
        when(collaboratorMapper.selectOne(any())).thenReturn(null);

        CourseCollaborator result = service.addCollaborator(10L, 8L, 7L);

        ArgumentCaptor<CourseCollaborator> captor = ArgumentCaptor.forClass(CourseCollaborator.class);
        verify(collaboratorMapper).insert(captor.capture());
        assertEquals(10L, captor.getValue().getCourseId().longValue());
        assertEquals(8L, captor.getValue().getUserId().longValue());
        assertEquals(7L, captor.getValue().getGrantedBy().longValue());
        assertSame(captor.getValue(), result);
    }

    @Test
    @DisplayName("addCollaborator：教师指派规则拒绝时异常原样上抛且不落库")
    void addCollaborator_policyRejectionPropagates() {
        Course course = course(10L, 7L, 1L);
        when(courseMapper.selectById(10L)).thenReturn(course);
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "只能指派本院教师为协作者"))
                .when(courseTeacherPolicy).assertTeacherInCourseCollege(course, 8L, "协作者");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.addCollaborator(10L, 8L, 7L));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
        verify(collaboratorMapper, never()).insert(any(CourseCollaborator.class));
    }

    // ---------- removeCollaborator ----------

    @Test
    @DisplayName("removeCollaborator：空参不操作；正常按课程+用户删除")
    void removeCollaborator_deletesByCourseAndUser() {
        service.removeCollaborator(null, 8L);
        service.removeCollaborator(10L, null);
        verifyNoInteractions(collaboratorMapper);

        service.removeCollaborator(10L, 8L);
        verify(collaboratorMapper).delete(any());
    }

    // ---------- handover ----------

    @Test
    @DisplayName("handover：课程不存在 404 / 新负责人为空 400 / 同人 400")
    void handover_rejectsInvalidTargets() {
        when(courseMapper.selectById(99L)).thenReturn(null);
        BusinessException missing = assertThrows(BusinessException.class,
                () -> service.handover(99L, 8L, null, 7L));
        assertEquals(ApiCode.NOT_FOUND, missing.getCode());

        when(courseMapper.selectById(10L)).thenReturn(course(10L, 7L, 1L));
        BusinessException nullTarget = assertThrows(BusinessException.class,
                () -> service.handover(10L, null, null, 7L));
        assertEquals(ApiCode.BAD_REQUEST, nullTarget.getCode());

        BusinessException same = assertThrows(BusinessException.class,
                () -> service.handover(10L, 7L, null, 7L));
        assertEquals(ApiCode.BAD_REQUEST, same.getCode());
        assertTrue(same.getMessage().contains("无需移交"));
        verifyNoInteractions(courseTeacherPolicy, handoverRecordMapper);
        verify(courseMapper, never()).updateById(any(Course.class));
    }

    @Test
    @DisplayName("handover：课程ID为空 400")
    void handover_nullCourseId() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.handover(null, 8L, null, 7L));
        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
    }

    @Test
    @DisplayName("handover：同事务改负责人 / 转教学班主讲 / 清新负责人协作者行 / 写流水")
    void handover_updatesOwnerTransfersClassesCleansCollaboratorAndRecords() {
        Course course = course(10L, 7L, 1L);
        when(courseMapper.selectById(10L)).thenReturn(course);
        when(teachingClassMapper.update(isNull(), any(Wrapper.class))).thenReturn(2);

        CourseHandoverRecord result = service.handover(10L, 8L, "  工作调整，由李老师接手  ", 1L);

        // ① 课程负责人：只写 id + teacherId
        ArgumentCaptor<Course> courseCaptor = ArgumentCaptor.forClass(Course.class);
        verify(courseMapper).updateById(courseCaptor.capture());
        assertEquals(10L, courseCaptor.getValue().getId().longValue());
        assertEquals(8L, courseCaptor.getValue().getTeacherId().longValue());

        // ② 教学班主讲转移
        verify(teachingClassMapper).update(isNull(), any(Wrapper.class));

        // ③ 新负责人若原为协作者，移交后清掉冗余授权
        verify(collaboratorMapper).delete(any());

        // ④ 流水：原因去空白、转班数取更新行数、操作人取调用方传入
        ArgumentCaptor<CourseHandoverRecord> recordCaptor = ArgumentCaptor.forClass(CourseHandoverRecord.class);
        verify(handoverRecordMapper).insert(recordCaptor.capture());
        CourseHandoverRecord saved = recordCaptor.getValue();
        assertEquals(10L, saved.getCourseId().longValue());
        assertEquals(7L, saved.getFromTeacherId().longValue());
        assertEquals(8L, saved.getToTeacherId().longValue());
        assertEquals("工作调整，由李老师接手", saved.getReason());
        assertEquals(2, saved.getTransferredClasses().intValue());
        assertEquals(1L, saved.getOperatorId().longValue());
        assertSame(saved, result);
        verify(courseTeacherPolicy).assertTeacherInCourseCollege(course, 8L, "新负责人");
    }

    @Test
    @DisplayName("handover：空白原因归一为 null；负行数按 0 记")
    void handover_blankReasonNormalizedToNull() {
        when(courseMapper.selectById(10L)).thenReturn(course(10L, 7L, 1L));
        when(teachingClassMapper.update(isNull(), any(Wrapper.class))).thenReturn(-1);

        CourseHandoverRecord result = service.handover(10L, 8L, "   ", 7L);

        assertNull(result.getReason());
        assertEquals(0, result.getTransferredClasses().intValue());
    }

    @Test
    @DisplayName("handover：原因超过 500 字 400，且不做任何写入")
    void handover_reasonTooLongRejected() {
        when(courseMapper.selectById(10L)).thenReturn(course(10L, 7L, 1L));
        String longReason = "理".repeat(501);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.handover(10L, 8L, longReason, 7L));
        assertEquals(ApiCode.BAD_REQUEST, ex.getCode());
        assertTrue(ex.getMessage().contains("500"));
        verify(courseMapper, never()).updateById(any(Course.class));
        verifyNoInteractions(handoverRecordMapper);
    }

    @Test
    @DisplayName("handover：教师指派规则拒绝时不做任何写入")
    void handover_policyRejectionPropagates() {
        Course course = course(10L, 7L, 1L);
        when(courseMapper.selectById(10L)).thenReturn(course);
        doThrow(new BusinessException(ApiCode.FORBIDDEN, "只能指派本院教师为新负责人"))
                .when(courseTeacherPolicy).assertTeacherInCourseCollege(course, 8L, "新负责人");

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.handover(10L, 8L, null, 7L));
        assertEquals(ApiCode.FORBIDDEN, ex.getCode());
        verify(courseMapper, never()).updateById(any(Course.class));
        verifyNoInteractions(teachingClassMapper, handoverRecordMapper);
    }

    @Test
    @DisplayName("isCollaborator：lenient 保护（协作判定仅依赖计数，不触策略）")
    void isCollaborator_doesNotTouchPolicy() {
        lenient().when(collaboratorMapper.selectCount(any())).thenReturn(1L);
        assertTrue(service.isCollaborator(10L, 8L));
        verifyNoInteractions(courseTeacherPolicy);
    }
}