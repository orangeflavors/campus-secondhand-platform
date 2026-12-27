package com.campus.trade.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理端求购需求审核视图。
 */
@Data
public class AdminWantedVO {
    private Long id;
    private String title;
    private String coverUrl;
    private Long categoryId;
    private String categoryName;
    private BigDecimal budgetMax;
    private String acceptableCondition;
    private String conditionText;
    private String handoverArea;
    private Long buyerId;
    private String buyerNickname;
    private String buyerAuthStatus;
    private String status;
    private String statusText;
    private String rejectReason;
    private String description;
    private List<String> images;
    private LocalDateTime createdAt;
    private LocalDateTime auditAt;
    private LocalDateTime listedAt;
}
