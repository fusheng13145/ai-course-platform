package com.aicourse.service;

import com.aicourse.dto.TaskRubricSaveDTO;
import com.aicourse.entity.TaskRubricCriterion;
import com.aicourse.entity.Task;

import java.util.List;

/** 任务评分量规（L0-05）。 */
public interface TaskRubricService {

    List<TaskRubricCriterion> listByTask(Long taskId);

    List<TaskRubricCriterion> replace(Long taskId, Task task, TaskRubricSaveDTO dto);
}
