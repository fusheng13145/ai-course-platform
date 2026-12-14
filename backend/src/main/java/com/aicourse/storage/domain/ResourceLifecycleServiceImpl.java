package com.aicourse.storage.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.governance.model.OperationLog;
import com.aicourse.storage.model.Resource;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.web.ContractPaths;
import com.aicourse.course.domain.CourseKnowledgeBaseService;
import com.aicourse.governance.domain.OperationLogService;
import com.aicourse.storage.domain.ResourceLifecycleService;
import com.aicourse.storage.domain.ResourceService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 资源语料生命周期实现（SC-05b）。
 *
 * <p>取舍：状态落库后调用一次课程知识库重建，而不是做“删单篇文档”的增量操作。
 * 课程级文档量目前是数十篇，重建可复用既有的幂等、差异比对、候选集外清理与语料版本落库；
 * 单篇删除则要另写一套“找 id→删文档→重建索引→更新版本”的链路，容易与主构建分叉。
 * 引擎不可用时只报告失败，不回滚资源状态——下线意图必须生效，残留由复查接口暴露。</p>
 */
@Service
@Slf4j
public class ResourceLifecycleServiceImpl implements ResourceLifecycleService {

    private static final ObjectMapper OM = new ObjectMapper();

    private final ResourceService resourceService;
    private final CourseKnowledgeBaseService courseKnowledgeBaseService;
    private final OperationLogService operationLogService;

    public ResourceLifecycleServiceImpl(ResourceService resourceService,
                                        CourseKnowledgeBaseService courseKnowledgeBaseService,
                                        OperationLogService operationLogService) {
        this.resourceService = resourceService;
        this.courseKnowledgeBaseService = courseKnowledgeBaseService;
        this.operationLogService = operationLogService;
    }

    @Override
    public Map<String, Object> transition(Long resourceId, String action, String reason, Long operatorId) {
        Resource resource = resourceService.getById(resourceId);
        if (resource == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "资源不存在：" + resourceId);
        }
        String target = targetStatus(action);
        if (Resource.LIFECYCLE_PUBLISHED.equals(target)
                && !Resource.MODERATION_NORMAL.equals(resource.getModerationStatus())) {
            throw new BusinessException(ApiCode.CONFLICT,
                    "资源处于审核隐藏状态，不能发布为课程语料；请先解除审核隐藏");
        }
        String before = resource.getLifecycleStatus();
        resource.setLifecycleStatus(target);
        if (!resourceService.updateById(resource)) {
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "资源生命周期状态写入失败");
        }
        writeAudit(resource, before, target, reason, operatorId);

        Map<String, Object> result = reconcile(resource.getCourseId());
        result.put("resourceId", resourceId);
        result.put("courseId", resource.getCourseId());
        result.put("before", before);
        result.put("lifecycleStatus", target);
        result.put("reason", reason);
        return result;
    }

    /** 生命周期变更留痕；审计失败不回滚状态，但不能静默。 */
    private void writeAudit(Resource resource, String before, String after, String reason, Long operatorId) {
        try {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("resourceId", resource.getId());
            params.put("courseId", resource.getCourseId());
            params.put("fileName", resource.getFileName());
            params.put("before", before);
            params.put("after", after);
            params.put("reason", reason);
            OperationLog log = new OperationLog();
            log.setUserId(operatorId);
            log.setModule("ResourceLifecycle");
            log.setAction(after);
            log.setTarget("资源语料生命周期");
            log.setTargetId(String.valueOf(resource.getId()));
            log.setMethod("PATCH");
            log.setParams(OM.writeValueAsString(params));
            log.setStatus("SUCCESS");
            operationLogService.save(log);
        } catch (Exception e) {
            log.warn("资源生命周期审计写入失败: resourceId={}, error={}", resource.getId(), e.getMessage());
        }
    }

    @Override
    public Map<String, Object> reconcile(Long courseId) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (courseId == null) {
            result.put("ragSync", "SKIPPED");
            result.put("note", "资源未归属课程，无需同步知识库");
            return result;
        }
        try {
            JsonNode build = OM.readTree(courseKnowledgeBaseService.buildFromCourse(courseId));
            String mode = build.path(ContractPaths.R_MODE).asText("UNKNOWN");
            result.put("ragSync", mode);
            result.put("corpusVersion", build.path("corpusVersion").asText(null));
            result.put("removed", build.path("removed").asInt(0));
            if (ContractPaths.MODE_UNAVAILABLE.equals(mode)) {
                result.put("note", "知识库引擎不可用，状态已落库；残留将在引擎恢复后重建时清理");
                return result;
            }
        } catch (Exception e) { // noqa: 引擎/解析异常都不能回滚资源状态
            log.warn("资源生命周期同步知识库失败: courseId={}, error={}", courseId, e.getMessage());
            result.put("ragSync", "FAILED");
            result.put("note", "知识库同步失败，状态已落库；请稍后重建并复查");
            return result;
        }

        try {
            JsonNode check = OM.readTree(courseKnowledgeBaseService.inspectLifecycle(courseId));
            result.put("recheck", check);
            result.put("stale", check.path("stale").size());
            result.put("missing", check.path("missing").size());
            result.put("unmanaged", check.path("unmanaged").size());
        } catch (Exception e) {
            log.warn("资源生命周期复查失败: courseId={}, error={}", courseId, e.getMessage());
            result.put("recheck", null);
            result.put("note", "重建已完成但复查失败，请调用生命周期检查接口确认");
        }
        return result;
    }

    private static String targetStatus(String action) {
        String normalized = action == null ? "" : action.trim().toUpperCase();
        return switch (normalized) {
            case "PUBLISH" -> Resource.LIFECYCLE_PUBLISHED;
            case "ARCHIVE" -> Resource.LIFECYCLE_ARCHIVED;
            case "OFFLINE" -> Resource.LIFECYCLE_OFFLINE;
            default -> throw new BusinessException(ApiCode.BAD_REQUEST,
                    "不支持的 action：" + action + "（可选 PUBLISH / ARCHIVE / OFFLINE）");
        };
    }
}
