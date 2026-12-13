package com.aicourse.course.model;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

/** 课程分组出参（V60）。 */
public final class CourseGroupVOs {

    private CourseGroupVOs() {
    }

    @Data
    public static class MemberVO {
        private Long studentId;
        private String name;
        private String studentNo;
        private String username;
    }

    @Data
    public static class GroupVO {
        private Long id;
        private Long courseId;
        private String name;
        private Integer sortOrder;
        private Integer memberCount;
        private List<MemberVO> members;
        private LocalDateTime createdAt;
    }

    @Data
    public static class CandidateVO {
        private Long studentId;
        private String name;
        private String studentNo;
        private String username;
        /** 已分组时为所在组ID，未分组为 null。 */
        private Long groupId;
    }

    @Data
    public static class BoardVO {
        private List<GroupVO> groups;
        private List<CandidateVO> candidates;
        private Integer ungroupedCount;
    }
}
