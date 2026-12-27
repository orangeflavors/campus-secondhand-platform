package com.campus.trade.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * 求购需求与卖家提出订单的请求体。
 */
public final class WantedDtos {

    private WantedDtos() {
    }

    public record WantedSaveRequest(
            @NotBlank(message = "请填写求购标题")
            @Size(min = 2, max = 100, message = "标题长度需为 2-100 个字符")
            String title,

            @NotNull(message = "请选择求购分类")
            Long categoryId,

            @NotBlank(message = "请选择可接受成色")
            String acceptableCondition,

            @NotNull(message = "请填写预算上限")
            @DecimalMin(value = "0.00", message = "预算不能为负数")
            @DecimalMax(value = "99999999.99", message = "预算超出允许范围")
            BigDecimal budgetMax,

            @NotBlank(message = "请选择期望交付区域")
            @Size(max = 50, message = "交付区域过长")
            String handoverArea,

            @NotBlank(message = "请填写求购说明")
            @Size(min = 10, max = 2000, message = "求购说明需为 10-2000 个字符")
            String description,

            @Size(max = 6, message = "最多上传 6 张图片")
            List<String> images
    ) {
    }

    public record CreateOfferRequest(
            @NotNull(message = "请填写报价")
            @DecimalMin(value = "0.00", message = "报价不能为负数")
            @DecimalMax(value = "99999999.99", message = "报价超出允许范围")
            BigDecimal offerPrice,

            @NotBlank(message = "请选择你提供的成色")
            String offerCondition,

            @NotBlank(message = "请说明你能提供的物品")
            @Size(max = 1000, message = "供给说明不能超过 1000 个字符")
            String offerDescription,

            @Size(max = 6, message = "最多上传 6 张图片")
            List<String> offerImages,

            @Size(max = 255, message = "备注不能超过 255 个字符")
            String remark
    ) {
    }
}
