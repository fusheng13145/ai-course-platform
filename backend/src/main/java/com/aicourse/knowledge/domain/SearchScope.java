package com.aicourse.knowledge.domain;

import java.util.List;

/**
 * 全站搜索的可见范围（SC-03 残余：跨课程搜索越权）。
 *
 * <p>为什么要显式传范围：`/search` 是「一次打四张表」的聚合接口，历史实现直接
 * `SELECT * FROM knowledge_point/question/course` 再打分，**没有任何课程轴过滤**——
 * 任何登录学生都能搜到未选课程的知识点、全部题库题干与解析，以及未发布课程。
 * 角色校验（isAuthenticated）只解决「谁能调」，解决不了「能看到哪些行」。</p>
 *
 * @param courseIds       允许检索的课程集合；{@code null} 表示不做课程收窄（仅全范围管理员）
 * @param allowQuestionBank 是否允许检索题库。学生面一律 false：题干与解析属于教学素材，
 *                        学生只能经考试/练习接口按题取，不能由全站搜索兜底
 */
public record SearchScope(List<Long> courseIds, boolean allowQuestionBank) {

    /** 不收窄（仅管理员全域可见面与内部调用使用）。 */
    public static SearchScope unrestricted() {
        return new SearchScope(null, true);
    }
}