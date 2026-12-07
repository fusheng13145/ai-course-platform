package com.aicourse.application.knowledge;

import com.aicourse.common.ApiCode;
import com.aicourse.entity.KnowledgePoint;
import com.aicourse.entity.KnowledgePointResource;
import com.aicourse.entity.Resource;
import com.aicourse.exception.BusinessException;
import com.aicourse.security.AccessSupport;
import com.aicourse.security.CourseAccessControl;
import com.aicourse.service.KnowledgePointResourceService;
import com.aicourse.service.KnowledgePointService;
import com.aicourse.service.ResourceService;
import com.aicourse.vo.KnowledgePointResourceBindVO;
import com.aicourse.vo.ResourceVOs;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 知识点资源挂接：教师显式确认“这个资源讲这个知识点”。
 *
 * <p>与章节归属分离，不复制 resources 的可访问性判定：查询时学生只排除审核隐藏资源，
 * 教师/管理员可见全部；写入前要求资源与知识点同属一门课，避免跨课程串资源。</p>
 */
@Service
public class KnowledgePointResourceApplicationService {

    private final KnowledgePointService knowledgePointService;
    private final KnowledgePointResourceService mappingService;
    private final ResourceService resourceService;
    private final CourseAccessControl courseAccessControl;

    public KnowledgePointResourceApplicationService(KnowledgePointService knowledgePointService,
                                                     KnowledgePointResourceService mappingService,
                                                     ResourceService resourceService,
                                                     CourseAccessControl courseAccessControl) {
        this.knowledgePointService = knowledgePointService;
        this.mappingService = mappingService;
        this.resourceService = resourceService;
        this.courseAccessControl = courseAccessControl;
    }

    /** 查询某知识点显式挂接的资源。学生只读可见且未隐藏的资源。 */
    public List<ResourceVOs.ResourceVO> list(Long pointId, Authentication auth) {
        KnowledgePoint point = requirePoint(pointId);
        courseAccessControl.assertCanReadCourse(point.getCourseId(), auth);
        List<Long> resourceIds = mappingService.resourceIdsOf(point.getId());
        if (resourceIds.isEmpty()) {
            return List.of();
        }
        Map<Long, Resource> byId = resourceService.listByIds(resourceIds).stream()
                .filter(Objects::nonNull)
                .filter(resource -> resource.getId() != null)
                .filter(resource -> Objects.equals(resource.getCourseId(), point.getCourseId()))
                .collect(Collectors.toMap(Resource::getId, Function.identity(), (left, right) -> left));
        boolean student = courseAccessControl.isStudent(auth);
        List<Resource> ordered = new ArrayList<>();
        for (Long resourceId : resourceIds) {
            Resource resource = byId.get(resourceId);
            if (resource == null) {
                continue;
            }
            if (student && !studentVisible(resource)) {
                continue;
            }
            ordered.add(resource);
        }
        return ResourceVOs.ResourceVO.from(ordered);
    }

    /** 教师批量绑定；已存在的挂接跳过，不因重复勾选失败。 */
    @Transactional(rollbackFor = Exception.class)
    public KnowledgePointResourceBindVO bind(Long pointId, List<Long> rawResourceIds, Authentication auth) {
        KnowledgePoint point = requirePoint(pointId);
        courseAccessControl.assertCanManageCourse(point.getCourseId(), auth);
        List<Long> resourceIds = new ArrayList<>(new LinkedHashSet<>(
                rawResourceIds == null ? List.of() : rawResourceIds));
        resourceIds.removeIf(Objects::isNull);
        if (resourceIds.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "至少选择一个资源");
        }
        if (resourceIds.size() > 200) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "一次最多绑定 200 个资源");
        }

        Map<Long, Resource> resources = resourceService.listByIds(resourceIds).stream()
                .filter(Objects::nonNull)
                .filter(resource -> resource.getId() != null)
                .collect(Collectors.toMap(Resource::getId, Function.identity(), (left, right) -> left));
        for (Long resourceId : resourceIds) {
            Resource resource = resources.get(resourceId);
            if (resource == null) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "资源不存在或已删除：" + resourceId);
            }
            if (!Objects.equals(resource.getCourseId(), point.getCourseId())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "资源不属于当前知识点所在课程：" + resourceId);
            }
            if (Resource.MODERATION_HIDDEN.equals(resource.getModerationStatus())) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "已隐藏资源不能挂接：" + resourceId);
            }
        }

        Set<Long> existing = mappingService.list(new LambdaQueryWrapper<KnowledgePointResource>()
                        .eq(KnowledgePointResource::getKnowledgePointId, point.getId()))
                .stream()
                .map(KnowledgePointResource::getResourceId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(HashSet::new));
        Long userId = AccessSupport.requirePrincipalId(auth);
        int bound = 0;
        int skipped = 0;
        for (Long resourceId : resourceIds) {
            if (existing.contains(resourceId)) {
                skipped++;
                continue;
            }
            KnowledgePointResource mapping = new KnowledgePointResource();
            mapping.setKnowledgePointId(point.getId());
            mapping.setResourceId(resourceId);
            mapping.setCreatedBy(userId);
            mappingService.save(mapping);
            existing.add(resourceId);
            bound++;
        }
        KnowledgePointResourceBindVO result = new KnowledgePointResourceBindVO();
        result.setBound(bound);
        result.setSkipped(skipped);
        return result;
    }

    /** 解绑一个资源；不存在时按幂等成功处理。 */
    @Transactional(rollbackFor = Exception.class)
    public boolean unbind(Long pointId, Long resourceId, Authentication auth) {
        KnowledgePoint point = requirePoint(pointId);
        courseAccessControl.assertCanManageCourse(point.getCourseId(), auth);
        if (resourceId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "资源ID不能为空");
        }
        return mappingService.remove(new LambdaQueryWrapper<KnowledgePointResource>()
                .eq(KnowledgePointResource::getKnowledgePointId, point.getId())
                .eq(KnowledgePointResource::getResourceId, resourceId));
    }

    private KnowledgePoint requirePoint(Long pointId) {
        if (pointId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "知识点ID不能为空");
        }
        KnowledgePoint point = knowledgePointService.getById(pointId);
        if (point == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "知识点不存在");
        }
        if (point.getCourseId() == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "知识点未归属课程");
        }
        return point;
    }

    /**
     * 学生可见口径：只要未被审核隐藏即可。
     *
     * <p>{@code visible_to_all} 控制课程资料库的整课可见性；教师把资源显式挂到知识点，
     * 本身就是一次面向选课学生的定向投放，因此不再被整课私有标记挡住。否则历史资料
     * （默认 {@code visible_to_all=0}）全部无法在点级出现，这个能力就没有意义。</p>
     */
    private boolean studentVisible(Resource resource) {
        return !Resource.MODERATION_HIDDEN.equals(resource.getModerationStatus());
    }
}
