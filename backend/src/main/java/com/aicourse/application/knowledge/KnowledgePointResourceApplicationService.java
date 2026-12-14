package com.aicourse.application.knowledge;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.knowledge.model.KnowledgePointResource;
import com.aicourse.storage.model.Resource;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.knowledge.domain.KnowledgePointResourceService;
import com.aicourse.knowledge.domain.KnowledgePointService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.knowledge.api.vo.KnowledgePointResourceBindVO;
import com.aicourse.knowledge.api.vo.KnowledgeVOs;
import com.aicourse.storage.model.ResourceVOs;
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

    /** 资源侧反查：该资源显式挂接了哪些知识点；按绑定顺序返回。 */
    public List<KnowledgeVOs.PointVO> pointsOfResource(Long resourceId, Authentication auth) {
        Resource resource = requireResource(resourceId);
        courseAccessControl.assertCanReadCourse(resource.getCourseId(), auth);
        List<KnowledgePointResource> mappings = safeList(mappingService.list(
                new LambdaQueryWrapper<KnowledgePointResource>()
                        .eq(KnowledgePointResource::getResourceId, resource.getId())
                        .orderByAsc(KnowledgePointResource::getId)));
        List<Long> pointIds = mappings.stream()
                .map(KnowledgePointResource::getKnowledgePointId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (pointIds.isEmpty()) {
            return List.of();
        }
        Map<Long, KnowledgePoint> points = knowledgePointService.listByIds(pointIds).stream()
                .filter(Objects::nonNull)
                .filter(point -> point.getId() != null)
                .filter(point -> Objects.equals(point.getCourseId(), resource.getCourseId()))
                .collect(Collectors.toMap(KnowledgePoint::getId, Function.identity(),
                        (left, right) -> left));
        List<KnowledgeVOs.PointVO> result = new ArrayList<>();
        for (Long pointId : pointIds) {
            KnowledgePoint point = points.get(pointId);
            if (point != null) {
                result.add(KnowledgeVOs.PointVO.from(point));
            }
        }
        return result;
    }

    /** 资源侧整组替换：一个资源最终挂哪些知识点；空数组表示全部解绑。 */
    @Transactional(rollbackFor = Exception.class)
    public List<KnowledgeVOs.PointVO> replaceForResource(Long resourceId, List<Long> rawPointIds,
                                                          Authentication auth) {
        Resource resource = requireResource(resourceId);
        courseAccessControl.assertCanManageCourseForWrite(resource.getCourseId(), auth);
        List<Long> pointIds = new ArrayList<>(new LinkedHashSet<>(
                rawPointIds == null ? List.of() : rawPointIds));
        pointIds.removeIf(Objects::isNull);
        if (pointIds.size() > 50) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "一个资源最多挂接 50 个知识点");
        }
        Map<Long, KnowledgePoint> points = pointIds.isEmpty()
                ? Map.of()
                : knowledgePointService.listByIds(pointIds).stream()
                        .filter(Objects::nonNull)
                        .filter(point -> point.getId() != null)
                        .collect(Collectors.toMap(KnowledgePoint::getId, Function.identity(),
                                (left, right) -> left));
        for (Long pointId : pointIds) {
            KnowledgePoint point = points.get(pointId);
            if (point == null) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "知识点不存在或已删除：" + pointId);
            }
            if (!Objects.equals(point.getCourseId(), resource.getCourseId())) {
                throw new BusinessException(ApiCode.BAD_REQUEST,
                        "知识点不属于当前资源所在课程：" + pointId);
            }
        }

        mappingService.remove(new LambdaQueryWrapper<KnowledgePointResource>()
                .eq(KnowledgePointResource::getResourceId, resource.getId()));
        Long userId = AccessSupport.requirePrincipalId(auth);
        for (Long pointId : pointIds) {
            KnowledgePointResource mapping = new KnowledgePointResource();
            mapping.setKnowledgePointId(pointId);
            mapping.setResourceId(resource.getId());
            mapping.setCreatedBy(userId);
            mappingService.save(mapping);
        }
        List<KnowledgeVOs.PointVO> result = new ArrayList<>();
        for (Long pointId : pointIds) {
            result.add(KnowledgeVOs.PointVO.from(points.get(pointId)));
        }
        return result;
    }

    /** 教师批量绑定；已存在的挂接跳过，不因重复勾选失败。 */
    @Transactional(rollbackFor = Exception.class)
    public KnowledgePointResourceBindVO bind(Long pointId, List<Long> rawResourceIds, Authentication auth) {
        KnowledgePoint point = requirePoint(pointId);
        courseAccessControl.assertCanManageCourseForWrite(point.getCourseId(), auth);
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
        courseAccessControl.assertCanManageCourseForWrite(point.getCourseId(), auth);
        if (resourceId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "资源ID不能为空");
        }
        return mappingService.remove(new LambdaQueryWrapper<KnowledgePointResource>()
                .eq(KnowledgePointResource::getKnowledgePointId, point.getId())
                .eq(KnowledgePointResource::getResourceId, resourceId));
    }

    /**
     * 批量解绑：返回**实际删除**的挂接条数。
     *
     * <p>与 {@link #unbind} 的区别不只在批量：这里先查后删，返回的是真实命中数，
     * 不是"提交了几个 ID"。调用方（前端多选）据此提示"已解绑 n 条 / 其中 m 条本就没挂"，
     * 避免把幂等当成功而掩盖误操作。上限与绑定侧对齐（200），避免一次请求扫全表。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public int unbindBatch(Long pointId, List<Long> rawResourceIds, Authentication auth) {
        KnowledgePoint point = requirePoint(pointId);
        courseAccessControl.assertCanManageCourseForWrite(point.getCourseId(), auth);
        List<Long> resourceIds = new ArrayList<>(new LinkedHashSet<>(
                rawResourceIds == null ? List.of() : rawResourceIds));
        resourceIds.removeIf(Objects::isNull);
        if (resourceIds.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "至少选择一个资源");
        }
        if (resourceIds.size() > 200) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "一次最多解绑 200 个资源");
        }
        List<KnowledgePointResource> mappings = mappingService.list(
                new LambdaQueryWrapper<KnowledgePointResource>()
                        .eq(KnowledgePointResource::getKnowledgePointId, point.getId())
                        .in(KnowledgePointResource::getResourceId, resourceIds));
        if (mappings == null || mappings.isEmpty()) {
            return 0;
        }
        List<Long> mappingIds = mappings.stream()
                .map(KnowledgePointResource::getId)
                .filter(Objects::nonNull)
                .toList();
        if (!mappingIds.isEmpty()) {
            mappingService.removeByIds(mappingIds);
        }
        return mappings.size();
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

    private Resource requireResource(Long resourceId) {
        if (resourceId == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "资源ID不能为空");
        }
        Resource resource = resourceService.getById(resourceId);
        if (resource == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "资源不存在");
        }
        if (resource.getCourseId() == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "资源未归属课程");
        }
        return resource;
    }

    private static <T> List<T> safeList(List<T> source) {
        return source == null ? List.of() : source;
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
