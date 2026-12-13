package com.aicourse.assessment.domain;

import com.aicourse.assessment.model.command.GroupTaskGradeDTO;
import com.aicourse.assessment.model.command.GroupTaskSaveDTO;
import com.aicourse.assessment.model.command.GroupTaskSubmissionDTO;
import com.aicourse.assessment.model.GroupTaskVOs;
import org.springframework.security.core.Authentication;

import com.aicourse.course.api.vo.TaskVO;
import java.util.List;

/** 分组任务（V61）：教师发布、按组提交、按组评分。 */
public interface GroupTaskService {

    List<GroupTaskVOs.TaskVO> listForTeacher(Long courseId, Authentication auth);

    GroupTaskVOs.TaskVO create(Long courseId, GroupTaskSaveDTO body, Authentication auth);

    GroupTaskVOs.TaskVO update(Long courseId, Long taskId, GroupTaskSaveDTO body, Authentication auth);

    void delete(Long courseId, Long taskId, Authentication auth);

    GroupTaskVOs.TaskVO publish(Long courseId, Long taskId, Authentication auth);

    GroupTaskVOs.TaskVO close(Long courseId, Long taskId, Authentication auth);

    GroupTaskVOs.BoardVO board(Long courseId, Long taskId, Authentication auth);

    GroupTaskVOs.GroupSubmissionVO grade(Long courseId, Long taskId, Long submissionId,
                                         GroupTaskGradeDTO body, Authentication auth);

    List<GroupTaskVOs.StudentTaskVO> listForStudent(Long courseId, Long studentId, Authentication auth);

    GroupTaskVOs.StudentTaskVO detailForStudent(Long courseId, Long taskId, Long studentId,
                                                Authentication auth);

    GroupTaskVOs.StudentTaskVO saveDraft(Long courseId, Long taskId, GroupTaskSubmissionDTO body,
                                         Long studentId, Authentication auth);

    GroupTaskVOs.StudentTaskVO submit(Long courseId, Long taskId, GroupTaskSubmissionDTO body,
                                      Long studentId, Authentication auth);
}
