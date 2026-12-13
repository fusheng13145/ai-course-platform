package com.aicourse.learning.model;

import com.aicourse.learning.model.ClassroomRushActivity;
import java.time.LocalDateTime;
import java.util.List;
import lombok.Data;

/**
 * 课堂活动出参：抢答活动与随机选人结果。
 */
public final class ClassroomActivityVOs {

    private ClassroomActivityVOs() {
    }

    /** 抢答活动出参。 */
    @Data
    public static class RushVO {
        private Long id;
        private Long courseId;
        private String question;
        private String status;
        private Long winnerId;
        private String winnerName;
        private LocalDateTime winnerAt;
        private LocalDateTime createdAt;
        private LocalDateTime closedAt;

        public static RushVO from(ClassroomRushActivity activity) {
            if (activity == null) {
                return null;
            }
            RushVO vo = new RushVO();
            vo.setId(activity.getId());
            vo.setCourseId(activity.getCourseId());
            vo.setQuestion(activity.getQuestion());
            vo.setStatus(activity.getStatus());
            vo.setWinnerId(activity.getWinnerId());
            vo.setWinnerAt(activity.getWinnerAt());
            vo.setCreatedAt(activity.getCreatedAt());
            vo.setClosedAt(activity.getClosedAt());
            return vo;
        }

        public static List<RushVO> from(List<ClassroomRushActivity> activities) {
            return activities == null ? List.of() : activities.stream().map(RushVO::from).toList();
        }
    }

    /** 随机选人结果：只给教师端，含学生姓名与学号。 */
    @Data
    public static class RandomStudentVO {
        private Long studentId;
        private String name;
        private String username;
        private String studentNo;
    }
}
