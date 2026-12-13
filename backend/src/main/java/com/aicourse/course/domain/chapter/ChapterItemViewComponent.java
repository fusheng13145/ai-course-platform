package com.aicourse.course.domain.chapter;

import com.aicourse.course.domain.chapter.ChapterItemRules;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.assessment.model.Question;
import com.aicourse.storage.model.Resource;
import com.aicourse.course.model.Task;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.storage.domain.ResourceService;
import com.aicourse.course.domain.TaskService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 章节任务点视图协作者：把任务点引用的资料 / 作业 / 题目一次批量取回并组装成出参。
 *
 * <p>教师大纲、学生大纲、章节详情三处共用同一份组装逻辑，避免三处各解析一遍 JSON 载荷而分叉。
 * 本组件只读；角色相关的进度 / 统计字段由调用方在此基础上追加。</p>
 */
@Component
public class ChapterItemViewComponent {

    private static final Logger log = LoggerFactory.getLogger(ChapterItemViewComponent.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<Map<Long, BigDecimal>> SCORE_MAP = new TypeReference<>() {
    };

    private final ResourceService resourceService;
    private final TaskService taskService;
    private final QuestionService questionService;

    public ChapterItemViewComponent(ResourceService resourceService,
                                    TaskService taskService,
                                    QuestionService questionService) {
        this.resourceService = resourceService;
        this.taskService = taskService;
        this.questionService = questionService;
    }

    /** 一批任务点引用到的资料、作业与题目（按需加载，避免 N+1）。 */
    public static final class Resolved {
        private final Map<Long, Resource> resources;
        private final Map<Long, Task> tasks;
        private final Map<Long, Question> questions;

        Resolved(Map<Long, Resource> resources, Map<Long, Task> tasks, Map<Long, Question> questions) {
            this.resources = resources;
            this.tasks = tasks;
            this.questions = questions;
        }

        public Resource resource(Long id) {
            return id == null ? null : resources.get(id);
        }

        public Task task(Long id) {
            return id == null ? null : tasks.get(id);
        }

        public Question question(Long id) {
            return id == null ? null : questions.get(id);
        }
    }

    /** 批量解析任务点载荷；{@code withQuestions} 为真时同时取回测验题目（供教师编辑与学生作答）。 */
    public Resolved resolve(List<ChapterItem> items, boolean withQuestions) {
        if (items == null || items.isEmpty()) {
            return new Resolved(Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap());
        }
        LinkedHashSet<Long> resourceIds = new LinkedHashSet<>();
        LinkedHashSet<Long> taskIds = new LinkedHashSet<>();
        LinkedHashSet<Long> questionIds = new LinkedHashSet<>();
        for (ChapterItem item : items) {
            if (item.getResourceId() != null) {
                resourceIds.add(item.getResourceId());
            }
            if (item.getTaskId() != null) {
                taskIds.add(item.getTaskId());
            }
            if (withQuestions) {
                questionIds.addAll(questionIdsOf(item));
            }
        }
        return new Resolved(
                loadResources(resourceIds),
                loadTasks(taskIds),
                withQuestions ? loadQuestions(questionIds) : Collections.emptyMap());
    }

    /**
     * 学生是否可见：任务点已发布；资料型任务点的资料仍在；作业型任务点的作业已发布。
     * 未发布章节由调用方整章过滤。
     */
    public boolean visibleToStudents(ChapterItem item, Resolved resolved) {
        if (item == null || !Boolean.TRUE.equals(item.getIsPublished())) {
            return false;
        }
        if (ChapterItemRules.isResourceBased(item.getItemType())) {
            return resolved.resource(item.getResourceId()) != null;
        }
        if (ChapterItem.TYPE_ASSIGNMENT.equals(item.getItemType())) {
            Task task = resolved.task(item.getTaskId());
            if (task == null) {
                return false;
            }
            return "PUBLISHED".equals(task.getStatus()) || Boolean.TRUE.equals(task.getIsPublished());
        }
        return true;
    }

    /** 任务点出参（不含角色相关的进度 / 统计字段）。 */
    public Map<String, Object> toMap(ChapterItem item, Resolved resolved, boolean includeContent) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", item.getId());
        map.put("chapterId", item.getChapterId());
        map.put("itemType", item.getItemType());
        map.put("title", item.getTitle());
        map.put("orderIndex", item.getOrderIndex() != null ? item.getOrderIndex() : Integer.valueOf(0));
        map.put("isTaskPoint", Boolean.TRUE.equals(item.getIsTaskPoint()));
        map.put("isPublished", Boolean.TRUE.equals(item.getIsPublished()));
        map.put("requiredValue", ChapterItemRules.normalizeRequiredValue(item.getItemType(), item.getRequiredValue()));
        map.put("maxAttempts", item.getMaxAttempts() != null ? item.getMaxAttempts() : Integer.valueOf(0));
        map.put("timeLimit", item.getTimeLimit() != null ? item.getTimeLimit() : Integer.valueOf(0));
        map.put("fromLegacyContent", Boolean.TRUE.equals(item.getFromLegacyContent()));
        switch (String.valueOf(item.getItemType())) {
            case ChapterItem.TYPE_PAGE -> {
                if (includeContent) {
                    map.put("content", item.getContent() == null ? "" : item.getContent());
                }
            }
            case ChapterItem.TYPE_VIDEO, ChapterItem.TYPE_DOCUMENT -> {
                map.put("resourceId", item.getResourceId());
                Resource resource = resolved.resource(item.getResourceId());
                map.put("fileName", resource != null ? resource.getFileName() : null);
                map.put("fileType", resource != null ? resource.getFileType() : null);
                map.put("resourceMissing", resource == null);
            }
            case ChapterItem.TYPE_ASSIGNMENT -> {
                map.put("taskId", item.getTaskId());
                Task task = resolved.task(item.getTaskId());
                map.put("taskTitle", task != null ? task.getTitle() : null);
                map.put("dueDate", task != null && task.getDueDate() != null ? task.getDueDate().toString() : null);
                map.put("taskPublished", task != null
                        && ("PUBLISHED".equals(task.getStatus()) || Boolean.TRUE.equals(task.getIsPublished())));
                map.put("maxScore", task != null ? task.getMaxScore() : null);
            }
            case ChapterItem.TYPE_QUIZ -> {
                List<Long> questionIds = questionIdsOf(item);
                Map<Long, BigDecimal> scores = questionScoresOf(item);
                map.put("questionCount", questionIds.size());
                map.put("fullScore", fullScoreOf(questionIds, scores, resolved));
                if (includeContent) {
                    // 详情载荷附题目清单与配分，供教师编排回显；不含答案，答案只随作答结果返回
                    map.put("questionIds", questionIds);
                    map.put("questionScores", scores);
                }
            }
            default -> {
                log.warn("未知任务点类型，按无载荷输出: itemId={}, itemType={}", item.getId(), item.getItemType());
            }
        }
        return map;
    }

    /** 章节测验满分：显式分值优先，缺省取题目分值（题目缺失按 0 计）。 */
    public BigDecimal fullScoreOf(List<Long> questionIds, Map<Long, BigDecimal> scores, Resolved resolved) {
        BigDecimal total = BigDecimal.ZERO;
        for (Long questionId : questionIds) {
            BigDecimal score = scores.get(questionId);
            if (score == null) {
                Question question = resolved.question(questionId);
                score = question != null && question.getScore() != null ? question.getScore() : BigDecimal.ZERO;
            }
            total = total.add(score);
        }
        return total;
    }

    /** 任务点载荷里的题目 ID 有序列表；载荷损坏时按空处理并留痕。 */
    public List<Long> questionIdsOf(ChapterItem item) {
        if (item == null || item.getQuestionIds() == null || item.getQuestionIds().isBlank()) {
            return Collections.emptyList();
        }
        try {
            return JSON.readValue(item.getQuestionIds(), new TypeReference<List<Long>>() {
            });
        } catch (Exception e) {
            log.warn("章节测验题目ID载荷无法解析，按空处理: itemId={}, err={}", item.getId(), e.getMessage());
            return Collections.emptyList();
        }
    }

    /** 任务点载荷里的每题分值；载荷缺失或损坏时返回空表（调用方回退到题目分值）。 */
    public Map<Long, BigDecimal> questionScoresOf(ChapterItem item) {
        if (item == null || item.getQuestionScores() == null || item.getQuestionScores().isBlank()) {
            return Collections.emptyMap();
        }
        try {
            Map<Long, BigDecimal> scores = JSON.readValue(item.getQuestionScores(), SCORE_MAP);
            return scores == null ? Collections.emptyMap() : scores;
        } catch (Exception e) {
            log.warn("章节测验分值载荷无法解析，回退题目分值: itemId={}, err={}", item.getId(), e.getMessage());
            return Collections.emptyMap();
        }
    }

    private Map<Long, Resource> loadResources(LinkedHashSet<Long> ids) {
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Resource> indexed = new HashMap<>();
        List<Resource> rows = resourceService.listByIds(new ArrayList<>(ids));
        if (rows != null) {
            rows.stream().filter(row -> row.getId() != null)
                    .forEach(row -> indexed.put(row.getId(), row));
        }
        return indexed;
    }

    private Map<Long, Task> loadTasks(LinkedHashSet<Long> ids) {
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Task> indexed = new HashMap<>();
        List<Task> rows = taskService.listByIds(new ArrayList<>(ids));
        if (rows != null) {
            rows.stream().filter(row -> row.getId() != null)
                    .forEach(row -> indexed.put(row.getId(), row));
        }
        return indexed;
    }

    private Map<Long, Question> loadQuestions(LinkedHashSet<Long> ids) {
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, Question> indexed = new HashMap<>();
        List<Question> rows = questionService.listByIds(new ArrayList<>(ids));
        if (rows != null) {
            rows.stream().filter(row -> row.getId() != null)
                    .forEach(row -> indexed.put(row.getId(), row));
        }
        return indexed;
    }

    /** 空引用：调用方手里没有任务点、却需要一个可见性判定入参时使用。 */
    public static Resolved emptyResolved() {
        return new Resolved(Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap());
    }
}
