package com.aicourse.knowledge.application;

import com.aicourse.knowledge.api.dto.GraphVersionPublishDTO;
import com.aicourse.knowledge.api.dto.GraphVersionRollbackDTO;
import com.aicourse.knowledge.api.vo.GraphVersionVO;
import org.springframework.security.core.Authentication;

import java.util.List;

/** 图谱发布版本：批次发布、历史快照查询与回滚生成新版本。 */
public interface KnowledgeGraphVersionService {

    GraphVersionVO publishBatch(Long batchId, GraphVersionPublishDTO dto, Authentication auth);

    List<GraphVersionVO> listVersions(Long courseId, Authentication auth);

    GraphVersionVO getVersion(Long versionId, Authentication auth);

    GraphVersionVO rollbackToVersion(Long versionId, GraphVersionRollbackDTO dto, Authentication auth);
}