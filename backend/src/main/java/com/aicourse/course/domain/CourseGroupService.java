package com.aicourse.course.domain;

import com.aicourse.course.model.CourseGroupVOs;
import org.springframework.security.core.Authentication;

/** 课程固定分组（V60）：教师建组/分配，学生查看自己所在组。 */
public interface CourseGroupService {

    CourseGroupVOs.BoardVO board(Long courseId, Authentication auth);

    CourseGroupVOs.GroupVO mine(Long courseId, Long studentId, Authentication auth);

    CourseGroupVOs.GroupVO create(Long courseId, String name, Authentication auth);

    CourseGroupVOs.GroupVO rename(Long courseId, Long groupId, String name, Authentication auth);

    void delete(Long courseId, Long groupId, Authentication auth);

    CourseGroupVOs.GroupVO setMembers(Long courseId, Long groupId, java.util.List<Long> studentIds,
                                      Authentication auth);

    CourseGroupVOs.BoardVO autoAssign(Long courseId, int groupCount, Authentication auth);
}
