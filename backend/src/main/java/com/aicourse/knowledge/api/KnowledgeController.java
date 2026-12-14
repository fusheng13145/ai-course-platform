package com.aicourse.knowledge.api;

import com.aicourse.knowledge.application.CourseLearningMapService;
import com.aicourse.knowledge.application.KnowledgeGraphStudyOverviewService;
import com.aicourse.knowledge.application.KnowledgePointApplicationService;
import com.aicourse.knowledge.application.KnowledgeStudyContextService;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.shared.web.PagedResponse;
import com.aicourse.knowledge.api.dto.KnowledgePointSaveDTO;
import com.aicourse.learning.model.CourseLearningMapVO;
import com.aicourse.knowledge.api.vo.KnowledgeGraphStudyOverviewVO;
import com.aicourse.knowledge.api.vo.KnowledgeGraphVO;
import com.aicourse.knowledge.api.vo.KnowledgePointRelationsVO;
import com.aicourse.knowledge.model.KnowledgeTreeNodeVO;
import com.aicourse.knowledge.api.vo.KnowledgeStudyContextVO;
import com.aicourse.knowledge.api.vo.KnowledgeVOs;
import com.aicourse.learning.model.MasteryVO;
import com.aicourse.learning.model.PrerequisiteGuardVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 知识点与课程知识树接口（2026-11-18 从 709 行 KnowledgeController 拆分）。
 *
 * <p>保留 points 的 CRUD、分页、详情、知识点子资源（关联/前置/后继/子节点/掌握度）、
 * 课程知识树与图谱全量数据。关系写入见 {@link KnowledgeRelationController}。</p>
 *
 * <p>3E-05C：可见范围过滤、5 处 wrapper、图谱快照版本与 CRUD 守卫编排已下移到
 * {@link KnowledgePointApplicationService}；本类只留路由与 {@code @PreAuthorize}。</p>
 */
@RestController
@RequestMapping("/knowledge")
@Tag(name = "知识图谱-知识点")
public class KnowledgeController {

    private final KnowledgePointApplicationService knowledgePointApplicationService;
    private final CourseLearningMapService courseLearningMapService;
    private final KnowledgeStudyContextService knowledgeStudyContextService;
    private final KnowledgeGraphStudyOverviewService knowledgeGraphStudyOverviewService;

    public KnowledgeController(KnowledgePointApplicationService knowledgePointApplicationService,
                               CourseLearningMapService courseLearningMapService,
                               KnowledgeStudyContextService knowledgeStudyContextService,
                               KnowledgeGraphStudyOverviewService knowledgeGraphStudyOverviewService) {
        this.knowledgePointApplicationService = knowledgePointApplicationService;
        this.courseLearningMapService = courseLearningMapService;
        this.knowledgeStudyContextService = knowledgeStudyContextService;
        this.knowledgeGraphStudyOverviewService = knowledgeGraphStudyOverviewService;
    }

    // ==================== 知识点 CRUD / 列表（/knowledge/points） ====================

    /** 分页/条件查询知识点列表。 */
    @GetMapping("/points")
    public ApiResponse<List<KnowledgeVOs.PointVO>> listPoints(
            @RequestParam(required = false) Long courseId,
            @RequestParam(required = false) String keyword,
            Authentication auth) {
        return ApiResponse.success(
                knowledgePointApplicationService.listPoints(courseId, keyword, auth));
    }

    /** 分页查询知识点列表；size 上限 200，page 下限 1。 */
    @GetMapping("/points/page")
    public ApiResponse<PagedResponse<KnowledgeVOs.PointVO>> listPointsPaged(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) Long courseId,
            @RequestParam(required = false) String keyword,
            Authentication auth) {
        return ApiResponse.success(
                knowledgePointApplicationService.listPointsPaged(page, size, courseId, keyword, auth));
    }

    /** 根据 ID 查询知识点详情。 */
    @GetMapping("/points/{id}")
    public ApiResponse<KnowledgeVOs.PointVO> getPointDetail(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success(knowledgePointApplicationService.pointDetail(id, auth));
    }

    /** 单个知识点的学习闭环上下文：教材、章节、资料、练习、掌握度与先修/后继。 */
    @GetMapping("/points/{id}/study-context")
    @Operation(summary = "获取知识点学习上下文", description = "聚合图谱节点进入学习闭环所需的数据")
    public ApiResponse<KnowledgeStudyContextVO> getStudyContext(@PathVariable Long id,
                                                                Authentication auth) {
        return ApiResponse.success(knowledgeStudyContextService.build(id, auth));
    }

    /** 新增知识点（教师/管理员权限）。 */
    @PostMapping("/points")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<KnowledgeVOs.PointVO> createPoint(@Valid @RequestBody KnowledgePointSaveDTO dto,
                                                         Authentication auth) {
        return ApiResponse.success("创建成功", knowledgePointApplicationService.createPoint(dto, auth));
    }

    /** 修改知识点（教师/管理员权限）。 */
    @PutMapping("/points/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<KnowledgeVOs.PointVO> updatePoint(@PathVariable Long id,
                                                         @Valid @RequestBody KnowledgePointSaveDTO dto,
                                                         Authentication auth) {
        return ApiResponse.success("更新成功", knowledgePointApplicationService.updatePoint(id, dto, auth));
    }

    /** 删除知识点（教师/管理员权限）。 */
    @DeleteMapping("/points/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    public ApiResponse<Void> deletePoint(@PathVariable Long id, Authentication auth) {
        knowledgePointApplicationService.deletePoint(id, auth);
        return ApiResponse.success("删除成功", null);
    }

    // ==================== 知识点子资源（/knowledge/points/{id}/...） ====================

    /** 查询当前知识点的所有关联关系（节点 + 边），只下发同课程节点/边。 */
    @GetMapping("/points/{id}/relations")
    public ApiResponse<KnowledgePointRelationsVO> getPointRelations(@PathVariable Long id,
                                                                    Authentication auth) {
        return ApiResponse.success(knowledgePointApplicationService.pointRelations(id, auth));
    }

    /** 获取知识点的前置依赖。 */
    @GetMapping("/points/{id}/prerequisites")
    public ApiResponse<List<KnowledgeVOs.PointVO>> getPrerequisites(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success(knowledgePointApplicationService.prerequisites(id, auth));
    }

    /** 图谱先修约束检查（L0-03）：WARN 只提示，LOCK 未掌握时 blocked=true。 */
    @GetMapping("/points/{id}/prerequisite-guard")
    @PreAuthorize("hasAnyRole('ADMIN','TEACHER') or #userId == authentication.principal")
    public ApiResponse<PrerequisiteGuardVO> getPrerequisiteGuard(@PathVariable Long id,
                                                                 @RequestParam Long userId,
                                                                 Authentication auth) {
        return ApiResponse.success(knowledgePointApplicationService.prerequisiteGuard(id, userId, auth));
    }

    /** 获取知识点的后续知识点（被谁依赖）。 */
    @GetMapping("/points/{id}/successors")
    public ApiResponse<List<KnowledgeVOs.PointVO>> getSubsequentPoints(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success(knowledgePointApplicationService.successors(id, auth));
    }

    /** 获取某知识点的直接子节点。 */
    @GetMapping("/points/{id}/children")
    public ApiResponse<List<KnowledgeVOs.PointVO>> getChildPoints(@PathVariable Long id, Authentication auth) {
        return ApiResponse.success(knowledgePointApplicationService.children(id, auth));
    }

    /**
     * 计算学生对某知识点的掌握度。
     * 教师/管理员查询时必须确认目标学生确实在该课程中有有效选课，避免学情隐私越权。
     */
    @GetMapping("/points/{id}/mastery/{userId}")
    @PreAuthorize("hasAnyRole('ADMIN','TEACHER') or #userId == authentication.principal")
    public ApiResponse<MasteryVO> calculateMastery(@PathVariable Long id, @PathVariable Long userId,
                                                   Authentication auth) {
        return ApiResponse.success(knowledgePointApplicationService.calculateMastery(id, userId, auth));
    }

    /** 获取课程的完整知识树（层级结构）。 */
    @GetMapping("/points/tree/{courseId}")
    public ApiResponse<List<KnowledgeTreeNodeVO>> getKnowledgeTree(@PathVariable Long courseId,
                                                                   Authentication auth) {
        return ApiResponse.success(knowledgePointApplicationService.knowledgeTree(courseId, auth));
    }

    /** 获取课程的根级知识点。 */
    @GetMapping("/points/root/{courseId}")
    public ApiResponse<List<KnowledgeVOs.PointVO>> getRootPoints(@PathVariable Long courseId,
                                                                Authentication auth) {
        return ApiResponse.success(knowledgePointApplicationService.rootPoints(courseId, auth));
    }

    /** 获取课程知识点图谱全量数据（nodes + edges + 统计）。 */
    @GetMapping("/points/graph")
    @Operation(summary = "获取知识图谱全量数据", description = "返回课程知识点图谱的所有节点和边关系数据")
    public ApiResponse<KnowledgeGraphVO> getGraph(@RequestParam Long courseId, Authentication auth) {
        return ApiResponse.success(knowledgePointApplicationService.graph(courseId, auth));
    }

    /**
     * 课程学习地图：章节、知识点映射、资料、作业、考试一次取回。
     * 供章节工作台与图谱节点详情共用，避免前端多次拉取后再自行对齐。
     */
    @GetMapping("/course/{courseId}/learning-map")
    @Operation(summary = "获取课程学习地图", description = "按章节聚合知识点、资料、作业与考试")
    public ApiResponse<CourseLearningMapVO> getLearningMap(@PathVariable Long courseId,
                                                           Authentication auth) {
        return ApiResponse.success(courseLearningMapService.build(courseId, auth));
    }

    /**
     * 课程图谱学情总览：全图着色所需的逐知识点掌握度、练习覆盖率与章节任务完成率。
     * 学生只能读自己；教师/管理员可传 {@code studentId} 看单个学生，不传则返回班级聚合。
     */
    @GetMapping("/course/{courseId}/study-overview")
    @Operation(summary = "获取课程图谱学情总览",
            description = "逐知识点掌握度与完成率；学生看自己，教师可看指定学生或班级聚合")
    public ApiResponse<KnowledgeGraphStudyOverviewVO> getStudyOverview(
            @PathVariable Long courseId,
            @RequestParam(required = false) Long studentId,
            Authentication auth) {
        return ApiResponse.success(
                knowledgeGraphStudyOverviewService.build(courseId, studentId, auth));
    }
}
