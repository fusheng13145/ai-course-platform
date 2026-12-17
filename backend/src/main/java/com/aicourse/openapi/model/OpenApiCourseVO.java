package com.aicourse.openapi.model;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class OpenApiCourseVO {
    private Long id;
    private String name;
    private String code;
    private String description;
    private BigDecimal credits;
    private String status;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
}
