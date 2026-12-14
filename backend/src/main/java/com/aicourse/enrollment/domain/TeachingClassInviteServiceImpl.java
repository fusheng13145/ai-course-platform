package com.aicourse.enrollment.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.enrollment.model.TeachingClass;
import com.aicourse.enrollment.model.TeachingClassInviteLog;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.enrollment.infrastructure.TeachingClassInviteLogMapper;
import com.aicourse.enrollment.infrastructure.TeachingClassMapper;
import com.aicourse.shared.security.TeachingClassAccessControl;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.enrollment.domain.TeachingClassInviteService;
import com.aicourse.enrollment.model.TeachingClassInviteVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;

/** 教学班邀请码实现：码只是入口，所有准入判定仍由既有的选课状态机承担。 */
@Service
public class TeachingClassInviteServiceImpl implements TeachingClassInviteService {

    private static final String STATUS_ACTIVE = "ACTIVE";
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 10;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final TeachingClassMapper teachingClassMapper;
    private final TeachingClassInviteLogMapper inviteLogMapper;
    private final TeachingClassAccessControl accessControl;
    private final CourseEnrollmentService enrollmentService;

    public TeachingClassInviteServiceImpl(TeachingClassMapper teachingClassMapper,
                                          TeachingClassInviteLogMapper inviteLogMapper,
                                          TeachingClassAccessControl accessControl,
                                          CourseEnrollmentService enrollmentService) {
        this.teachingClassMapper = teachingClassMapper;
        this.inviteLogMapper = inviteLogMapper;
        this.accessControl = accessControl;
        this.enrollmentService = enrollmentService;
    }

    @Override
    public TeachingClassInviteVO get(Long teachingClassId, Long operatorId) {
        TeachingClass teachingClass = accessControl.assertRosterRead(teachingClassId, operatorId);
        return TeachingClassInviteVO.from(teachingClass);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TeachingClassInviteVO generate(Long teachingClassId, Long operatorId, int days) {
        TeachingClass teachingClass = accessControl.assertRosterManage(teachingClassId, operatorId);
        if (!STATUS_ACTIVE.equalsIgnoreCase(teachingClass.getStatus())) {
            throw new BusinessException(ApiCode.CONFLICT, "教学班未启用，暂不能生成邀请码");
        }
        if (days < 1 || days > 30) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "邀请码有效期需为 1–30 天");
        }
        String code = nextUniqueCode();
        teachingClass.setInviteCode(code);
        teachingClass.setInviteExpiresAt(LocalDateTime.now().plusDays(days));
        teachingClass.setInviteEnabled(true);
        teachingClassMapper.updateById(teachingClass);
        writeLog(teachingClassId, code, "GENERATE", operatorId, null, null);
        return TeachingClassInviteVO.from(teachingClass);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long teachingClassId, Long operatorId) {
        TeachingClass teachingClass = accessControl.assertRosterManage(teachingClassId, operatorId);
        String oldCode = teachingClass.getInviteCode();
        // MyBatis-Plus updateById 默认忽略 null，必须显式 set 才能把码与有效期清空。
        teachingClassMapper.update(null, new LambdaUpdateWrapper<TeachingClass>()
                .eq(TeachingClass::getId, teachingClassId)
                .set(TeachingClass::getInviteCode, null)
                .set(TeachingClass::getInviteExpiresAt, null)
                .set(TeachingClass::getInviteEnabled, false));
        if (oldCode != null) {
            writeLog(teachingClassId, oldCode, "REVOKE", operatorId, null, null);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public CourseEnrollment joinByCode(Long studentId, String code, String ip) {
        String normalized = normalize(code);
        if (normalized.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "请输入邀请码");
        }
        TeachingClass teachingClass = teachingClassMapper.selectOne(
                new LambdaQueryWrapper<TeachingClass>().eq(TeachingClass::getInviteCode, normalized));
        if (teachingClass == null
                || Boolean.FALSE.equals(teachingClass.getInviteEnabled())
                || teachingClass.getInviteExpiresAt() == null
                || !teachingClass.getInviteExpiresAt().isAfter(LocalDateTime.now())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "邀请码无效或已过期");
        }
        if (!STATUS_ACTIVE.equalsIgnoreCase(teachingClass.getStatus())) {
            throw new BusinessException(ApiCode.CONFLICT, "该教学班未启用，暂不能加入");
        }
        CourseEnrollment enrollment = enrollmentService.enrollStudent(
                studentId, teachingClass.getCourseId(), teachingClass.getId());
        writeLog(teachingClass.getId(), normalized, "JOIN", null, studentId, ip);
        return enrollment;
    }

    private String nextUniqueCode() {
        for (int attempt = 0; attempt < 8; attempt++) {
            String code = randomCode();
            Long count = teachingClassMapper.selectCount(
                    new LambdaQueryWrapper<TeachingClass>().eq(TeachingClass::getInviteCode, code));
            if (count == null || count == 0) {
                return code;
            }
        }
        throw new BusinessException(ApiCode.CONFLICT, "邀请码生成冲突，请重试");
    }

    private String randomCode() {
        StringBuilder builder = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            builder.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }

    private String normalize(String code) {
        return code == null ? "" : code.trim().toUpperCase().replace("-", "").replace(" ", "");
    }

    private void writeLog(Long teachingClassId, String code, String action,
                          Long operatorId, Long studentId, String ip) {
        TeachingClassInviteLog log = new TeachingClassInviteLog();
        log.setTeachingClassId(teachingClassId);
        log.setInviteCode(code);
        log.setAction(action);
        log.setOperatorId(operatorId);
        log.setStudentId(studentId);
        log.setIp(ip);
        inviteLogMapper.insert(log);
    }
}
