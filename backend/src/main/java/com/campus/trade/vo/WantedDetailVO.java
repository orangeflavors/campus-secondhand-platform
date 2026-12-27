package com.campus.trade.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/**
 * 求购需求详情：包含参考图片、求购人资料与当前用户能否提出订单。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class WantedDetailVO extends WantedCardVO {
    private String description;
    private List<String> images;
    private Boolean isOwner;
    private Boolean canOffer;
    private String cannotOfferReason;
    private String rejectReason;
    private PublicProfileVO buyer;
    private String riskNotice;
    private Long activeOrderId;
    private Long proposalCount;
    private Long myPendingOrderId;
}
