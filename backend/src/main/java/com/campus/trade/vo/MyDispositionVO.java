package com.campus.trade.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 被处置方可见的处置与申诉记录。
 *
 * <p>只暴露处置结论、规则依据、申诉与复核结果，不包含举报人身份、举报说明和对象快照。</p>
 */
@Data
public class MyDispositionVO {
    /** 举报 ID，也是提交申诉时使用的路径参数。 */
    private Long id;
    private String reportNo;
    private String targetType;
    private String targetTypeText;
    private String targetSummary;
    private String category;
    private String categoryText;
    private String status;
    private String statusText;
    private String handlingResult;
    private String ruleBasis;
    private String actionSummary;
    private LocalDateTime handledAt;
    private Boolean appealEligible;
    private String appealReason;
    private LocalDateTime appealAt;
    private String appealOutcome;
    private String appealOutcomeText;
    private String appealReviewReason;
    private LocalDateTime appealResolvedAt;
}
