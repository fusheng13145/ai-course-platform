package com.aicourse.ai.domain;

import com.aicourse.governance.domain.SysConfigComponent;
import com.aicourse.shared.web.ApiCode;
import com.aicourse.shared.web.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * AI 调用统一守卫（SC-08）：**服务总开关 + 提问内容策略**的唯一判定入口。
 *
 * <p><b>为什么放在 AI 服务门面而不是控制器：</b>问答、流式问答、追问续聊、作文批改等入口
 * 都会经过 {@code AIService} 门面；把判定放在门面上，新增入口不会因为"忘记加一行"而绕过策略。
 * 控制器只负责参数与权限，策略不应散落在每个 Controller 里。</p>
 *
 * <p><b>两类配置（{@code system_configs}，管理员可改，缺省等于现状）：</b></p>
 * <ul>
 *   <li>{@code ai.service.enabled}：总开关，显式 {@code false} 时所有 AI 调用返回 503。
 *       用于额度耗尽、供应商故障、演示前紧急止付等场景，**不需要重启**。</li>
 *   <li>{@code ai.safety.enabled} + {@code ai.safety.blocked-terms}：提问内容策略。
 *       拦截词由管理员维护（英文逗号/换行分隔），命中即 400；**不内置任何词表**，
 *       避免把"平台立场"写死在代码里，也避免误伤正常教学讨论。</li>
 * </ul>
 *
 * <p><b>不记录提问原文</b>：命中只记一条 warn 日志，不落用户输入，避免把敏感内容复制到日志。
 * 命中词也不回显给调用方，防止被用来反推词表。</p>
 */
@Component
public class AiInvocationGuard {

    private static final Logger log = LoggerFactory.getLogger(AiInvocationGuard.class);

    /** AI 服务总开关：显式 false 时 503。 */
    public static final String SERVICE_ENABLED_KEY = "ai.service.enabled";
    /** 提问内容策略开关：显式 false 时不做词表拦截。 */
    public static final String SAFETY_ENABLED_KEY = "ai.safety.enabled";
    /** 提问拦截词：英文逗号 / 中文逗号 / 分号 / 换行分隔，不区分大小写。 */
    public static final String BLOCKED_TERMS_KEY = "ai.safety.blocked-terms";

    static final String SERVICE_CLOSED_MESSAGE = "AI 服务已临时关闭，请稍后再试";
    static final String BLOCKED_MESSAGE = "提问包含平台限制的内容，请调整表述后重试";

    private final SysConfigComponent sysConfigComponent;

    public AiInvocationGuard(SysConfigComponent sysConfigComponent) {
        this.sysConfigComponent = sysConfigComponent;
    }

    /**
     * 总开关：所有 AI 能力入口先过这一关。
     *
     * @throws BusinessException 503 当配置显式为 false
     */
    public void assertServiceAvailable() {
        String value = sysConfigComponent.getConfig(SERVICE_ENABLED_KEY);
        if (value != null && "false".equalsIgnoreCase(value.trim())) {
            throw new BusinessException(ApiCode.SERVICE_UNAVAILABLE, SERVICE_CLOSED_MESSAGE);
        }
    }

    /**
     * 用户提问：总开关 + 内容策略。
     *
     * @param question 用户原始提问（可为 null/空白，空白不拦截）
     * @throws BusinessException 503 服务关闭；400 命中拦截词
     */
    public void assertQuestionAllowed(String question) {
        assertServiceAvailable();
        if (question == null || question.isBlank()) {
            return;
        }
        String enabled = sysConfigComponent.getConfig(SAFETY_ENABLED_KEY);
        if (enabled != null && "false".equalsIgnoreCase(enabled.trim())) {
            return;
        }
        List<String> terms = parseTerms(sysConfigComponent.getConfig(BLOCKED_TERMS_KEY));
        if (terms.isEmpty()) {
            return;
        }
        String normalized = Normalizer.normalize(question, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        for (String term : terms) {
            if (normalized.contains(term)) {
                // 只记录"发生过拦截"，不记录提问原文与命中词。
                log.warn("AI 提问命中内容策略，已拒绝调用");
                throw new BusinessException(ApiCode.BAD_REQUEST, BLOCKED_MESSAGE);
            }
        }
    }

    /** 解析词表：兼容中英文逗号、分号与换行；去空白、去重、小写。 */
    static List<String> parseTerms(String raw) {
        List<String> terms = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return terms;
        }
        for (String token : raw.split("[,，;；\\r\\n]+")) {
            String term = Normalizer.normalize(token, Normalizer.Form.NFKC).trim().toLowerCase(Locale.ROOT);
            if (!term.isEmpty() && !terms.contains(term)) {
                terms.add(term);
            }
        }
        return terms;
    }
}