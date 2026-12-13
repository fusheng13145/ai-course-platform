package com.aicourse.assessment.domain;

import com.aicourse.assessment.model.GradeItem;
import com.aicourse.assessment.model.GradeItemChange;
import com.aicourse.assessment.model.GradePolicy;
import com.aicourse.identity.model.User;
import com.aicourse.assessment.infrastructure.GradeItemChangeMapper;
import com.aicourse.assessment.infrastructure.GradePolicyMapper;
import com.aicourse.assessment.domain.GradeAdjustmentService;
import com.aicourse.identity.domain.UserService;
import com.aicourse.assessment.model.GradeAdjustmentVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 成绩手动调整留痕实现。写失败只记 warn，绝不影响成绩保存本身。
 */
@Service
public class GradeAdjustmentServiceImpl implements GradeAdjustmentService {

    private static final Logger log = LoggerFactory.getLogger(GradeAdjustmentServiceImpl.class);

    private final GradeItemChangeMapper changeMapper;
    private final GradePolicyMapper policyMapper;
    private final UserService userService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public GradeAdjustmentServiceImpl(GradeItemChangeMapper changeMapper,
                                      GradePolicyMapper policyMapper,
                                      UserService userService) {
        this.changeMapper = changeMapper;
        this.policyMapper = policyMapper;
        this.userService = userService;
    }

    @Override
    public void record(Long courseId, GradeItem item, BigDecimal oldScore, BigDecimal newScore,
                       Long operatorId, String reason) {
        if (item == null || courseId == null || item.getPolicyId() == null
                || item.getStudentId() == null) {
            return;
        }
        if (Objects.equals(oldScore, newScore)) {
            return;
        }
        try {
            GradeItemChange change = new GradeItemChange();
            change.setItemId(item.getId());
            change.setPolicyId(item.getPolicyId());
            change.setCourseId(courseId);
            change.setStudentId(item.getStudentId());
            change.setComponentKey(item.getComponentKey());
            change.setOldScore(oldScore);
            change.setNewScore(newScore);
            change.setOperatorId(operatorId);
            change.setReason(reason);
            change.setCreatedAt(LocalDateTime.now());
            changeMapper.insert(change);
        } catch (Exception e) {
            log.warn("记录成绩调整失败（不影响成绩保存）: courseId={}, studentId={}, key={}",
                    courseId, item.getStudentId(), item.getComponentKey(), e);
        }
    }

    @Override
    public List<GradeAdjustmentVO> listByCourse(Long courseId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 200));
        List<GradeItemChange> changes = changeMapper.selectList(
                new LambdaQueryWrapper<GradeItemChange>()
                        .eq(GradeItemChange::getCourseId, courseId)
                        .orderByDesc(GradeItemChange::getCreatedAt)
                        .orderByDesc(GradeItemChange::getId)
                        .last("LIMIT " + safeLimit));
        if (changes.isEmpty()) {
            return List.of();
        }

        Map<Long, String> names = userNames(changes.stream()
                .flatMap(change -> java.util.stream.Stream.of(change.getStudentId(), change.getOperatorId()))
                .filter(Objects::nonNull)
                .distinct()
                .toList());
        Map<String, String> componentNames = componentNames(courseId);

        return changes.stream().map(change -> {
            GradeAdjustmentVO vo = new GradeAdjustmentVO();
            vo.setId(change.getId());
            vo.setItemId(change.getItemId());
            vo.setStudentId(change.getStudentId());
            vo.setStudentName(names.getOrDefault(change.getStudentId(),
                    change.getStudentId() == null ? null : String.valueOf(change.getStudentId())));
            vo.setComponentKey(change.getComponentKey());
            vo.setComponentName(componentNames.get(change.getComponentKey()));
            vo.setOldScore(change.getOldScore());
            vo.setNewScore(change.getNewScore());
            vo.setOperatorId(change.getOperatorId());
            vo.setOperatorName(change.getOperatorId() == null ? null
                    : names.getOrDefault(change.getOperatorId(), String.valueOf(change.getOperatorId())));
            vo.setReason(change.getReason());
            vo.setCreatedAt(change.getCreatedAt());
            return vo;
        }).toList();
    }

    private Map<Long, String> userNames(List<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        try {
            List<User> users = userService.listByIds(ids);
            Map<Long, String> names = new HashMap<>();
            for (User user : users) {
                String name = user.getFullName() != null && !user.getFullName().isBlank()
                        ? user.getFullName() : user.getUsername();
                names.put(user.getId(), name);
            }
            return names;
        } catch (Exception e) {
            log.warn("查询成绩调整相关用户姓名失败，回退为 ID", e);
            return Map.of();
        }
    }

    /** 当前成绩方案的 key→name；方案缺失或解析失败时返回空映射（维度名留空，不阻断列表）。 */
    private Map<String, String> componentNames(Long courseId) {
        try {
            GradePolicy policy = policyMapper.selectOne(new LambdaQueryWrapper<GradePolicy>()
                    .eq(GradePolicy::getCourseId, courseId)
                    .orderByDesc(GradePolicy::getIsDefault)
                    .last("LIMIT 1"));
            if (policy == null || policy.getComponents() == null || policy.getComponents().isBlank()) {
                return Map.of();
            }
            List<Map<String, Object>> components = objectMapper.readValue(
                    policy.getComponents(), new TypeReference<List<Map<String, Object>>>() { });
            return components.stream()
                    .filter(component -> component.get("key") != null)
                    .collect(Collectors.toMap(
                            component -> String.valueOf(component.get("key")),
                            component -> component.get("name") == null ? ""
                                    : String.valueOf(component.get("name")),
                            (left, right) -> left));
        } catch (Exception e) {
            log.warn("解析成绩方案维度名失败: courseId={}", courseId, e);
            return Map.of();
        }
    }
}
