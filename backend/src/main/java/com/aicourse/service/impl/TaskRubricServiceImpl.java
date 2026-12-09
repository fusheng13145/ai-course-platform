package com.aicourse.service.impl;

import com.aicourse.common.ApiCode;
import com.aicourse.dto.TaskRubricSaveDTO;
import com.aicourse.entity.Task;
import com.aicourse.entity.TaskRubricCriterion;
import com.aicourse.exception.BusinessException;
import com.aicourse.mapper.TaskRubricCriterionMapper;
import com.aicourse.service.TaskRubricService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
public class TaskRubricServiceImpl implements TaskRubricService {

    private final TaskRubricCriterionMapper mapper;

    public TaskRubricServiceImpl(TaskRubricCriterionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<TaskRubricCriterion> listByTask(Long taskId) {
        if (taskId == null) {
            return List.of();
        }
        return mapper.selectList(new LambdaQueryWrapper<TaskRubricCriterion>()
                .eq(TaskRubricCriterion::getTaskId, taskId)
                .orderByAsc(TaskRubricCriterion::getSortOrder)
                .orderByAsc(TaskRubricCriterion::getId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<TaskRubricCriterion> replace(Long taskId, Task task, TaskRubricSaveDTO dto) {
        if (taskId == null || task == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "任务不存在");
        }
        if (dto == null || dto.getCriteria() == null || dto.getCriteria().isEmpty()) {
            mapper.delete(new LambdaQueryWrapper<TaskRubricCriterion>()
                    .eq(TaskRubricCriterion::getTaskId, taskId));
            return List.of();
        }
        BigDecimal total = BigDecimal.ZERO;
        List<TaskRubricCriterion> rows = new ArrayList<>();
        int index = 0;
        for (TaskRubricSaveDTO.Criterion criterion : dto.getCriteria()) {
            if (criterion == null || criterion.getName() == null || criterion.getName().isBlank()) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "分项名称不能为空");
            }
            if (criterion.getMaxScore() == null
                    || criterion.getMaxScore().compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "分项「" + criterion.getName().trim() + "」满分必须大于 0");
            }
            TaskRubricCriterion row = new TaskRubricCriterion();
            row.setTaskId(taskId);
            row.setName(criterion.getName().trim());
            row.setDescription(criterion.getDescription() == null ? null : criterion.getDescription().trim());
            row.setMaxScore(criterion.getMaxScore().setScale(2, RoundingMode.HALF_UP));
            Integer sortOrder = criterion.getSortOrder();
            row.setSortOrder(sortOrder != null ? sortOrder : Integer.valueOf(index));
            row.setCreatedAt(LocalDateTime.now());
            row.setUpdatedAt(LocalDateTime.now());
            total = total.add(row.getMaxScore());
            rows.add(row);
            index++;
        }
        BigDecimal taskMax = task.getMaxScore() == null ? new BigDecimal("100") : task.getMaxScore();
        if (total.compareTo(taskMax.setScale(2, RoundingMode.HALF_UP)) != 0) {
            throw new BusinessException(ApiCode.BAD_REQUEST,
                    "量规分项合计 " + total.stripTrailingZeros().toPlainString()
                            + " 必须等于任务满分 " + taskMax.stripTrailingZeros().toPlainString());
        }
        rows.sort(Comparator.comparing(TaskRubricCriterion::getSortOrder,
                Comparator.nullsLast(Integer::compareTo)));
        mapper.delete(new LambdaQueryWrapper<TaskRubricCriterion>()
                .eq(TaskRubricCriterion::getTaskId, taskId));
        for (TaskRubricCriterion row : rows) {
            mapper.insert(row);
        }
        return rows;
    }
}
