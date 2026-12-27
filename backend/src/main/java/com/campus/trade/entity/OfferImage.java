package com.campus.trade.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class OfferImage {
    private Long id;
    private Long orderId;
    private String url;
    private Integer sortNo;
    private LocalDateTime createdAt;
}
