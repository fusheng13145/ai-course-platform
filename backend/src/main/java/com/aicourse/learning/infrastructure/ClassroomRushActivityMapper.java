package com.aicourse.learning.infrastructure;

import com.aicourse.learning.model.ClassroomRushActivity;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 课堂抢答 Mapper。
 *
 * <p>抢答的胜负必须由数据库一次条件更新判定：两个学生同时点击时，
 * 「先查再写」会出现两人都读到空胜者、后写覆盖先写的双赢。这里用
 * {@code WHERE winner_id IS NULL AND status='OPEN'} 把判定压到单条 UPDATE，
 * 影响行数为 1 的那个请求才是胜者。</p>
 */
@Mapper
public interface ClassroomRushActivityMapper extends BaseMapper<ClassroomRushActivity> {

    /** 原子抢占：仅当活动开放且尚无人抢到时写入胜者。 */
    @Update("UPDATE classroom_rush_activities SET winner_id = #{studentId}, winner_at = NOW() "
            + "WHERE id = #{id} AND status = 'OPEN' AND winner_id IS NULL")
    int claim(@Param("id") Long id, @Param("studentId") Long studentId);
}
