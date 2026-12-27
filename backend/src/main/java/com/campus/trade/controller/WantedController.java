package com.campus.trade.controller;

import com.campus.trade.common.ApiResponse;
import com.campus.trade.common.PageResult;
import com.campus.trade.common.TradeConst;
import com.campus.trade.dto.WantedDtos;
import com.campus.trade.security.SecurityUtils;
import com.campus.trade.security.UserPrincipal;
import com.campus.trade.service.OrderService;
import com.campus.trade.service.WantedService;
import com.campus.trade.vo.OrderVO;
import com.campus.trade.vo.WantedCardVO;
import com.campus.trade.vo.WantedDetailVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class WantedController {

    private final WantedService wantedService;
    private final OrderService orderService;

    @GetMapping("/wants")
    public ApiResponse<PageResult<WantedCardVO>> search(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) BigDecimal minBudget,
            @RequestParam(required = false) BigDecimal maxBudget,
            @RequestParam(required = false) String condition,
            @RequestParam(required = false) String area,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        SecurityUtils.requireVerified();
        return ApiResponse.ok(wantedService.search(keyword, categoryId, minBudget, maxBudget,
                condition, area, sort, page, size));
    }

    @GetMapping("/wants/{id}")
    public ApiResponse<WantedDetailVO> detail(@PathVariable Long id) {
        UserPrincipal principal = SecurityUtils.requireVerified();
        boolean admin = TradeConst.ROLE_ADMIN.equals(principal.role());
        return ApiResponse.ok(wantedService.detail(id, principal.id(), admin));
    }

    @PostMapping("/wants")
    public ApiResponse<WantedDetailVO> create(@Valid @RequestBody WantedDtos.WantedSaveRequest request) {
        UserPrincipal principal = SecurityUtils.requireTradeable();
        return ApiResponse.ok(wantedService.create(principal.id(), request));
    }

    @PutMapping("/wants/{id}")
    public ApiResponse<WantedDetailVO> update(@PathVariable Long id,
                                              @Valid @RequestBody WantedDtos.WantedSaveRequest request) {
        UserPrincipal principal = SecurityUtils.requireTradeable();
        return ApiResponse.ok(wantedService.update(id, principal.id(), request));
    }

    @DeleteMapping("/wants/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        UserPrincipal principal = SecurityUtils.requireVerified();
        SecurityUtils.requireNotBanned();
        wantedService.delete(id, principal.id());
        return ApiResponse.ok();
    }

    @PostMapping("/wants/{id}/submit")
    public ApiResponse<WantedDetailVO> submit(@PathVariable Long id) {
        UserPrincipal principal = SecurityUtils.requireTradeable();
        return ApiResponse.ok(wantedService.submit(id, principal.id()));
    }

    @PostMapping("/wants/{id}/off-shelf")
    public ApiResponse<WantedDetailVO> offShelf(@PathVariable Long id) {
        UserPrincipal principal = SecurityUtils.requireVerified();
        SecurityUtils.requireNotBanned();
        return ApiResponse.ok(wantedService.offShelf(id, principal.id()));
    }

    @PostMapping("/wants/{id}/orders")
    public ApiResponse<OrderVO> createOffer(@PathVariable Long id,
                                            @Valid @RequestBody WantedDtos.CreateOfferRequest request) {
        UserPrincipal principal = SecurityUtils.requireTradeable();
        return ApiResponse.ok(orderService.createOffer(id, principal.id(), request));
    }

    @GetMapping("/me/wants")
    public ApiResponse<PageResult<WantedCardVO>> myWants(@RequestParam(required = false) String status,
                                                         @RequestParam(required = false) Integer page,
                                                         @RequestParam(required = false) Integer size) {
        SecurityUtils.requireVerified();
        return ApiResponse.ok(wantedService.myWants(SecurityUtils.currentId(), status, page, size));
    }
}
