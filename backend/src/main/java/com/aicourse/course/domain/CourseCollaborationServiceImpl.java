package com.aicourse.course.domain;

import com.aicourse.course.infrastructure.CourseCollaboratorMapper;
import com.aicourse.course.infrastructure.CourseHandoverRecordMapper;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseCollaborator;
import com.aicourse.course.model.CourseHandoverRecord;
import com.aicourse.enrollment.infrastructure.TeachingClassMapper;
import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.shared.security.CourseTeacherPolicy;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Caching;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/**
 * 课程协作与负责人移交实现（V80 / SC-09）。
 */
@Service
public class CourseCollaborationServiceImpl implements CourseCollaborationService {

    /** 移交原因上限，与 {@code course_handover_records.reason VARCHAR(500)} 对齐。 */
    private static final int REASON_MAX_LENGTH = 500;

    private final CourseCollaboratorMapper collaboratorMapper;
    private final CourseHandoverRecordMapper handoverRecordMapper;
    private final CourseMapper courseMapper;
    private final TeachingClassMapper teachingClassMapper;
    private final CourseTeacherPolicy courseTeacherPolicy;

    public CourseCollaborationServiceImpl(CourseCollaboratorMapper collaboratorMapper,
                                          CourseHandoverRecordMapper handoverRecordMapper,
                                          CourseMapper courseMapper,
                                          TeachingClassMapper teachingClassMapper,
                                          CourseTeacherPolicy courseTeacherPolicy) {
        this.collaboratorMapper = collaboratorMapper;
        this.handoverRecordMapper = handoverRecordMapper;
        this.courseMapper = courseMapper;
        this.teachingClassMapper = teachingClassMapper;
        this.courseTeacherPolicy = courseTeacherPolicy;
    }

    @Override
    public boolean isCollaborator(Long courseId, Long userId) {
        if (courseId == null || userId == null) {
            return false;
        }
        return collaboratorMapper.selectCount(new LambdaQueryWrapper<CourseCollaborator>()
                .eq(CourseCollaborator::getCourseId, courseId)
                .eq(CourseCollaborator::getUserId, userId)) > 0;
    }

    @Override
    public List<Long> collaboratedCourseIds(Long userId) {
        if (userId == null) {
            return List.of();
        }
        return collaboratorMapper.selectList(new LambdaQueryWrapper<CourseCollaborator>()
                        .eq(CourseCollaborator::getUserId, userId))
                .stream()
                .map(CourseCollaborator::getCourseId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    @Override
    public List<CourseCollaborator> listCollaborators(Long courseId) {
        if (courseId == null) {
            return List.of();
        }
        return collaboratorMapper.selectList(new LambdaQueryWrapper<CourseCollaborator>()
                .eq(CourseCollaborator::getCourseId, courseId)
                .orderByAsc(CourseCollaborator::getCreatedAt)
                .orderByAsc(CourseCollaborator::getId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CourseCollaborator addCollaborator(Long courseId, Long teacherId, Long grantedBy) {
        Course course = requireCourse(courseId);
        if (teacherId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "协作者不能为空");
        }
        if (teacherId.equals(course.getTeacherId())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "课程负责人无需添加为协作者");
        }
        courseTeacherPolicy.assertTeacherInCourseCollege(course, teacherId, "协作者");
        CourseCollaborator existing = collaboratorMapper.selectOne(new LambdaQueryWrapper<CourseCollaborator>()
                .eq(CourseCollaborator::getCourseId, courseId)
                .eq(CourseCollaborator::getUserId, teacherId));
        if (existing != null) {
            return existing;
        }
        CourseCollaborator row = new CourseCollaborator();
        row.setCourseId(courseId);
        row.setUserId(teacherId);
        row.setGrantedBy(grantedBy);
        collaboratorMapper.insert(row);
        return row;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void removeCollaborator(Long courseId, Long userId) {
        if (courseId == null || userId == null) {
            return;
        }
        collaboratorMapper.delete(new LambdaQueryWrapper<CourseCollaborator>()
                .eq(CourseCollaborator::getCourseId, courseId)
                .eq(CourseCollaborator::getUserId, userId));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    @Caching(evict = {
            @CacheEvict(cacheNames = "courses", key = "#courseId"),
            @CacheEvict(cacheNames = "courses", key = "'all'")
    })
    public CourseHandoverRecord handover(Long courseId, Long toTeacherId, String reason, Long operatorId) {
        Course course = requireCourse(courseId);
        if (toTeacherId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "新负责人不能为空");
        }
        Long fromTeacherId = course.getTeacherId();
        if (toTeacherId.equals(fromTeacherId)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "新负责人与当前负责人相同，无需移交");
        }
        courseTeacherPolicy.assertTeacherInCourseCollege(course, toTeacherId, "新负责人");
        String normalizedReason = normalizeReason(reason);

        // ① 课程负责人变更（只改 teacher_id，其余字段不动）
        Course patch = new Course();
        patch.setId(courseId);
        patch.setTeacherId(toTeacherId);
        courseMapper.updateById(patch);

        // ② 原负责人任主讲的该课程教学班随移交转给新负责人——
        //    不转的话旧负责人仍凭「教学班主讲」通过 CourseAccessControl 留在内容管理面。
        int transferredClasses = teachingClassMapper.update(null, new LambdaUpdateWrapper<TeachingClass>()
                .eq(TeachingClass::getCourseId, courseId)
                .eq(TeachingClass::getLeadTeacherId, fromTeacherId)
                .set(TeachingClass::getLeadTeacherId, toTeacherId));

        // ③ 新负责人若在协作者名单里，移交后不再需要协作者授权
        collaboratorMapper.delete(new LambdaQueryWrapper<CourseCollaborator>()
                .eq(CourseCollaborator::getCourseId, courseId)
                .eq(CourseCollaborator::getUserId, toTeacherId));

        // ④ 只增不改的移交流水
        CourseHandoverRecord record = new CourseHandoverRecord();
        record.setCourseId(courseId);
        record.setFromTeacherId(fromTeacherId);
        record.setToTeacherId(toTeacherId);
        record.setReason(normalizedReason);
        record.setTransferredClasses(Math.max(transferredClasses, 0));
        record.setOperatorId(operatorId);
        handoverRecordMapper.insert(record);
        return record;
    }

    @Override
    public List<CourseHandoverRecord> listHandoverRecords(Long courseId) {
        if (courseId == null) {
            return List.of();
        }
        return handoverRecordMapper.selectList(new LambdaQueryWrapper<CourseHandoverRecord>()
                .eq(CourseHandoverRecord::getCourseId, courseId)
                .orderByAsc(CourseHandoverRecord::getCreatedAt)
                .orderByAsc(CourseHandoverRecord::getId));
    }

    private Course requireCourse(Long courseId) {
        if (courseId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "课程ID不能为空");
        }
        Course course = courseMapper.selectById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在");
        }
        return course;
    }

    private String normalizeReason(String reason) {
        if (reason == null) {
            return null;
        }
        String trimmed = reason.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > REASON_MAX_LENGTH) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "移交原因不能超过 " + REASON_MAX_LENGTH + " 字");
        }
        return trimmed;
    }
}