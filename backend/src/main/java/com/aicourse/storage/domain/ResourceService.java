package com.aicourse.storage.domain;

import com.aicourse.storage.model.Resource;
import com.aicourse.storage.model.ChapterResourceTreeVO;
import com.aicourse.storage.model.ResourceAccessStatsVO;
import com.aicourse.storage.model.ResourceStatsVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.IService;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 课程资源服务接口
 * 提供资源树构建、搜索、统计、可见性管理及章节资源查询等能力
 * <p>
 * 注：历史上的 {@code checkAccessPermission}（恒返回 true 的装饰性守卫）已随验收整改移除；
 * 资源对象级访问控制由 {@code UploadResourceAccessFilter} 在 {@code /uploads/*} 读取路径真实执行。
 */
public interface ResourceService extends IService<Resource> {

    /**
     * 按落库 URL 查资源元数据（供 /uploads 代理推断声明的内容类型）。
     *
     * @param storedUrl 形如 {@code /uploads/<key>} 或历史 {@code uploads/<key>}
     * @return 命中的资源；无记录或入参为空返回 null
     */
    Resource findByUrl(String storedUrl);

    /**
     * 获取课程的资源树（按章节组织）
     * 查询课程下所有资源，按 chapterId 分组返回树形结构
     * @param courseId 课程ID
     * @return 资源树列表
     */
    List<ChapterResourceTreeVO> getResourceTree(Long courseId);

    /**
     * 资源搜索（按标题/描述模糊搜索）
     * @param keyword 搜索关键词
     * @param courseId 限定课程ID（可选）
     * @param page 页码（从1开始）
     * @param size 每页大小
     * @return 分页搜索结果
     */
    Page<Resource> searchResources(String keyword, Long courseId, int page, int size);

    /**
     * 学生视角的资源搜索：教学班范围在 SQL 层收窄，分页与 total 同口径。
     *
     * <p>历史实现是先按全班分页、再在内存里剔除其他教学班资源并把 {@code total} 改成
     * 「本页可见条数」——总数为页内数、翻页还可能整页空白（SC-03 残余：搜索跨页 total 口径）。
     * 可见规则只有一条：{@code teaching_class_id IS NULL}（全班共享）或等于本人所在教学班。</p>
     *
     * @param classId 学生在本课程的教学班；为 null 表示未进班，只能看全班共享资源
     */
    Page<Resource> searchResourcesForStudent(String keyword, Long courseId, Long classId, int page, int size);

    /**
     * 按可读课程集合搜索（无显式 courseId 的管理员作用域读面）。
     * @param readableCourseIds 允许的课程ID集合；null 表示校级全平台，空集合返回空页
     */
    Page<Resource> searchResourcesInCourses(String keyword, List<Long> readableCourseIds, int page, int size);

    /**
     * 获取资源统计信息（类型分布、大小总计等）
     * @param courseId 课程ID
     * @return 统计数据Map
     */
    ResourceStatsVO getResourceStats(Long courseId);

    /**
     * 获取单个资源的访问统计（按人/资源/天/动作去重）。
     *
     * <p>区间包含首尾两天；入参为空时默认最近 30 天。用于资源中心的
     * 「访问统计」弹窗，不新增日聚合表。</p>
     *
     * @param resourceId 资源ID
     * @param from       起始日（含），可为空
     * @param to         结束日（含），可为空
     * @return 去重后的访问统计与按日明细
     */
    ResourceAccessStatsVO getAccessStats(Long resourceId, LocalDate from, LocalDate to);

    /**
     * 记录一次资料访问（预览 / 下载）。
     *
     * <p>最佳努力：资源不存在或写日志失败只记日志，绝不影响预览/下载本身。</p>
     *
     * @param resourceId 资源ID
     * @param userId     访问人ID（可为 null）
     * @param action     {@code VIEW} 或 {@code DOWNLOAD}
     */
    void recordAccess(Long resourceId, Long userId, String action);

    /**
     * 资源可见性切换
     * @param resourceId 资源ID
     * @param visibleToAll 是否全员可见
     */
    void toggleVisibility(Long resourceId, Boolean visibleToAll);

    /**
     * 获取课程下某章节的资源列表
     * @param courseId 课程ID
     * @param chapterId 章节ID
     * @return 该章节下的资源列表
     */
    List<Resource> getResourcesByChapter(Long courseId, Long chapterId);

    /**
     * 在同一事务内保存资源并写入首版版本记录。
     * 任一步失败整体回滚，避免留下无版本记录的资源行。
     */
    void saveWithInitialVersion(Resource resource, String versionDescription,
                                Long uploaderId, Long fileSize);
}
