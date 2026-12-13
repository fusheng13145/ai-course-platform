package com.aicourse.assessment.domain;

import com.aicourse.assessment.model.GradeItem;
import com.aicourse.assessment.model.GradeItemChange;
import com.aicourse.assessment.model.GradePolicy;
import com.aicourse.identity.model.User;
import com.aicourse.assessment.infrastructure.GradeItemChangeMapper;
import com.aicourse.assessment.infrastructure.GradePolicyMapper;
import com.aicourse.identity.domain.UserService;
import com.aicourse.assessment.model.GradeAdjustmentVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 成绩手动调整留痕：只在分数变化时写入，写库失败不影响主流程，列表回填姓名与维度名。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GradeAdjustmentServiceImplTest {

    @Mock private GradeItemChangeMapper changeMapper;
    @Mock private GradePolicyMapper policyMapper;
    @Mock private UserService userService;

    @InjectMocks private GradeAdjustmentServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant =
                new MapperBuilderAssistant(new com.baomidou.mybatisplus.core.MybatisConfiguration(), "");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                assistant, GradeItemChange.class);
    }

    private GradeItem item(BigDecimal score) {
        GradeItem item = new GradeItem();
        item.setId(11L);
        item.setPolicyId(3L);
        item.setStudentId(2L);
        item.setComponentKey("quiz");
        item.setScore(score);
        return item;
    }

    @Test
    @DisplayName("分数变化 → 写入一条留痕（旧值为空表示首次录入）")
    void record_writesWhenChanged() {
        service.record(7L, item(new BigDecimal("90")), new BigDecimal("80"),
                new BigDecimal("90"), 1L, "补考调整");

        ArgumentCaptor<GradeItemChange> captor = ArgumentCaptor.forClass(GradeItemChange.class);
        verify(changeMapper).insert(captor.capture());
        GradeItemChange change = captor.getValue();
        assertEquals(11L, change.getItemId());
        assertEquals(3L, change.getPolicyId());
        assertEquals(7L, change.getCourseId());
        assertEquals(2L, change.getStudentId());
        assertEquals("quiz", change.getComponentKey());
        assertEquals(new BigDecimal("80"), change.getOldScore());
        assertEquals(new BigDecimal("90"), change.getNewScore());
        assertEquals(1L, change.getOperatorId());
        assertEquals("补考调整", change.getReason());
        assertNotNull(change.getCreatedAt());
    }

    @Test
    @DisplayName("分数未变化或入参不完整 → 不写库")
    void record_skipsUnchangedOrInvalid() {
        service.record(7L, item(new BigDecimal("90")), new BigDecimal("90"),
                new BigDecimal("90"), 1L, null);
        service.record(null, item(new BigDecimal("90")), null, new BigDecimal("90"), 1L, null);
        verify(changeMapper, never()).insert(any(GradeItemChange.class));
    }

    @Test
    @DisplayName("写库异常被吞掉，不向调用方抛出")
    void record_swallowsFailure() {
        when(changeMapper.insert(any(GradeItemChange.class))).thenThrow(new RuntimeException("db down"));
        assertDoesNotThrow(() -> service.record(7L, item(new BigDecimal("90")), null,
                new BigDecimal("90"), 1L, null));
    }

    @Test
    @DisplayName("列表：按课程查询并回填学生/操作人姓名与维度名")
    void listByCourse_mapsNames() {
        GradeItemChange change = new GradeItemChange();
        change.setId(1L);
        change.setStudentId(2L);
        change.setOperatorId(1L);
        change.setComponentKey("quiz");
        change.setNewScore(new BigDecimal("90"));
        change.setCreatedAt(LocalDateTime.now());
        when(changeMapper.selectList(any())).thenReturn(List.of(change));

        GradePolicy policy = new GradePolicy();
        policy.setCourseId(7L);
        policy.setComponents("[{\"key\":\"quiz\",\"name\":\"章节测验\"}]");
        when(policyMapper.selectOne(any())).thenReturn(policy);

        User student = new User();
        student.setId(2L);
        student.setFullName("张三");
        User teacher = new User();
        teacher.setId(1L);
        teacher.setUsername("teacher01");
        when(userService.listByIds(any())).thenReturn(List.of(student, teacher));

        List<GradeAdjustmentVO> result = service.listByCourse(7L, 20);

        assertEquals(1, result.size());
        assertEquals("张三", result.get(0).getStudentName());
        assertEquals("章节测验", result.get(0).getComponentName());
        assertEquals("teacher01", result.get(0).getOperatorName(), "无全名时回落账号");
        assertEquals(new BigDecimal("90"), result.get(0).getNewScore());
    }
}
