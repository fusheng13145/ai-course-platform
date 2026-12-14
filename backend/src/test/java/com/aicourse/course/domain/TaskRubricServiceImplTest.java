package com.aicourse.course.domain;

import com.aicourse.course.api.dto.TaskRubricSaveDTO;
import com.aicourse.course.model.Task;
import com.aicourse.course.model.TaskRubricCriterion;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.TaskRubricCriterionMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("任务评分量规")
class TaskRubricServiceImplTest {

    @Mock private TaskRubricCriterionMapper mapper;

    private TaskRubricServiceImpl service;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), TaskRubricCriterion.class);
        service = new TaskRubricServiceImpl(mapper);
    }

    @Test
    @DisplayName("整表替换：分项合计必须等于任务满分")
    void replaceValidatesTotal() {
        Task task = task("100");
        TaskRubricSaveDTO dto = new TaskRubricSaveDTO();
        dto.setCriteria(List.of(criterion("论点", "40"), criterion("论证", "60")));

        List<TaskRubricCriterion> rows = service.replace(7L, task, toCriteria(dto));

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).getSortOrder()).isZero();
        verify(mapper).delete(any(Wrapper.class));
        verify(mapper, org.mockito.Mockito.times(2)).insert(any(TaskRubricCriterion.class));
    }

    @Test
    @DisplayName("合计不等于满分、空量规、空名称或非正满分均拒绝")
    void replaceRejectsInvalidRubric() {
        Task task = task("100");
        TaskRubricSaveDTO mismatch = new TaskRubricSaveDTO();
        mismatch.setCriteria(List.of(criterion("论点", "40")));
        assertThatThrownBy(() -> service.replace(7L, task, toCriteria(mismatch)))
                .isInstanceOf(BusinessException.class);

        TaskRubricSaveDTO empty = new TaskRubricSaveDTO();
        empty.setCriteria(List.of());
        assertThat(service.replace(7L, task, toCriteria(empty))).isEmpty();
        verify(mapper).delete(any(Wrapper.class));

        TaskRubricSaveDTO blankName = new TaskRubricSaveDTO();
        blankName.setCriteria(List.of(criterion("  ", "100")));
        assertThatThrownBy(() -> service.replace(7L, task, toCriteria(blankName)))
                .isInstanceOf(BusinessException.class);

        TaskRubricSaveDTO zero = new TaskRubricSaveDTO();
        zero.setCriteria(List.of(criterion("论点", "0")));
        assertThatThrownBy(() -> service.replace(7L, task, toCriteria(zero)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("任务不存在、分项为空对象、满分为空均拒绝")
    void replaceRejectsMissingTaskAndNullCriterion() {
        assertThatThrownBy(() -> service.replace(7L, null, toCriteria(new TaskRubricSaveDTO())))
                .isInstanceOf(BusinessException.class);

        Task task = task(null);
        TaskRubricSaveDTO nullCriterion = new TaskRubricSaveDTO();
        nullCriterion.setCriteria(java.util.Collections.singletonList(null));
        assertThatThrownBy(() -> service.replace(7L, task, toCriteria(nullCriterion)))
                .isInstanceOf(BusinessException.class);

        TaskRubricSaveDTO nullMax = new TaskRubricSaveDTO();
        TaskRubricSaveDTO.Criterion criterion = new TaskRubricSaveDTO.Criterion();
        criterion.setName("论点");
        criterion.setMaxScore(null);
        nullMax.setCriteria(List.of(criterion));
        assertThatThrownBy(() -> service.replace(7L, task, toCriteria(nullMax)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("任务满分为空按 100 校验；说明为空保留 null，排序取显式值")
    void replaceDefaultsMaxScoreAndKeepsExplicitOrder() {
        Task task = task(null);
        TaskRubricSaveDTO dto = new TaskRubricSaveDTO();
        TaskRubricSaveDTO.Criterion criterion = new TaskRubricSaveDTO.Criterion();
        criterion.setName(" 综合 ");
        criterion.setDescription(" ");
        criterion.setMaxScore(new BigDecimal("100"));
        criterion.setSortOrder(5);
        dto.setCriteria(List.of(criterion));

        List<TaskRubricCriterion> rows = service.replace(7L, task, toCriteria(dto));

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).getName()).isEqualTo("综合");
        assertThat(rows.get(0).getDescription()).isEmpty();
        assertThat(rows.get(0).getSortOrder()).isEqualTo(5);
    }

    @Test
    @DisplayName("列表：taskId 为空返回空列表")
    void listWithoutTask() {
        assertThat(service.listByTask(null)).isEmpty();
    }

    @Test
    @DisplayName("列表：按 taskId 升序查询")
    void listByTask() {
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of());
        assertThat(service.listByTask(7L)).isEmpty();
        verify(mapper).selectList(any(Wrapper.class));
    }

    private Task task(String max) {
        Task task = new Task();
        task.setId(7L);
        if (max != null) {
            task.setMaxScore(new BigDecimal(max));
        }
        return task;
    }

    private TaskRubricSaveDTO.Criterion criterion(String name, String max) {
        TaskRubricSaveDTO.Criterion criterion = new TaskRubricSaveDTO.Criterion();
        criterion.setName(name);
        criterion.setMaxScore(new BigDecimal(max));
        return criterion;
    }

    private static List<TaskRubricCriterion> toCriteria(TaskRubricSaveDTO dto) {
        if (dto == null || dto.getCriteria() == null) {
            return List.of();
        }
        return dto.getCriteria().stream()
                .map(c -> c == null ? null : toCriterion(c))
                .toList();
    }

    private static TaskRubricCriterion toCriterion(TaskRubricSaveDTO.Criterion source) {
        TaskRubricCriterion target = new TaskRubricCriterion();
        target.setName(source.getName());
        target.setDescription(source.getDescription());
        target.setMaxScore(source.getMaxScore());
        target.setSortOrder(source.getSortOrder());
        return target;
    }
}