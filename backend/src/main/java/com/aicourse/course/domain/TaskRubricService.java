package com.aicourse.course.domain;

import com.aicourse.course.model.Task;
import com.aicourse.course.model.TaskRubricCriterion;

import java.util.List;

/** 任务评分量规（L0-05）。 */
public interface TaskRubricService {

    List<TaskRubricCriterion> listByTask(Long taskId);

    /** 整表替换：入参为接口层映射后的领域对象，领域层不依赖请求 DTO。 */
    List<TaskRubricCriterion> replace(Long taskId, Task task, List<TaskRubricCriterion> criteria);
}
