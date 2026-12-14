package com.aicourse.ai.domain;

import com.aicourse.shared.web.ApiCode;
import com.aicourse.ai.domain.AiAssistantRuntime;
import com.aicourse.ai.model.command.AiAssistantRequest;
import com.aicourse.ai.model.AiAssistant;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.ai.domain.llm.AiAssistantProviderFactory;
import com.aicourse.ai.infrastructure.AiAssistantMapper;
import com.aicourse.shared.security.AccessSupport;
import com.aicourse.ai.domain.AiAssistantService;
import com.aicourse.ai.domain.AiAssistantSecretCodec;
import com.aicourse.ai.model.AiAssistantVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Service
public class AiAssistantServiceImpl implements AiAssistantService {

    private static final Logger log = LoggerFactory.getLogger(AiAssistantServiceImpl.class);

    private static final BigDecimal DEFAULT_TEMPERATURE = new BigDecimal("0.70");
    private static final int DEFAULT_MAX_TOKENS = 2048;
    private static final int DEFAULT_HISTORY_LIMIT = 20;

    private final AiAssistantMapper mapper;
    private final AiAssistantSecretCodec secretCodec;
    private final AiAssistantProviderFactory providerFactory;

    public AiAssistantServiceImpl(AiAssistantMapper mapper,
                                  AiAssistantSecretCodec secretCodec,
                                  AiAssistantProviderFactory providerFactory) {
        this.mapper = mapper;
        this.secretCodec = secretCodec;
        this.providerFactory = providerFactory;
    }

    @Override
    public List<AiAssistantVO> list(Authentication auth) {
        Long userId = AccessSupport.requirePrincipalId(auth);
        List<AiAssistant> rows = new ArrayList<>();
        AiAssistant def = getDefault();
        if (def != null && Integer.valueOf(1).equals(def.getEnabled())) {
            rows.add(def);
        }
        LambdaQueryWrapper<AiAssistant> personal = new LambdaQueryWrapper<AiAssistant>()
                .eq(AiAssistant::getScope, "PERSONAL")
                .eq(AiAssistant::getOwnerUserId, userId)
                .eq(AiAssistant::getEnabled, 1)
                .orderByDesc(AiAssistant::getUpdatedAt);
        rows.addAll(mapper.selectList(personal));
        return rows.stream().map(a -> toVO(a, auth)).toList();
    }

    @Override
    public AiAssistant getDefault() {
        return mapper.selectOne(new LambdaQueryWrapper<AiAssistant>()
                .eq(AiAssistant::getScope, "DEFAULT")
                .eq(AiAssistant::getIsDefault, 1)
                .last("limit 1"));
    }

    @Override
    public AiAssistantVO getDefaultVO(Authentication auth) {
        AiAssistant def = getDefault();
        return def == null ? null : toVO(def, auth);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiAssistantVO updateDefault(AiAssistantRequest request, Authentication auth) {
        if (!AccessSupport.isAdmin(auth)) {
            throw new BusinessException(ApiCode.FORBIDDEN, "只有管理员可以维护默认助手");
        }
        AiAssistant def = getDefault();
        if (def == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "默认助手不存在，请执行数据库迁移");
        }
        apply(def, request, true);
        mapper.updateById(def);
        return toVO(def, auth);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiAssistantVO createPersonal(AiAssistantRequest request, Authentication auth) {
        Long userId = AccessSupport.requirePrincipalId(auth);
        AiAssistant assistant = new AiAssistant();
        assistant.setScope("PERSONAL");
        assistant.setIsDefault(null);
        assistant.setOwnerUserId(userId);
        assistant.setEnabled(1);
        apply(assistant, request, false);
        mapper.insert(assistant);
        return toVO(assistant, auth);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AiAssistantVO update(Long id, AiAssistantRequest request, Authentication auth) {
        Long userId = AccessSupport.requirePrincipalId(auth);
        AiAssistant assistant = require(id);
        if ("DEFAULT".equals(assistant.getScope())) {
            if (!AccessSupport.isAdmin(auth)) {
                throw new BusinessException(ApiCode.FORBIDDEN, "默认助手只能由管理员维护");
            }
            apply(assistant, request, true);
        } else {
            if (!userId.equals(assistant.getOwnerUserId())) {
                throw new BusinessException(ApiCode.FORBIDDEN, "只能编辑自己的助手");
            }
            apply(assistant, request, false);
        }
        mapper.updateById(assistant);
        return toVO(assistant, auth);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id, Authentication auth) {
        Long userId = AccessSupport.requirePrincipalId(auth);
        AiAssistant assistant = require(id);
        if ("DEFAULT".equals(assistant.getScope())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "默认助手不能删除");
        }
        if (!userId.equals(assistant.getOwnerUserId())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "只能删除自己的助手");
        }
        mapper.deleteById(id);
    }

    @Override
    public AiAssistantRuntime resolveForUse(Long id, Authentication auth) {
        Long userId = AccessSupport.requirePrincipalId(auth);
        AiAssistant assistant = id == null ? getDefault() : require(id);
        if (assistant == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "默认助手不存在");
        }
        if (!Integer.valueOf(1).equals(assistant.getEnabled())) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "该助手已停用");
        }
        if (!"DEFAULT".equals(assistant.getScope())
                && !userId.equals(assistant.getOwnerUserId())) {
            throw new BusinessException(ApiCode.FORBIDDEN, "无权使用他人的助手");
        }
        return new AiAssistantRuntime(
                assistant.getId(),
                assistant.getName(),
                buildSystemPrompt(assistant),
                assistant.getTemperature() == null ? DEFAULT_TEMPERATURE.doubleValue()
                        : assistant.getTemperature().doubleValue(),
                assistant.getMaxTokens() == null
                        ? Integer.valueOf(DEFAULT_MAX_TOKENS) : assistant.getMaxTokens(),
                assistant.getHistoryLimit() == null
                        ? Integer.valueOf(DEFAULT_HISTORY_LIMIT) : assistant.getHistoryLimit(),
                providerFactory.create(assistant));
    }

    private AiAssistant require(Long id) {
        if (id == null) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "助手 ID 不能为空");
        }
        AiAssistant assistant = mapper.selectById(id);
        if (assistant == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "助手不存在或已删除");
        }
        return assistant;
    }

    private void apply(AiAssistant assistant, AiAssistantRequest request, boolean isDefault) {
        String name = request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "助手名称不能为空");
        }
        String provider = request.getApiProvider() == null
                ? "inherit" : request.getApiProvider().trim().toLowerCase(Locale.ROOT);
        providerFactory.validateBaseUrl(provider, request.getApiBaseUrl());
        String avatar = normalizeAvatar(request.getAvatarUrl());
        if (isDefault) {
            // 默认助手在所有课程与通用问答中统一使用平台 Logo，禁止被单个课程/用户改头像。
            avatar = null;
        }

        assistant.setName(name);
        assistant.setAvatarUrl(avatar);
        assistant.setPersona(trimToNull(request.getPersona()));
        assistant.setSystemPrompt(trimToNull(request.getSystemPrompt()));
        assistant.setApiProvider(provider);
        assistant.setApiBaseUrl(trimToNull(request.getApiBaseUrl()));
        assistant.setApiModel(trimToNull(request.getApiModel()));
        assistant.setTemperature(request.getTemperature() == null
                ? DEFAULT_TEMPERATURE : request.getTemperature());
        assistant.setMaxTokens(request.getMaxTokens() == null
                ? Integer.valueOf(DEFAULT_MAX_TOKENS) : request.getMaxTokens());
        assistant.setHistoryLimit(request.getHistoryLimit() == null
                ? Integer.valueOf(DEFAULT_HISTORY_LIMIT) : request.getHistoryLimit());
        if (isDefault) {
            assistant.setScope("DEFAULT");
            assistant.setIsDefault(1);
            assistant.setOwnerUserId(null);
        }

        if (Boolean.TRUE.equals(request.getClearApiKey())) {
            assistant.setApiKeyCipher(null);
        } else if (request.getApiKey() != null && !request.getApiKey().isBlank()) {
            assistant.setApiKeyCipher(secretCodec.encrypt(request.getApiKey().trim()));
        }
        if (assistant.getUpdatedAt() == null) {
            assistant.setUpdatedAt(LocalDateTime.now());
        }
    }

    private String buildSystemPrompt(AiAssistant assistant) {
        StringBuilder sb = new StringBuilder();
        if (assistant.getPersona() != null && !assistant.getPersona().isBlank()) {
            sb.append("你的角色设定：").append(assistant.getPersona().trim()).append("\n\n");
        }
        if (assistant.getSystemPrompt() != null && !assistant.getSystemPrompt().isBlank()) {
            sb.append(assistant.getSystemPrompt().trim());
        }
        return sb.toString().trim();
    }

    private String normalizeAvatar(String avatarUrl) {
        String value = trimToNull(avatarUrl);
        if (value == null) {
            return null;
        }
        if (value.startsWith("/uploads/") || value.startsWith("uploads/")) {
            return value.startsWith("uploads/") ? "/" + value : value;
        }
        try {
            URI uri = URI.create(value);
            if ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())) {
                return value;
            }
        } catch (Exception e) {
            log.debug("头像地址无法解析为 URI: {}", value, e);
            throw new BusinessException(ApiCode.BAD_REQUEST, "头像只支持上传路径或 http(s) 图片地址");
        }
        throw new BusinessException(ApiCode.BAD_REQUEST, "头像只支持上传路径或 http(s) 图片地址");
    }

    private AiAssistantVO toVO(AiAssistant assistant, Authentication auth) {
        AiAssistantVO vo = new AiAssistantVO();
        vo.setId(assistant.getId());
        vo.setName(assistant.getName());
        vo.setScope(assistant.getScope());
        vo.setIsDefault(Integer.valueOf(1).equals(assistant.getIsDefault()));
        vo.setAvatarUrl(assistant.getAvatarUrl());
        vo.setPersona(assistant.getPersona());
        vo.setSystemPrompt(assistant.getSystemPrompt());
        vo.setApiProvider(assistant.getApiProvider());
        vo.setApiBaseUrl(assistant.getApiBaseUrl());
        vo.setApiModel(assistant.getApiModel());
        vo.setApiKeyConfigured(assistant.getApiKeyCipher() != null
                && !assistant.getApiKeyCipher().isBlank());
        vo.setTemperature(assistant.getTemperature());
        vo.setMaxTokens(assistant.getMaxTokens());
        vo.setHistoryLimit(assistant.getHistoryLimit());
        vo.setEnabled(Integer.valueOf(1).equals(assistant.getEnabled()));
        Long userId = AccessSupport.principalId(auth);
        vo.setEditable("DEFAULT".equals(assistant.getScope())
                ? AccessSupport.isAdmin(auth)
                : userId != null && userId.equals(assistant.getOwnerUserId()));
        vo.setUpdatedAt(assistant.getUpdatedAt());
        return vo;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
