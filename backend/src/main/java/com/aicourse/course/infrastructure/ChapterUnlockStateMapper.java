package com.aicourse.course.infrastructure;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 章节解锁门禁所需的学生级状态查询（V83 L2-01）：按学生豁免与图谱掌握度。
 *
 * <p>只读两条聚合查询，供 {@code ChapterOutlineComponent} 在计算章节锁定与入口拦截时使用；
 * 避免章节入口与扩展工作台各写一套解锁判定。</p>
 */
@Mapper
public interface ChapterUnlockStateMapper {

    @Select("SELECT chapter_id FROM chapter_unlock_exemptions WHERE course_id = #{courseId} AND student_id = #{studentId}")
    List<Long> selectExemptChapterIds(@Param("courseId") Long courseId, @Param("studentId") Long studentId);

    @Select("SELECT AVG(CASE WHEN status = 'MASTERED' THEN 1 ELSE 0 END) "
            + "FROM student_mastery WHERE course_id = #{courseId} AND student_id = #{studentId}")
    Double selectMasteryAverage(@Param("courseId") Long courseId, @Param("studentId") Long studentId);
}