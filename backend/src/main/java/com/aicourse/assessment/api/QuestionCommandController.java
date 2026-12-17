package com.aicourse.assessment.api;

import com.aicourse.assessment.application.QuestionTraceApplicationService;
import com.aicourse.shared.web.ApiResponse;
import com.aicourse.assessment.api.dto.QuestionSaveDTO;
import com.aicourse.assessment.model.TeacherQuestionVO;
import com.aicourse.assessment.model.Question;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.shared.security.QuestionAccessSupport;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.identity.model.BatchImportResultVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 题库写面控制器
 * 提供题目创建、审核、复制、修改、删除与 JSON 批量导入
 */
@RestController
@RequestMapping("/questions")
@Tag(name = "题库管理", description = "题目CRUD、AI生成、随机选题、批量导入")
public class QuestionCommandController {

    private final QuestionService questionService;
    private final CourseAccessControl courseAccessControl;
    private final QuestionAccessSupport questionAccessSupport;
    private final QuestionTraceApplicationService questionTraceApplicationService;

    public QuestionCommandController(QuestionService questionService,
                                     CourseAccessControl courseAccessControl,
                                     QuestionAccessSupport questionAccessSupport,
                                     QuestionTraceApplicationService questionTraceApplicationService) {
        this.questionService = questionService;
        this.courseAccessControl = courseAccessControl;
        this.questionAccessSupport = questionAccessSupport;
        this.questionTraceApplicationService = questionTraceApplicationService;
    }

    /**
     * 创建题目（增强版，含知识点关联处理）
     */
    @PostMapping("/create")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "创建题目",
            description = "字段真名：correctAnswers（MySQL JSON 列，必须是合法 JSON 文本：单选 \"A\"、多选 [\"A\",\"B\"]、判断 \"true\"；裸 A 会 400）；"
                    + "options/knowledgePoints 为 JSON 文本字符串列。创建时 courseId 必填。")
    public ApiResponse<TeacherQuestionVO> create(@Validated(QuestionSaveDTO.Create.class) @RequestBody QuestionSaveDTO dto,
                                        Authentication auth) {
        Question question = dto.toEntity();
        courseAccessControl.assertCanManageCourseForWrite(question.getCourseId(), auth);
        question.setCreatedBy((Long) auth.getPrincipal());
        Question created = questionService.createQuestion(question);
        questionTraceApplicationService.recordAfterWrite(created.getId(), auth);
        return ApiResponse.success("创建成功", TeacherQuestionVO.from(created));
    }

    /**
     * 审核题目（通过/拒绝）
     */
    @PostMapping("/{id}/review")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "审核题目")
    public ApiResponse<Void> review(@PathVariable Long id,
                                    @Valid @RequestBody Map<String, Object> body,
                                    Authentication auth) {
        Question existing = questionAccessSupport.requireQuestion(id);
        courseAccessControl.assertCanManageCourseForWrite(existing.getCourseId(), auth);
        boolean approved = parseApproved(body);
        Object rawNote = body == null ? null : body.get("note");
        String note = rawNote == null ? null : String.valueOf(rawNote);
        questionService.reviewQuestion(id, approved, note, (Long) auth.getPrincipal());
        return ApiResponse.success(approved ? "审核通过" : "已拒绝", null);
    }

    /** 提交审核：教师把 DRAFT / REJECTED 题目提交待审。 */
    @PostMapping("/{id}/submit-review")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "提交题目审核")
    public ApiResponse<TeacherQuestionVO> submitReview(@PathVariable Long id, Authentication auth) {
        Question existing = questionAccessSupport.requireQuestion(id);
        courseAccessControl.assertCanManageCourseForWrite(existing.getCourseId(), auth);
        Question submitted = questionService.submitReview(id, (Long) auth.getPrincipal());
        questionTraceApplicationService.recordAfterWrite(id, auth);
        return ApiResponse.success("已提交审核", TeacherQuestionVO.from(submitted));
    }

    /** 跨课程迁移：把题目复制到目标课程，草稿态二次审核，并记录来源题。 */
    @PostMapping("/{id}/migrate")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "跨课程迁移题目")
    public ApiResponse<TeacherQuestionVO> migrate(@PathVariable Long id,
                                                  @RequestBody Map<String, Object> body,
                                                  Authentication auth) {
        Question existing = questionAccessSupport.requireQuestion(id);
        courseAccessControl.assertCanManageCourseForWrite(existing.getCourseId(), auth);
        Object rawTarget = body == null ? null : body.get("targetCourseId");
        if (rawTarget == null) {
            throw new com.aicourse.shared.web.exception.BusinessException("targetCourseId 不能为空");
        }
        Long targetCourseId = rawTarget instanceof Number n ? n.longValue() : Long.valueOf(String.valueOf(rawTarget));
        courseAccessControl.assertCanManageCourseForWrite(targetCourseId, auth);
        Question migrated = questionService.migrateQuestion(id, targetCourseId, (Long) auth.getPrincipal());
        questionTraceApplicationService.recordAfterWrite(migrated.getId(), auth);
        return ApiResponse.success("迁移成功", TeacherQuestionVO.from(migrated));
    }

    private static boolean parseApproved(Map<String, Object> body) {
        if (body == null || !body.containsKey("approved")) {
            return true;
        }
        Object raw = body.get("approved");
        if (raw instanceof Boolean b) {
            return b;
        }
        return Boolean.parseBoolean(String.valueOf(raw));
    }

    /**
     * 复制题目（创建变式题）
     */
    @PostMapping("/{id}/copy")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "复制题目")
    public ApiResponse<TeacherQuestionVO> copy(@PathVariable Long id, Authentication auth) {
        Question existing = questionAccessSupport.requireQuestion(id);
        courseAccessControl.assertCanManageCourseForWrite(existing.getCourseId(), auth);
        Question copied = questionService.copyQuestion(id);
        questionTraceApplicationService.recordAfterWrite(copied.getId(), auth);
        return ApiResponse.success("复制成功", TeacherQuestionVO.from(copied));
    }

    /**
     * 新增题目（基础版）
     */
    @PostMapping
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "新增题目",
            description = "字段真名与 JSON 列契约同 POST /questions/create：correctAnswers 为合法 JSON 文本，"
                    + "options/knowledgePoints 为 JSON 文本字符串列；创建时 courseId 必填。")
    public ApiResponse<TeacherQuestionVO> createBasic(@Validated(QuestionSaveDTO.Create.class) @RequestBody QuestionSaveDTO dto,
                                             Authentication auth) {
        Question question = dto.toEntity();
        courseAccessControl.assertCanManageCourseForWrite(question.getCourseId(), auth);
        question.setCreatedBy((Long) auth.getPrincipal());
        Question created = questionService.createQuestion(question);
        questionTraceApplicationService.recordAfterWrite(created.getId(), auth);
        return ApiResponse.success("创建成功", TeacherQuestionVO.from(created));
    }

    /**
     * 修改题目（教师/管理员权限）。局部更新：只落传了的字段，课程归属恒取库内值。
     */
    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "修改题目",
            description = "字段真名与 JSON 列契约同创建端点；courseId 忽略请求值，始终沿用原题目课程。")
    public ApiResponse<TeacherQuestionVO> update(@PathVariable Long id,
                                        @Valid @RequestBody QuestionSaveDTO dto,
                                        Authentication auth) {
        Question existing = questionAccessSupport.requireQuestion(id);
        courseAccessControl.assertCanManageCourseForWrite(existing.getCourseId(), auth);
        Question question = dto.toEntity();
        question.setId(id);
        question.setCourseId(existing.getCourseId());
        questionTraceApplicationService.ensureBaseline(id, auth);
        questionService.updateQuestion(question);
        Question updatedQuestion = questionService.getById(id);
        questionTraceApplicationService.recordAfterWrite(id, auth);
        return ApiResponse.success("更新成功", TeacherQuestionVO.from(updatedQuestion));
    }

    /**
     * 删除题目（教师/管理员权限）。被作业 / 章节测验 / 试卷引用时 400 拦截，不级联删组题行。
     */
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "删除题目",
            description = "被引用时返回 400 并给出「作业 a / 章节测验 b / 试卷 c」分解；无引用才硬删。")
    public ApiResponse<Void> delete(@PathVariable Long id, Authentication auth) {
        Question existing = questionAccessSupport.requireQuestion(id);
        courseAccessControl.assertCanManageCourseForWrite(existing.getCourseId(), auth);
        questionTraceApplicationService.assertDeletable(id);
        questionService.deleteQuestion(id);
        return ApiResponse.success("删除成功", null);
    }

    /**
     * 按版本还原（L1-07）：先把当前状态固化成新版本，再写回指定快照。
     */
    @PostMapping("/{id}/versions/{versionNo}/restore")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "按版本还原题目")
    public ApiResponse<TeacherQuestionVO> restore(@PathVariable Long id,
                                                  @PathVariable Integer versionNo,
                                                  Authentication auth) {
        return ApiResponse.success("已还原", questionTraceApplicationService.restore(id, versionNo, auth));
    }

    /**
     * 批量导入题目（进阶：一次性导入多题，自动跳过无效项）
     * <p>入参逐项走 {@link QuestionSaveDTO}：只接受题目业务字段，{@code id}／{@code createdBy}／
     * {@code usageCount}／{@code correctRate} 等由服务端填写，客户端传入一律忽略。
     * 不做 Bean Validation 级联，保持「单条不合法只跳过、不整批 400」的既有语义。</p>
     */
    @PostMapping("/batch-import")
    @PreAuthorize("hasAnyRole('TEACHER','ADMIN')")
    @Operation(summary = "批量导入题目", description = "JSON 批量导入（兼容保留，自动跳过无效项）；"
            + "入参字段真名同 POST /questions/create，服务端字段不接受传入；Excel(.xlsx) 批量导入请使用 /teacher/questions/import-excel")
    public ApiResponse<BatchImportResultVO> batchImport(@RequestBody List<QuestionSaveDTO> items, Authentication auth) {
        List<Question> questions = new ArrayList<>(items == null ? 0 : items.size());
        if (items != null) {
            for (QuestionSaveDTO item : items) {
                Question question = item == null ? new Question() : item.toEntity();
                courseAccessControl.assertCanManageCourseForWrite(question.getCourseId(), auth);
                questions.add(question);
            }
        }
        int imported = questionService.batchImport(questions, (Long) auth.getPrincipal());
        return ApiResponse.success("导入完成", new BatchImportResultVO(imported, questions.size()));
    }
}


