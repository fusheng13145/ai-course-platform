package com.aicourse.course.domain.chapter;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.course.model.command.ChapterAnnotationSaveDTO;
import com.aicourse.course.model.ChapterAnnotation;
import com.aicourse.course.model.ChapterItem;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.course.infrastructure.ChapterAnnotationMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 章节图文标注协作者：学生在图文任务点上划线并写批注（右栏「标注」页签）。
 * 标注归学生本人所有；写入前沿用任务点访问口径（已审批选课 + 任务点 / 章节已发布）。
 */
@Component
public class ChapterAnnotationComponent {

    private final ChapterItemProgressComponent progressComponent;
    private final ChapterAnnotationMapper annotationMapper;

    public ChapterAnnotationComponent(ChapterItemProgressComponent progressComponent,
                                      ChapterAnnotationMapper annotationMapper) {
        this.progressComponent = progressComponent;
        this.annotationMapper = annotationMapper;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(Long userId, Long courseId, Long chapterId) {
        progressComponent.assertApprovedStudent(userId, courseId);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (ChapterAnnotation annotation : annotationMapper.selectList(new LambdaQueryWrapper<ChapterAnnotation>()
                .eq(ChapterAnnotation::getStudentId, userId)
                .eq(ChapterAnnotation::getCourseId, courseId)
                .eq(ChapterAnnotation::getChapterId, chapterId)
                .orderByAsc(ChapterAnnotation::getCreatedAt)
                .orderByAsc(ChapterAnnotation::getId))) {
            rows.add(toMap(annotation));
        }
        return rows;
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> add(Long userId, Long courseId, Long itemId, ChapterAnnotationSaveDTO dto) {
        ChapterItem item = progressComponent.requireStudentItem(userId, courseId, itemId);
        if (!ChapterItem.TYPE_PAGE.equals(item.getItemType())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "只有图文任务点支持标注");
        }
        ChapterAnnotation annotation = new ChapterAnnotation();
        annotation.setStudentId(userId);
        annotation.setCourseId(courseId);
        annotation.setChapterId(item.getChapterId());
        annotation.setItemId(itemId);
        annotation.setQuote(dto.getQuote().trim());
        annotation.setPrefix(dto.getPrefix() == null ? null : dto.getPrefix().trim());
        annotation.setSuffix(dto.getSuffix() == null ? null : dto.getSuffix().trim());
        annotation.setNote(dto.getNote() == null || dto.getNote().isBlank() ? null : dto.getNote().trim());
        annotation.setColor(dto.getColor() == null || dto.getColor().isBlank() ? "yellow" : dto.getColor());
        annotationMapper.insert(annotation);
        return toMap(annotation);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long userId, Long annotationId) {
        ChapterAnnotation annotation = annotationId == null ? null : annotationMapper.selectById(annotationId);
        if (annotation == null || !Objects.equals(annotation.getStudentId(), userId)) {
            throw new BusinessException(ApiCode.NOT_FOUND, "标注不存在");
        }
        annotationMapper.deleteById(annotationId);
    }

    private Map<String, Object> toMap(ChapterAnnotation annotation) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", annotation.getId());
        map.put("itemId", annotation.getItemId());
        map.put("chapterId", annotation.getChapterId());
        map.put("quote", annotation.getQuote());
        map.put("prefix", annotation.getPrefix());
        map.put("suffix", annotation.getSuffix());
        map.put("note", annotation.getNote());
        map.put("color", annotation.getColor());
        map.put("createdAt", annotation.getCreatedAt() != null ? annotation.getCreatedAt().toString() : null);
        return map;
    }
}
