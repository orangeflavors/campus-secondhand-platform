package com.campus.trade.controller;

import com.campus.trade.common.ApiResponse;
import com.campus.trade.common.PageResult;
import com.campus.trade.dto.AdminDtos;
import com.campus.trade.security.SecurityUtils;
import com.campus.trade.service.WantedService;
import com.campus.trade.vo.AdminWantedVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/wants")
@RequiredArgsConstructor
public class AdminWantedController {

    private final WantedService wantedService;

    @GetMapping
    public ApiResponse<PageResult<AdminWantedVO>> list(@RequestParam(required = false) String status,
                                                       @RequestParam(required = false) String keyword,
                                                       @RequestParam(required = false) Integer page,
                                                       @RequestParam(required = false) Integer size) {
        SecurityUtils.requireAdmin();
        return ApiResponse.ok(wantedService.adminSearch(status, keyword, page, size));
    }

    @PostMapping("/{id}/approve")
    public ApiResponse<AdminWantedVO> approve(@PathVariable Long id) {
        SecurityUtils.requireAdmin();
        return ApiResponse.ok(wantedService.approve(id, SecurityUtils.currentId()));
    }

    @PostMapping("/{id}/reject")
    public ApiResponse<AdminWantedVO> reject(@PathVariable Long id,
                                              @Valid @RequestBody AdminDtos.RejectItemRequest request) {
        SecurityUtils.requireAdmin();
        return ApiResponse.ok(wantedService.reject(id, request.reason(), SecurityUtils.currentId()));
    }

    @PostMapping("/{id}/takedown")
    public ApiResponse<AdminWantedVO> takedown(@PathVariable Long id,
                                                @Valid @RequestBody AdminDtos.TakedownRequest request) {
        SecurityUtils.requireAdmin();
        return ApiResponse.ok(wantedService.takedown(id, request.reason(), request.ruleBasis(),
                SecurityUtils.currentId(), null));
    }
}
