package com.aicourse.course.domain;

import com.aicourse.ai.domain.RAGService;
import com.aicourse.ai.domain.RAGServiceImpl;
import com.aicourse.course.domain.CourseKnowledgeBaseService;
import java.util.Set;

/**
 * 课程知识库编排服务接口。
 * <p>
 * 解决「知识库只能由管理员逐篇手工上传文档、课程自身已有的结构化资料（课程简介 / 章节内容 / 章节资源）
 * 与知识库彻底脱节」的断链问题：把课程资料枚举出来，幂等地灌入 RAG 知识库并重建索引。
 * </p>
 * <p>
 * 职责边界（与 {@link RAGService}、{@code ContractPaths} 一致）：RAG 引擎（分词 / 向量 / 检索 / 索引）
 * 由团队另一成员以 Python 微服务（端口 8002）实现，本服务只做<b>消费侧编排</b>——枚举课程资料、
 * 按文档名幂等去重、调用 {@link RAGService} 的 {@code addDocument} / {@code buildIndex}。
 * </p>
 */
public interface CourseKnowledgeBaseService {

    /**
     * 从课程结构化资料构建知识库：枚举课程简介 / 章节 / 资源 → 幂等写入 → 重建课程索引。
     * <p>
     * 返回 JSON 文本（与 {@code RAGServiceImpl} 同风格，由控制器统一反序列化为结构化响应），
     * 关键字段：{@code courseId}、{@code courseName}、{@code mode}（ENGINE / LOCAL / UNAVAILABLE）、
     * {@code total}、{@code added}、{@code skipped}、{@code indexedChunks}、{@code documents}、
     * {@code note}，不可用时附 {@code error} / {@code code}（503）。
     * </p>
     *
     * @param courseId 课程ID
     * @return 构建结果 JSON 字符串；课程不存在时抛 {@code BusinessException(404)}
     */
    String buildFromCourse(Long courseId);

    /**
     * 学生在某课程当前可召回的托管文档名集合（课程简介 / 有效章节 / 审核正常且已发布资源）。
     *
     * <p>用于检索期二次校验：即使索引里仍残留已下线/未发布文档，学生也拿不到其片段。
     * 班级级资源按学生实际教学班过滤；无有效选课返回空集合。</p>
     *
     * @param courseId  课程ID
     * @param studentId 学生用户ID
     * @return 允许召回的文档名；课程不存在或无选课时为空集合
     */
    Set<String> studentVisibleDocumentNames(Long courseId, Long studentId);

    /**
     * 检查课程“应入库候选集”与“引擎实际文档”的差异（只读，不写引擎、不重建索引）。
     *
     * <p>用于回答“下线/隐藏/未发布的内容是否仍会被召回”：{@code stale} 中的文档
     * 仍留在共享索引里，下一次构建才会被清理；教师应先重建再对外答疑。</p>
     *
     * @param courseId 课程ID
     * @return 生命周期检查 JSON；课程不存在抛 {@code BusinessException(404)}；
     *         引擎不可用返回 {@code mode=UNAVAILABLE} / {@code code=503}
     */
    String inspectLifecycle(Long courseId);
}
