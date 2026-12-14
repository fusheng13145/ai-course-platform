package com.aicourse.ai.domain;

import com.aicourse.ai.domain.AiAssistantRuntime;
import com.aicourse.ai.model.command.AiAssistantRequest;
import com.aicourse.ai.model.AiAssistant;
import com.aicourse.ai.model.AiAssistantVO;
import org.springframework.security.core.Authentication;

import java.util.List;

public interface AiAssistantService {

    /** 默认助手 + 当前用户自己的个人助手；默认助手永远排在第一位。 */
    List<AiAssistantVO> list(Authentication auth);

    AiAssistant getDefault();

    AiAssistantVO getDefaultVO(Authentication auth);

    AiAssistantVO updateDefault(AiAssistantRequest request, Authentication auth);

    AiAssistantVO createPersonal(AiAssistantRequest request, Authentication auth);

    AiAssistantVO update(Long id, AiAssistantRequest request, Authentication auth);

    void delete(Long id, Authentication auth);

    /** 解析本轮使用的助手并校验可见性；id 为空时使用管理员默认助手。 */
    AiAssistantRuntime resolveForUse(Long id, Authentication auth);
}
