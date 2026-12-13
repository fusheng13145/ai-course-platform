package com.aicourse.enrollment.domain;

import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.enrollment.model.JoinableCourseVO;
import com.aicourse.enrollment.model.PendingEnrollmentVO;
import com.baomidou.mybatisplus.extension.service.IService;

import java.util.List;


/**
 * 课程选课接口：相关业务逻辑入口，提供增删改查与编排能力。
 */
public interface CourseEnrollmentService extends IService<CourseEnrollment> {

    /**
     * 报名课程（/enrollments 接口业务下沉）：
     * 有效报名查重 → 软退课记录恢复 → 按课程报名类型判定审核状态后新建。
     *
     * @param studentId 学生ID
     * @param courseId  课程ID
     * @return 报名记录
     */
    CourseEnrollment enroll(Long studentId, Long courseId);

    /**
     * 报名课程（可指定教学班，V14 / B-12-P-08 WP5）。
     *
     * <p>教学班解析口径：显式传入时必须属于该课程且状态 ACTIVE；
     * 未传时课程下恰有一个 ACTIVE 教学班则自动选中，多个则 400 要求显式选择，
     * 一个都没有则 409。</p>
     *
     * @param studentId       学生ID
     * @param courseId        课程ID
     * @param teachingClassId 教学班ID，可为 null
     * @return 报名记录
     */
    CourseEnrollment enroll(Long studentId, Long courseId, Long teachingClassId);

    /**
     * 学生加入课程（/student/courses/{courseId}/enroll 接口业务下沉）：
     * 校验课程存在与未重复加入后新建有效报名记录。
     *
     * @param studentId 学生ID
     * @param courseId  课程ID
     * @return 报名记录
     */
    CourseEnrollment enrollStudent(Long studentId, Long courseId);

    /**
     * 学生加入课程（可指定教学班，V14 / B-12-P-08 WP5）。
     *
     * @param studentId       学生ID
     * @param courseId        课程ID
     * @param teachingClassId 教学班ID，可为 null
     * @return 报名记录（含 APPROVED/PENDING，供前端区分“已加入”与“已提交申请”）
     */
    CourseEnrollment enrollStudent(Long studentId, Long courseId, Long teachingClassId);

    /**
     * 学生端可加入课程：服务端按与 {@code enrollStudent} 同一口径筛出
     * 「已过审、启用、未结课、有启用教学班、未满员、未加入」的课程。
     */
    List<JoinableCourseVO> listJoinableCourses(Long studentId);

    /** 学生端待审核选课申请。 */
    List<PendingEnrollmentVO> listPendingEnrollments(Long studentId);

    /**
     * 学生软退课（/enrollments/{id} 与 /student/courses/{courseId}/enroll 共用）：
     * 校验报名记录归属，把状态推进到 CANCELLED 并置 isActive=false。
     *
     * @param id     报名记录ID
     * @param userId 操作人ID（必须是该记录的学生本人）
     */
    void unenroll(Long id, Long userId);

    /**
     * 取消已通过选课（学生 / 教师 / 管理员共用）。
     *
     * <p>只允许 PENDING / APPROVED 的有效记录；取消后 approvalStatus=CANCELLED、
     * isActive=false，并记录操作人、时间与原因。重复取消、已结课、已驳回均拒绝。</p>
     *
     * @param id         报名记录ID
     * @param operatorId 操作人ID
     * @param reason     取消原因（2–200 字符）
     * @return 取消后的记录
     */
    CourseEnrollment cancelEnrollment(Long id, Long operatorId, String reason);

    /**
     * 学生按课程取消（/student/courses/{courseId}/enroll 业务下沉）。
     *
     * @param studentId 学生ID
     * @param courseId  课程ID
     * @param reason    取消原因
     * @return 取消后的记录
     */
    CourseEnrollment cancelByCourse(Long studentId, Long courseId, String reason);

    /**
     * 判断学生是否为课程**有效成员**（选课有效 is_active=1 且审批通过 approval_status=APPROVED）。
     *
     * <p>用于所有「以课程成员身份获得的权利」的统一判定：资源下载、参加考试等。
     * 语义收口原因（2026-09-14）：此前各处自行按 {@code is_active=1} 判权，
     * 会让**待审批(PENDING)**、甚至历史上**已驳回**的报名记录获得成员权利；
     * 审批型课程（enrollment_type=APPROVAL）必须在教师审批通过后才算成员。</p>
     */
    boolean hasApprovedEnrollment(Long studentId, Long courseId);

    /**
     * 取学生在某课程的有效且审批通过选课记录所属教学班。
     *
     * @return 教学班 ID；无有效选课或历史数据未绑定教学班时返回 null
     */
    Long studentTeachingClassId(Long studentId, Long courseId);

    /**
     * 判断某学生是否为**某教师的在读学生**：该教师名下存在≥1门课程，且该学生在其中
     * 至少一门课程上持有**有效且审批通过**的选课记录（同 {@link #hasApprovedEnrollment} 口径：
     * {@code is_active=1 AND approval_status='APPROVED'}）。
     *
     * <p>用途（修复 B2 残留，2026-09-14）：查重控制器按 {@code studentId} 出学生查重历史的读端点
     * （{@code GET /plagiarism-checks/student/{studentId}}）此前仅按角色放行，任何教师可读取
     * **非本人学生**（甚至全平台任意学生）的查重记录，构成水平越权 / IDOR。此方法为教师侧
     * 提供「教师—学生」归属判定的服务层入口，避免控制器层直接依赖 mapper
     * （遵守 {@code ArchitectureTest} 的分层约束）。</p>
     *
     * @param studentId 学生ID
     * @param teacherId 教师ID（课程归属教师）
     * @return 该学生是否至少在该教师的一门课程上有效选课且审批通过
     */
    boolean hasApprovedEnrollmentWithTeacher(Long studentId, Long teacherId);
}
