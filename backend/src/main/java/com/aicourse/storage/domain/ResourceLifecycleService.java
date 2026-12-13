package com.aicourse.storage.domain;

import com.aicourse.governance.domain.ModerationService;
import java.util.Map;

/**
 * 资源语料生命周期服务（SC-05b）。
 *
 * <p>职责：把资源的 {@code lifecycle_status}（发布/归档/下线）与共享知识库对齐。
 * 与 {@link ModerationService} 的内容审核相互独立：审核决定“是否合规可见”，
 * 生命周期决定“是否作为课程语料参与检索”。</p>
 */
public interface ResourceLifecycleService {

    /**
     * 变更资源生命周期并同步知识库，最后复查候选集与索引差异。
     *
     * @param resourceId 资源ID
     * @param action     PUBLISH / ARCHIVE / OFFLINE
     * @param reason     变更原因（可为空，写入操作日志）
     * @param operatorId 操作人ID（可为空；为空时仍记录系统动作）
     * @return lifecycleStatus、ragSync、recheck（stale/missing 等）
     */
    Map<String, Object> transition(Long resourceId, String action, String reason, Long operatorId);

    /** 兼容旧调用：不记录操作人，仅用于内部/测试路径。 */
    default Map<String, Object> transition(Long resourceId, String action, String reason) {
        return transition(resourceId, action, reason, null);
    }

    /**
     * 只做“课程语料与共享索引重建 + 复查”，不改资源状态。
     * 供资源删除、内容审核隐藏/恢复等写路径在状态已落库后调用。
     *
     * @param courseId 课程ID
     * @return ragSync、corpusVersion、recheck
     */
    Map<String, Object> reconcile(Long courseId);
}
