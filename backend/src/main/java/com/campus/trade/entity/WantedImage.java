package com.campus.trade.entity;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class WantedImage {
    private Long id;
    private Long wantedId;
    private String url;
    private Integer sortNo;
    private LocalDateTime createdAt;
}
