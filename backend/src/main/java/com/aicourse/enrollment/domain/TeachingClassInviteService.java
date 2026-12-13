package com.aicourse.enrollment.domain;

import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.enrollment.model.TeachingClassInviteVO;

/** 教学班邀请码：生成、停用、查询与按码加入。 */
public interface TeachingClassInviteService {

    /** 读取邀请码（课程负责人/本班主讲/管理员可读）。 */
    TeachingClassInviteVO get(Long teachingClassId, Long operatorId);

    /** 生成或重置邀请码（课程负责人/本班主讲），有效期 1–30 天。 */
    TeachingClassInviteVO generate(Long teachingClassId, Long operatorId, int days);

    /** 停用邀请码（课程负责人/本班主讲）。 */
    void revoke(Long teachingClassId, Long operatorId);

    /** 学生按邀请码加入；仍走既有选课状态机。 */
    CourseEnrollment joinByCode(Long studentId, String code, String ip);
}
