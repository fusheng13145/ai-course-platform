package com.aicourse.openapi.application;

import com.aicourse.course.domain.CourseService;
import com.aicourse.course.model.Course;
import com.aicourse.openapi.domain.OpenApiKeyService;
import com.aicourse.openapi.model.OpenApiCourseVO;
import com.aicourse.openapi.model.OpenApiKey;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/** 开放 API v1 只读查询用例（D-06）：仅鉴权与读，不开放写业务。 */
@Service
public class OpenApiV1ApplicationService {

    private static final long DEFAULT_TENANT_ID = 1L;
    private final OpenApiKeyService keyService;
    private final CourseService courseService;

    public OpenApiV1ApplicationService(OpenApiKeyService keyService, CourseService courseService) {
        this.keyService = keyService;
        this.courseService = courseService;
    }

    public OpenApiKey requireKey(String rawKey) {
        OpenApiKey key = keyService.authenticate(rawKey);
        if (key == null) {
            throw new BusinessException(ApiCode.UNAUTHORIZED, "无效或已失效的 API Key");
        }
        return key;
    }

    public Map<String, Object> health(OpenApiKey key) {
        return Map.of(
                "status", "ok",
                "tenantId", key.getTenantId() == null ? Long.valueOf(DEFAULT_TENANT_ID) : key.getTenantId(),
                "scopes", key.getScopes() == null ? "read" : key.getScopes());
    }

    public List<OpenApiCourseVO> listCourses(OpenApiKey key) {
        // 现有业务表无 tenant_id：只有默认租户可见既有课程；其它租户返回空目录，保留未来扩展位
        if (key.getTenantId() != null && key.getTenantId() != DEFAULT_TENANT_ID) {
            return Collections.emptyList();
        }
        List<Course> courses = courseService.list(new LambdaQueryWrapper<Course>()
                .eq(Course::getIsActive, true)
                .orderByAsc(Course::getId)
                .last("LIMIT 100"));
        return courses.stream().map(OpenApiV1ApplicationService::toVO).toList();
    }

    private static OpenApiCourseVO toVO(Course course) {
        OpenApiCourseVO vo = new OpenApiCourseVO();
        vo.setId(course.getId());
        vo.setName(course.getName());
        vo.setCode(course.getCode());
        vo.setDescription(course.getDescription());
        vo.setCredits(course.getCredits());
        vo.setStatus(course.getStatus());
        vo.setStartDate(course.getStartDate());
        vo.setEndDate(course.getEndDate());
        return vo;
    }
}
