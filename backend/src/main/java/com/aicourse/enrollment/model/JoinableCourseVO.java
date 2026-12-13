package com.aicourse.enrollment.model;

import com.aicourse.enrollment.model.TeachingClassOptionVO;

import com.aicourse.course.model.Course;
import lombok.Data;

import java.util.List;

/**
 * 学生端「可加入课程」出参。
 *
 * <p>只暴露加入决策需要的字段，并且只由服务端判定「已过审、启用、未结课、有启用教学班、
 * 未满员、未加入」。前端不再自行拉全量课程目录过滤，避免把草稿课/他人课误列为可加入。</p>
 */
@Data
public class JoinableCourseVO {

    private Long id;
    private String name;
    private String code;
    private String semester;
    private String enrollmentType;
    private Integer maxStudents;
    private List<TeachingClassOptionVO> teachingClasses;

    public static JoinableCourseVO from(Course course, List<TeachingClassOptionVO> teachingClasses) {
        JoinableCourseVO vo = new JoinableCourseVO();
        vo.setId(course.getId());
        vo.setName(course.getName());
        vo.setCode(course.getCode());
        vo.setSemester(course.getSemester());
        vo.setEnrollmentType(course.getEnrollmentType());
        vo.setMaxStudents(course.getMaxStudents());
        vo.setTeachingClasses(teachingClasses);
        return vo;
    }
}
