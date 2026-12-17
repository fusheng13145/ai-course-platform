package com.aicourse.course.domain;

import com.aicourse.course.model.CourseCollaborator;
import com.aicourse.course.model.CourseHandoverRecord;

import java.util.List;

/**
 * 课程协作与负责人移交（V80 / SC-09）。
 *
 * <p>两件事放在同一个服务里，是因为它们共享三条不变量：</p>
 * <ol>
 *   <li>被授权/被移交的人必须是本院教师账号（与教学班主讲指派同一条规则）；</li>
 *   <li>负责人是「治理权」的唯一持有者，协作者只拿「内容编辑权」；</li>
 *   <li>负责人变更必须在同一事务里改 {@code courses.teacher_id} 与
 *       {@code teaching_classes.lead_teacher_id}，否则旧负责人会凭「教学班主讲」继续留在管理面。</li>
 * </ol>
 *
 * <p>本服务只做数据与规则，不做调用方鉴权（谁能调由 {@code CourseApplicationService} 负责）。</p>
 */
public interface CourseCollaborationService {

    /** 该用户是否是该课程的协作者。 */
    boolean isCollaborator(Long courseId, Long userId);

    /** 该用户作为协作者的课程ID集合（用于「我的课程」与可读课程并集）。 */
    List<Long> collaboratedCourseIds(Long userId);

    /** 课程协作者列表（按授权时间正序）。 */
    List<CourseCollaborator> listCollaborators(Long courseId);

    /**
     * 添加协作者。幂等：同一 (courseId, teacherId) 已存在时直接返回既有行。
     *
     * @param grantedBy 授予人（负责人或管理员）
     */
    CourseCollaborator addCollaborator(Long courseId, Long teacherId, Long grantedBy);

    /** 移除协作者。幂等：不存在时不报错。 */
    void removeCollaborator(Long courseId, Long userId);

    /**
     * 负责人移交：同事务完成
     * ① {@code courses.teacher_id} 变更；
     * ② 原负责人任主讲的该课程教学班改由新负责人主讲；
     * ③ 新负责人若在协作者名单中则移除（已是负责人，不再需要协作者授权）；
     * ④ 追加 {@code course_handover_records} 流水；
     * ⑤ 失效 {@code courses} 缓存。
     *
     * @return 新增的移交流水
     */
    CourseHandoverRecord handover(Long courseId, Long toTeacherId, String reason, Long operatorId);

    /** 课程移交流水（按时间正序）。 */
    List<CourseHandoverRecord> listHandoverRecords(Long courseId);
}