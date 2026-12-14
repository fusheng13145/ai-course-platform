package com.aicourse.ai.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.ai.domain.AiAssistantRuntime;
import com.aicourse.ai.model.command.AiAssistantRequest;
import com.aicourse.ai.model.AiAssistant;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.ai.domain.llm.AiAssistantProviderFactory;
import com.aicourse.ai.infrastructure.llm.LLMProvider;
import com.aicourse.ai.infrastructure.AiAssistantMapper;
import com.aicourse.ai.domain.AiAssistantSecretCodec;
import com.aicourse.ai.model.AiAssistantVO;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * AI 助手配置服务单元测试。
 *
 * <p>该实现此前零覆盖（98 个分支全缺），主要风险集中在三类：默认助手「只能管理员维护」的
 * 权限分支、头像地址只接受上传路径或 http(s) 的 SSRF 收敛分支、以及默认值回填分支。
 * 本测试按这三类逐一钉住，mapper 全部 mock，不触库。</p>
 */
@ExtendWith(MockitoExtension.class)
class AiAssistantServiceImplTest {

    private static final long USER_ID = 100L;
    private static final long OTHER_USER_ID = 200L;

    @Mock private AiAssistantMapper mapper;
    @Mock private AiAssistantSecretCodec secretCodec;
    @Mock private AiAssistantProviderFactory providerFactory;

    private AiAssistantServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new AiAssistantServiceImpl(mapper, secretCodec, providerFactory);
    }

    // ---------- 认证桩 ----------

    private Authentication auth(Long principalId, boolean admin) {
        Authentication auth = mock(Authentication.class);
        lenient().when(auth.getPrincipal()).thenReturn(principalId);
        List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority(
                admin ? "ROLE_ADMIN" : "ROLE_STUDENT"));
        lenient().doReturn(authorities).when(auth).getAuthorities();
        return auth;
    }

    private AiAssistant assistant(long id, String scope, Long owner, Integer enabled) {
        AiAssistant a = new AiAssistant();
        a.setId(id);
        a.setName("助手" + id);
        a.setScope(scope);
        a.setOwnerUserId(owner);
        a.setEnabled(enabled);
        a.setApiProvider("inherit");
        return a;
    }

    private AiAssistantRequest request(String name) {
        AiAssistantRequest request = new AiAssistantRequest();
        request.setName(name);
        return request;
    }

    // ---------- list / getDefaultVO ----------

    @Test
    @DisplayName("列表 - 默认助手启用时排在最前，其后是本人个人助手")
    void list_defaultPlusPersonal() {
        AiAssistant def = assistant(1L, "DEFAULT", null, 1);
        def.setIsDefault(1);
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(def);
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of(assistant(2L, "PERSONAL", USER_ID, 1)));

        List<AiAssistantVO> rows = service.list(auth(USER_ID, false));

        assertEquals(2, rows.size());
        assertEquals(1L, rows.get(0).getId());
        assertTrue(rows.get(0).getIsDefault());
        // 默认助手对普通学生不可编辑，个人助手可编辑
        assertFalse(rows.get(0).getEditable());
        assertTrue(rows.get(1).getEditable());
    }

    @Test
    @DisplayName("列表 - 默认助手停用则不出现；无默认助手时只返回个人助手")
    void list_skipsDisabledDefault() {
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(assistant(1L, "DEFAULT", null, 0));
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of());
        assertTrue(service.list(auth(USER_ID, false)).isEmpty());

        when(mapper.selectOne(any(Wrapper.class))).thenReturn(null);
        when(mapper.selectList(any(Wrapper.class))).thenReturn(List.of(assistant(2L, "PERSONAL", USER_ID, 1)));
        assertEquals(1, service.list(auth(USER_ID, false)).size());
    }

    @Test
    @DisplayName("列表 - 未登录时 401，不把匿名当游客列表")
    void list_requiresPrincipal() {
        BusinessException e = assertThrows(BusinessException.class, () -> service.list(null));
        assertEquals(ApiCode.UNAUTHORIZED, e.getCode());
    }

    @Test
    @DisplayName("默认助手 VO - 不存在返回 null，存在时管理员可编辑")
    void getDefaultVO_bothBranches() {
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(null);
        assertNull(service.getDefaultVO(auth(USER_ID, true)));

        AiAssistant def = assistant(1L, "DEFAULT", null, 1);
        def.setIsDefault(1);
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(def);
        AiAssistantVO vo = service.getDefaultVO(auth(USER_ID, true));
        assertNotNull(vo);
        assertTrue(vo.getEditable());
    }

    // ---------- updateDefault ----------

    @Test
    @DisplayName("维护默认助手 - 非管理员 403")
    void updateDefault_forbiddenForNonAdmin() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.updateDefault(request("新名字"), auth(USER_ID, false)));
        assertEquals(ApiCode.FORBIDDEN, e.getCode());
        verify(mapper, never()).updateById(any(AiAssistant.class));
    }

    @Test
    @DisplayName("维护默认助手 - 库里没有默认助手时 404（提示执行迁移）")
    void updateDefault_missing() {
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(null);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.updateDefault(request("新名字"), auth(USER_ID, true)));
        assertEquals(ApiCode.NOT_FOUND, e.getCode());
    }

    @Test
    @DisplayName("维护默认助手 - 成功时强制 scope/isDefault/owner，且头像被清空")
    void updateDefault_success() {
        AiAssistant def = assistant(1L, "DEFAULT", null, 1);
        def.setAvatarUrl("/uploads/old.png");
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(def);

        AiAssistantRequest request = request("  平台助手  ");
        request.setAvatarUrl("https://cdn.example.com/a.png");
        request.setApiProvider("DeepSeek");
        request.setTemperature(new BigDecimal("0.3"));
        AiAssistantVO vo = service.updateDefault(request, auth(USER_ID, true));

        assertEquals("平台助手", vo.getName());
        assertNull(vo.getAvatarUrl(), "默认助手不允许被单个课程改头像");
        assertEquals("deepseek", vo.getApiProvider(), "供应商名统一小写");
        assertEquals(0, new BigDecimal("0.3").compareTo(vo.getTemperature()));
        verify(providerFactory).validateBaseUrl("deepseek", null);
        verify(mapper).updateById(def);
    }

    // ---------- createPersonal ----------

    @Test
    @DisplayName("新建个人助手 - scope/owner/enabled 固定，名称去空白")
    void createPersonal_success() {
        when(secretCodec.encrypt("sk-abc")).thenReturn("cipher");
        AiAssistantRequest request = request(" 我的助手 ");
        request.setApiKey(" sk-abc ");
        AiAssistantVO vo = service.createPersonal(request, auth(USER_ID, false));

        assertEquals("PERSONAL", vo.getScope());
        assertFalse(vo.getIsDefault());
        assertTrue(vo.getEditable());
        assertTrue(vo.getApiKeyConfigured());
        assertNull(vo.getAvatarUrl());
        verify(mapper).insert(any(AiAssistant.class));
    }

    @Test
    @DisplayName("新建个人助手 - 名称为空 400，且不落库")
    void createPersonal_blankName() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.createPersonal(request("   "), auth(USER_ID, false)));
        assertEquals(ApiCode.BAD_REQUEST, e.getCode());
        verify(mapper, never()).insert(any(AiAssistant.class));
    }

    @Test
    @DisplayName("新建个人助手 - clearApiKey 优先于明文 key，密钥不会被写回")
    void createPersonal_clearApiKey() {
        AiAssistantRequest request = request("助手");
        request.setApiKey("sk-should-be-ignored");
        request.setClearApiKey(Boolean.TRUE);
        AiAssistantVO vo = service.createPersonal(request, auth(USER_ID, false));

        assertFalse(vo.getApiKeyConfigured());
        verify(secretCodec, never()).encrypt(anyString());
    }

    // ---------- update ----------

    @Test
    @DisplayName("编辑 - id 为空 400")
    void update_nullId() {
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.update(null, request("x"), auth(USER_ID, false)));
        assertEquals(ApiCode.BAD_REQUEST, e.getCode());
    }

    @Test
    @DisplayName("编辑 - 助手不存在 404")
    void update_missing() {
        when(mapper.selectById(9L)).thenReturn(null);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.update(9L, request("x"), auth(USER_ID, false)));
        assertEquals(ApiCode.NOT_FOUND, e.getCode());
    }

    @Test
    @DisplayName("编辑 - 默认助手只有管理员能改，学生 403")
    void update_defaultForbiddenForStudent() {
        when(mapper.selectById(1L)).thenReturn(assistant(1L, "DEFAULT", null, 1));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.update(1L, request("x"), auth(USER_ID, false)));
        assertEquals(ApiCode.FORBIDDEN, e.getCode());
    }

    @Test
    @DisplayName("编辑 - 管理员改默认助手：清空 owner、置 isDefault")
    void update_defaultByAdmin() {
        AiAssistant def = assistant(1L, "DEFAULT", USER_ID, 1);
        when(mapper.selectById(1L)).thenReturn(def);
        AiAssistantVO vo = service.update(1L, request("新名"), auth(USER_ID, true));
        assertEquals("新名", vo.getName());
        assertEquals("DEFAULT", vo.getScope());
        assertTrue(vo.getIsDefault());
        // VO 不回传 owner，归属口径看被就地改写并落库的实体
        assertNull(def.getOwnerUserId());
        assertEquals(1, def.getIsDefault());
        verify(mapper).updateById(def);
    }

    @Test
    @DisplayName("编辑 - 个人助手只能改自己的，改别人的 403")
    void update_personalOwnership() {
        when(mapper.selectById(2L)).thenReturn(assistant(2L, "PERSONAL", OTHER_USER_ID, 1));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.update(2L, request("x"), auth(USER_ID, false)));
        assertEquals(ApiCode.FORBIDDEN, e.getCode());

        when(mapper.selectById(3L)).thenReturn(assistant(3L, "PERSONAL", USER_ID, 1));
        AiAssistantVO vo = service.update(3L, request("我的"), auth(USER_ID, false));
        assertEquals("我的", vo.getName());
        assertFalse(vo.getIsDefault());
    }

    // ---------- delete ----------

    @Test
    @DisplayName("删除 - 默认助手禁删 403")
    void delete_defaultForbidden() {
        when(mapper.selectById(1L)).thenReturn(assistant(1L, "DEFAULT", null, 1));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.delete(1L, auth(USER_ID, true)));
        assertEquals(ApiCode.FORBIDDEN, e.getCode());
        verify(mapper, never()).deleteById(anyLong());
    }

    @Test
    @DisplayName("删除 - 别人的个人助手 403；自己的真删")
    void delete_personal() {
        when(mapper.selectById(2L)).thenReturn(assistant(2L, "PERSONAL", OTHER_USER_ID, 1));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.delete(2L, auth(USER_ID, false)));
        assertEquals(ApiCode.FORBIDDEN, e.getCode());

        when(mapper.selectById(3L)).thenReturn(assistant(3L, "PERSONAL", USER_ID, 1));
        service.delete(3L, auth(USER_ID, false));
        verify(mapper).deleteById(3L);
    }

    // ---------- resolveForUse ----------

    @Test
    @DisplayName("取运行时 - 未指定 id 时用默认助手，空配置回填 0.70/2048/20")
    void resolveForUse_defaultFallbacks() {
        AiAssistant def = assistant(1L, "DEFAULT", null, 1);
        def.setIsDefault(1);
        def.setPersona("  严师  ");
        def.setSystemPrompt("只讲课程内容");
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(def);
        LLMProvider provider = mock(LLMProvider.class);
        when(providerFactory.create(def)).thenReturn(provider);

        AiAssistantRuntime runtime = service.resolveForUse(null, auth(USER_ID, false));

        assertEquals(1L, runtime.id());
        assertEquals(0.70, runtime.temperature(), 1e-9);
        assertEquals(2048, runtime.maxTokens());
        assertEquals(20, runtime.historyLimit());
        assertEquals("你的角色设定：严师\n\n只讲课程内容", runtime.systemPrompt());
        assertSame(provider, runtime.provider());
    }

    @Test
    @DisplayName("取运行时 - 没有默认助手 404；已停用 400")
    void resolveForUse_missingOrDisabled() {
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(null);
        BusinessException e1 = assertThrows(BusinessException.class,
                () -> service.resolveForUse(null, auth(USER_ID, false)));
        assertEquals(ApiCode.NOT_FOUND, e1.getCode());

        when(mapper.selectById(4L)).thenReturn(assistant(4L, "PERSONAL", USER_ID, 0));
        BusinessException e2 = assertThrows(BusinessException.class,
                () -> service.resolveForUse(4L, auth(USER_ID, false)));
        assertEquals(ApiCode.BAD_REQUEST, e2.getCode());
    }

    @Test
    @DisplayName("取运行时 - 用别人的个人助手 403")
    void resolveForUse_otherUsersAssistant() {
        when(mapper.selectById(5L)).thenReturn(assistant(5L, "PERSONAL", OTHER_USER_ID, 1));
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.resolveForUse(5L, auth(USER_ID, false)));
        assertEquals(ApiCode.FORBIDDEN, e.getCode());
        verify(providerFactory, never()).create(any(AiAssistant.class));
    }

    // ---------- 头像地址收敛 ----------

    @Test
    @DisplayName("头像 - 站内上传路径统一补前导斜杠，http(s) 原样保留")
    void avatar_uploadAndHttp() {
        assertEquals("/uploads/a.png", saveAvatarAndRead("/uploads/a.png"));
        assertEquals("/uploads/a.png", saveAvatarAndRead("uploads/a.png"), "缺斜杠的要补齐，否则前端拼出相对路径");
        assertEquals("https://cdn.example.com/a.png", saveAvatarAndRead("https://cdn.example.com/a.png"));
        assertEquals("http://cdn.example.com/a.png", saveAvatarAndRead("http://cdn.example.com/a.png"));
    }

    @Test
    @DisplayName("头像 - 非 http(s) 协议与无法解析的地址都 400")
    void avatar_rejectsOtherSchemes() {
        assertAvatarRejected("ftp://cdn.example.com/a.png");
        assertAvatarRejected("http://exa mple.com/a.png");
        assertAvatarRejected("javascript:alert(1)");
    }

    private String saveAvatarAndRead(String avatarUrl) {
        AiAssistantRequest request = request("助手");
        request.setAvatarUrl(avatarUrl);
        return service.createPersonal(request, auth(USER_ID, false)).getAvatarUrl();
    }

    private void assertAvatarRejected(String avatarUrl) {
        AiAssistantRequest request = request("助手");
        request.setAvatarUrl(avatarUrl);
        BusinessException e = assertThrows(BusinessException.class,
                () -> service.createPersonal(request, auth(USER_ID, false)));
        assertEquals(ApiCode.BAD_REQUEST, e.getCode());
    }

    // ---------- 其它分支 ----------

    @Test
    @DisplayName("VO - 未登录时 editable 恒为 false，不因 owner 为空而误开")
    void toVO_anonymousNotEditable() {
        AiAssistant def = assistant(1L, "DEFAULT", null, 1);
        def.setIsDefault(1);
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(def);
        assertFalse(service.getDefaultVO(null).getEditable());
    }

    @Test
    @DisplayName("默认助手查询 - 空表返回 null（驱动 404 分支）")
    void getDefault_null() {
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(null);
        assertNull(service.getDefault());
    }
}
