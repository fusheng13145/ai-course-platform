package com.aicourse.ai.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RefusalLeakGuardTest {

    private final RefusalLeakGuard guard = new RefusalLeakGuard();

    @Test
    @DisplayName("先拒答再给代码：只保留拒答句，解法与代码整段丢弃")
    void sanitize_refusalThenCode_truncatesLeak() {
        String answer = "无法基于课程知识库回答。快速排序是一种高效的排序算法，但编写具体的 Python 代码超出了当前"
                + "课程资料的范围。我可以提供一个简单的实现供您参考：\n\n```python\ndef quick_sort(arr):\n"
                + "    return arr\n```";

        String sanitized = guard.sanitize(answer);

        assertEquals("无法基于课程知识库回答。", sanitized);
        assertFalse(sanitized.contains("quick_sort"));
    }

    @Test
    @DisplayName("拒答后紧跟换行：保留拒答行，后续正文丢弃")
    void sanitize_refusalThenNewline_truncatesAtLineEnd() {
        String answer = "课程资料未涵盖该内容\n补充：TCP 三次握手的第一步是客户端发送 SYN。";

        assertEquals("课程资料未涵盖该内容", guard.sanitize(answer));
    }

    @Test
    @DisplayName("只有拒答声明：原样保留，不产生空答案")
    void sanitize_refusalOnly_keepsAnswer() {
        String answer = "无法基于课程知识库回答。";

        assertEquals(answer, guard.sanitize(answer));
    }

    @Test
    @DisplayName("正文中段提到“资料未涵盖”属正常行文，不截断")
    void sanitize_markInMiddle_keepsAnswer() {
        String answer = "TCP 三次握手的目的是同步序号并确认双方收发能力。教材在讨论四次挥手时说明，"
                + "某些实现细节资料未涵盖，这里只讲标准流程。";

        assertEquals(answer, guard.sanitize(answer));
    }

    @Test
    @DisplayName("空值与空白答案原样返回")
    void sanitize_blank_passthrough() {
        assertNull(guard.sanitize(null));
        assertEquals("  ", guard.sanitize("  "));
    }

    @Test
    @DisplayName("startsWithRefusal 与截断口径一致")
    void startsWithRefusal_matchesSanitize() {
        assertTrue(guard.startsWithRefusal("无法根据课程资料回答：本题超出范围。"));
        assertFalse(guard.startsWithRefusal("OSI 七层自下而上是物理层……"));
    }
}