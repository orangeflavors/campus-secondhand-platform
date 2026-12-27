package com.campus.trade.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 求购需求卡片：列表、搜索和“我的求购”的展示对象。
 */
@Data
public class WantedCardVO {
    private Long id;
    private String title;
    private String coverUrl;
    private Long categoryId;
    private String categoryName;
    private BigDecimal budgetMax;
    private String acceptableCondition;
    private String conditionText;
    private String handoverArea;
    private String status;
    private String statusText;
    private Long buyerId;
    private String buyerNickname;
    private String buyerAuthStatus;
    private LocalDateTime listedAt;
    private LocalDateTime createdAt;
}
