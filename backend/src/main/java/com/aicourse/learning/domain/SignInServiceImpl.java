package com.aicourse.learning.domain;

import com.aicourse.learning.model.InteractionVOs;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.security.AccessSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aicourse.course.model.Course;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.learning.model.SignIn;
import com.aicourse.learning.model.SignInRecord;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.enrollment.infrastructure.CourseEnrollmentMapper;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.learning.infrastructure.SignInMapper;
import com.aicourse.learning.infrastructure.SignInRecordMapper;
import com.aicourse.learning.domain.SignInService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 课堂签到服务实现
 */
@Service
public class SignInServiceImpl extends ServiceImpl<SignInMapper, SignIn> implements SignInService {

    private static final Logger log = LoggerFactory.getLogger(SignInServiceImpl.class);

    private final CourseMapper courseMapper;
    private final SignInRecordMapper signInRecordMapper;
    private final CourseEnrollmentMapper enrollmentMapper;
    private final com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent gradeAutoRecalc;
    private final com.aicourse.learning.domain.ClassroomActivityNotifier activityNotifier;

    public SignInServiceImpl(CourseMapper courseMapper, SignInRecordMapper signInRecordMapper,
                             CourseEnrollmentMapper enrollmentMapper,
                             com.aicourse.assessment.domain.grade.GradeAutoRecalcComponent gradeAutoRecalc,
                             com.aicourse.learning.domain.ClassroomActivityNotifier activityNotifier) {
        this.courseMapper = courseMapper;
        this.signInRecordMapper = signInRecordMapper;
        this.enrollmentMapper = enrollmentMapper;
        this.gradeAutoRecalc = gradeAutoRecalc;
        this.activityNotifier = activityNotifier;
    }


    /** 创建签到 */
    @Override
    public SignIn createSignIn(SignIn signIn, Long userId, Authentication auth) {
        log.info("创建签到");

        assertCourseOwner(signIn.getCourseId(), userId, auth);
        if (signIn.getType() == null || signIn.getType().isBlank()) {
            signIn.setType(SignIn.TYPE_NORMAL);
        } else {
            signIn.setType(signIn.getType().trim().toUpperCase());
        }
        normalizeLocationSetup(signIn);
        signIn.setCreatorId(userId);
        signIn.setStatus(SignIn.STATUS_PENDING);
        signIn.setSignCode(UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        this.save(signIn);
        return signIn;
    }


    /** 发布签到 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SignIn publish(Long id, Long userId, Authentication auth) {
        log.info("发布签到");

        SignIn signIn = getDetail(id);
        assertCourseOwner(signIn.getCourseId(), userId, auth);
        if (!SignIn.STATUS_PENDING.equals(signIn.getStatus())) {
            throw new BusinessException("仅待开始的签到可以发布");
        }
        signIn.setStatus(SignIn.STATUS_ONGOING);
        signIn.setStartedAt(LocalDateTime.now());
        this.updateById(signIn);
        activityNotifier.notifyPublished(signIn.getCourseId(), "SIGN_IN", signIn.getId(),
                "课堂签到", signIn.getTitle(), "/student/sign-in/" + signIn.getId());
        return signIn;
    }


    /** 关闭签到 */
    @Override
    public SignIn close(Long id, Long userId, Authentication auth) {
        SignIn signIn = requireOngoingCheck(id, userId, auth, true);
        signIn.setStatus(SignIn.STATUS_CLOSED);
        signIn.setClosedAt(LocalDateTime.now());
        this.updateById(signIn);
        // 签到只在 CLOSED 后计入出勤率：关闭即自动重算全班成绩（SIGN_IN 维度）
        gradeAutoRecalc.recalcCourseAfterCommit(signIn.getCourseId());
        return signIn;
    }


    /** 查询签到 */
    @Override
    public SignIn getDetail(Long id) {
        SignIn signIn = this.getById(id);
        if (signIn == null) {
            throw new BusinessException("签到活动不存在");
        }
        return signIn;
    }

    @Override
    public SignIn getStudentDetail(Long id, Long userId) {
        SignIn signIn = getDetail(id);
        assertStudentEnrolled(signIn.getCourseId(), userId);
        return signIn;
    }

    @Override
    public long countSigned(Long id) {
        return signInRecordMapper.selectCount(new LambdaQueryWrapper<SignInRecord>()
                .eq(SignInRecord::getSignInId, id)
                .in(SignInRecord::getStatus, SignInRecord.STATUS_SIGNED, SignInRecord.STATUS_LATE));
    }

    @Override
    public long countEnrolled(Long courseId) {
        return enrollmentMapper.selectCount(new LambdaQueryWrapper<CourseEnrollment>()
                .eq(CourseEnrollment::getCourseId, courseId)
                .eq(CourseEnrollment::getIsActive, true));
    }

    @Override
    public Map<Long, Long> countSignedByCourse(Long courseId) {
        List<SignIn> signs = this.list(new LambdaQueryWrapper<SignIn>()
                .eq(SignIn::getCourseId, courseId));
        if (signs.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = signs.stream().map(SignIn::getId).toList();
        List<SignInRecord> records = signInRecordMapper.selectList(new LambdaQueryWrapper<SignInRecord>()
                .in(SignInRecord::getSignInId, ids)
                .in(SignInRecord::getStatus, SignInRecord.STATUS_SIGNED, SignInRecord.STATUS_LATE));
        Map<Long, Long> counts = new HashMap<>();
        for (SignInRecord record : records) {
            counts.merge(record.getSignInId(), 1L, Long::sum);
        }
        return counts;
    }


    /** 查询签到 */
    @Override
    public List<SignIn> listByCourse(Long courseId, Long userId, Authentication auth) {
        assertCourseOwner(courseId, userId, auth);
        LambdaQueryWrapper<SignIn> qw = new LambdaQueryWrapper<SignIn>()
                .eq(SignIn::getCourseId, courseId)
                .orderByDesc(SignIn::getCreatedAt);
        return this.list(qw);
    }

    /**
     * 学生课程签到列表：只返回本人已选课程的活动，并用一次查询回填本人签到状态。
     */
    @Override
    public List<com.aicourse.learning.model.InteractionVOs.StudentSignInVO> listStudentByCourse(Long courseId, Long userId) {
        assertStudentEnrolled(courseId, userId);
        List<SignIn> activities = this.list(new LambdaQueryWrapper<SignIn>()
                .eq(SignIn::getCourseId, courseId)
                .ne(SignIn::getStatus, SignIn.STATUS_PENDING)
                .orderByDesc(SignIn::getCreatedAt));
        if (activities.isEmpty()) {
            return List.of();
        }
        List<SignInRecord> mine = signInRecordMapper.selectList(new LambdaQueryWrapper<SignInRecord>()
                .eq(SignInRecord::getStudentId, userId)
                .in(SignInRecord::getSignInId, activities.stream().map(SignIn::getId).toList()));
        Map<Long, SignInRecord> byActivity = new HashMap<>();
        if (mine != null) {
            mine.forEach(record -> byActivity.put(record.getSignInId(), record));
        }
        return activities.stream()
                .map(activity -> com.aicourse.learning.model.InteractionVOs.StudentSignInVO.from(
                        activity, byActivity.get(activity.getId())))
                .toList();
    }


    /** 签到相关操作 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SignInRecord sign(Long id, SignInRecord record, Long userId, String ip, String ua) {
        SignIn signIn = this.getById(id);
        if (signIn == null || !SignIn.STATUS_ONGOING.equals(signIn.getStatus())) {
            throw new BusinessException("签到未在进行中");
        }
        assertStudentEnrolled(signIn.getCourseId(), userId);
        // 签到窗口超时校验（进阶：durationMinutes 非空时按 开始时间+时长 限制）
        if (signIn.getStartedAt() != null && signIn.getDurationMinutes() != null
                && LocalDateTime.now().isAfter(signIn.getStartedAt().plusMinutes(signIn.getDurationMinutes()))) {
            throw new BusinessException("签到已超出有效时间窗口");
        }

        // 修复 P1-2：按签到类型校验凭证，杜绝"任意 ONGOING 签到直接成功"
        validateSignInCredential(signIn, record);

        // 已签到则更新，避免重复
        LambdaQueryWrapper<SignInRecord> qw = new LambdaQueryWrapper<SignInRecord>()
                .eq(SignInRecord::getSignInId, id)
                .eq(SignInRecord::getStudentId, userId);
        SignInRecord exist = signInRecordMapper.selectOne(qw);
        if (exist != null) {
            exist.setStatus(SignInRecord.STATUS_SIGNED);
            exist.setSignTime(LocalDateTime.now());
            exist.setIp(ip);
            exist.setUserAgent(ua);
            exist.setPhotoUrl(record.getPhotoUrl());
            exist.setLatitude(record.getLatitude());
            exist.setLongitude(record.getLongitude());
            exist.setSubmittedCode(record.getSubmittedCode());
            exist.setSubmittedGesture(record.getSubmittedGesture());
            signInRecordMapper.updateById(exist);
            return exist;
        }
        record.setSignInId(id);
        record.setStudentId(userId);
        record.setStatus(SignInRecord.STATUS_SIGNED);
        record.setSignTime(LocalDateTime.now());
        record.setIp(ip);
        record.setUserAgent(ua);
        signInRecordMapper.insert(record);
        return record;
    }


    /** 查询签到 */
    @Override
    public List<SignInRecord> listRecords(Long id, Long userId, Authentication auth) {
        SignIn signIn = getDetail(id);
        assertCourseOwner(signIn.getCourseId(), userId, auth);
        LambdaQueryWrapper<SignInRecord> qw = new LambdaQueryWrapper<SignInRecord>()
                .eq(SignInRecord::getSignInId, id)
                .orderByDesc(SignInRecord::getSignTime);
        return signInRecordMapper.selectList(qw);
    }


    /** 签到相关操作 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public SignInRecord manualMark(Long id, Long studentId, String status, Long userId, Authentication auth) {
        SignIn signIn = getDetail(id);
        assertCourseOwner(signIn.getCourseId(), userId, auth);
        LambdaQueryWrapper<SignInRecord> qw = new LambdaQueryWrapper<SignInRecord>()
                .eq(SignInRecord::getSignInId, id)
                .eq(SignInRecord::getStudentId, studentId);
        SignInRecord record = signInRecordMapper.selectOne(qw);
        if (record == null) {
            // 新建：insert 时携带 status（一次写入，避免 insert 后再 update 的重复写库）
            record = new SignInRecord();
            record.setSignInId(id);
            record.setStudentId(studentId);
            record.setStatus(status);
            record.setSignTime(LocalDateTime.now());
            signInRecordMapper.insert(record);
            return record;
        }
        // 已存在：仅更新状态
        record.setStatus(status);
        signInRecordMapper.updateById(record);
        return record;
    }


    /** 签到相关操作 */
    @Override
    public SignInRecord myRecord(Long id, Long userId) {
        LambdaQueryWrapper<SignInRecord> qw = new LambdaQueryWrapper<SignInRecord>()
                .eq(SignInRecord::getSignInId, id)
                .eq(SignInRecord::getStudentId, userId);
        return signInRecordMapper.selectOne(qw);
    }


    /** 查询签到 */
    @Override
    public List<SignInRecord> listMyRecords(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        return signInRecordMapper.selectList(new LambdaQueryWrapper<SignInRecord>()
                .eq(SignInRecord::getStudentId, userId));
    }

    // ===================== 私有辅助 =====================

    /**
     * 修复 P1-2：按签到类型校验学生提交的凭证
     * - CODE / QR：提交的签到码必须与教师下发的 signCode 一致（忽略大小写）
     * - GESTURE：提交的手势必须与教师设置的 gesture 一致
     * - LOCATION：必须携带合法经纬度，并落在教师设定的中心点半径内
     * - NORMAL：无额外凭证
     */
    private void validateSignInCredential(SignIn signIn, SignInRecord record) {
        String type = signIn.getType();
        if (SignIn.TYPE_CODE.equals(type) || SignIn.TYPE_QR.equals(type)) {
            if (signIn.getSignCode() == null || signIn.getSignCode().isBlank()) {
                throw new BusinessException("该签到未配置签到码");
            }
            String submitted = record.getSubmittedCode();
            if (submitted == null || submitted.isBlank()
                    || !submitted.trim().equalsIgnoreCase(signIn.getSignCode().trim())) {
                throw new BusinessException("签到码错误，签到失败");
            }
        } else if (SignIn.TYPE_GESTURE.equals(type)) {
            if (signIn.getGesture() == null || signIn.getGesture().isBlank()) {
                throw new BusinessException("该签到未配置手势");
            }
            String submitted = record.getSubmittedGesture();
            if (submitted == null || submitted.isBlank()
                    || !submitted.trim().equalsIgnoreCase(signIn.getGesture().trim())) {
                throw new BusinessException("手势错误，签到失败");
            }
        } else if (SignIn.TYPE_LOCATION.equals(type)) {
            Double latitude = record.getLatitude();
            Double longitude = record.getLongitude();
            if (latitude == null || longitude == null) {
                throw new BusinessException("请开启定位并授权位置后签到");
            }
            if (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
                throw new BusinessException("定位坐标无效，请重新定位后签到");
            }
            Double centerLatitude = signIn.getLocationLatitude();
            Double centerLongitude = signIn.getLocationLongitude();
            Integer radius = signIn.getLocationRadiusMeters();
            if (centerLatitude == null || centerLongitude == null || radius == null) {
                // 历史 LOCATION 签到没有围栏：fail-closed，避免"任意位置都能签"
                throw new BusinessException("该签到未设置有效位置范围，请联系教师重新发起");
            }
            double distance = distanceMeters(centerLatitude, centerLongitude, latitude, longitude);
            if (distance > radius) {
                throw new BusinessException(
                        String.format("当前位置距签到点约 %d 米，超出 %d 米范围，签到失败",
                                Math.round(distance), radius));
            }
        }
        // NORMAL 无需校验凭证
    }

    /**
     * 定位签到必须带有效中心点与半径：没有围栏的 LOCATION 签到等于普通签到，直接拒绝创建。
     * 非定位类型清空位置字段，避免前端误传留下脏数据。
     */
    private void normalizeLocationSetup(SignIn signIn) {
        if (!SignIn.TYPE_LOCATION.equals(signIn.getType())) {
            signIn.setLocationLatitude(null);
            signIn.setLocationLongitude(null);
            signIn.setLocationRadiusMeters(null);
            return;
        }
        Double latitude = signIn.getLocationLatitude();
        Double longitude = signIn.getLocationLongitude();
        if (latitude == null || longitude == null) {
            throw new BusinessException("定位签到需要先设置签到中心点");
        }
        if (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
            throw new BusinessException("签到中心点坐标无效");
        }
        Integer radius = signIn.getLocationRadiusMeters();
        if (radius == null) {
            radius = 100;
        }
        if (radius < 10 || radius > 5000) {
            throw new BusinessException("定位半径需在 10 到 5000 米之间");
        }
        signIn.setLocationRadiusMeters(radius);
    }

    /** Haversine 球面距离（米）；用于签到地理围栏，不引入额外 GIS 依赖。 */
    private static double distanceMeters(double lat1, double lng1, double lat2, double lng2) {
        final double earthRadius = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return earthRadius * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private SignIn requireOngoingCheck(Long id, Long userId, Authentication auth, boolean needOngoing) {
        SignIn signIn = getDetail(id);
        assertCourseOwner(signIn.getCourseId(), userId, auth);
        if (needOngoing && !SignIn.STATUS_ONGOING.equals(signIn.getStatus())) {
            throw new BusinessException("签到未在进行中");
        }
        return signIn;
    }

    private void assertCourseOwner(Long courseId, Long userId, Authentication auth) {
        Course course = courseMapper.selectById(courseId);
        if (course == null) {
            throw new BusinessException("课程不存在");
        }
        boolean isAdmin = AccessSupport.isAdmin(auth);
        if (!isAdmin && !userId.equals(course.getTeacherId())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权操作该课程");
        }
    }

    /** 学生签到必须已选该课：阻止拿到 signInId 就能给任意课程签到的越权路径。 */
    private void assertStudentEnrolled(Long courseId, Long userId) {
        long count = enrollmentMapper.selectCount(new LambdaQueryWrapper<CourseEnrollment>()
                .eq(CourseEnrollment::getCourseId, courseId)
                .eq(CourseEnrollment::getStudentId, userId)
                .eq(CourseEnrollment::getIsActive, true));
        if (count == 0) {
            throw new BusinessException(ApiCode.FORBIDDEN, "未选该课程，无法签到");
        }
    }
}
