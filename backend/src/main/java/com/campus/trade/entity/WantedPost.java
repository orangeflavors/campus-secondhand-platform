package com.campus.trade.entity;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
public class WantedPost {
    private Long id;
    private Long buyerId;
    private String title;
    private Long categoryId;
    private String acceptableCondition;
    private String description;
    private BigDecimal budgetMax;
    private String handoverArea;
    private String status;
    private String rejectReason;
    private Long auditBy;
    private LocalDateTime auditAt;
    private LocalDateTime listedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer version;
}
