package com.aicourse.openapi.domain;

import com.aicourse.openapi.infrastructure.OpenApiKeyMapper;
import com.aicourse.openapi.model.IssuedApiKey;
import com.aicourse.openapi.model.OpenApiKey;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

@Service
public class OpenApiKeyServiceImpl extends ServiceImpl<OpenApiKeyMapper, OpenApiKey> implements OpenApiKeyService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final long DEFAULT_TENANT_ID = 1L;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public IssuedApiKey issue(String name, Long ownerUserId, Integer expiresInDays) {
        if (name == null || name.isBlank()) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "密钥名称不能为空");
        }
        if (expiresInDays != null && (expiresInDays < 1 || expiresInDays > 3650)) {
            throw new BusinessException(ApiCode.BAD_REQUEST, "有效期需在 1 到 3650 天之间");
        }
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String plain = "yc_live_" + Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        OpenApiKey key = new OpenApiKey();
        key.setTenantId(DEFAULT_TENANT_ID);
        key.setName(name.trim());
        key.setKeyPrefix(plain.substring(0, 16));
        key.setKeyHash(sha256Hex(plain));
        key.setScopes("read");
        key.setOwnerUserId(ownerUserId);
        key.setIsActive(true);
        key.setExpiresAt(expiresInDays == null ? null : LocalDateTime.now().plusDays(expiresInDays));
        key.setCreatedAt(LocalDateTime.now());
        this.save(key);
        return new IssuedApiKey(key.getId(), key.getName(), key.getKeyPrefix(), plain, key.getExpiresAt());
    }

    @Override
    public List<OpenApiKey> listKeys() {
        return this.list(new LambdaQueryWrapper<OpenApiKey>().orderByDesc(OpenApiKey::getCreatedAt));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void revoke(Long id) {
        OpenApiKey key = this.getById(id);
        if (key == null) {
            throw new BusinessException(ApiCode.NOT_FOUND, "API Key 不存在");
        }
        key.setIsActive(false);
        key.setRevokedAt(LocalDateTime.now());
        this.updateById(key);
    }

    @Override
    public OpenApiKey authenticate(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String hash = sha256Hex(rawKey.trim());
        List<OpenApiKey> found = this.list(new LambdaQueryWrapper<OpenApiKey>()
                .eq(OpenApiKey::getKeyHash, hash)
                .last("LIMIT 1"));
        OpenApiKey key = found == null || found.isEmpty() ? null : found.get(0);
        if (key == null || !Boolean.TRUE.equals(key.getIsActive())) {
            return null;
        }
        if (key.getExpiresAt() != null && key.getExpiresAt().isBefore(LocalDateTime.now())) {
            return null;
        }
        key.setLastUsedAt(LocalDateTime.now());
        this.updateById(key);
        return key;
    }

    /** SHA-256 十六进制摘要（小写）。 */
    public static String sha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("无法计算密钥摘要", e);
        }
    }
}
