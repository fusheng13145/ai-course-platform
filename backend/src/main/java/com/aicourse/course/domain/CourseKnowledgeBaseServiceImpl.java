package com.aicourse.course.domain;

import com.aicourse.course.domain.CourseKnowledgeBaseServiceImpl;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.Course;
import com.aicourse.course.model.CourseChapter;
import com.aicourse.enrollment.model.CourseEnrollment;
import com.aicourse.storage.model.Resource;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.shared.web.ContractPaths;
import com.aicourse.course.domain.CourseChapterService;
import com.aicourse.course.domain.CourseCorpusVersionService;
import com.aicourse.enrollment.domain.CourseEnrollmentService;
import com.aicourse.course.domain.CourseKnowledgeBaseService;
import com.aicourse.course.domain.CourseService;
import com.aicourse.ai.domain.RAGService;
import com.aicourse.storage.domain.ResourceService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 课程知识库编排服务实现（消费侧）。
 * <p>
 * 枚举课程结构化资料并幂等灌入 RAG 知识库：
 * <ol>
 *   <li><b>课程简介</b>：{@code course.description} → 文档名 {@code [课程简介] <课程名>}；</li>
 *   <li><b>章节</b>：按 {@code orderIndex} 排序，只取自身及祖先均已发布的章节，文档名 {@code [章节] <标题>}；</li>
 *   <li><b>资源</b>：取审核正常、生命周期发布，且绑定章节有效可见的资源，文档名 {@code [资源] <文件名>}。</li>
 * </ol>
 * 幂等：先以 {@link RAGService#listDocuments(Long)} 取回已有文档（名称 + id + 正文），
 * 同名时**比对正文**——相同即跳过，不同则走 {@link RAGService#updateDocument} 覆盖（C2-3，2026-11-17）。
 * 原实现只按名称跳过，课程简介/章节正文改过后重跑仍沿用旧内容，且 {@code skipped} 计数会误导教师。
 * </p>
 * <p>
 * <b>失败可见</b>（不静默、不误导）：
 * <ul>
 *   <li>{@code rag.enabled=false}（默认）→ {@code mode=LOCAL}，只枚举不写入，
 *       {@code note} 如实说明「引擎未接入、枚举了 N 条、接入后重试即写入」；</li>
 *   <li>已启用但引擎不可用/写入中途降级 → {@code mode=UNAVAILABLE}，附 {@code error} 与 {@code code=503}；</li>
 *   <li>课程不存在 → 抛 {@code BusinessException(404)}，由全局异常处理器返回错误信封。</li>
 * </ul>
 * </p>
 */
@Service
@Slf4j
public class CourseKnowledgeBaseServiceImpl implements CourseKnowledgeBaseService {

    private static final ObjectMapper OM = new ObjectMapper();

    /** 文档来源分类（写入文档名前缀，并回传前端以便展示）。 */
    private static final String SRC_INTRO = "课程简介";
    private static final String SRC_CHAPTER = "章节";
    private static final String SRC_RESOURCE = "资源";

    /** 单个文档内容的长度上限，避免超长章节把 rag 请求体撑爆（引擎侧另有切分）。 */
    private static final int MAX_CONTENT_LENGTH = 8000;

    /**
     * 课程级知识库文档（教师侧直接入库的教材正文等）对学生的可见门槛：
     * 正文不足该长度的条目视为占位说明，不进入学生召回白名单。
     *
     * <p>为什么需要这一类：课程结构派生语料（简介/章节/资源说明）只是“索引摘要”，
     * 教材正文往往是教师通过 AI 语料入口直接入库的独立文档；如果白名单只认结构派生名，
     * 学生检索永远拿不到正文，只能拿到几十字的占位片段（X-06 消融实测：可答题 10/15 因此拒答）。</p>
     */
    private static final int MIN_COURSE_KB_DOC_CHARS = 200;

    /** 班级级资源的文档名前缀；这类文档只按学生所在教学班收窄，不做“课程级默认可见”。 */
    private static final String RESOURCE_DOC_PREFIX = "[资源] ";

    private final boolean ragEnabled;
    private final RAGService ragService;
    private final CourseService courseService;
    private final CourseChapterService courseChapterService;
    private final ResourceService resourceService;
    private final CourseCorpusVersionService corpusVersionService;
    private final CourseEnrollmentService enrollmentService;

    public CourseKnowledgeBaseServiceImpl(
            @Value("${rag.enabled:true}") boolean ragEnabled,
            RAGService ragService,
            CourseService courseService,
            CourseChapterService courseChapterService,
            ResourceService resourceService,
            CourseCorpusVersionService corpusVersionService,
            CourseEnrollmentService enrollmentService) {
        this.ragEnabled = ragEnabled;
        this.ragService = ragService;
        this.courseService = courseService;
        this.courseChapterService = courseChapterService;
        this.resourceService = resourceService;
        this.corpusVersionService = corpusVersionService;
        this.enrollmentService = enrollmentService;
    }

    @Override
    public String buildFromCourse(Long courseId) {
        Course course = courseId == null ? null : courseService.getById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在或已被删除");
        }

        List<KbDoc> candidates = collectDocuments(course);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("courseId", course.getId());
        result.put("courseName", course.getName());
        result.put("total", candidates.size());
        result.put("documents", documentViews(candidates));
        // 默认值先落位：LOCAL / UNAVAILABLE 分支均未真正写入，added/skipped 恒为 0，
        // 保证前端拿到的字段形状一致（不必对缺字段做特例判断）。
        result.put("added", 0);
        result.put("updated", 0);
        result.put("skipped", 0);
        result.put("removed", 0);

        if (!ragEnabled) {
            result.put("mode", ContractPaths.MODE_LOCAL);
            result.put("note", candidates.isEmpty()
                    ? "课程暂无可入库资料（简介、章节、资源均为空），未写入任何文档"
                    : "RAG 引擎未接入（rag.enabled=false）：已在消费侧枚举 " + candidates.size()
                      + " 条课程资料，但未真正写入引擎；引擎接入后重新执行即可写入并重建索引");
            return write(result);
        }

        Map<String, ExistingDoc> existingDocs = loadExistingDocuments(courseId);
        if (existingDocs == null) {
            return unavailable(result, "RAG 引擎不可用：未能读取已有文档列表，本次未写入任何文档");
        }

        // SC-03：先清理“已不在候选集内”的托管文档（未发布章节、已下线/改名的课程资料）。
        // 只删本服务命名的三类文档，教师经 /rag/documents 手工添加的文档不动。
        // 若旧文档删不掉，继续写入只会让学生继续召回旧内容，因此必须整批判失败。
        Set<String> candidateNames = new HashSet<>();
        for (KbDoc doc : candidates) {
            candidateNames.add(doc.name());
        }
        int removed = 0;
        int removeFailed = 0;
        for (Map.Entry<String, ExistingDoc> entry : existingDocs.entrySet()) {
            String name = entry.getKey();
            if (!isManagedDocumentName(name) || candidateNames.contains(name)) {
                continue;
            }
            ExistingDoc existing = entry.getValue();
            if (existing.id() == null
                    || isEngineUnavailable(readJson(ragService.deleteDocument(existing.id())))) {
                removeFailed++;
                continue;
            }
            removed++;
        }
        result.put("removed", removed);
        if (removeFailed > 0) {
            return unavailable(result, "有 " + removeFailed
                    + " 篇已下线/未发布资料未能从知识库移除；为避免学生继续召回，本次构建判失败");
        }

        if (candidates.isEmpty()) {
            result.put("mode", ContractPaths.MODE_ENGINE);
            result.put("note", removed > 0
                    ? "课程暂无可入库资料；已从知识库移除 " + removed + " 篇未发布/已下线资料"
                    : "课程暂无可入库资料（简介、章节、资源均为空），知识库无变更");
            recordCorpusVersion(result, course.getId(), candidates);
            return write(result);
        }

        int added = 0;
        int updated = 0;
        int skipped = 0;
        int failed = 0;
        for (KbDoc doc : candidates) {
            ExistingDoc existing = existingDocs.get(doc.name());
            if (existing == null) {
                if (isEngineUnavailable(readJson(ragService.addDocument(courseId, doc.name(), doc.content())))) {
                    failed++;
                    continue;
                }
                added++;
                continue;
            }
            // 同名文档：比对内容，相同则跳过、不同则覆盖。
            // 引擎未返回正文（content=null）或缺少 id 时无法安全比对，保守跳过——
            // 宁可不同步，也不误覆盖教师手动改过的内容。
            if (existing.id() == null || existing.content() == null || existing.content().equals(doc.content())) {
                skipped++;
                continue;
            }
            if (isEngineUnavailable(readJson(ragService.updateDocument(existing.id(), doc.content())))) {
                failed++;
                continue;
            }
            updated++;
        }

        Integer indexedChunks = null;
        boolean indexFailed = false;
        // 只更新正文也必须重建索引，否则向量仍是旧文本，检索会继续命中旧内容；
        // 删除旧文档同样会让索引失效，必须一并重建。
        if (added > 0 || updated > 0 || removed > 0) {
            JsonNode indexNode = readJson(ragService.buildIndex(courseId));
            if (isEngineUnavailable(indexNode)) {
                indexFailed = true;
            } else if (indexNode != null && indexNode.has("indexedChunks") && !indexNode.get("indexedChunks").isNull()) {
                indexedChunks = indexNode.get("indexedChunks").asInt();
            }
        }

        result.put("added", added);
        result.put("updated", updated);
        result.put("skipped", skipped);
        if (indexedChunks != null) {
            result.put("indexedChunks", indexedChunks);
        }

        if (failed > 0 || indexFailed) {
            String detail = indexFailed
                    ? "RAG 引擎在重建索引阶段不可用，已写入 " + added + " 篇、更新 " + updated
                      + " 篇、移除 " + removed + " 篇但索引未重建"
                    : "RAG 引擎不可用，有 " + failed + " 篇课程资料未能写入";
            return unavailable(result, detail);
        }

        result.put("mode", ContractPaths.MODE_ENGINE);
        result.put("note", "已新增 " + added + " 篇、更新 " + updated + " 篇（内容有变更）、跳过 " + skipped
                + " 篇（内容未变）、移除 " + removed + " 篇（未发布/已下线），并重建课程索引");
        recordCorpusVersion(result, course.getId(), candidates);
        return write(result);
    }

    @Override
    public Set<String> studentVisibleDocumentNames(Long courseId, Long studentId) {
        Course course = courseId == null ? null : courseService.getById(courseId);
        if (course == null || studentId == null) {
            return Set.of();
        }
        CourseEnrollment enrollment = enrollmentService.getOne(
                new LambdaQueryWrapper<CourseEnrollment>()
                        .eq(CourseEnrollment::getStudentId, studentId)
                        .eq(CourseEnrollment::getCourseId, courseId)
                        .eq(CourseEnrollment::getIsActive, true)
                        .eq(CourseEnrollment::getApprovalStatus, "APPROVED")
                        .orderByDesc(CourseEnrollment::getId)
                        .last("LIMIT 1"));
        if (enrollment == null) {
            return Set.of();
        }
        Set<String> names = new HashSet<>();
        for (KbDoc doc : collectDocuments(course, enrollment.getTeachingClassId(), true)) {
            names.add(doc.name());
        }
        names.addAll(courseLevelKnowledgeBaseDocumentNames(courseId));
        return names;
    }

    /**
     * 课程级知识库文档名：本课程索引里正文有实际篇幅、且不是班级级资源说明的文档。
     *
     * <p>边界：{@code [资源] } 前缀的文档一律留给结构候选集按教学班判定，避免这条路径放宽班级级资源；
     * 其余文档按课程归属视为课程级语料，选课通过的学生可召回。引擎不可用时返回空集合，
     * 由调用方按“只看结构候选集”降级——宁可少召回，也不放行未知文档。</p>
     */
    private Set<String> courseLevelKnowledgeBaseDocumentNames(Long courseId) {
        Map<String, ExistingDoc> existing = loadExistingDocuments(courseId);
        if (existing == null || existing.isEmpty()) {
            return Set.of();
        }
        Set<String> names = new HashSet<>();
        for (Map.Entry<String, ExistingDoc> entry : existing.entrySet()) {
            String name = entry.getKey();
            if (name == null || name.startsWith(RESOURCE_DOC_PREFIX)) {
                continue;
            }
            String content = entry.getValue().content();
            if (content != null && content.strip().length() >= MIN_COURSE_KB_DOC_CHARS) {
                names.add(name);
            }
        }
        return names;
    }

    /** 课程级知识库文档判定：非班级级资源名，且正文达到最小篇幅。 */
    private boolean isCourseLevelKnowledgeBaseDocument(String name, ExistingDoc doc) {
        if (name == null || name.startsWith(RESOURCE_DOC_PREFIX) || doc == null) {
            return false;
        }
        String content = doc.content();
        return content != null && content.strip().length() >= MIN_COURSE_KB_DOC_CHARS;
    }

    /**
     * 只读检查“应入库候选集”与“引擎实际文档”的差异。
     *
     * <p>语义：{@code candidates} 是当前学生可读、应进入共享索引的文档；
     * {@code stale} 仍在引擎里但已不在候选集（未发布章节/隐藏资源/改名/删除），
     * 这些文档在下一次构建前仍可能被学生召回。检查本身不修改任何状态。</p>
     */
    @Override
    public String inspectLifecycle(Long courseId) {
        Course course = courseId == null ? null : courseService.getById(courseId);
        if (course == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "课程不存在或已被删除");
        }
        List<KbDoc> candidates = collectDocuments(course);
        Set<String> candidateNames = new HashSet<>();
        List<Map<String, Object>> documents = new ArrayList<>();
        for (KbDoc doc : candidates) {
            candidateNames.add(doc.name());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", doc.name());
            item.put("source", doc.source());
            documents.add(item);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("courseId", course.getId());
        result.put("courseName", course.getName());
        result.put("totalCandidates", candidates.size());
        result.put("documents", documents);

        if (!ragEnabled) {
            result.put("mode", ContractPaths.MODE_LOCAL);
            result.put("indexedManaged", 0);
            result.put("missing", List.of());
            result.put("stale", List.of());
            result.put("unmanaged", List.of());
            result.put("corpusVersion", null);
            result.put("note", "RAG 引擎未接入（rag.enabled=false），无法检查实际索引；候选集已枚举");
            return write(result);
        }

        Map<String, ExistingDoc> existing = loadExistingDocuments(courseId);
        if (existing == null) {
            result.put("indexedManaged", 0);
            result.put("missing", List.of());
            result.put("stale", List.of());
            result.put("unmanaged", List.of());
            return unavailable(result, "RAG 引擎不可用：未能读取已有文档列表，无法判断下线内容是否仍会被召回");
        }

        List<String> missing = new ArrayList<>();
        for (String name : candidateNames) {
            if (!existing.containsKey(name)) {
                missing.add(name);
            }
        }
        List<Map<String, Object>> stale = new ArrayList<>();
        List<Map<String, Object>> courseLevel = new ArrayList<>();
        List<String> unmanaged = new ArrayList<>();
        for (Map.Entry<String, ExistingDoc> entry : existing.entrySet()) {
            String name = entry.getKey();
            if (candidateNames.contains(name)) {
                continue;
            }
            if (isManagedDocumentName(name)) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", entry.getValue().id());
                item.put("name", name);
                stale.add(item);
            } else if (isCourseLevelKnowledgeBaseDocument(name, entry.getValue())) {
                // 教师侧入库的课程级正文（教材等）：学生可见，但不是结构派生语料，不参与 stale 清理。
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", entry.getValue().id());
                item.put("name", name);
                courseLevel.add(item);
            } else {
                unmanaged.add(name);
            }
        }

        result.put("mode", ContractPaths.MODE_ENGINE);
        result.put("indexedManaged", existing.size() - unmanaged.size());
        result.put("missing", missing);
        result.put("stale", stale);
        result.put("courseLevelDocuments", courseLevel);
        result.put("unmanaged", unmanaged);
        result.put("corpusVersion", corpusVersionService.currentVersion(courseId));
        result.put("note", stale.isEmpty()
                ? "候选集与共享索引一致，未发现已下线内容残留"
                : "有 " + stale.size() + " 篇已下线/未发布内容仍在共享索引；请重建知识库后再对外答疑");
        return write(result);
    }

    /**
     * 记录本次构建的语料版本（候选文档内容指纹）。
     *
     * <p>只有真正写入/重建成功的分支才调用；LOCAL/UNAVAILABLE 不记版本，避免把“没建成”说成“已建成”。
     * 指纹只依赖候选文档的名称与内容，同一语料重复构建不变，教材改版后会自然变化。</p>
     */
    private void recordCorpusVersion(Map<String, Object> result, Long courseId, List<KbDoc> docs) {
        String version = fingerprint(docs);
        String stored = corpusVersionService.recordVersion(courseId, version, docs.size());
        result.put("corpusVersion", version);
        result.put("corpusVersionStored", stored != null);
    }

    /** 候选文档指纹：名称与内容按稳定顺序拼接后取 SHA-256 前 16 位。 */
    private static String fingerprint(List<KbDoc> docs) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (KbDoc doc : docs) {
                digest.update(doc.name().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) '\n');
                digest.update(doc.content().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
            }
            byte[] hash = digest.digest();
            StringBuilder hex = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                hex.append(String.format("%02x", hash[i]));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("计算课程语料指纹失败", e);
        }
    }

    // ===================== 资料枚举 =====================

    /** 枚举课程可入库资料（简介 → 章节 → 资源，顺序稳定便于前端展示）。
     *
     * <p><b>可见性口径（SC-03 / SC-05c，2026-12-12）</b>：本知识库是<b>学生问答共享索引</b>，
     * 只允许纳入学生当前可读的内容。章节必须自身及所有祖先 {@code isPublished=true}——
     * 否则父章节未发布、子章节单独发布时，学生会通过章节树看不到、却能从 AI 问答读到。
     * 资源必须满足审核正常 + 生命周期发布；若绑定了章节，该章节还必须在有效可见集合内，
     * 防止“资源已发布、章节仍草稿”时泄漏。资源不按 {@code visibleToAll} 过滤：该字段的语义是
     * “全平台可见 / 仅课程成员可见”，两种取值对已选课学生都可读（见
     * {@code ResourceAccessSupport#canAccessResource}），过滤它反而会误删正常课程资料。</p>
     */
    private List<KbDoc> collectDocuments(Course course) {
        return collectDocuments(course, null, false);
    }

    /**
     * @param teachingClassId 学生所属教学班；仅 {@code restrictToClass=true} 时生效
     * @param restrictToClass true 表示按学生视角过滤班级级资源（由检索期校验使用）
     */
    private List<KbDoc> collectDocuments(Course course, Long teachingClassId, boolean restrictToClass) {
        List<KbDoc> docs = new ArrayList<>();

        if (notBlank(course.getDescription())) {
            docs.add(new KbDoc("[课程简介] " + safeName(course.getName()),
                    SRC_INTRO, truncate(safeName(course.getName()) + "\n" + course.getDescription())));
        }

        List<CourseChapter> chapters = courseChapterService.list(
                new LambdaQueryWrapper<CourseChapter>()
                        .eq(CourseChapter::getCourseId, course.getId())
                        .orderByAsc(CourseChapter::getOrderIndex, CourseChapter::getId));
        Map<Long, CourseChapter> chapterById = new HashMap<>();
        for (CourseChapter chapter : chapters) {
            if (chapter.getId() != null) {
                chapterById.put(chapter.getId(), chapter);
            }
        }
        Set<Long> visibleChapterIds = new HashSet<>();
        for (CourseChapter chapter : chapters) {
            if (isEffectivelyPublished(chapter, chapterById, new HashSet<>())) {
                visibleChapterIds.add(chapter.getId());
            }
        }
        for (CourseChapter chapter : chapters) {
            if (!notBlank(chapter.getTitle()) || !visibleChapterIds.contains(chapter.getId())) {
                continue;
            }
            String content = notBlank(chapter.getContent())
                    ? chapter.getTitle() + "\n" + chapter.getContent()
                    : chapter.getTitle();
            docs.add(new KbDoc("[章节] " + chapter.getTitle(), SRC_CHAPTER, truncate(content)));
        }

        LambdaQueryWrapper<Resource> resourceQuery = new LambdaQueryWrapper<Resource>()
                .eq(Resource::getCourseId, course.getId())
                .eq(Resource::getModerationStatus, Resource.MODERATION_NORMAL)
                // 语料生命周期（V75）：归档/下线不进入候选集；与审核状态独立。
                .eq(Resource::getLifecycleStatus, Resource.LIFECYCLE_PUBLISHED)
                .orderByAsc(Resource::getId);
        if (restrictToClass) {
            // 班级级资源：学生只看到本班资源 + 未限定班级的课程资源；非本班资源不进入候选集。
            if (teachingClassId == null) {
                resourceQuery.isNull(Resource::getTeachingClassId);
            } else {
                resourceQuery.and(w -> w.isNull(Resource::getTeachingClassId)
                        .or().eq(Resource::getTeachingClassId, teachingClassId));
            }
        }
        List<Resource> resources = resourceService.list(resourceQuery);
        for (Resource resource : resources) {
            // SQL 已按 moderation_status=NORMAL + lifecycle_status=PUBLISHED 过滤；
            // 这里再做一次内存判定，防止上层替换数据源/测试桩绕过条件。
            if (!Resource.MODERATION_NORMAL.equals(resource.getModerationStatus())) {
                continue;
            }
            if (!Resource.LIFECYCLE_PUBLISHED.equals(resource.getLifecycleStatus())) {
                continue;
            }
            if (restrictToClass && resource.getTeachingClassId() != null
                    && !resource.getTeachingClassId().equals(teachingClassId)) {
                continue;
            }
            if (!notBlank(resource.getFileName())) {
                continue;
            }
            Long chapterId = resource.getChapterId();
            if (chapterId != null && chapterId > 0 && !visibleChapterIds.contains(chapterId)) {
                continue;
            }
            String content = notBlank(resource.getDescription())
                    ? resource.getFileName() + "\n" + resource.getDescription()
                    : resource.getFileName();
            docs.add(new KbDoc("[资源] " + resource.getFileName(), SRC_RESOURCE, truncate(content)));
        }

        return docs;
    }

    /**
     * 章节是否对学生有效可见：自身已发布，且父链每一级都已发布。
     * 父章节缺失（脏数据）按不可见处理；环引用直接判不可见，避免递归死循环。
     */
    private boolean isEffectivelyPublished(CourseChapter chapter,
                                           Map<Long, CourseChapter> chapterById,
                                           Set<Long> visiting) {
        if (chapter == null || !Boolean.TRUE.equals(chapter.getIsPublished())) {
            return false;
        }
        Long id = chapter.getId();
        if (id != null && !visiting.add(id)) {
            return false;
        }
        Long parentId = chapter.getParentId();
        if (parentId == null || parentId == 0L) {
            return true;
        }
        return isEffectivelyPublished(chapterById.get(parentId), chapterById, visiting);
    }

    /**
     * 取知识库已有文档（文档名 → id + 正文）；引擎不可用（列表请求返回 503）或解析失败时返回 null。
     *
     * <p><b>为什么要连正文一起取</b>（C2-3，2026-11-17）：原先只取文档名集合，命中即跳过，
     * 导致课程简介/章节正文改过之后重跑构建仍沿用旧内容，且返回的 {@code skipped} 计数
     * 让教师误以为"已更新"。取回正文后即可比对：相同跳过、不同覆盖。</p>
     *
     * <p><b>成本</b>：列表接口本就返回全文，原先只是解析时丢弃了；本方法不新增请求，
     * 只多占一份内存引用，课程级文档量（数十篇）可接受。</p>
     */
    private Map<String, ExistingDoc> loadExistingDocuments(Long courseId) {
        JsonNode root = readJson(ragService.listDocuments(courseId));
        if (isEngineUnavailable(root)) {
            return null;
        }
        Map<String, ExistingDoc> docs = new HashMap<>();
        JsonNode arr = root == null ? null : root.get("documents");
        if (arr != null && arr.isArray()) {
            for (JsonNode d : arr) {
                String name = textOrNull(d, "documentName");
                if (name == null) {
                    name = textOrNull(d, "name");
                }
                if (name == null) {
                    continue;
                }
                Long id = d.hasNonNull("id") ? d.get("id").asLong() : null;
                String content = textOrNull(d, "content");
                docs.put(name, new ExistingDoc(id, content));
            }
        }
        return docs;
    }

    // ===================== 序列化与解析 =====================

    private List<Map<String, Object>> documentViews(List<KbDoc> docs) {
        List<Map<String, Object>> views = new ArrayList<>(docs.size());
        for (KbDoc d : docs) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("name", d.name());
            view.put("source", d.source());
            views.add(view);
        }
        return views;
    }

    /** 构造「引擎不可用」结果：补 mode=UNAVAILABLE / error / code=503（与 RAG 契约语义一致）。 */
    private String unavailable(Map<String, Object> result, String detail) {
        result.put("mode", ContractPaths.MODE_UNAVAILABLE);
        result.put("error", ContractPaths.MSG_RAG_UNAVAILABLE);
        result.put("code", ContractPaths.CODE_UNAVAILABLE);
        result.put("note", detail);
        return write(result);
    }

    private String write(Map<String, Object> payload) {
        try {
            return OM.writeValueAsString(payload);
        } catch (Exception e) {
            log.warn("课程知识库构建结果序列化失败：{}", e.getMessage());
            return "{\"error\":\"" + ContractPaths.MSG_RAG_UNAVAILABLE + "\",\"code\":"
                    + ContractPaths.CODE_UNAVAILABLE + "}";
        }
    }

    private JsonNode readJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OM.readTree(raw);
        } catch (Exception e) {
            log.debug("RAG 响应解析失败：{}", e.getMessage());
            return null;
        }
    }

    /** 判定调用结果是否代表「引擎不可用」：响应缺失/非对象，或 code=503，或 mode=UNAVAILABLE。 */
    private boolean isEngineUnavailable(JsonNode node) {
        if (node == null || !node.isObject()) {
            return true;
        }
        if (node.has(ContractPaths.R_CODE)
                && node.get(ContractPaths.R_CODE).asInt() == ContractPaths.CODE_UNAVAILABLE) {
            return true;
        }
        return ContractPaths.MODE_UNAVAILABLE.equals(textOrNull(node, ContractPaths.R_MODE));
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null || !node.has(field) || node.get(field).isNull()) {
            return null;
        }
        return node.get(field).asText();
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    /** 是否为本服务托管的三类文档名；只对这些文档做“候选集外清理”，不误删教师手工文档。 */
    private static boolean isManagedDocumentName(String name) {
        return name != null && (name.startsWith("[课程简介] ")
                || name.startsWith("[章节] ")
                || name.startsWith("[资源] "));
    }

    private static String safeName(String s) {
        return notBlank(s) ? s : "未命名";
    }

    private static String truncate(String s) {
        return s.length() > MAX_CONTENT_LENGTH ? s.substring(0, MAX_CONTENT_LENGTH) : s;
    }

    /** 待入库文档（名称用于幂等去重，来源用于前端展示）。 */
    private record KbDoc(String name, String source, String content) {
    }

    /** 知识库中已存在的文档（id 用于覆盖更新，content 用于判断是否变更）。 */
    private record ExistingDoc(Long id, String content) {
    }
}
