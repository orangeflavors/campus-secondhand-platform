package com.campus.trade.service;

import com.campus.trade.common.BizException;
import com.campus.trade.common.PageResult;
import com.campus.trade.common.PageUtils;
import com.campus.trade.common.TextUtils;
import com.campus.trade.common.TradeConst;
import com.campus.trade.dto.WantedDtos;
import com.campus.trade.entity.Category;
import com.campus.trade.entity.TradeOrder;
import com.campus.trade.entity.User;
import com.campus.trade.entity.WantedImage;
import com.campus.trade.entity.WantedPost;
import com.campus.trade.mapper.CategoryMapper;
import com.campus.trade.mapper.ConversationMapper;
import com.campus.trade.mapper.OrderMapper;
import com.campus.trade.mapper.UserMapper;
import com.campus.trade.mapper.WantedImageMapper;
import com.campus.trade.mapper.WantedMapper;
import com.campus.trade.vo.AdminWantedVO;
import com.campus.trade.vo.WantedCardVO;
import com.campus.trade.vo.WantedDetailVO;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 求购需求发布、审核、搜索、下架与治理。求购需求不是商品，也不产生商品记录。
 */
@Service
@RequiredArgsConstructor
public class WantedService {

    private static final String RISK_NOTICE =
            "平台不代管资金。请在校内公共区域当面验货、当面付款并完成实物交付，不要向陌生人提前转账。";
    private static final Set<String> SORTS = Set.of("latest", "budget_asc", "budget_desc");
    private static final Set<String> EDITABLE = Set.of(
            TradeConst.WANT_DRAFT, TradeConst.WANT_REJECTED, TradeConst.WANT_OFF_SHELF);

    private final WantedMapper wantedMapper;
    private final WantedImageMapper wantedImageMapper;
    private final CategoryMapper categoryMapper;
    private final ConversationMapper conversationMapper;
    private final OrderMapper orderMapper;
    private final UserMapper userMapper;
    private final UserService userService;
    private final OrderService orderService;
    private final NotificationService notificationService;
    private final AuditService auditService;

    @Value("${app.want.max-pending:10}")
    private int maxPendingPerWant;

    /* ------------------------------ 搜索与详情 ------------------------------ */

    public PageResult<WantedCardVO> search(String keyword, Long categoryId, BigDecimal minBudget, BigDecimal maxBudget,
                                           String condition, String area, String sort, Integer page, Integer size) {
        String normalizedKeyword = TextUtils.isBlank(keyword) ? null : TextUtils.escapeLike(keyword.trim());
        String normalizedSort = TextUtils.isBlank(sort) ? "latest" : sort;
        if (!SORTS.contains(normalizedSort)) {
            throw BizException.badRequest("排序方式不合法");
        }
        if (!TextUtils.isBlank(condition) && !TradeConst.ITEM_CONDITIONS.contains(condition)) {
            throw BizException.badRequest("成色筛选值不合法");
        }
        if (minBudget != null && minBudget.signum() < 0 || maxBudget != null && maxBudget.signum() < 0) {
            throw BizException.badRequest("预算区间不能为负数");
        }
        if (minBudget != null && maxBudget != null && minBudget.compareTo(maxBudget) > 0) {
            throw BizException.badRequest("最低预算不能高于最高预算");
        }
        int p = PageUtils.page(page);
        int s = PageUtils.size(size, 12);
        String normalizedCondition = TextUtils.isBlank(condition) ? null : condition;
        String normalizedArea = TextUtils.isBlank(area) ? null : area.trim();
        List<WantedCardVO> records = wantedMapper.search(normalizedKeyword, categoryId, minBudget, maxBudget,
                normalizedCondition, normalizedArea, normalizedSort, PageUtils.offset(p, s), s);
        records.forEach(this::fillTexts);
        long total = wantedMapper.countSearch(normalizedKeyword, categoryId, minBudget, maxBudget,
                normalizedCondition, normalizedArea);
        return PageResult.of(records, total, p, s);
    }

    public WantedDetailVO detail(Long wantedId, Long viewerId, boolean admin) {
        WantedPost wanted = requireWanted(wantedId);
        boolean owner = wanted.getBuyerId().equals(viewerId);
        if (!TradeConst.WANT_PUBLIC_STATUSES.contains(wanted.getStatus()) && !owner && !admin) {
            throw BizException.notFound("求购需求不存在或尚未公开");
        }
        return buildDetail(wanted, viewerId, admin);
    }

    public WantedDetailVO buildDetail(WantedPost wanted, Long viewerId, boolean admin) {
        WantedCardVO card = wantedMapper.findCardById(wanted.getId());
        if (card == null) {
            throw BizException.notFound("求购需求不存在");
        }
        WantedDetailVO vo = new WantedDetailVO();
        BeanUtils.copyProperties(card, vo);
        vo.setConditionText(TradeConst.conditionText(wanted.getAcceptableCondition()));
        vo.setStatusText(TradeConst.wantStatusText(wanted.getStatus()));
        vo.setDescription(wanted.getDescription());
        vo.setImages(wantedImageMapper.findByWantedId(wanted.getId()).stream().map(WantedImage::getUrl).toList());
        vo.setBuyer(userService.publicProfile(wanted.getBuyerId(), viewerId));

        boolean owner = viewerId != null && wanted.getBuyerId().equals(viewerId);
        vo.setIsOwner(owner);
        vo.setProposalCount(orderMapper.countPendingByDemand(wanted.getId()));
        if (viewerId != null) {
            TradeOrder mine = orderMapper.findPendingByDemandAndSeller(wanted.getId(), viewerId);
            vo.setMyPendingOrderId(mine == null ? null : mine.getId());
        }
        if (owner || admin) {
            vo.setRejectReason(wanted.getRejectReason());
            TradeOrder active = orderMapper.findActiveByDemand(wanted.getId());
            vo.setActiveOrderId(active == null ? null : active.getId());
        }
        String reason = evaluateOfferability(wanted, viewerId, owner);
        vo.setCanOffer(reason == null);
        vo.setCannotOfferReason(reason);
        vo.setRiskNotice(RISK_NOTICE);
        return vo;
    }

    private String evaluateOfferability(WantedPost wanted, Long viewerId, boolean owner) {
        if (!TradeConst.WANT_OPEN.equals(wanted.getStatus())) {
            return "求购需求当前不在求购中（" + TradeConst.wantStatusText(wanted.getStatus()) + "）";
        }
        if (viewerId == null) {
            return "请先登录";
        }
        if (owner) {
            return "不能向自己的求购需求提出订单";
        }
        User viewer = userMapper.findById(viewerId);
        if (viewer == null) {
            return "登录状态异常，请重新登录";
        }
        if (TradeConst.ACCOUNT_BANNED.equals(viewer.getAccountStatus())) {
            return "账户已被封禁，无法提出订单";
        }
        if (TradeConst.ACCOUNT_LIMITED.equals(viewer.getAccountStatus())) {
            return "账户处于限权状态，暂时无法提出订单";
        }
        if (!TradeConst.AUTH_VERIFIED.equals(viewer.getAuthStatus())) {
            return "请先完成校园身份认证";
        }
        if (orderMapper.findPendingByDemandAndSeller(wanted.getId(), viewerId) != null) {
            return "你已向该求购需求提出过订单，请等待买家处理";
        }
        if (orderMapper.countPendingByDemand(wanted.getId()) >= maxPendingPerWant) {
            return "该求购需求收到的订单已达上限（" + maxPendingPerWant + " 条），请稍后再试";
        }
        return null;
    }

    /* ------------------------------ 求购人操作 ------------------------------ */

    @Transactional
    public WantedDetailVO create(Long buyerId, WantedDtos.WantedSaveRequest request) {
        validateCondition(request.acceptableCondition());
        requireCategory(request.categoryId());
        WantedPost wanted = new WantedPost();
        wanted.setBuyerId(buyerId);
        wanted.setTitle(request.title().trim());
        wanted.setCategoryId(request.categoryId());
        wanted.setAcceptableCondition(request.acceptableCondition());
        wanted.setDescription(request.description().trim());
        wanted.setBudgetMax(request.budgetMax());
        wanted.setHandoverArea(request.handoverArea().trim());
        wanted.setStatus(TradeConst.WANT_DRAFT);
        wantedMapper.insert(wanted);
        saveImages(wanted.getId(), request.images());
        auditService.log("WANT_CREATE", "WANT", wanted.getId(), "买家创建求购需求草稿", null, wanted.getTitle());
        return buildDetail(wantedMapper.findById(wanted.getId()), buyerId, false);
    }

    @Transactional
    public WantedDetailVO update(Long wantedId, Long buyerId, WantedDtos.WantedSaveRequest request) {
        WantedPost wanted = requireOwnedWantedForUpdate(wantedId, buyerId);
        if (!EDITABLE.contains(wanted.getStatus())) {
            throw BizException.conflict("当前求购状态不允许编辑；求购中的需求请先下架再修改");
        }
        validateCondition(request.acceptableCondition());
        requireCategory(request.categoryId());
        String nextStatus = TradeConst.WANT_REJECTED.equals(wanted.getStatus())
                ? TradeConst.WANT_DRAFT : wanted.getStatus();
        wanted.setTitle(request.title().trim());
        wanted.setCategoryId(request.categoryId());
        wanted.setAcceptableCondition(request.acceptableCondition());
        wanted.setDescription(request.description().trim());
        wanted.setBudgetMax(request.budgetMax());
        wanted.setHandoverArea(request.handoverArea().trim());
        wanted.setStatus(nextStatus);
        wanted.setRejectReason(null);
        wanted.setListedAt(null);
        wantedMapper.update(wanted);
        saveImages(wanted.getId(), request.images());
        auditService.log("WANT_UPDATE", "WANT", wanted.getId(), "买家编辑求购需求", null, nextStatus);
        return buildDetail(wantedMapper.findById(wanted.getId()), buyerId, false);
    }

    @Transactional
    public void delete(Long wantedId, Long buyerId) {
        WantedPost wanted = requireOwnedWantedForUpdate(wantedId, buyerId);
        if (!EDITABLE.contains(wanted.getStatus())) {
            throw BizException.conflict("只有草稿、审核驳回或已下架的求购需求可以删除");
        }
        if (orderMapper.countByDemand(wantedId) > 0) {
            throw BizException.conflict("该求购需求已产生过订单记录，不能删除");
        }
        if (conversationMapper.countByDemand(wantedId) > 0) {
            throw BizException.conflict("该求购需求已有咨询记录，不能删除，可下架保留");
        }
        wantedImageMapper.deleteByWantedId(wantedId);
        wantedMapper.deleteById(wantedId);
        auditService.log("WANT_DELETE", "WANT", wantedId, "买家删除求购需求", wanted.getTitle(), null);
    }

    @Transactional
    public WantedDetailVO submit(Long wantedId, Long buyerId) {
        WantedPost wanted = requireOwnedWantedForUpdate(wantedId, buyerId);
        if (!Set.of(TradeConst.WANT_DRAFT, TradeConst.WANT_REJECTED, TradeConst.WANT_OFF_SHELF)
                .contains(wanted.getStatus())) {
            throw BizException.conflict("当前求购状态不允许提交审核");
        }
        if (orderMapper.findActiveByDemand(wantedId) != null) {
            throw BizException.conflict("该求购需求存在未终结的订单，暂不能提交审核");
        }
        validateComplete(wanted);
        wantedMapper.updateStatus(wantedId, TradeConst.WANT_PENDING, null, null, null, null);
        auditService.log("WANT_SUBMIT", "WANT", wantedId, "买家提交求购审核", wanted.getStatus(), TradeConst.WANT_PENDING);
        return buildDetail(wantedMapper.findById(wantedId), buyerId, false);
    }

    @Transactional
    public WantedDetailVO offShelf(Long wantedId, Long buyerId) {
        WantedPost wanted = wantedMapper.findByIdForUpdate(wantedId);
        if (wanted == null) {
            throw BizException.notFound("求购需求不存在");
        }
        if (!wanted.getBuyerId().equals(buyerId)) {
            throw BizException.forbidden("只能操作自己发布的求购需求");
        }
        if (!TradeConst.WANT_OPEN.equals(wanted.getStatus())) {
            throw BizException.conflict("只有求购中的需求可以主动下架");
        }
        if (orderMapper.findActiveByDemand(wantedId) != null) {
            throw BizException.conflict("该求购需求存在已接受且未终结的订单，不能直接下架");
        }
        wantedMapper.updateStatus(wantedId, TradeConst.WANT_OFF_SHELF, null,
                wanted.getAuditBy(), wanted.getAuditAt(), null);
        orderService.cancelPendingOffersForDemand(wanted, buyerId, TradeConst.CANCEL_DEMAND_CLOSED,
                "求购人主动下架求购需求", "已由求购人下架");
        auditService.log("WANT_OFF_SHELF", "WANT", wantedId, "买家主动下架求购需求",
                TradeConst.WANT_OPEN, TradeConst.WANT_OFF_SHELF);
        return buildDetail(wantedMapper.findById(wantedId), buyerId, false);
    }

    /* ------------------------------ 管理端审核 ------------------------------ */

    @Transactional
    public AdminWantedVO approve(Long wantedId, Long adminId) {
        WantedPost wanted = wantedMapper.findByIdForUpdate(wantedId);
        if (wanted == null) {
            throw BizException.notFound("求购需求不存在");
        }
        if (!TradeConst.WANT_PENDING.equals(wanted.getStatus())) {
            throw BizException.conflict("只有待审核的求购需求可以批准");
        }
        LocalDateTime now = LocalDateTime.now();
        wantedMapper.updateStatus(wantedId, TradeConst.WANT_OPEN, null, adminId, now, now);
        notificationService.send(wanted.getBuyerId(), TradeConst.NOTIFY_WANT, "求购需求审核通过",
                "你的求购需求《" + wanted.getTitle() + "》已通过审核并公开展示，卖家现在可以向你提出订单。",
                "WANT", wantedId);
        auditService.log("WANT_APPROVE", "WANT", wantedId, "管理员审核通过求购需求",
                TradeConst.WANT_PENDING, TradeConst.WANT_OPEN);
        return adminWanted(wantedId);
    }

    @Transactional
    public AdminWantedVO reject(Long wantedId, String reason, Long adminId) {
        WantedPost wanted = wantedMapper.findByIdForUpdate(wantedId);
        if (wanted == null) {
            throw BizException.notFound("求购需求不存在");
        }
        if (!TradeConst.WANT_PENDING.equals(wanted.getStatus())) {
            throw BizException.conflict("只有待审核的求购需求可以驳回");
        }
        if (TextUtils.isBlank(reason)) {
            throw BizException.badRequest("驳回必须填写原因");
        }
        wantedMapper.updateStatus(wantedId, TradeConst.WANT_REJECTED, reason.trim(), adminId,
                LocalDateTime.now(), null);
        notificationService.send(wanted.getBuyerId(), TradeConst.NOTIFY_WANT, "求购需求审核被驳回",
                "你的求购需求《" + wanted.getTitle() + "》未通过审核，原因：" + reason.trim() + "。修改后可重新提交。",
                "WANT", wantedId);
        auditService.log("WANT_REJECT", "WANT", wantedId, reason.trim(),
                TradeConst.WANT_PENDING, TradeConst.WANT_REJECTED);
        return adminWanted(wantedId);
    }

    @Transactional
    public AdminWantedVO takedown(Long wantedId, String reason, String ruleBasis, Long adminId, Long relatedReportId) {
        WantedPost wanted = wantedMapper.findByIdForUpdate(wantedId);
        if (wanted == null) {
            throw BizException.notFound("求购需求不存在");
        }
        if (TradeConst.WANT_VIOLATED.equals(wanted.getStatus())) {
            throw BizException.conflict("该求购需求已被违规下架");
        }
        String before = wanted.getStatus();
        String safeReason = TextUtils.trimTo(reason == null || reason.isBlank() ? "违反平台规则" : reason.trim(), 500);
        wantedMapper.updateStatus(wantedId, TradeConst.WANT_VIOLATED, safeReason, adminId,
                LocalDateTime.now(), wanted.getListedAt());
        orderService.onDemandTakedown(wanted, safeReason, adminId);
        notificationService.send(wanted.getBuyerId(), TradeConst.NOTIFY_WANT, "求购需求被违规下架",
                "你的求购需求《" + wanted.getTitle() + "》因违规被管理员下架。理由：" + safeReason
                        + (relatedReportId == null ? "" : " 可在「我的申诉」中查看并申诉。"),
                relatedReportId == null ? "WANT" : TradeConst.RELATED_APPEAL,
                relatedReportId == null ? wantedId : relatedReportId);
        auditService.log("WANT_TAKEDOWN", "WANT", wantedId,
                TextUtils.trimTo(safeReason + (TextUtils.isBlank(ruleBasis) ? "" : "（依据：" + ruleBasis.trim() + "）"), 500),
                before, TradeConst.WANT_VIOLATED);
        return adminWanted(wantedId);
    }

    /* ------------------------------ 列表 ------------------------------ */

    public PageResult<WantedCardVO> myWants(Long buyerId, String status, Integer page, Integer size) {
        int p = PageUtils.page(page);
        int s = PageUtils.size(size, 10);
        String normalizedStatus = TextUtils.isBlank(status) ? null : status;
        List<WantedCardVO> records = wantedMapper.findByBuyer(buyerId, normalizedStatus,
                PageUtils.offset(p, s), s);
        records.forEach(this::fillTexts);
        return PageResult.of(records, wantedMapper.countByBuyer(buyerId, normalizedStatus), p, s);
    }

    public PageResult<AdminWantedVO> adminSearch(String status, String keyword, Integer page, Integer size) {
        int p = PageUtils.page(page);
        int s = PageUtils.size(size, 10);
        String normalizedKeyword = TextUtils.isBlank(keyword) ? null : TextUtils.escapeLike(keyword.trim());
        String normalizedStatus = TextUtils.isBlank(status) ? null : status;
        List<AdminWantedVO> records = wantedMapper.adminSearch(normalizedStatus, normalizedKeyword,
                PageUtils.offset(p, s), s);
        records.forEach(this::fillAdmin);
        return PageResult.of(records, wantedMapper.adminCount(normalizedStatus, normalizedKeyword), p, s);
    }

    /* ------------------------------ 内部方法 ------------------------------ */

    public WantedPost requireWanted(Long wantedId) {
        WantedPost wanted = wantedMapper.findById(wantedId);
        if (wanted == null) {
            throw BizException.notFound("求购需求不存在");
        }
        return wanted;
    }

    private WantedPost requireOwnedWanted(Long wantedId, Long buyerId) {
        WantedPost wanted = requireWanted(wantedId);
        if (!wanted.getBuyerId().equals(buyerId)) {
            throw BizException.forbidden("只能操作自己发布的求购需求");
        }
        return wanted;
    }

    private WantedPost requireOwnedWantedForUpdate(Long wantedId, Long buyerId) {
        WantedPost wanted = wantedMapper.findByIdForUpdate(wantedId);
        if (wanted == null) {
            throw BizException.notFound("求购需求不存在");
        }
        if (!wanted.getBuyerId().equals(buyerId)) {
            throw BizException.forbidden("只能操作自己发布的求购需求");
        }
        return wanted;
    }

    private AdminWantedVO adminWanted(Long wantedId) {
        AdminWantedVO vo = wantedMapper.findAdminById(wantedId);
        if (vo == null) {
            throw BizException.notFound("求购需求不存在");
        }
        fillAdmin(vo);
        return vo;
    }

    private void validateCondition(String condition) {
        if (!TradeConst.ITEM_CONDITIONS.contains(condition)) {
            throw BizException.badRequest("成色取值不合法");
        }
    }

    private void requireCategory(Long categoryId) {
        Category category = categoryMapper.findById(categoryId);
        if (category == null) {
            throw BizException.badRequest("所选求购分类不存在");
        }
    }

    private void validateComplete(WantedPost wanted) {
        if (TextUtils.isBlank(wanted.getTitle()) || wanted.getTitle().length() < 2) {
            throw BizException.badRequest("请填写 2-100 个字符的求购标题");
        }
        if (wanted.getCategoryId() == null) {
            throw BizException.badRequest("请选择求购分类");
        }
        if (TextUtils.isBlank(wanted.getAcceptableCondition())) {
            throw BizException.badRequest("请选择可接受成色");
        }
        if (TextUtils.isBlank(wanted.getDescription()) || wanted.getDescription().length() < 10) {
            throw BizException.badRequest("求购说明至少 10 个字符");
        }
        if (wanted.getBudgetMax() == null || wanted.getBudgetMax().signum() < 0) {
            throw BizException.badRequest("请填写有效的预算上限");
        }
        if (TextUtils.isBlank(wanted.getHandoverArea())) {
            throw BizException.badRequest("请选择期望交付区域");
        }
    }

    private void saveImages(Long wantedId, List<String> urls) {
        wantedImageMapper.deleteByWantedId(wantedId);
        if (urls == null || urls.isEmpty()) {
            return;
        }
        List<String> cleaned = new ArrayList<>();
        for (String url : urls) {
            if (!TextUtils.isBlank(url) && !cleaned.contains(url.trim())) {
                cleaned.add(url.trim());
            }
        }
        if (cleaned.size() > 6) {
            cleaned = cleaned.subList(0, 6);
        }
        if (cleaned.isEmpty()) {
            return;
        }
        List<WantedImage> images = new ArrayList<>();
        for (int i = 0; i < cleaned.size(); i++) {
            WantedImage image = new WantedImage();
            image.setWantedId(wantedId);
            image.setUrl(cleaned.get(i));
            image.setSortNo(i);
            images.add(image);
        }
        wantedImageMapper.insertBatch(images);
    }

    private void fillTexts(WantedCardVO vo) {
        vo.setConditionText(TradeConst.conditionText(vo.getAcceptableCondition()));
        vo.setStatusText(TradeConst.wantStatusText(vo.getStatus()));
    }

    private void fillAdmin(AdminWantedVO vo) {
        vo.setConditionText(TradeConst.conditionText(vo.getAcceptableCondition()));
        vo.setStatusText(TradeConst.wantStatusText(vo.getStatus()));
        vo.setImages(wantedImageMapper.findByWantedId(vo.getId()).stream().map(WantedImage::getUrl).toList());
    }
}
