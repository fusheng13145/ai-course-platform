package com.aicourse.course.domain;

import com.aicourse.course.model.CourseCorpusVersion;
import com.aicourse.course.infrastructure.CourseCorpusVersionMapper;
import com.aicourse.course.domain.CourseCorpusVersionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/** 课程语料版本服务实现。 */
@Service
@Slf4j
public class CourseCorpusVersionServiceImpl implements CourseCorpusVersionService {

    private final CourseCorpusVersionMapper mapper;

    public CourseCorpusVersionServiceImpl(CourseCorpusVersionMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String currentVersion(Long courseId) {
        if (courseId == null) {
            return null;
        }
        try {
            CourseCorpusVersion row = mapper.selectOne(new LambdaQueryWrapper<CourseCorpusVersion>()
                    .eq(CourseCorpusVersion::getCourseId, courseId)
                    .last("LIMIT 1"));
            return row == null ? null : row.getVersion();
        } catch (Exception e) {
            log.warn("读取课程 {} 语料版本失败，按未知处理: {}", courseId, e.getMessage());
            return null;
        }
    }

    @Override
    public String recordVersion(Long courseId, String version, int docCount) {
        if (courseId == null || version == null || version.isBlank()) {
            return null;
        }
        try {
            CourseCorpusVersion row = mapper.selectOne(new LambdaQueryWrapper<CourseCorpusVersion>()
                    .eq(CourseCorpusVersion::getCourseId, courseId)
                    .last("LIMIT 1"));
            if (row == null) {
                row = new CourseCorpusVersion();
                row.setCourseId(courseId);
                row.setVersion(version);
                row.setDocCount(docCount);
                row.setBuiltAt(LocalDateTime.now());
                mapper.insert(row);
            } else {
                row.setVersion(version);
                row.setDocCount(docCount);
                row.setBuiltAt(LocalDateTime.now());
                mapper.updateById(row);
            }
            return version;
        } catch (Exception e) {
            // 语料已成功写入并重建索引，元数据落库失败不应把构建判失败；
            // 但必须在日志里可见，否则追溯会缺版本。
            log.warn("记录课程 {} 语料版本失败（构建结果仍有效）: {}", courseId, e.getMessage());
            return null;
        }
    }
}
