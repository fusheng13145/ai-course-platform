package com.aicourse.knowledge.infrastructure;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 图谱版本发布/回滚使用的 MySQL 快照读写（直接操作既有生产图谱表）与冻结原文校验。 */
@Repository
public class KnowledgeGraphSnapshotRepository {

    private static final long MAX_FROZEN_TEXT_BYTES = 5L * 1024 * 1024;
    private final JdbcTemplate jdbcTemplate;
    private final String configuredSourceRoot;

    public KnowledgeGraphSnapshotRepository(JdbcTemplate jdbcTemplate,
                                            @Value("${app.kg-governance.source-root:}") String configuredSourceRoot) {
        this.jdbcTemplate = jdbcTemplate;
        this.configuredSourceRoot = configuredSourceRoot;
    }

    /** 按输入清单的相对路径读取冻结原文并校验 SHA-256（拒绝越界路径与超大文件）。 */
    public String readFrozenText(String relativePath, String expectedSha256) {
        if (relativePath == null || relativePath.isBlank() || expectedSha256 == null || expectedSha256.isBlank()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "输入清单缺少冻结原文路径或哈希");
        }
        Path root = resolveSourceRoot();
        Path relative;
        try {
            relative = Paths.get(relativePath.trim());
        } catch (RuntimeException e) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "冻结原文路径非法");
        }
        if (relative.isAbsolute()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "冻结原文路径必须是仓库内相对路径");
        }
        Path target = root.resolve(relative).normalize();
        if (!target.startsWith(root)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "冻结原文路径越界");
        }
        if (!Files.isRegularFile(target)) {
            throw new BusinessException(ApiCode.CONFLICT, "冻结原文不存在：" + relativePath);
        }
        try {
            if (Files.size(target) > MAX_FROZEN_TEXT_BYTES) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "冻结原文超过大小上限：" + relativePath);
            }
            byte[] bytes = Files.readAllBytes(target);
            String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
            if (!actual.equalsIgnoreCase(expectedSha256.trim())) {
                throw new BusinessException(ApiCode.CONFLICT, "冻结原文哈希不匹配：" + relativePath);
            }
            return new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException | NoSuchAlgorithmException e) {
            throw new BusinessException(ApiCode.INTERNAL_SERVER_ERROR, "冻结原文读取失败：" + relativePath, e);
        }
    }

    private Path resolveSourceRoot() {
        if (configuredSourceRoot != null && !configuredSourceRoot.isBlank()) {
            return Paths.get(configuredSourceRoot.trim()).toAbsolutePath().normalize();
        }
        Path cursor = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
        for (int i = 0; i < 4 && cursor != null; i++, cursor = cursor.getParent()) {
            if (Files.isDirectory(cursor.resolve("tools").resolve("calibration"))) {
                return cursor;
            }
        }
        return Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
    }

    public boolean pointExistsInCourse(Long pointId, Long courseId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM knowledge_points WHERE id = ? AND course_id = ?",
                Integer.class, pointId, courseId);
        return count != null && count > 0;
    }

    public void upsertPoint(Map<String, Object> node) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        jdbcTemplate.update("""
                INSERT INTO knowledge_points
                (id, name, description, course_id, parent_id, difficulty_level, importance,
                 estimated_time, point_type, order_index, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                  name = VALUES(name), description = VALUES(description), course_id = VALUES(course_id),
                  parent_id = VALUES(parent_id), difficulty_level = VALUES(difficulty_level),
                  importance = VALUES(importance), estimated_time = VALUES(estimated_time),
                  point_type = VALUES(point_type), order_index = VALUES(order_index), updated_at = VALUES(updated_at)
                """,
                longVal(node, "id"), strVal(node, "name"), strVal(node, "description"),
                longVal(node, "courseId"), longVal(node, "parentId"), strVal(node, "difficultyLevel"),
                intVal(node, "importance"), intVal(node, "estimatedTime"),
                strVal(node, "pointType"), intVal(node, "orderIndex"), now, now);
    }

    public void upsertRelation(Map<String, Object> relation) {
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());
        BigDecimal strength = decimalVal(relation, "strength");
        Integer quarantined = Boolean.TRUE.equals(relation.get("isQuarantined")) ? 1 : 0;
        jdbcTemplate.update("""
                INSERT INTO knowledge_point_relations
                (id, source_id, target_id, relation_type, raw_relation_type, is_quarantined,
                 strength, description, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                  source_id = VALUES(source_id), target_id = VALUES(target_id),
                  relation_type = VALUES(relation_type), raw_relation_type = VALUES(raw_relation_type),
                  is_quarantined = VALUES(is_quarantined), strength = VALUES(strength),
                  description = VALUES(description)
                """,
                longVal(relation, "id"), longVal(relation, "sourceId"), longVal(relation, "targetId"),
                strVal(relation, "relationType"), strVal(relation, "rawRelationType"),
                quarantined, strength, strVal(relation, "description"), now);
    }

    public List<Map<String, Object>> listPoints(Long courseId) {
        return jdbcTemplate.query("""
                SELECT id, name, description, course_id, parent_id, difficulty_level, importance,
                       estimated_time, point_type, order_index
                FROM knowledge_points WHERE course_id = ? ORDER BY id
                """, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("name", rs.getString("name"));
            row.put("description", rs.getString("description"));
            row.put("courseId", rs.getLong("course_id"));
            row.put("parentId", rs.getObject("parent_id") == null ? null : rs.getLong("parent_id"));
            row.put("difficultyLevel", rs.getString("difficulty_level"));
            row.put("importance", rs.getObject("importance") == null ? null : rs.getInt("importance"));
            row.put("estimatedTime", rs.getObject("estimated_time") == null ? null : rs.getInt("estimated_time"));
            row.put("pointType", rs.getString("point_type"));
            row.put("orderIndex", rs.getObject("order_index") == null ? null : rs.getInt("order_index"));
            return row;
        }, courseId);
    }

    public List<Map<String, Object>> listRelations(Long courseId) {
        return jdbcTemplate.query("""
                SELECT r.id, r.source_id, r.target_id, r.relation_type, r.raw_relation_type,
                       r.is_quarantined, r.strength, r.description
                FROM knowledge_point_relations r
                JOIN knowledge_points sp ON sp.id = r.source_id AND sp.course_id = ?
                JOIN knowledge_points tp ON tp.id = r.target_id AND tp.course_id = ?
                ORDER BY r.id
                """, (rs, rowNum) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", rs.getLong("id"));
            row.put("sourceId", rs.getLong("source_id"));
            row.put("targetId", rs.getLong("target_id"));
            row.put("relationType", rs.getString("relation_type"));
            row.put("rawRelationType", rs.getString("raw_relation_type"));
            row.put("isQuarantined", rs.getBoolean("is_quarantined"));
            row.put("strength", rs.getBigDecimal("strength"));
            row.put("description", rs.getString("description"));
            return row;
        }, courseId, courseId);
    }

    public List<String> findPointReferenceBlockers(Long pointId) {
        List<String> blockers = new ArrayList<>();
        checkBlocker(blockers, "chapter_knowledge_points", pointId, "章节挂接");
        checkBlocker(blockers, "question_knowledge_points", pointId, "题目绑定");
        checkBlocker(blockers, "knowledge_point_resources", pointId, "资源绑定");
        Integer children = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM knowledge_points WHERE parent_id = ?", Integer.class, pointId);
        if (children != null && children > 0) {
            blockers.add("子知识点");
        }
        return blockers;
    }

    private void checkBlocker(List<String> blockers, String table, Long pointId, String label) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE knowledge_point_id = ?", Integer.class, pointId);
        if (count != null && count > 0) {
            blockers.add(label);
        }
    }

    public void deleteRelation(Long relationId) {
        jdbcTemplate.update("DELETE FROM knowledge_point_relations WHERE id = ?", relationId);
    }

    public void deletePoint(Long pointId) {
        jdbcTemplate.update("DELETE FROM knowledge_points WHERE id = ?", pointId);
    }

    private static Long longVal(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(value.toString().trim());
    }

    private static Integer intVal(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        return Integer.parseInt(value.toString().trim());
    }

    private static BigDecimal decimalVal(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        return new BigDecimal(value.toString().trim());
    }

    private static String strVal(Map<String, Object> map, String key) {
        Object value = map.get(key);
        return value == null ? null : value.toString();
    }
}