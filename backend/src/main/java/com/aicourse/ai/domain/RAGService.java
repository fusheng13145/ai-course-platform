package com.aicourse.ai.domain;

import com.aicourse.ai.infrastructure.rag.RagContract.RagRetrievalResult;

import java.util.Set;

/**
 * RAG服务接口
 * 对接Python RAG微服务（端口 8002），实现基于知识库的智能问答
 * Python端需实现对应的 /api/v1/rag/* 接口
 */
public interface RAGService {

    /**
     * 健康检查
     * @return true表示Python服务可达
     */
    boolean healthCheck();

    /**
     * 基于知识库的问答
     * @param question 用户问题
     * @param courseId 课程ID（可选，为空则搜索全部知识库）
     * @param topK 返回结果数量
     * @return 问答结果JSON，包含答案和引用来源
     */
    String ask(String question, Long courseId, int topK);

    /**
     * 基于知识库的问答（带学生可见文档白名单）。
     *
     * <p>{@code documentNames} 为 {@code null} 表示教师/管理员视角不按文档收窄；
     * 空集合表示当前学生没有可召回文档，必须 fail-closed 返回空答案。</p>
     */
    default String ask(String question, Long courseId, int topK, Set<String> documentNames) {
        return ask(question, courseId, topK);
    }

    /**
     * 向知识库添加文档
     * @param courseId 课程ID
     * @param documentName 文档名称
     * @param content 文档内容
     * @return 操作结果JSON
     */
    String addDocument(Long courseId, String documentName, String content);

    /**
     * 从知识库删除文档
     * @param documentId 文档ID
     * @return 操作结果
     */
    String deleteDocument(Long documentId);

    /**
     * 获取知识库文档列表
     * @param courseId 课程ID
     * @return 文档列表JSON
     */
    String listDocuments(Long courseId);

    /**
     * 更新文档内容
     * @param documentId 文档ID
     * @param content 新内容
     * @return 操作结果
     */
    String updateDocument(Long documentId, String content);

    /**
     * 构建/更新课程向量索引
     * @param courseId 课程ID
     * @return 操作结果
     */
    String buildIndex(Long courseId);

    /**
     * 清理课程索引
     * @param courseId 课程ID
     * @return 操作结果
     */
    String clearIndex(Long courseId);

    /**
     * 检索相似文档（仅召回，不生成答案）
     * @param query 查询文本
     * @param courseId 课程ID
     * @param topK 返回数量
     * @return 召回结果JSON
     */
    String retrieve(String query, Long courseId, int topK);

    /**
     * 检索相似文档（带学生可见文档白名单）。
     *
     * <p>白名单在引擎侧参与召回，避免“先取全课程 topK 再由 Java 过滤”导致可见文档
     * 被挤出候选池；空集合必须直接返回空结果，不能退化成全量检索。</p>
     */
    default String retrieve(String query, Long courseId, int topK, Set<String> documentNames) {
        return retrieve(query, courseId, topK);
    }

    /**
     * 检索相似文档（类型化返回，供服务端业务直接判定 {@code mode}/{@code code}）。
     * <p>问答主路径必须走这里：字符串 JSON 需要二次解析且容易退化成子串嗅探，
     * 而 {@code mode} 是「召回是否真的来自引擎」的唯一判据，不能在传输层被丢掉。</p>
     * @param query 查询文本
     * @param courseId 课程ID
     * @param topK 返回数量
     * @return 召回结果（含 mode/error/code），引擎不可用时 {@code mode=UNAVAILABLE} 且 {@code code=503}
     */
    RagRetrievalResult retrieveTyped(String query, Long courseId, int topK);

    /**
     * 类型化检索（带学生可见文档白名单）。
     *
     * <p>问答主路径必须用这个重载：白名单传到引擎后才截断 topK，否则教师内部资料/
     * 他班资源可能占满候选池，Java 侧再过滤只会得到“空召回”而不是可见文档。</p>
     */
    default RagRetrievalResult retrieveTyped(String query, Long courseId, int topK,
                                             Set<String> documentNames) {
        return retrieveTyped(query, courseId, topK);
    }
}