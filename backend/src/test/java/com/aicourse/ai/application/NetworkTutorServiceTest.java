package com.aicourse.ai.application;

import com.aicourse.ai.domain.AiCoreComponent;
import com.aicourse.ai.domain.CourseEvidenceComponent;
import com.aicourse.ai.infrastructure.AiHintLogMapper;
import com.aicourse.ai.model.AiCallContext;
import com.aicourse.ai.model.AiHintLog;
import com.aicourse.ai.model.NetworkCalcGradeVO;
import com.aicourse.ai.model.NetworkCalcProblemVO;
import com.aicourse.ai.model.NetworkHintVO;
import com.aicourse.ai.model.NetworkMisconceptionVO;
import com.aicourse.ai.model.NetworkTroubleshootingVO;
import com.aicourse.shared.web.exception.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NetworkTutorServiceTest {

    @Mock
    private CourseEvidenceComponent evidence;
    @Mock
    private AiCoreComponent core;
    @Mock
    private AiHintLogMapper hintLogMapper;

    private NetworkTutorService service;

    @BeforeEach
    void setUp() {
        service = new NetworkTutorService(evidence, core, hintLogMapper);
    }

    @Test
    @DisplayName("误解库与排错案例从资源加载，支持关键词过滤")
    void resourcesLoadedAndFiltered() {
        List<NetworkMisconceptionVO> all = service.misconceptions(null);
        assertEquals(20, all.size());
        List<NetworkMisconceptionVO> sub = service.misconceptions("子网");
        assertFalse(sub.isEmpty());
        assertTrue(sub.stream().allMatch(m -> (m.title() + m.concept() + m.symptom() + m.correction()
                + m.knowledgePoint()).contains("子网")));

        List<NetworkTroubleshootingVO> cases = service.troubleshooting(" ");
        assertEquals(6, cases.size());
        assertTrue(service.troubleshooting("DNS").stream().anyMatch(c -> "T02".equals(c.id())));
        assertTrue(cases.get(0).steps().size() >= 3);
    }

    @Test
    @DisplayName("L1 提示使用真实 LLM，提示词禁止泄答案并记录层级日志")
    void hintL1_attachesPromptAndLogs() {
        when(evidence.retrieveWithDocuments(any(), any(), anyInt())).thenReturn(List.of());
        when(evidence.loadPoints(anyLong())).thenReturn(List.of());
        when(evidence.matchPoints(any(), any())).thenReturn(List.of());
        when(core.buildMessages(any(), any())).thenAnswer(inv -> {
            Object user = inv.getArgument(0);
            Object system = inv.getArgument(1);
            return List.of(
                    Map.of("role", "system", "content", String.valueOf(system)),
                    Map.of("role", "user", "content", String.valueOf(user)));
        });
        when(core.completeAndSanitize(any(), anyDouble(), eq("hint_l1"))).thenReturn("先回忆三次握手的角色，再思考第三次 ACK 的作用。");

        NetworkHintVO vo = AiCallContext.run(1L, 4178L, "HINT_L1",
                () -> service.generateHint("为什么 TCP 需要三次握手？", 4178L, 1, 1L));

        assertEquals(1, vo.level());
        assertEquals("思路", vo.levelLabel());
        assertTrue(vo.hint().contains("第三次"));
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(core).buildMessages(any(), promptCaptor.capture());
        String prompt = promptCaptor.getValue();
        assertTrue(prompt.contains("禁止给出最终答案"));
        assertTrue(prompt.contains("苏格拉底式"));
        verify(core).completeAndSanitize(any(), anyDouble(), eq("hint_l1"));
        ArgumentCaptor<AiHintLog> logCaptor = ArgumentCaptor.forClass(AiHintLog.class);
        verify(hintLogMapper).insert(logCaptor.capture());
        assertEquals(1, logCaptor.getValue().getLevel());
        assertEquals(4178L, logCaptor.getValue().getCourseId());
        assertEquals(1L, logCaptor.getValue().getUserId());
    }

    @Test
    @DisplayName("L3 提示要求课程证据接地且未检索到资料时明确说明不编造")
    void hintL3_groundingRule() {
        when(evidence.retrieveWithDocuments(any(), any(), anyInt())).thenReturn(List.of());
        when(evidence.loadPoints(anyLong())).thenReturn(List.of());
        when(evidence.matchPoints(any(), any())).thenReturn(List.of());
        when(core.buildMessages(any(), any())).thenAnswer(inv -> {
            Object user = inv.getArgument(0);
            Object system = inv.getArgument(1);
            return List.of(
                    Map.of("role", "system", "content", String.valueOf(system)),
                    Map.of("role", "user", "content", String.valueOf(user)));
        });
        when(core.completeAndSanitize(any(), anyDouble(), eq("hint_l3"))).thenReturn("完整解析");

        AiCallContext.run(1L, 4178L, "HINT_L3",
                () -> service.generateHint("子网划分怎么做？", 4178L, 3, 1L));

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(core).buildMessages(any(), promptCaptor.capture());
        String prompt = promptCaptor.getValue();
        assertTrue(prompt.contains("完整解析"));
        assertTrue(prompt.contains("无法基于课程知识库回答"));
    }

    @Test
    @DisplayName("子网划分题：生成不下发答案，步骤全对得 100 分")
    void subnet_generateAndGradeCorrect() {
        NetworkCalcProblemVO problem = service.generateProblem("SUBNET", 0);
        assertEquals("SUBNET", problem.type());
        assertEquals("192.168.1.130", problem.params().get("ip"));
        assertEquals(26, problem.params().get("prefix"));
        assertEquals(4, problem.steps().size());
        assertFalse(problem.question().contains("255.255.255.192"));

        NetworkCalcGradeVO grade = service.gradeProblem("SUBNET", problem.params(), Map.of(
                "mask", "255.255.255.192",
                "network", "192.168.1.128",
                "broadcast", "192.168.1.191",
                "usableRange", "192.168.1.129 - 192.168.1.190"));
        assertEquals(100, grade.score());
        assertEquals(100, grade.maxScore());
        assertTrue(grade.passed());
        assertTrue(grade.errorCauses().isEmpty());
        assertTrue(grade.summary().contains("全部步骤正确"));
    }

    @Test
    @DisplayName("子网划分题：错步骤不给分并输出错因分类")
    void subnet_gradeWrongStepsReportsCauses() {
        Map<String, Object> params = Map.of("ip", "192.168.1.130", "prefix", 26);
        NetworkCalcGradeVO grade = service.gradeProblem("SUBNET", params, Map.of(
                "mask", "255.255.255.0",
                "network", "192.168.1.128",
                "broadcast", "192.168.1.191",
                "usableRange", "192.168.1.128-192.168.1.191"));
        assertEquals(50, grade.score());
        assertFalse(grade.passed());
        assertEquals(List.of("MASK_CALC_ERROR", "USABLE_RANGE_ERROR"), grade.errorCauses());
        NetworkCalcGradeVO.StepResult mask = grade.steps().get(0);
        assertEquals("255.255.255.192", mask.expected());
        assertFalse(mask.correct());
        assertEquals(0, mask.pointsAwarded());
    }

    @Test
    @DisplayName("滑动窗口题：满窗口时不可发送；答案可判分并定位错因")
    void slidingWindow_fullWindowAndWrongAnswer() {
        NetworkCalcProblemVO problem = service.generateProblem("SLIDING_WINDOW", 4);
        assertEquals(4, problem.params().get("windowSize"));
        assertEquals(10, problem.params().get("lastAck"));
        assertEquals(14, problem.params().get("lastSent"));

        NetworkCalcGradeVO ok = service.gradeProblem("SLIDING_WINDOW", problem.params(), Map.of(
                "inFlight", "4", "usableWindow", "0", "canSend", "否", "nextSeq", "不可发送"));
        assertEquals(100, ok.score());
        assertTrue(ok.passed());

        NetworkCalcGradeVO wrong = service.gradeProblem("SLIDING_WINDOW", problem.params(), Map.of(
                "inFlight", "5", "usableWindow", "0", "canSend", "是", "nextSeq", "15"));
        assertEquals(25, wrong.score());
        assertFalse(wrong.passed());
        assertTrue(wrong.errorCauses().containsAll(List.of("IN_FLIGHT_ERROR", "SEND_DECISION_ERROR", "NEXT_SEQ_ERROR")));
    }

    @Test
    @DisplayName("非法题型、非法 IP 与越界 level 返回业务 400")
    void invalidInputsRejected() {
        assertThrows(BusinessException.class, () -> service.generateProblem("OSPF", 0));
        assertThrows(BusinessException.class, () -> service.gradeProblem("SUBNET",
                Map.of("ip", "999.1.1.1", "prefix", 24), Map.of("mask", "x")));
        assertThrows(BusinessException.class, () -> service.gradeProblem("SUBNET",
                Map.of("ip", "192.168.1.1", "prefix", 40), Map.of("mask", "x")));
        assertThrows(BusinessException.class, () -> AiCallContext.run(1L, null, "HINT_L9",
                () -> service.generateHint("q", null, 9, 1L)));
    }
}