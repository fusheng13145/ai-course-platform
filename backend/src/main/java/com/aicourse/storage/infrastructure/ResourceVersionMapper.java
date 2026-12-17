package com.aicourse.storage.infrastructure;

import com.aicourse.storage.model.ResourceVersion;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * ResourceVersion 数据访问 Mapper 接口
 * 继承自 MyBatis-Plus 的 {@code BaseMapper}，提供该实体的基础 CRUD 操作。
 */
@Mapper
public interface ResourceVersionMapper extends BaseMapper<ResourceVersion> {

    /**
     * 锁定所属资源行，串行化同一资源的版本号分配与激活版本切换。
     * 不同资源之间不互相阻塞；避免直接按 resource_id 范围 UPDATE 空集时产生间隙锁死锁。
     */
    @Select("SELECT id FROM resources WHERE id = #{resourceId} FOR UPDATE")
    Long lockResourceRow(@Param("resourceId") Long resourceId);
}
