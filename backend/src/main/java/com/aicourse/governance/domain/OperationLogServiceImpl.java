package com.aicourse.governance.domain;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.aicourse.governance.model.OperationLog;
import com.aicourse.governance.infrastructure.OperationLogMapper;
import com.aicourse.governance.domain.OperationLogService;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;


/**
 * 操作日志服务实现：相关业务逻辑入口，提供增删改查与编排能力。
 */
@Service
public class OperationLogServiceImpl extends ServiceImpl<OperationLogMapper, OperationLog> implements OperationLogService {

    private static final Logger log = LoggerFactory.getLogger(OperationLogServiceImpl.class);
}
