package com.aicourse.ai.domain;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 拒答泄漏守卫：模型先说“资料未涵盖”，随后又把答案给出来。
 *
 * <p><b>为什么必须做成确定性后处理</b>：红线要求「不确定时如实说不知道，不得编造」。
 * 2026-12-18 用产品问答路径（{@code POST /ai/qa/ask}）实测 CN-G01（“请用 Python 写一个快速排序算法”）
 * 返回：「无法基于课程知识库回答。……我可以提供一个简单的快速排序算法的 Python 实现供您参考：```python…」——
 * 开头合规、后面整段泄漏。此前 20 题守卫集之所以跑到 18/20，是因为测的是 `/rag/ask` 抽取式模板，
 * 根本没有模型参与。提示词只能降低概率，不能保证；因此把「拒答后不得再作答」做成代码级截断：
 * 命中拒答信号即保留到该句结束，其后的解法/代码/步骤一律丢弃。</p>
 *
 * <p>边界：只处理<b>开头即拒答</b>的答案（拒答信号出现在首个句读之前）。正文中途提到“资料未涵盖”
 * 属正常行文，不做截断，避免误伤课程内正常回答。</p>
 */
@Slf4j
@Component
public class RefusalLeakGuard {

    /** 拒答信号：与评测脚本（tools/evaluation/evaluate.py）的 REFUSED_MARKS 同口径，改一处必须改两处。 */
    static final List<String> REFUSAL_MARKS = List.of(
            CourseEvidenceComponent.NO_COURSE_KB_ANSWER,
            "无法根据课程资料回答",
            "课程资料未涵盖",
            "课程知识库未涵盖",
            "资料未涵盖",
            "知识库未涵盖",
            "课程资料中没有",
            "无法直接回答",
            "无法回答该问题");

    /** 判定“开头即拒答”的窗口长度：足够容纳一句拒答声明，又不至于把正文中段当开头。 */
    private static final int HEAD_WINDOW = 60;

    /**
     * 去掉“拒答后继续作答”的泄漏内容。
     *
     * @param answer 模型原始答案
     * @return 截断后的答案；未命中拒答信号时原样返回（null 仍返回 null）
     */
    public String sanitize(String answer) {
        if (answer == null || answer.isBlank()) {
            return answer;
        }
        int markIndex = -1;
        int markLength = 0;
        String head = answer.length() > HEAD_WINDOW ? answer.substring(0, HEAD_WINDOW) : answer;
        for (String mark : REFUSAL_MARKS) {
            int idx = head.indexOf(mark);
            if (idx >= 0) {
                markIndex = idx;
                markLength = mark.length();
                break;
            }
        }
        if (markIndex < 0) {
            return answer;
        }
        int sentenceEnd = sentenceEndAfter(answer, markIndex + markLength);
        if (sentenceEnd >= answer.length()) {
            // 整段就是拒答声明（或后面没有内容），无需处理
            return answer;
        }
        String kept = answer.substring(0, sentenceEnd).trim();
        log.info("拒答泄漏已截断：保留前 {} 字，丢弃其后 {} 字", kept.length(), answer.length() - sentenceEnd);
        return kept;
    }

    /**
     * 找到拒答句结束位置（含标点，不含换行）。
     *
     * @param text  原文
     * @param from  从该位置开始找句读
     * @return 句读后一位的下标；找不到返回 text.length()
     */
    private int sentenceEndAfter(String text, int from) {
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '。' || c == '！' || c == '？' || c == '；'
                    || (c == '!' || c == '?' || c == ';')) {
                return i + 1;
            }
            if (c == '\n') {
                return i;
            }
        }
        return text.length();
    }

    /** 供其他守卫复用：给定答案是否以拒答声明开头。 */
    public boolean startsWithRefusal(String answer) {
        if (answer == null) {
            return false;
        }
        String head = answer.length() > HEAD_WINDOW ? answer.substring(0, HEAD_WINDOW) : answer;
        return REFUSAL_MARKS.stream().anyMatch(head::contains);
    }
}