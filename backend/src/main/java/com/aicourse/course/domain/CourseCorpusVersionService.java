package com.aicourse.course.domain;

/**
 * 课程语料版本服务：记录/读取知识库最近一次成功构建的内容指纹。
 */
public interface CourseCorpusVersionService {

    /**
     * 当前语料版本；课程从未构建或查询失败时返回 {@code null}。
     */
    String currentVersion(Long courseId);

    /**
     * 记录一次成功构建的版本。
     *
     * @return 落库后的版本号；写库失败返回 {@code null}（不阻断构建结果）
     */
    String recordVersion(Long courseId, String version, int docCount);
}
