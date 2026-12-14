package com.aicourse.governance.domain;

import com.aicourse.identity.model.LoginLog;
import com.aicourse.governance.model.OperationLog;
import com.aicourse.shared.web.health.PythonServicesHealthIndicator;
import com.aicourse.course.infrastructure.CourseMapper;
import com.aicourse.knowledge.infrastructure.KnowledgePointMapper;
import com.aicourse.identity.infrastructure.LoginLogMapper;
import com.aicourse.assessment.infrastructure.QuestionMapper;
import com.aicourse.identity.infrastructure.UserMapper;
import com.aicourse.ai.domain.AIService;
import com.aicourse.identity.domain.LoginLogService;
import com.aicourse.governance.domain.OperationLogService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.boot.actuate.health.Health;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * SysMonitorComponent 单元测试（纯 Mockito）。
 * <p>覆盖健康检查（DB/Redis 连通与断开）、AI 使用统计（Key 配置与否）、AI 异常监控（解析/降级/归一化）。</p>
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SysMonitorComponentTest {

    @Mock
    private UserMapper userMapper;
    @Mock
    private CourseMapper courseMapper;
    @Mock
    private QuestionMapper questionMapper;
    @Mock
    private KnowledgePointMapper knowledgePointMapper;
    @Mock
    private LoginLogMapper loginLogMapper;
    @Mock
    private DataSource dataSource;
    @Mock
    private RedisTemplate<String, Object> redisTemplate;
    @Mock
    private LoginLogService loginLogService;
    @Mock
    private OperationLogService operationLogService;
    @Mock
    private AIService aiService;
    @Mock
    private PythonServicesHealthIndicator pythonServicesHealthIndicator;

    private SysMonitorComponent component;

    @BeforeEach
    void setUp() {
        component = new SysMonitorComponent(userMapper, courseMapper, questionMapper,
                knowledgePointMapper, loginLogMapper, dataSource, redisTemplate,
                "sk-test-key", loginLogService, operationLogService, aiService,
                pythonServicesHealthIndicator);
    }

    // ===================== getHealth =====================
    @Test
    @DisplayName("getHealth 数据库与 Redis 均连通")
    void getHealth_up() throws Exception {
        Connection conn = mock(Connection.class);
        when(conn.isValid(3)).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(conn);
        RedisConnectionFactory cf = mock(RedisConnectionFactory.class);
        RedisConnection rc = mock(RedisConnection.class);
        when(rc.ping()).thenReturn("PONG");
        when(cf.getConnection()).thenReturn(rc);
        when(redisTemplate.getConnectionFactory()).thenReturn(cf);

        Map<String, Object> h = component.getHealth();
        assertEquals("UP", h.get("status"));
        assertEquals("CONNECTED", h.get("database"));
        assertEquals("CONNECTED", h.get("redis"));
    }

    @Test
    @DisplayName("getHealth 数据库与 Redis 均断开")
    void getHealth_down() throws Exception {
        Connection conn = mock(Connection.class);
        when(conn.isValid(3)).thenReturn(false);
        when(dataSource.getConnection()).thenReturn(conn);
        RedisConnectionFactory cf = mock(RedisConnectionFactory.class);
        when(cf.getConnection()).thenThrow(new RuntimeException("no redis"));
        when(redisTemplate.getConnectionFactory()).thenReturn(cf);

        Map<String, Object> h = component.getHealth();
        assertEquals("DISCONNECTED", h.get("database"));
        assertEquals("DISCONNECTED", h.get("redis"));
    }

    @Test
    @DisplayName("getHealth Redis 工厂为空降级 DISCONNECTED")
    void getHealth_redisDown() throws Exception {
        Connection conn = mock(Connection.class);
        when(conn.isValid(3)).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(conn);
        when(redisTemplate.getConnectionFactory()).thenReturn(null);

        Map<String, Object> h = component.getHealth();
        assertEquals("DISCONNECTED", h.get("redis"));
    }

    @Test
    @DisplayName("getHealth 下发 Python 微服务明细：未启用者标记 DISABLED 而非伪装 UP")
    void getHealth_includesPythonServices() throws Exception {
        Connection conn = mock(Connection.class);
        when(conn.isValid(3)).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(conn);
        RedisConnectionFactory cf = mock(RedisConnectionFactory.class);
        RedisConnection rc = mock(RedisConnection.class);
        when(rc.ping()).thenReturn("PONG");
        when(cf.getConnection()).thenReturn(rc);
        when(redisTemplate.getConnectionFactory()).thenReturn(cf);

        Health kgDown = Health.down()
                .withDetail("enabled", true)
                .withDetail("baseUrl", "http://localhost:8001")
                .withDetail("status", "DOWN")
                .build();
        Health ragDisabled = Health.up()
                .withDetail("enabled", false)
                .withDetail("status", "DISABLED")
                .build();
        Health ftDisabled = Health.up()
                .withDetail("enabled", false)
                .withDetail("status", "DISABLED")
                .build();
        Health pythons = Health.down()
                .withDetail("knowledge-graph", kgDown.getDetails())
                .withDetail("rag", ragDisabled.getDetails())
                .withDetail("fine-tune", ftDisabled.getDetails())
                .build();
        when(pythonServicesHealthIndicator.health()).thenReturn(pythons);

        Map<String, Object> h = component.getHealth();
        assertNotNull(h.get("pythonServices"));
        @SuppressWarnings("unchecked")
        Map<String, Object> py = (Map<String, Object>) h.get("pythonServices");
        assertTrue(py.containsKey("knowledge-graph"));
        assertTrue(py.containsKey("rag"));
        assertTrue(py.containsKey("fine-tune"));
        @SuppressWarnings("unchecked")
        Map<String, Object> rag = (Map<String, Object>) py.get("rag");
        assertEquals(false, rag.get("enabled"));
        assertEquals("DISABLED", rag.get("status"));
        // 健康检查本身成功时不得下发失败标记
        assertNull(h.get("pythonServicesError"));
    }

    @Test
    @DisplayName("getHealth Python 健康指示器异常：如实标记失败，不当作全部正常")
    void getHealth_pythonServicesThrows_marksFailed() throws Exception {
        Connection conn = mock(Connection.class);
        when(conn.isValid(3)).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(conn);
        when(redisTemplate.getConnectionFactory()).thenReturn(null);
        when(pythonServicesHealthIndicator.health()).thenThrow(new RuntimeException("indicator boom"));

        Map<String, Object> h = component.getHealth();
        assertNull(h.get("pythonServices"));
        assertNotNull(h.get("pythonServicesError"));
    }

    // ===================== getAIUsageStats =====================
    @Test
    @DisplayName("getAIUsageStats aiConfigured=true")
    void getAIUsageStats_configured() {
        when(userMapper.selectCount(null)).thenReturn(10L);
        when(courseMapper.selectCount(null)).thenReturn(5L);
        when(questionMapper.selectCount(null)).thenReturn(100L);
        when(knowledgePointMapper.selectCount(null)).thenReturn(20L);
        when(loginLogMapper.selectCount(any())).thenReturn(3L);

        Map<String, Object> r = component.getAIUsageStats();
        assertEquals(10L, r.get("totalUsers"));
        assertEquals(true, r.get("apiConfigured"));
        assertEquals(120L, r.get("knowledgeBaseSize"));
        assertEquals("active", r.get("status"));
        // 2026-10-13 口径修正：编造/估算字段（totalCalls/todayCalls/avgResponseTime/costEstimate）
        // 必须已被移除，且改为如实声明"按次留痕"——阴性对照，防止估算值被悄悄加回来
        assertNull(r.get("totalCalls"));
        assertNull(r.get("costEstimate"));
        assertNull(r.get("avgResponseTime"));
        assertEquals("2026-10-13", r.get("collectedSince"));
        assertNotNull(r.get("collectionNote"));
    }

    @Test
    @DisplayName("getAIUsageStats aiConfigured=false")
    void getAIUsageStats_notConfigured() {
        SysMonitorComponent noKey = new SysMonitorComponent(userMapper, courseMapper, questionMapper,
                knowledgePointMapper, loginLogMapper, dataSource, redisTemplate,
                "", loginLogService, operationLogService, aiService, pythonServicesHealthIndicator);
        when(userMapper.selectCount(null)).thenReturn(1L);
        when(courseMapper.selectCount(null)).thenReturn(1L);
        when(questionMapper.selectCount(null)).thenReturn(1L);
        when(knowledgePointMapper.selectCount(null)).thenReturn(1L);
        when(loginLogMapper.selectCount(any())).thenReturn(0L);

        Map<String, Object> r = noKey.getAIUsageStats();
        assertEquals(false, r.get("apiConfigured"));
        assertEquals("api_key_missing", r.get("status"));
        // 未配置 Key 时同样不得回落到"估算值"（此前 avgResponseTime 常量 1200/0 属编造）
        assertNull(r.get("avgResponseTime"));
        assertEquals("2026-10-13", r.get("collectedSince"));
    }

    @Test
    @DisplayName("getAIUsageStats(college)：null 走校级；本院无课程时题库/知识点按 0；有课程按课程集合统计")
    void getAIUsageStats_collegeScope() {
        when(userMapper.selectCount(null)).thenReturn(2L);
        when(courseMapper.selectCount(null)).thenReturn(2L);
        when(questionMapper.selectCount(null)).thenReturn(3L);
        when(knowledgePointMapper.selectCount(null)).thenReturn(4L);
        Map<String, Object> school = component.getAIUsageStats(null);
        assertEquals(7L, school.get("knowledgeBaseSize"));

        when(courseMapper.selectList(any())).thenReturn(Collections.emptyList());
        Map<String, Object> empty = component.getAIUsageStats(7L);
        assertEquals("college", empty.get("scope"));
        assertEquals(0L, empty.get("supportedCourses"));
        assertEquals(0L, empty.get("knowledgeBaseSize"));

        com.aicourse.course.model.Course c1 = new com.aicourse.course.model.Course();
        c1.setId(1L);
        com.aicourse.course.model.Course c2 = new com.aicourse.course.model.Course();
        c2.setId(2L);
        when(courseMapper.selectList(any())).thenReturn(List.of(c1, c2));
        when(userMapper.selectCount(any())).thenReturn(8L);
        when(questionMapper.selectCount(any())).thenReturn(30L);
        when(knowledgePointMapper.selectCount(any())).thenReturn(12L);
        Map<String, Object> college = component.getAIUsageStats(7L);
        assertEquals(2L, college.get("supportedCourses"));
        assertEquals(8L, college.get("totalUsers"));
        assertEquals(42L, college.get("knowledgeBaseSize"));
        assertEquals(7L, college.get("collegeId"));
        assertNotNull(college.get("scopeNote"));
    }
    @Test
    @DisplayName("aiMonitor 正常解析告警（含级别归一化）")
    void aiMonitor_ok() {
        LoginLog ll = new LoginLog();
        ll.setUsername("u");
        ll.setLoginStatus("SUCCESS");
        ll.setIpAddress("1.1.1.1");
        ll.setFailureReason("");
        OperationLog ol = new OperationLog();
        ol.setUsername("u");
        ol.setModule("m");
        ol.setAction("a");
        ol.setTarget("t");
        ol.setStatus("OK");
        ol.setErrorMsg("");
        when(loginLogService.getRecentLogs(50)).thenReturn(List.of(ll));
        when(operationLogService.list(any(Wrapper.class))).thenReturn(List.of(ol));
        when(aiService.analyzeAnomaliesJson(anyString())).thenReturn(
                "{\"alerts\":[{\"level\":\"high\",\"title\":\"t\",\"detail\":\"d\"},"
                        + "{\"level\":\"UNKNOWN\",\"title\":\"t2\",\"detail\":\"d2\"}]}");

        Map<String, Object> r = component.aiMonitor();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> alerts = (List<Map<String, Object>>) r.get("alerts");
        assertEquals(2, alerts.size());
        assertEquals("HIGH", alerts.get(0).get("level"));
        assertEquals("MEDIUM", alerts.get(1).get("level")); // UNKNOWN -> MEDIUM
    }

    @Test
    @DisplayName("aiMonitor AI 返回 null 记 parseError")
    void aiMonitor_parseError() {
        when(loginLogService.getRecentLogs(50)).thenReturn(List.of());
        when(operationLogService.list(any(Wrapper.class))).thenReturn(List.of());
        when(aiService.analyzeAnomaliesJson(anyString())).thenReturn(null);

        Map<String, Object> r = component.aiMonitor();
        assertNotNull(r.get("parseError"));
    }

    @Test
    @DisplayName("aiMonitor 日志读取异常降级")
    void aiMonitor_exception() {
        when(loginLogService.getRecentLogs(50)).thenThrow(new RuntimeException("boom"));

        Map<String, Object> r = component.aiMonitor();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> alerts = (List<Map<String, Object>>) r.get("alerts");
        assertTrue(alerts.isEmpty());
        assertEquals("AI 分析暂时不可用，请稍后重试", r.get("parseError"));
        assertEquals(0, r.get("loginCount"));
    }
}
