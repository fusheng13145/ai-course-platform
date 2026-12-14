package com.aicourse.learning.domain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aicourse.learning.model.VideoWatchSession;
import com.aicourse.shared.web.exception.BusinessException;
import com.aicourse.learning.infrastructure.VideoWatchSessionMapper;
import com.aicourse.learning.domain.VideoLearningRecordService;
import com.aicourse.learning.domain.VideoWatchSessionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


/**
 * 视频观看会话服务实现：相关业务逻辑入口，提供增删改查与编排能力。
 */
@Service
public class VideoWatchSessionServiceImpl extends ServiceImpl<VideoWatchSessionMapper, VideoWatchSession> implements VideoWatchSessionService {

    private static final Logger log = LoggerFactory.getLogger(VideoWatchSessionServiceImpl.class);

    private final VideoWatchSessionMapper videoWatchSessionMapper;
    private final VideoLearningRecordService videoLearningRecordService;

    public VideoWatchSessionServiceImpl(VideoWatchSessionMapper videoWatchSessionMapper,
                                         VideoLearningRecordService videoLearningRecordService) {
        this.videoWatchSessionMapper = videoWatchSessionMapper;
        this.videoLearningRecordService = videoLearningRecordService;
    }


    /** 启动视频观看会话 */
    @Override
    public VideoWatchSession startSession(Long userId, Long resourceId) {
        VideoWatchSession session = new VideoWatchSession();
        session.setUserId(userId);
        session.setResourceId(resourceId);
        session.setStartPosition(0);
        session.setEndPosition(0);
        session.setDuration(0);
        session.setStartedAt(LocalDateTime.now());
        this.save(session);
        return session;
    }


    /** 更新视频观看会话 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public VideoWatchSession updateProgress(Long sessionId, int currentTime, int totalDuration) {
        log.info("更新视频观看会话");

        VideoWatchSession session = this.getById(sessionId);
        if (session == null) {
            throw new BusinessException("观看会话不存在");
        }
        if (session.getEndedAt() != null) {
            throw new BusinessException("该会话已结束，无法更新进度");
        }
        // 修复 P0-5：防拖拽——本次观看时长受"真实经过时长"约束，快进/拖拽不计入
        long realElapsedSec = session.getStartedAt() != null
                ? Math.max(0, ChronoUnit.SECONDS.between(session.getStartedAt(), LocalDateTime.now()))
                : 0;
        int rawDuration = currentTime - (session.getStartPosition() != null ? session.getStartPosition() : 0);
        int maxDuration = (int) (realElapsedSec + 3L); // 容差 3 秒
        int duration = Math.max(0, Math.min(rawDuration, maxDuration));
        session.setEndPosition(currentTime);
        session.setDuration(duration);
        this.updateById(session);
        return session;
    }


    /** 视频观看会话相关操作 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public VideoWatchSession endSession(Long sessionId) {
        VideoWatchSession session = this.getById(sessionId);
        if (session == null) {
            throw new BusinessException("观看会话不存在");
        }
        if (session.getEndedAt() != null) {
            throw new BusinessException("该会话已结束");
        }
        session.setEndedAt(LocalDateTime.now());
        this.updateById(session);
        return session;
    }


    /** 查询视频观看会话 */
    @Override
    public List<VideoWatchSession> getActiveSessions(Long userId) {
        return this.list(new LambdaQueryWrapper<VideoWatchSession>()
                .eq(VideoWatchSession::getUserId, userId)
                .isNull(VideoWatchSession::getEndedAt)
                .orderByDesc(VideoWatchSession::getStartedAt));
    }


    /** 查询视频观看会话 */
    @Override
    public List<Map<String, Object>> getWatchHistory(Long userId, Long courseId) {
        List<Map<String, Object>> history = new ArrayList<>();
        LambdaQueryWrapper<VideoWatchSession> wrapper = new LambdaQueryWrapper<VideoWatchSession>()
                .eq(VideoWatchSession::getUserId, userId)
                .orderByDesc(VideoWatchSession::getStartedAt);

        List<VideoWatchSession> sessions = this.list(wrapper);
        for (VideoWatchSession session : sessions) {
            Map<String, Object> item = new HashMap<>();
            item.put("sessionId", session.getId());
            item.put("resourceId", session.getResourceId());
            item.put("userId", session.getUserId());
            item.put("startPosition", session.getStartPosition());
            item.put("endPosition", session.getEndPosition());
            item.put("duration", session.getDuration());
            item.put("startedAt", session.getStartedAt());
            item.put("endedAt", session.getEndedAt());
            item.put("isActive", session.getEndedAt() == null);
            history.add(item);
        }
        return history;
    }
}