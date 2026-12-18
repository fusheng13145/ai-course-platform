package com.aicourse.ai.application;

import com.aicourse.ai.domain.AiCoreComponent;
import com.aicourse.ai.domain.CourseEvidenceComponent;
import com.aicourse.ai.domain.llm.PromptRegistry;
import com.aicourse.ai.infrastructure.AiHintLogMapper;
import com.aicourse.ai.infrastructure.rag.RagContract.RagSource;
import com.aicourse.ai.model.AiCallContext;
import com.aicourse.ai.model.AiHintLog;
import com.aicourse.ai.model.NetworkCalcGradeVO;
import com.aicourse.ai.model.NetworkCalcProblemVO;
import com.aicourse.ai.model.NetworkHintVO;
import com.aicourse.ai.model.NetworkMisconceptionVO;
import com.aicourse.ai.model.NetworkTroubleshootingVO;
import com.aicourse.ai.model.QaSourceVO;
import com.aicourse.knowledge.model.KnowledgePoint;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.ContractPaths;
import com.aicourse.shared.web.exception.BusinessException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 《计算机网络》学科纵深服务（X-05）。
 *
 * <p>提供四类真实能力：误解库检索、协议排错案例、按需展开的三级苏格拉底式提示（真实 LLM + 课程证据接地）、
 * 以及子网划分/滑动窗口计算题的生成与步骤级评分（确定性规则，不依赖模型判分）。</p>
 */
@Service
public class NetworkTutorService {

    private static final Logger log = LoggerFactory.getLogger(NetworkTutorService.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String MISCONCEPTIONS_RESOURCE = "network/computer-network-misconceptions.json";
    private static final String TROUBLESHOOTING_RESOURCE = "network/computer-network-troubleshooting.json";
    private static final int HINT_TOP_K = 5;

    private final List<NetworkMisconceptionVO> misconceptions;
    private final List<NetworkTroubleshootingVO> troubleshooting;

    private final CourseEvidenceComponent evidence;
    private final AiCoreComponent core;
    private final AiHintLogMapper hintLogMapper;

    public NetworkTutorService(CourseEvidenceComponent evidence, AiCoreComponent core,
                               AiHintLogMapper hintLogMapper) {
        this.evidence = evidence;
        this.core = core;
        this.hintLogMapper = hintLogMapper;
        this.misconceptions = loadList(MISCONCEPTIONS_RESOURCE, new TypeReference<List<NetworkMisconceptionVO>>() { });
        this.troubleshooting = loadList(TROUBLESHOOTING_RESOURCE, new TypeReference<List<NetworkTroubleshootingVO>>() { });
    }

    private <T> List<T> loadList(String resource, TypeReference<List<T>> type) {
        try (InputStream in = new ClassPathResource(resource).getInputStream()) {
            List<T> list = MAPPER.readValue(in, type);
            return list == null ? List.of() : List.copyOf(list);
        } catch (Exception e) {
            log.error("加载计网学科资源 {} 失败: {}", resource, e.getMessage());
            return List.of();
        }
    }

    // ==================== 误解库 / 排错案例 ====================

    public List<NetworkMisconceptionVO> misconceptions(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return misconceptions;
        }
        List<NetworkMisconceptionVO> out = new ArrayList<>();
        for (NetworkMisconceptionVO m : misconceptions) {
            String haystack = String.join(" ", m.title(), m.concept(), m.symptom(), m.correction(), m.knowledgePoint())
                    .toLowerCase(Locale.ROOT);
            if (haystack.contains(q)) {
                out.add(m);
            }
        }
        return out;
    }

    public List<NetworkTroubleshootingVO> troubleshooting(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            return troubleshooting;
        }
        List<NetworkTroubleshootingVO> out = new ArrayList<>();
        for (NetworkTroubleshootingVO c : troubleshooting) {
            StringBuilder haystack = new StringBuilder()
                    .append(c.title()).append(' ').append(c.scenario()).append(' ')
                    .append(c.symptom()).append(' ').append(c.conclusion());
            if (c.relatedConcepts() != null) {
                for (String concept : c.relatedConcepts()) {
                    haystack.append(' ').append(concept);
                }
            }
            if (haystack.toString().toLowerCase(Locale.ROOT).contains(q)) {
                out.add(c);
            }
        }
        return out;
    }

    // ==================== 三级分层提示 ====================

    public static String levelLabel(int level) {
        return switch (level) {
            case 1 -> "思路";
            case 2 -> "关键步骤";
            case 3 -> "完整解析";
            default -> "未知层级";
        };
    }

    /**
     * 按层级生成提示：L1 只给思路与引导问题，L2 给关键步骤与公式不给最终答案，L3 给完整解析。
     * 课程证据来自真实检索与知识图谱；无可确认依据时要求模型明确说明，不编造。
     */
    public NetworkHintVO generateHint(String question, Long courseId, int level, Long userId) {
        if (level < 1 || level > 3) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "level 必须为 1、2 或 3");
        }
        String promptKey = "hint_l" + level;
        PromptRegistry.PromptVersion version = PromptRegistry.current(promptKey);
        AiCallContext.attachPrompt(promptKey, version.version());

        List<RagSource> results = evidence.retrieveWithDocuments(question, courseId, HINT_TOP_K);
        List<String> sourceIds = new ArrayList<>();
        List<QaSourceVO> sources = new ArrayList<>();
        if (results != null) {
            for (RagSource source : results) {
                if (source == null) {
                    continue;
                }
                sourceIds.add(source.documentId() != null ? String.valueOf(source.documentId()) : source.documentName());
                sources.add(new QaSourceVO(source.documentId(), source.documentName(),
                        source.relevanceScore(), source.snippet(), source.locator()));
            }
        }
        List<KnowledgePoint> matched = List.of();
        if (courseId != null) {
            matched = evidence.matchPoints(evidence.loadPoints(courseId), question);
            sources.addAll(evidence.pointSources(matched));
        }
        AiCallContext.attachEvidence(
                !sourceIds.isEmpty() ? ContractPaths.MODE_ENGINE : (courseId == null ? "NONE" : ContractPaths.MODE_LOCAL),
                sourceIds);

        String prompt = buildHintPrompt(level, results, matched, courseId != null);
        String hint = core.completeAndSanitize(core.buildMessages(question, prompt), 0.4, promptKey);

        AiHintLog record = new AiHintLog();
        record.setUserId(userId);
        record.setCourseId(courseId);
        record.setQuestion(question.length() > 500 ? question.substring(0, 500) : question);
        record.setLevel(level);
        record.setCreatedAt(LocalDateTime.now());
        try {
            hintLogMapper.insert(record);
        } catch (Exception e) {
            // 提示日志是统计旁路，落库失败不影响已生成的提示返回
            log.warn("写入分层提示日志失败: {}", e.getMessage());
        }
        return new NetworkHintVO(level, levelLabel(level), hint, sources);
    }

    private String buildHintPrompt(int level, List<RagSource> results, List<KnowledgePoint> matched, boolean hasCourse) {
        StringBuilder p = new StringBuilder("你是《计算机网络》课程的苏格拉底式助教。\n");
        p.append("当前提示层级：L").append(level).append("（").append(levelLabel(level)).append("）。\n");
        if (level == 1) {
            p.append("规则：只给出解题思路、需要回忆的概念和 1 个引导性问题；禁止给出最终答案、数值结果或完整步骤。\n");
        } else if (level == 2) {
            p.append("规则：给出关键步骤框架和必要公式/判断依据，但不要给出最终数值结果和完整答案，结尾留一个检查问题。\n");
        } else {
            p.append("规则：给出完整解析，说明每一步依据；如课程资料未覆盖或无法确认，必须明确说明“")
                    .append(CourseEvidenceComponent.NO_COURSE_KB_ANSWER).append("”，不得编造。\n");
        }
        if (results != null && !results.isEmpty()) {
            p.append("\n课程资料（只能将其作为课程依据）：\n").append(evidence.renderSources(results));
        }
        if (matched != null && !matched.isEmpty()) {
            p.append("\n课程知识点（知识图谱）：\n").append(evidence.renderPoints(matched));
        }
        if (!hasCourse || ((results == null || results.isEmpty()) && (matched == null || matched.isEmpty()))) {
            p.append("\n当前没有检索到直接相关的课程资料：只回答通用《计算机网络》概念时需注明为通用知识；")
                    .append("涉及具体课程细节且无法确认时明确说明“").append(CourseEvidenceComponent.NO_COURSE_KB_ANSWER).append("”。\n");
        }
        return p.toString();
    }

    // ==================== 计算题生成与步骤评分 ====================

    private static final String SUBNET = "SUBNET";
    private static final String SLIDING_WINDOW = "SLIDING_WINDOW";

    private record SubnetVariant(String ip, int prefix) {
    }

    private static final List<SubnetVariant> SUBNET_VARIANTS = List.of(
            new SubnetVariant("192.168.1.130", 26),
            new SubnetVariant("10.10.5.77", 28),
            new SubnetVariant("172.16.20.200", 27),
            new SubnetVariant("192.168.100.55", 29),
            new SubnetVariant("203.0.113.70", 30));

    private record WindowVariant(int windowSize, int lastAck, int lastSent) {
    }

    private static final List<WindowVariant> WINDOW_VARIANTS = List.of(
            new WindowVariant(4, 0, 3),
            new WindowVariant(8, 100, 105),
            new WindowVariant(4, 1200, 1203),
            new WindowVariant(6, 50, 55),
            new WindowVariant(4, 10, 14));

    public NetworkCalcProblemVO generateProblem(String rawType, Integer seed) {
        String type = normalizeType(rawType);
        int index = seed == null ? 0 : Math.floorMod(seed, type.equals(SUBNET) ? SUBNET_VARIANTS.size() : WINDOW_VARIANTS.size());
        if (SUBNET.equals(type)) {
            SubnetVariant v = SUBNET_VARIANTS.get(index);
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("ip", v.ip());
            params.put("prefix", v.prefix());
            String question = "主机 IP 地址为 " + v.ip() + "，子网前缀为 /" + v.prefix()
                    + "。请依次计算：子网掩码、网络地址、广播地址、可用主机地址范围。";
            List<NetworkCalcProblemVO.StepSpec> steps = List.of(
                    new NetworkCalcProblemVO.StepSpec("mask", "子网掩码（点分十进制）", 25),
                    new NetworkCalcProblemVO.StepSpec("network", "网络地址", 25),
                    new NetworkCalcProblemVO.StepSpec("broadcast", "广播地址", 25),
                    new NetworkCalcProblemVO.StepSpec("usableRange", "可用主机地址范围（起-止）", 25));
            return new NetworkCalcProblemVO(type, "子网划分计算", question, params, steps);
        }
        WindowVariant v = WINDOW_VARIANTS.get(index);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("windowSize", v.windowSize());
        params.put("lastAck", v.lastAck());
        params.put("lastSent", v.lastSent());
        String question = "在 TCP 滑动窗口（累积确认）中，发送窗口大小为 " + v.windowSize()
                + "，当前已收到最后一个确认号 lastAck=" + v.lastAck() + "，发送方已发送到的最高序号 lastSent="
                + v.lastSent() + "。请计算：在途未确认字节数/序号数、窗口剩余可用量、当前能否继续发送、下一个可发送序号。";
        List<NetworkCalcProblemVO.StepSpec> steps = List.of(
                new NetworkCalcProblemVO.StepSpec("inFlight", "在途未确认数量", 25),
                new NetworkCalcProblemVO.StepSpec("usableWindow", "窗口剩余可用量", 25),
                new NetworkCalcProblemVO.StepSpec("canSend", "当前能否继续发送（是/否）", 25),
                new NetworkCalcProblemVO.StepSpec("nextSeq", "下一个可发送序号（不能发送填“不可发送”）", 25));
        return new NetworkCalcProblemVO(type, "滑动窗口计算", question, params, steps);
    }

    public NetworkCalcGradeVO gradeProblem(String rawType, Map<String, Object> params, Map<String, String> answers) {
        String type = normalizeType(rawType);
        Map<String, String> submitted = answers == null ? Map.of() : answers;
        if (SUBNET.equals(type)) {
            if (params == null) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "题目参数不能为空");
            }
            return gradeSubnet(params, submitted);
        }
        return gradeWindow(params, submitted);
    }

    private String normalizeType(String raw) {
        String type = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!SUBNET.equals(type) && !SLIDING_WINDOW.equals(type)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "type 仅支持 SUBNET 或 SLIDING_WINDOW");
        }
        return type;
    }

    private NetworkCalcGradeVO gradeSubnet(Map<String, Object> params, Map<String, String> submitted) {
        String ip = params.get("ip") == null ? "" : String.valueOf(params.get("ip")).trim();
        int prefix = intParam(params, "prefix", 0, 32);
        long ipValue = parseIpv4(ip);
        long mask = prefix == 0 ? 0L : ((0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL);
        long network = ipValue & mask;
        long broadcast = network | ((~mask) & 0xFFFFFFFFL);
        long firstHost;
        long lastHost;
        if (prefix >= 31) {
            firstHost = 0;
            lastHost = -1;
        } else {
            firstHost = network + 1;
            lastHost = broadcast - 1;
        }
        String maskExpected = formatIpv4(mask);
        String networkExpected = formatIpv4(network);
        String broadcastExpected = formatIpv4(broadcast);
        String rangeExpected = prefix >= 31 ? "无可用主机地址" : formatIpv4(firstHost) + "-" + formatIpv4(lastHost);

        List<NetworkCalcGradeVO.StepResult> steps = List.of(
                subnetStep("mask", "子网掩码（点分十进制）", submitted.get("mask"), maskExpected, 25, "MASK_CALC_ERROR"),
                subnetStep("network", "网络地址", submitted.get("network"), networkExpected, 25, "NETWORK_ADDRESS_ERROR"),
                subnetStep("broadcast", "广播地址", submitted.get("broadcast"), broadcastExpected, 25, "BROADCAST_ERROR"),
                subnetStep("usableRange", "可用主机地址范围（起-止）", submitted.get("usableRange"), rangeExpected, 25, "USABLE_RANGE_ERROR"));
        return finishGrade(SUBNET, steps);
    }

    private NetworkCalcGradeVO gradeWindow(Map<String, Object> params, Map<String, String> submitted) {
        if (params == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "题目参数不能为空");
        }
        int windowSize = intParam(params, "windowSize", 1, 1_000_000);
        int lastAck = intParam(params, "lastAck", 0, Integer.MAX_VALUE - 1);
        int lastSent = intParam(params, "lastSent", lastAck, lastAck + windowSize + 1);
        int inFlight = lastSent - lastAck;
        int usable = Math.max(0, windowSize - inFlight);
        boolean canSend = usable > 0;
        String nextSeqExpected = canSend ? String.valueOf(lastSent + 1) : "不可发送";

        List<NetworkCalcGradeVO.StepResult> steps = List.of(
                subnetStep("inFlight", "在途未确认数量", submitted.get("inFlight"), String.valueOf(inFlight), 25, "IN_FLIGHT_ERROR"),
                subnetStep("usableWindow", "窗口剩余可用量", submitted.get("usableWindow"), String.valueOf(usable), 25, "USABLE_WINDOW_ERROR"),
                subnetStep("canSend", "当前能否继续发送（是/否）", submitted.get("canSend"), canSend ? "是" : "否", 25, "SEND_DECISION_ERROR"),
                subnetStep("nextSeq", "下一个可发送序号（不能发送填“不可发送”）", submitted.get("nextSeq"), nextSeqExpected, 25, "NEXT_SEQ_ERROR"));
        return finishGrade(SLIDING_WINDOW, steps);
    }

    private NetworkCalcGradeVO.StepResult subnetStep(String key, String label, String submitted,
                                                     String expected, int maxPoints, String errorCause) {
        String normalized = normalizeAnswer(submitted);
        boolean correct = normalized.equals(expected);
        return new NetworkCalcGradeVO.StepResult(key, label, normalized, expected, correct,
                correct ? maxPoints : 0, maxPoints, correct ? null : errorCause);
    }

    private NetworkCalcGradeVO finishGrade(String type, List<NetworkCalcGradeVO.StepResult> steps) {
        int score = 0;
        int maxScore = 0;
        Set<String> causes = new LinkedHashSet<>();
        for (NetworkCalcGradeVO.StepResult step : steps) {
            score += step.pointsAwarded();
            maxScore += step.maxPoints();
            if (!step.correct() && step.errorCause() != null) {
                causes.add(step.errorCause());
            }
        }
        boolean passed = score >= 60;
        String summary = causes.isEmpty()
                ? "全部步骤正确。"
                : "得分 " + score + "/" + maxScore + "，需纠正：" + String.join("、", causes) + "。";
        return new NetworkCalcGradeVO(type, score, maxScore, passed, steps, new ArrayList<>(causes), summary);
    }

    private String normalizeAnswer(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim().replace("～", "-").replace("~", "-").replace("—", "-").replace("–", "-");
        if (s.contains("-")) {
            String[] parts = s.split("-", -1);
            if (parts.length == 2) {
                return parts[0].trim() + "-" + parts[1].trim();
            }
        }
        return s;
    }

    private int intParam(Map<String, Object> params, String key, int min, int max) {
        Object raw = params == null ? null : params.get(key);
        if (raw == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "缺少参数 " + key);
        }
        int value;
        try {
            value = raw instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(raw).trim());
        } catch (Exception e) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "参数 " + key + " 必须为整数");
        }
        if (value < min || value > max) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "参数 " + key + " 超出范围 " + min + "-" + max);
        }
        return value;
    }

    private long parseIpv4(String ip) {
        String[] parts = ip.split("\\.", -1);
        if (parts.length != 4) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "IPv4 地址格式错误：" + ip);
        }
        long value = 0L;
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "IPv4 地址格式错误：" + ip);
            }
            int octet;
            try {
                octet = Integer.parseInt(part);
            } catch (NumberFormatException e) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "IPv4 地址格式错误：" + ip);
            }
            if (octet < 0 || octet > 255) {
                throw new BusinessException(ApiCode.BAD_REQUEST, "IPv4 地址格式错误：" + ip);
            }
            value = (value << 8) | octet;
        }
        return value;
    }

    private String formatIpv4(long value) {
        return ((value >> 24) & 255) + "." + ((value >> 16) & 255) + "." + ((value >> 8) & 255) + "." + (value & 255);
    }
}