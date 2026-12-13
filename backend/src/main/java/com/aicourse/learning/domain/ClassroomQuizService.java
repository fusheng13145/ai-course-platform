package com.aicourse.learning.domain;

import com.aicourse.learning.model.ClassroomQuizVOs;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.Map;

/**
 * 随堂练习服务（L1-05）：教师发起/关闭/看分布，学生取题/提交。
 */
public interface ClassroomQuizService {

    ClassroomQuizVOs.ActivityVO create(Long courseId, String title, List<Long> questionIds,
                                       Integer timeLimitSeconds, Long userId, Authentication auth);

    List<ClassroomQuizVOs.ActivityVO> listByCourse(Long courseId, Long userId, Authentication auth);

    ClassroomQuizVOs.ActivityVO close(Long id, Long userId, Authentication auth);

    void delete(Long id, Long userId, Authentication auth);

    ClassroomQuizVOs.DistributionVO distribution(Long id, Long userId, Authentication auth);

    List<ClassroomQuizVOs.StudentActivityVO> listForStudent(Long courseId, Authentication auth);

    ClassroomQuizVOs.SubmitResultVO submit(Long id, Map<Long, String> answers,
                                           Integer timeSpent, Authentication auth);
}
