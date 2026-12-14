package com.aicourse.assessment.domain.question;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.assessment.model.Question;
import com.aicourse.assessment.model.QuestionVersion;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.assessment.infrastructure.QuestionVersionMapper;
import com.aicourse.shared.security.CourseAccessControl;
import com.aicourse.assessment.domain.QuestionService;
import com.aicourse.assessment.model.QuestionVersionVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 题目版本快照（L1-07）。
 *
 * <p>写入时机：题目创建 / 修改 / 恢复后追加快照；修改前若无任何快照，先把**改前**状态补成 v1，
 * 保证「改一次就丢原始题干」不会再发生。快照只含业务字段（题干 / 选项 / 答案 / 难度 / 分值 /
 * 知识点 / 解析 / 启用态），不含 usage_count、correct_rate 等运行期读数。</p>
 */
@Component
public class QuestionVersionComponent {

    private final QuestionVersionMapper versionMapper;
    private final QuestionService questionService;
    private final CourseAccessControl courseAccessControl;
    private final ObjectMapper objectMapper;

    public QuestionVersionComponent(QuestionVersionMapper versionMapper,
                                    QuestionService questionService,
                                    CourseAccessControl courseAccessControl,
                                    ObjectMapper objectMapper) {
        this.versionMapper = versionMapper;
        this.questionService = questionService;
        this.courseAccessControl = courseAccessControl;
        this.objectMapper = objectMapper;
    }

    /** 修改前调用：没有任何历史时，把当前状态补成第 1 版。 */
    public void ensureBaseline(Long questionId, Authentication auth) {
        Long count = versionMapper.selectCount(new LambdaQueryWrapper<QuestionVersion>()
                .eq(QuestionVersion::getQuestionId, questionId));
        if (count != null && count > 0) {
            return;
        }
        Question current = questionService.getById(questionId);
        if (current != null) {
            appendSnapshot(current, auth);
        }
    }

    /** 写入成功后调用：追加一版。 */
    public void recordAfterWrite(Long questionId, Authentication auth) {
        Question current = questionService.getById(questionId);
        if (current != null) {
            appendSnapshot(current, auth);
        }
    }

    /** 版本列表（新 → 旧）。 */
    public List<QuestionVersionVO> versions(Long questionId, Authentication auth) {
        Question question = requireQuestion(questionId);
        courseAccessControl.assertCanManageCourse(question.getCourseId(), auth);
        List<QuestionVersion> rows = versionMapper.selectList(new LambdaQueryWrapper<QuestionVersion>()
                .eq(QuestionVersion::getQuestionId, questionId)
                .orderByDesc(QuestionVersion::getVersionNo));
        int latest = rows.isEmpty() ? 0 : rows.get(0).getVersionNo();
        List<QuestionVersionVO> result = new ArrayList<>(rows.size());
        for (QuestionVersion row : rows) {
            Map<String, Object> snapshot = readSnapshot(row.getSnapshot());
            result.add(new QuestionVersionVO(
                    row.getVersionNo(),
                    row.getCreatedAt(),
                    row.getCreatedBy(),
                    text(snapshot.get("content")),
                    text(snapshot.get("type")),
                    decimal(snapshot.get("score")),
                    text(snapshot.get("difficulty")),
                    row.getVersionNo() == latest));
        }
        return result;
    }

    /**
     * 按版本还原题目：先把当前状态固化成新版本，再把指定快照写回，最后追加还原后的版本。
     * 还原只覆盖业务字段，题目 ID / 课程归属 / 创建人 / 统计读数保持不变。
     */
    @Transactional(rollbackFor = Exception.class)
    public Question restore(Long questionId, Integer versionNo, Authentication auth) {
        Question existing = requireQuestion(questionId);
        courseAccessControl.assertCanManageCourseForWrite(existing.getCourseId(), auth);
        QuestionVersion target = versionMapper.selectOne(new LambdaQueryWrapper<QuestionVersion>()
                .eq(QuestionVersion::getQuestionId, questionId)
                .eq(QuestionVersion::getVersionNo, versionNo));
        if (target == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "版本不存在：" + versionNo);
        }
        Map<String, Object> snapshot = readSnapshot(target.getSnapshot());
        // 还原前先把当前状态固化，保证「还原」本身也可回退
        appendSnapshot(existing, auth);

        Question patch = new Question();
        patch.setId(questionId);
        patch.setType(text(snapshot.get("type")));
        patch.setContent(text(snapshot.get("content")));
        patch.setOptions(text(snapshot.get("options")));
        patch.setCorrectAnswers(text(snapshot.get("correctAnswers")));
        patch.setDifficulty(text(snapshot.get("difficulty")));
        patch.setScore(decimal(snapshot.get("score")));
        patch.setKnowledgePoints(text(snapshot.get("knowledgePoints")));
        patch.setExplanation(text(snapshot.get("explanation")));
        patch.setIsActive(bool(snapshot.get("isActive")));
        patch.setCourseId(existing.getCourseId());
        questionService.updateQuestion(patch);

        Question restored = questionService.getById(questionId);
        if (restored != null) {
            appendSnapshot(restored, auth);
        }
        return restored;
    }

    private Question requireQuestion(Long questionId) {
        Question question = questionService.getById(questionId);
        if (question == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "题目不存在");
        }
        return question;
    }

    private void appendSnapshot(Question question, Authentication auth) {
        QuestionVersion latest = versionMapper.selectOne(new LambdaQueryWrapper<QuestionVersion>()
                .eq(QuestionVersion::getQuestionId, question.getId())
                .orderByDesc(QuestionVersion::getVersionNo)
                .last("LIMIT 1"));
        int next = latest == null ? 1 : latest.getVersionNo() + 1;
        QuestionVersion version = new QuestionVersion();
        version.setQuestionId(question.getId());
        version.setVersionNo(next);
        version.setSnapshot(writeSnapshot(question));
        version.setCreatedBy(auth != null ? (Long) auth.getPrincipal() : null);
        versionMapper.insert(version);
    }

    private String writeSnapshot(Question question) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("type", question.getType());
        snapshot.put("content", question.getContent());
        snapshot.put("options", question.getOptions());
        snapshot.put("correctAnswers", question.getCorrectAnswers());
        snapshot.put("difficulty", question.getDifficulty());
        snapshot.put("score", question.getScore());
        snapshot.put("knowledgePoints", question.getKnowledgePoints());
        snapshot.put("explanation", question.getExplanation());
        snapshot.put("isActive", question.getIsActive());
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "题目快照写入失败");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> readSnapshot(String snapshot) {
        try {
            return objectMapper.readValue(snapshot, Map.class);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "题目快照读取失败");
        }
    }

    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof Number number
                ? new BigDecimal(number.toString())
                : new BigDecimal(String.valueOf(value));
    }

    /** 快照缺 isActive（早于该字段的历史）时按「启用」还原，避免还原出不可见题目。 */
    private static boolean bool(Object value) {
        if (value == null) {
            return true;
        }
        return value instanceof Boolean flag ? flag : Boolean.parseBoolean(String.valueOf(value));
    }
}
