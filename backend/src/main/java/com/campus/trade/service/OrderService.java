package com.campus.trade.service;

import com.campus.trade.common.BizException;
import com.campus.trade.common.TextUtils;
import com.campus.trade.common.TradeConst;
import com.campus.trade.dto.OrderDtos;
import com.campus.trade.dto.WantedDtos;
import com.campus.trade.entity.OfferImage;
import com.campus.trade.entity.HandoverLog;
import com.campus.trade.entity.HandoverRecord;
import com.campus.trade.entity.Item;
import com.campus.trade.entity.ItemImage;
import com.campus.trade.entity.Review;
import com.campus.trade.entity.TradeOrder;
import com.campus.trade.entity.User;
import com.campus.trade.entity.WantedImage;
import com.campus.trade.entity.WantedPost;
import com.campus.trade.mapper.HandoverMapper;
import com.campus.trade.mapper.ItemImageMapper;
import com.campus.trade.mapper.ItemMapper;
import com.campus.trade.mapper.OfferImageMapper;
import com.campus.trade.mapper.OrderMapper;
import com.campus.trade.mapper.ReviewMapper;
import com.campus.trade.mapper.UserMapper;
import com.campus.trade.mapper.WantedImageMapper;
import com.campus.trade.mapper.WantedMapper;
import com.campus.trade.vo.HandoverLogVO;
import com.campus.trade.vo.OrderVO;
import com.campus.trade.vo.ReviewVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 待确认请求、订单与线下交付（FR-017 ~ FR-025 / ST-O01 ~ ST-O12）。
 * 关键一致性：同一商品最多 1 条已接受且未终结的订单；接受请求与锁定商品在同一事务内完成。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderMapper orderMapper;
    private final ItemMapper itemMapper;
    private final ItemImageMapper itemImageMapper;
    private final WantedMapper wantedMapper;
    private final WantedImageMapper wantedImageMapper;
    private final OfferImageMapper offerImageMapper;
    private final HandoverMapper handoverMapper;
    private final ReviewMapper reviewMapper;
    private final UserMapper userMapper;
    private final NotificationService notificationService;
    private final AuditService auditService;

    @Value("${app.order.timeout-hours:24}")
    private int timeoutHours;

    @Value("${app.order.max-pending-per-item:10}")
    private int maxPendingPerItem;

    @Value("${app.want.max-pending:10}")
    private int maxPendingPerWant;

    @Value("${app.review.window-days:7}")
    private int reviewWindowDays;

    /* ------------------------------ 创建待确认请求 ------------------------------ */

    @Transactional
    public OrderVO create(Long buyerId, Long itemId, String remark) {
        // 锁定商品行，串行化同一商品的并发请求计数（BR-19）
        Item item = itemMapper.findByIdForUpdate(itemId);
        if (item == null) {
            throw BizException.notFound("商品不存在");
        }
        if (!TradeConst.ITEM_ON_SALE.equals(item.getStatus())) {
            throw BizException.conflict("商品当前不在售，无法创建待确认请求");
        }
        if (item.getSellerId().equals(buyerId)) {
            throw BizException.conflict("不能购买自己发布的商品");
        }
        User buyer = userMapper.findById(buyerId);
        if (buyer == null) {
            throw BizException.unauthorized("登录状态异常，请重新登录");
        }
        if (TradeConst.ACCOUNT_BANNED.equals(buyer.getAccountStatus())) {
            throw BizException.forbidden("账户已被封禁，无法创建待确认请求");
        }
        if (TradeConst.ACCOUNT_LIMITED.equals(buyer.getAccountStatus())) {
            throw BizException.forbidden("账户处于限权状态，暂时无法创建订单");
        }
        if (!TradeConst.AUTH_VERIFIED.equals(buyer.getAuthStatus())) {
            throw BizException.forbidden("请先完成校园身份认证");
        }
        if (orderMapper.findPendingByItemAndBuyer(itemId, buyerId) != null) {
            throw BizException.conflict("你已提交过该商品的待确认请求，请等待卖家处理");
        }
        long pending = orderMapper.countPendingByItem(itemId);
        if (pending >= maxPendingPerItem) {
            throw BizException.conflict("该商品的待确认请求已达上限（" + maxPendingPerItem + " 条），请稍后再试");
        }

        LocalDateTime now = LocalDateTime.now();
        TradeOrder order = new TradeOrder();
        order.setOrderNo(TextUtils.generateNo("O"));
        order.setSourceType(TradeConst.ORDER_SOURCE_ITEM);
        order.setItemId(itemId);
        order.setBuyerId(buyerId);
        order.setSellerId(item.getSellerId());
        order.setStatus(TradeConst.ORDER_PENDING_SELLER);
        order.setRequestRemark(TextUtils.trimTo(remark, 255));
        order.setExpireAt(now.plusHours(timeoutHours));
        orderMapper.insert(order);

        notificationService.send(item.getSellerId(), TradeConst.NOTIFY_ORDER, "收到新的待确认请求",
                buyer.getNickname() + " 对你的商品《" + item.getTitle() + "》提交了待确认请求，请及时处理（"
                        + timeoutHours + " 小时内未处理将自动取消）。", "ORDER", order.getId());
        auditService.log("ORDER_CREATE", "ORDER", order.getId(), "买家创建待确认请求", null, order.getOrderNo());
        return detailInternal(order, buyerId);
    }

    /* ------------------------------ 卖家向求购需求提出订单 ------------------------------ */

    @Transactional
    public OrderVO createOffer(Long demandId, Long sellerId, WantedDtos.CreateOfferRequest request) {
        // 需求是并发控制根：同一需求下的报价创建、接受、下架和超时取消都先锁需求行。
        WantedPost demand = wantedMapper.findByIdForUpdate(demandId);
        if (demand == null) {
            throw BizException.notFound("求购需求不存在");
        }
        if (!TradeConst.WANT_OPEN.equals(demand.getStatus())) {
            throw BizException.conflict("该求购需求当前不在求购中，无法提出订单");
        }
        if (demand.getBuyerId().equals(sellerId)) {
            throw BizException.conflict("不能向自己的求购需求提出订单");
        }
        requireTradeableUser(sellerId, "提出订单");
        if (!TradeConst.ITEM_CONDITIONS.contains(request.offerCondition())) {
            throw BizException.badRequest("提供成色取值不合法");
        }
        if (orderMapper.findPendingByDemandAndSeller(demandId, sellerId) != null) {
            throw BizException.conflict("你已向该求购需求提出过订单，请等待买家处理");
        }
        long pending = orderMapper.countPendingByDemand(demandId);
        if (pending >= maxPendingPerWant) {
            throw BizException.conflict("该求购需求收到的订单已达上限（" + maxPendingPerWant + " 条），请稍后再试");
        }

        LocalDateTime now = LocalDateTime.now();
        TradeOrder order = new TradeOrder();
        order.setOrderNo(TextUtils.generateNo("O"));
        order.setSourceType(TradeConst.ORDER_SOURCE_DEMAND);
        order.setDemandId(demandId);
        order.setSourceTitle(demand.getTitle());
        order.setBuyerId(demand.getBuyerId());
        order.setSellerId(sellerId);
        order.setStatus(TradeConst.ORDER_PENDING_BUYER);
        order.setOfferPrice(request.offerPrice());
        order.setOfferCondition(request.offerCondition());
        order.setOfferDescription(request.offerDescription().trim());
        order.setRequestRemark(TextUtils.trimTo(request.remark(), 255));
        order.setExpireAt(now.plusHours(timeoutHours));
        orderMapper.insert(order);
        saveOfferImages(order.getId(), request.offerImages());

        User seller = userMapper.findById(sellerId);
        notificationService.send(demand.getBuyerId(), TradeConst.NOTIFY_ORDER, "收到新的求购订单",
                (seller == null ? "一位卖家" : seller.getNickname()) + " 对你的求购《" + demand.getTitle()
                        + "》提出了订单，请及时查看并决定是否接受（" + timeoutHours + " 小时内未处理将自动取消）。",
                "ORDER", order.getId());
        auditService.log("ORDER_CREATE_OFFER", "ORDER", order.getId(), "卖家向求购需求提出订单", null, order.getOrderNo());
        return detailInternal(order, sellerId);
    }

    private void saveOfferImages(Long orderId, List<String> urls) {
        if (urls == null || urls.isEmpty()) {
            return;
        }
        List<String> cleaned = new ArrayList<>();
        for (String url : urls) {
            if (!TextUtils.isBlank(url) && !cleaned.contains(url.trim())) {
                cleaned.add(url.trim());
            }
        }
        if (cleaned.isEmpty()) {
            return;
        }
        List<OfferImage> images = new ArrayList<>();
        int limit = Math.min(cleaned.size(), 6);
        for (int i = 0; i < limit; i++) {
            OfferImage image = new OfferImage();
            image.setOrderId(orderId);
            image.setUrl(cleaned.get(i));
            image.setSortNo(i);
            images.add(image);
        }
        offerImageMapper.insertBatch(images);
    }

    /* ------------------------------ 卖家接受 / 拒绝 ------------------------------ */

    @Transactional
    public OrderVO accept(Long orderId, Long sellerId) {
        TradeOrder snapshot = requireOrder(orderId);
        if (isDemandOrder(snapshot)) {
            return acceptDemandOffer(orderId, sellerId);
        }
        if (!snapshot.getSellerId().equals(sellerId)) {
            throw BizException.forbidden("只有卖家可以接受该请求");
        }
        if (!TradeConst.ORDER_PENDING_SELLER.equals(snapshot.getStatus())) {
            throw BizException.conflict("该请求已失效或已被处理");
        }
        // 固定加锁顺序：商品 → 订单，避免与并发接受产生死锁
        Item item = itemMapper.findByIdForUpdate(snapshot.getItemId());
        if (item == null) {
            throw BizException.conflict("商品不存在");
        }
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        if (!TradeConst.ORDER_PENDING_SELLER.equals(order.getStatus())) {
            throw BizException.conflict("该请求已失效或已被处理");
        }
        if (!TradeConst.ITEM_ON_SALE.equals(item.getStatus())) {
            throw BizException.conflict("商品已被其他请求锁定或不在售，无法接受");
        }
        if (orderMapper.findActiveByItem(item.getId()) != null) {
            throw BizException.conflict("商品已被其他请求锁定，无法接受");
        }

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expireAt = order.getExpireAt();
        if (expireAt != null && !expireAt.isAfter(now)) {
            throw BizException.conflict("该请求已超时，无法接受");
        }
        order.setStatus(TradeConst.ORDER_DELIVERING);
        order.setAcceptedAt(now);
        orderMapper.update(order);

        itemMapper.updateStatus(item.getId(), TradeConst.ITEM_LOCKED, item.getRejectReason(),
                item.getAuditBy(), item.getAuditAt(), item.getListedAt());

        HandoverRecord handover = new HandoverRecord();
        handover.setOrderId(orderId);
        handover.setUpdatedBy(sellerId);
        handoverMapper.insert(handover);

        // 用锁定读取得商品加锁前已提交的请求，避免沿用事务开始时的快照。
        for (TradeOrder other : orderMapper.findOtherPendingForUpdate(item.getId(), orderId)) {
            other.setStatus(TradeConst.ORDER_CANCELLED);
            other.setCancelType(TradeConst.CANCEL_NOT_SELECTED);
            other.setCancelReason("卖家已接受其他买家的请求，本请求未中选");
            other.setClosedAt(now);
            if (orderMapper.update(other) == 0) {
                continue;
            }
            auditService.log("ORDER_NOT_SELECTED", "ORDER", other.getId(), other.getCancelReason(),
                    TradeConst.ORDER_PENDING_SELLER, TradeConst.ORDER_CANCELLED);
            notificationService.send(other.getBuyerId(), TradeConst.NOTIFY_ORDER, "待确认请求未中选",
                    "你申请的商品《" + item.getTitle() + "》已被其他买家抢先达成交易，本次请求未中选。",
                    "ORDER", other.getId());
        }

        notificationService.send(order.getBuyerId(), TradeConst.NOTIFY_ORDER, "卖家已接受你的请求",
                "卖家已接受你对《" + item.getTitle() + "》的请求，请与卖家约定校内线下交付时间与地点。",
                "ORDER", orderId);
        auditService.log("ORDER_ACCEPT", "ORDER", orderId, "卖家接受待确认请求",
                TradeConst.ORDER_PENDING_SELLER, TradeConst.ORDER_DELIVERING);
        return detailInternal(order, sellerId);
    }

    private OrderVO acceptDemandOffer(Long orderId, Long buyerId) {
        TradeOrder snapshot = requireOrder(orderId);
        if (!snapshot.getBuyerId().equals(buyerId)) {
            throw BizException.forbidden("只有求购人可以接受该订单");
        }
        WantedPost demand = wantedMapper.findByIdForUpdate(snapshot.getDemandId());
        if (demand == null) {
            throw BizException.conflict("求购需求不存在");
        }
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        if (!TradeConst.ORDER_PENDING_BUYER.equals(order.getStatus())) {
            throw BizException.conflict("该订单已失效或已被处理");
        }
        if (!demand.getBuyerId().equals(buyerId)) {
            throw BizException.forbidden("只有求购人可以接受该订单");
        }
        requireTradeableUser(buyerId, "接受订单");
        if (!TradeConst.WANT_OPEN.equals(demand.getStatus())) {
            throw BizException.conflict("求购需求当前不在求购中，无法接受该订单");
        }
        if (orderMapper.findActiveByDemand(demand.getId()) != null) {
            throw BizException.conflict("该求购需求已有进行中的订单");
        }
        LocalDateTime now = LocalDateTime.now();
        if (order.getExpireAt() == null || !order.getExpireAt().isAfter(now)) {
            throw BizException.conflict("该订单已超时，无法接受");
        }

        order.setStatus(TradeConst.ORDER_DELIVERING);
        order.setAcceptedAt(now);
        orderMapper.update(order);
        wantedMapper.updateStatus(demand.getId(), TradeConst.WANT_IN_PROGRESS, demand.getRejectReason(),
                demand.getAuditBy(), demand.getAuditAt(), demand.getListedAt());

        HandoverRecord handover = new HandoverRecord();
        handover.setOrderId(orderId);
        handover.setUpdatedBy(buyerId);
        handoverMapper.insert(handover);

        for (TradeOrder other : orderMapper.findOtherPendingByDemandForUpdate(demand.getId(), orderId)) {
            if (!TradeConst.ORDER_PENDING_BUYER.equals(other.getStatus())) {
                continue;
            }
            other.setStatus(TradeConst.ORDER_CANCELLED);
            other.setCancelType(TradeConst.CANCEL_NOT_SELECTED);
            other.setCancelReason("求购人已接受其他卖家的订单，本订单未中选");
            other.setClosedAt(now);
            if (orderMapper.update(other) == 0) {
                continue;
            }
            auditService.log("ORDER_NOT_SELECTED", "ORDER", other.getId(), other.getCancelReason(),
                    TradeConst.ORDER_PENDING_BUYER, TradeConst.ORDER_CANCELLED);
            notificationService.send(other.getSellerId(), TradeConst.NOTIFY_ORDER, "求购订单未中选",
                    "你为求购需求《" + titleOf(other, demand) + "》提出的订单未被选中，本次求购已由其他卖家达成。",
                    "ORDER", other.getId());
        }

        String title = titleOf(order, demand);
        notificationService.send(order.getSellerId(), TradeConst.NOTIFY_ORDER, "求购人已接受你的订单",
                "求购人已接受你对《" + title + "》提出的订单，请及时与对方约定校内线下交付时间与地点。",
                "ORDER", orderId);
        auditService.log("ORDER_ACCEPT", "ORDER", orderId, "求购人接受卖家提出的订单",
                TradeConst.ORDER_PENDING_BUYER, TradeConst.ORDER_DELIVERING);
        return detailInternal(order, buyerId);
    }

    @Transactional
    public OrderVO reject(Long orderId, Long sellerId, String reason) {
        TradeOrder snapshot = requireOrder(orderId);
        if (isDemandOrder(snapshot)) {
            return rejectDemandOffer(orderId, sellerId, reason);
        }
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        if (!order.getSellerId().equals(sellerId)) {
            throw BizException.forbidden("只有卖家可以拒绝该请求");
        }
        if (!TradeConst.ORDER_PENDING_SELLER.equals(order.getStatus())) {
            throw BizException.conflict("该请求已失效或已被处理");
        }
        if (TextUtils.isBlank(reason)) {
            throw BizException.badRequest("请填写拒绝原因");
        }
        order.setStatus(TradeConst.ORDER_CANCELLED);
        order.setCancelType(TradeConst.CANCEL_SELLER_REJECT);
        order.setCancelReason(reason.trim());
        order.setCancelledBy(sellerId);
        order.setClosedAt(LocalDateTime.now());
        orderMapper.update(order);

        notificationService.send(order.getBuyerId(), TradeConst.NOTIFY_ORDER, "卖家拒绝了你的请求",
                "卖家拒绝了你对商品请求的原因：" + reason.trim() + "。你可以继续浏览其他商品。", "ORDER", orderId);
        auditService.log("ORDER_REJECT", "ORDER", orderId, reason.trim(),
                TradeConst.ORDER_PENDING_SELLER, TradeConst.ORDER_CANCELLED);
        return detailInternal(order, sellerId);
    }

    private OrderVO rejectDemandOffer(Long orderId, Long buyerId, String reason) {
        TradeOrder snapshot = requireOrder(orderId);
        if (!snapshot.getBuyerId().equals(buyerId)) {
            throw BizException.forbidden("只有求购人可以拒绝该订单");
        }
        WantedPost demand = wantedMapper.findByIdForUpdate(snapshot.getDemandId());
        if (demand == null) {
            throw BizException.conflict("求购需求不存在");
        }
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        if (!TradeConst.ORDER_PENDING_BUYER.equals(order.getStatus())) {
            throw BizException.conflict("该订单已失效或已被处理");
        }
        if (TextUtils.isBlank(reason)) {
            throw BizException.badRequest("请填写拒绝原因");
        }
        order.setStatus(TradeConst.ORDER_CANCELLED);
        order.setCancelType(TradeConst.CANCEL_BUYER_REJECT);
        order.setCancelReason(reason.trim());
        order.setCancelledBy(buyerId);
        order.setClosedAt(LocalDateTime.now());
        orderMapper.update(order);

        notificationService.send(order.getSellerId(), TradeConst.NOTIFY_ORDER, "求购人拒绝了你的订单",
                "求购人拒绝了你对《" + titleOf(order, demand) + "》提出的订单，原因：" + reason.trim()
                        + "。你可以继续浏览其他求购需求。",
                "ORDER", orderId);
        auditService.log("ORDER_REJECT", "ORDER", orderId, reason.trim(),
                TradeConst.ORDER_PENDING_BUYER, TradeConst.ORDER_CANCELLED);
        return detailInternal(order, buyerId);
    }

    /* ------------------------------ 取消 ------------------------------ */

    @Transactional
    public OrderVO cancel(Long orderId, Long userId, String reason) {
        TradeOrder snapshot = requireOrder(orderId);
        if (isDemandOrder(snapshot)) {
            return cancelDemandOffer(orderId, userId, reason);
        }
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        boolean buyer = order.getBuyerId().equals(userId);
        boolean seller = order.getSellerId().equals(userId);
        if (!buyer && !seller) {
            throw BizException.forbidden("无权操作该订单");
        }
        if (TextUtils.isBlank(reason)) {
            throw BizException.badRequest("请填写取消原因");
        }

        String status = order.getStatus();
        if (TradeConst.ORDER_PENDING_SELLER.equals(status)) {
            if (!buyer) {
                throw BizException.conflict("待确认阶段卖家请使用「拒绝」");
            }
            order.setStatus(TradeConst.ORDER_CANCELLED);
            order.setCancelType(TradeConst.CANCEL_BUYER);
            order.setCancelReason(reason.trim());
            order.setCancelledBy(userId);
            order.setClosedAt(LocalDateTime.now());
            orderMapper.update(order);
            notifyCancel(order, userId, "买家取消了待确认请求");
        } else if (TradeConst.ORDER_DELIVERING.equals(status)) {
            if (order.getBuyerConfirmedAt() != null || order.getSellerConfirmedAt() != null) {
                throw BizException.conflict("已有一方确认交付，不能普通取消，请提交争议");
            }
            order.setStatus(TradeConst.ORDER_CANCELLED);
            order.setCancelType(TradeConst.CANCEL_BUYER);
            order.setCancelReason(reason.trim());
            order.setCancelledBy(userId);
            order.setClosedAt(LocalDateTime.now());
            orderMapper.update(order);
            restoreItemOnSale(order.getItemId());
            notifyCancel(order, userId, "订单已取消，商品恢复在售");
        } else if (TradeConst.ORDER_BUYER_CONFIRMED.equals(status) || TradeConst.ORDER_SELLER_CONFIRMED.equals(status)) {
            throw BizException.conflict("已有一方确认交付，不能普通取消，请提交争议");
        } else if (TradeConst.ORDER_DISPUTE.equals(status)) {
            throw BizException.conflict("订单处于争议中，不能取消");
        } else {
            throw BizException.conflict("当前订单状态不支持取消");
        }

        auditService.log("ORDER_CANCEL", "ORDER", orderId, reason.trim(), status, order.getStatus());
        return detailInternal(order, userId);
    }

    private OrderVO cancelDemandOffer(Long orderId, Long userId, String reason) {
        TradeOrder snapshot = requireOrder(orderId);
        if (!snapshot.getBuyerId().equals(userId) && !snapshot.getSellerId().equals(userId)) {
            throw BizException.forbidden("无权操作该订单");
        }
        WantedPost demand = wantedMapper.findByIdForUpdate(snapshot.getDemandId());
        if (demand == null) {
            throw BizException.conflict("求购需求不存在");
        }
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        boolean buyer = order.getBuyerId().equals(userId);
        boolean seller = order.getSellerId().equals(userId);
        if (!buyer && !seller) {
            throw BizException.forbidden("无权操作该订单");
        }
        if (TextUtils.isBlank(reason)) {
            throw BizException.badRequest("请填写取消原因");
        }

        String status = order.getStatus();
        LocalDateTime now = LocalDateTime.now();
        if (TradeConst.ORDER_PENDING_BUYER.equals(status)) {
            if (!seller) {
                throw BizException.conflict("待买家确认阶段请使用「拒绝」或等待超时");
            }
            order.setStatus(TradeConst.ORDER_CANCELLED);
            order.setCancelType(TradeConst.CANCEL_SELLER_WITHDRAW);
            order.setCancelReason(reason.trim());
            order.setCancelledBy(userId);
            order.setClosedAt(now);
            orderMapper.update(order);
            notifyCancel(order, userId, "卖家撤回了求购订单，本次报价不再有效");
        } else if (TradeConst.ORDER_DELIVERING.equals(status)) {
            if (order.getBuyerConfirmedAt() != null || order.getSellerConfirmedAt() != null) {
                throw BizException.conflict("已有一方确认交付，不能普通取消，请提交争议");
            }
            order.setStatus(TradeConst.ORDER_CANCELLED);
            order.setCancelType(buyer ? TradeConst.CANCEL_BUYER : TradeConst.CANCEL_SELLER);
            order.setCancelReason(reason.trim());
            order.setCancelledBy(userId);
            order.setClosedAt(now);
            orderMapper.update(order);
            restoreDemandOnSale(demand);
            notifyCancel(order, userId, "订单已取消，求购需求恢复开放");
        } else if (TradeConst.ORDER_BUYER_CONFIRMED.equals(status)
                || TradeConst.ORDER_SELLER_CONFIRMED.equals(status)) {
            throw BizException.conflict("已有一方确认交付，不能普通取消，请提交争议");
        } else if (TradeConst.ORDER_DISPUTE.equals(status)) {
            throw BizException.conflict("订单处于争议中，不能取消");
        } else {
            throw BizException.conflict("当前订单状态不支持取消");
        }

        auditService.log("ORDER_CANCEL", "ORDER", orderId, reason.trim(), status, order.getStatus());
        return detailInternal(order, userId);
    }

    private void restoreDemandOnSale(WantedPost demand) {
        if (TradeConst.WANT_IN_PROGRESS.equals(demand.getStatus())) {
            LocalDateTime listedAt = demand.getListedAt() == null ? LocalDateTime.now() : demand.getListedAt();
            wantedMapper.updateStatus(demand.getId(), TradeConst.WANT_OPEN, demand.getRejectReason(),
                    demand.getAuditBy(), demand.getAuditAt(), listedAt);
        }
    }

    private void notifyCancel(TradeOrder order, Long operatorId, String message) {
        Long target = order.getBuyerId().equals(operatorId) ? order.getSellerId() : order.getBuyerId();
        notificationService.send(target, TradeConst.NOTIFY_ORDER, "订单状态更新", message, "ORDER", order.getId());
    }

    private void restoreItemOnSale(Long itemId) {
        Item item = itemMapper.findByIdForUpdate(itemId);
        if (item != null && TradeConst.ITEM_LOCKED.equals(item.getStatus())) {
            itemMapper.updateStatus(itemId, TradeConst.ITEM_ON_SALE, item.getRejectReason(),
                    item.getAuditBy(), item.getAuditAt(), item.getListedAt() == null ? LocalDateTime.now() : item.getListedAt());
        }
    }

    /* ------------------------------ 线下交付 ------------------------------ */

    @Transactional
    public OrderVO updateHandover(Long orderId, Long userId, OrderDtos.HandoverRequest request) {
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        requireParticipant(order, userId);
        if (!Set.of(TradeConst.ORDER_DELIVERING, TradeConst.ORDER_BUYER_CONFIRMED,
                TradeConst.ORDER_SELLER_CONFIRMED).contains(order.getStatus())) {
            throw BizException.conflict("当前订单状态不允许修改交付约定");
        }
        HandoverRecord handover = handoverMapper.findByOrderId(orderId);
        if (handover == null) {
            handover = new HandoverRecord();
            handover.setOrderId(orderId);
            handover.setUpdatedBy(userId);
            handoverMapper.insert(handover);
            handover = handoverMapper.findByOrderId(orderId);
        }

        List<String> changes = new ArrayList<>();
        if (request.handoverTime() != null) {
            changes.add("交付时间：" + text(handover.getHandoverTime()) + " → " + request.handoverTime());
            handover.setHandoverTime(request.handoverTime());
        }
        if (request.area() != null) {
            changes.add("交付区域：" + text(handover.getArea()) + " → " + text(request.area()));
            handover.setArea(request.area().trim());
        }
        if (request.note() != null) {
            changes.add("备注：" + text(handover.getNote()) + " → " + text(request.note()));
            handover.setNote(request.note().trim());
        }
        if (changes.isEmpty()) {
            throw BizException.badRequest("请至少修改一项交付约定");
        }
        handover.setUpdatedBy(userId);
        handoverMapper.update(handover);

        HandoverLog log = new HandoverLog();
        log.setOrderId(orderId);
        log.setChangedBy(userId);
        log.setSummary(String.join("；", changes));
        handoverMapper.insertLog(log);

        Long other = order.getBuyerId().equals(userId) ? order.getSellerId() : order.getBuyerId();
        notificationService.send(other, TradeConst.NOTIFY_ORDER, "交付约定已更新",
                "对方更新了交付约定：" + String.join("；", changes), "ORDER", orderId);
        auditService.log("ORDER_HANDOVER_UPDATE", "ORDER", orderId, String.join("；", changes), null, null);
        return detailInternal(order, userId);
    }

    @Transactional
    public OrderVO confirm(Long orderId, Long userId) {
        TradeOrder snapshot = requireOrder(orderId);
        if (isDemandOrder(snapshot)) {
            return confirmDemandOffer(orderId, userId);
        }
        requireParticipant(snapshot, userId);
        Item item = itemMapper.findByIdForUpdate(snapshot.getItemId());
        if (item == null) {
            throw BizException.conflict("商品不存在");
        }
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        boolean buyer = order.getBuyerId().equals(userId);
        LocalDateTime now = LocalDateTime.now();
        String status = order.getStatus();

        if (TradeConst.ORDER_DELIVERING.equals(status)) {
            if (buyer) {
                order.setBuyerConfirmedAt(now);
                order.setStatus(TradeConst.ORDER_BUYER_CONFIRMED);
            } else {
                order.setSellerConfirmedAt(now);
                order.setStatus(TradeConst.ORDER_SELLER_CONFIRMED);
            }
            orderMapper.update(order);
            confirmHandover(orderId, buyer, now);
            Long other = buyer ? order.getSellerId() : order.getBuyerId();
            notificationService.send(other, TradeConst.NOTIFY_ORDER, "对方已确认交付",
                    "对方已确认完成线下交付，请确认收到商品后及时确认，双方均确认后订单完成。", "ORDER", orderId);
            auditService.log("ORDER_CONFIRM", "ORDER", orderId, "一方确认交付", status, order.getStatus());
        } else if (TradeConst.ORDER_BUYER_CONFIRMED.equals(status)) {
            if (buyer) {
                return detailInternal(order, userId);
            }
            order.setSellerConfirmedAt(now);
            order.setStatus(TradeConst.ORDER_COMPLETED);
            order.setCompletedAt(now);
            orderMapper.update(order);
            confirmHandover(orderId, false, now);
            itemMapper.updateStatus(item.getId(), TradeConst.ITEM_SOLD, item.getRejectReason(),
                    item.getAuditBy(), item.getAuditAt(), item.getListedAt());
            notifyCompleted(order, item);
            auditService.log("ORDER_COMPLETE", "ORDER", orderId, "双方确认交付，订单完成",
                    TradeConst.ORDER_BUYER_CONFIRMED, TradeConst.ORDER_COMPLETED);
        } else if (TradeConst.ORDER_SELLER_CONFIRMED.equals(status)) {
            if (!buyer) {
                return detailInternal(order, userId);
            }
            order.setBuyerConfirmedAt(now);
            order.setStatus(TradeConst.ORDER_COMPLETED);
            order.setCompletedAt(now);
            orderMapper.update(order);
            confirmHandover(orderId, true, now);
            itemMapper.updateStatus(item.getId(), TradeConst.ITEM_SOLD, item.getRejectReason(),
                    item.getAuditBy(), item.getAuditAt(), item.getListedAt());
            notifyCompleted(order, item);
            auditService.log("ORDER_COMPLETE", "ORDER", orderId, "双方确认交付，订单完成",
                    TradeConst.ORDER_SELLER_CONFIRMED, TradeConst.ORDER_COMPLETED);
        } else if (TradeConst.ORDER_COMPLETED.equals(status)) {
            return detailInternal(order, userId);
        } else if (TradeConst.ORDER_DISPUTE.equals(status)) {
            throw BizException.conflict("订单处于争议中，不能直接确认交付");
        } else {
            throw BizException.conflict("当前订单状态不允许确认交付");
        }
        return detailInternal(order, userId);
    }

    private OrderVO confirmDemandOffer(Long orderId, Long userId) {
        TradeOrder snapshot = requireOrder(orderId);
        WantedPost demand = wantedMapper.findByIdForUpdate(snapshot.getDemandId());
        if (demand == null) {
            throw BizException.conflict("求购需求不存在");
        }
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        requireParticipant(order, userId);
        boolean buyer = order.getBuyerId().equals(userId);
        LocalDateTime now = LocalDateTime.now();
        String status = order.getStatus();

        if (TradeConst.ORDER_DELIVERING.equals(status)) {
            if (buyer) {
                order.setBuyerConfirmedAt(now);
                order.setStatus(TradeConst.ORDER_BUYER_CONFIRMED);
            } else {
                order.setSellerConfirmedAt(now);
                order.setStatus(TradeConst.ORDER_SELLER_CONFIRMED);
            }
            orderMapper.update(order);
            confirmHandover(orderId, buyer, now);
            Long other = buyer ? order.getSellerId() : order.getBuyerId();
            notificationService.send(other, TradeConst.NOTIFY_ORDER, "对方已确认交付",
                    "对方已确认完成线下交付，请确认收到物品后及时确认，双方均确认后订单完成。", "ORDER", orderId);
            auditService.log("ORDER_CONFIRM", "ORDER", orderId, "一方确认交付", status, order.getStatus());
        } else if (TradeConst.ORDER_BUYER_CONFIRMED.equals(status)) {
            if (buyer) {
                return detailInternal(order, userId);
            }
            order.setSellerConfirmedAt(now);
            order.setStatus(TradeConst.ORDER_COMPLETED);
            order.setCompletedAt(now);
            orderMapper.update(order);
            confirmHandover(orderId, false, now);
            completeDemand(demand);
            notifyDemandCompleted(order, demand);
            auditService.log("ORDER_COMPLETE", "ORDER", orderId, "双方确认交付，求购订单完成",
                    TradeConst.ORDER_BUYER_CONFIRMED, TradeConst.ORDER_COMPLETED);
        } else if (TradeConst.ORDER_SELLER_CONFIRMED.equals(status)) {
            if (!buyer) {
                return detailInternal(order, userId);
            }
            order.setBuyerConfirmedAt(now);
            order.setStatus(TradeConst.ORDER_COMPLETED);
            order.setCompletedAt(now);
            orderMapper.update(order);
            confirmHandover(orderId, true, now);
            completeDemand(demand);
            notifyDemandCompleted(order, demand);
            auditService.log("ORDER_COMPLETE", "ORDER", orderId, "双方确认交付，求购订单完成",
                    TradeConst.ORDER_SELLER_CONFIRMED, TradeConst.ORDER_COMPLETED);
        } else if (TradeConst.ORDER_COMPLETED.equals(status)) {
            return detailInternal(order, userId);
        } else if (TradeConst.ORDER_DISPUTE.equals(status)) {
            throw BizException.conflict("订单处于争议中，不能直接确认交付");
        } else {
            throw BizException.conflict("当前订单状态不允许确认交付");
        }
        return detailInternal(order, userId);
    }

    private void completeDemand(WantedPost demand) {
        if (TradeConst.WANT_VIOLATED.equals(demand.getStatus())) {
            return;
        }
        wantedMapper.updateStatus(demand.getId(), TradeConst.WANT_FULFILLED, demand.getRejectReason(),
                demand.getAuditBy(), demand.getAuditAt(), demand.getListedAt());
    }

    private void notifyDemandCompleted(TradeOrder order, WantedPost demand) {
        String title = titleOf(order, demand);
        notificationService.send(order.getBuyerId(), TradeConst.NOTIFY_ORDER, "求购交易已完成",
                "你与卖家就《" + title + "》的求购交易已完成，欢迎在 " + reviewWindowDays + " 天内评价对方。",
                "ORDER", order.getId());
        notificationService.send(order.getSellerId(), TradeConst.NOTIFY_ORDER, "求购交易已完成",
                "你与买家就《" + title + "》的求购交易已完成，欢迎在 " + reviewWindowDays + " 天内评价对方。",
                "ORDER", order.getId());
    }

    private void confirmHandover(Long orderId, boolean buyer, LocalDateTime now) {
        int updated = buyer ? handoverMapper.confirmBuyer(orderId, now)
                : handoverMapper.confirmSeller(orderId, now);
        if (updated == 0) {
            // 兼容历史缺失记录：只补建空交付约定，不再用旧快照覆盖其他字段。
            HandoverRecord handover = new HandoverRecord();
            handover.setOrderId(orderId);
            handoverMapper.insert(handover);
            if (buyer) {
                handoverMapper.confirmBuyer(orderId, now);
            } else {
                handoverMapper.confirmSeller(orderId, now);
            }
        }
    }

    private void notifyCompleted(TradeOrder order, Item item) {
        notificationService.send(order.getBuyerId(), TradeConst.NOTIFY_ORDER, "交易已完成",
                "你与卖家的《" + item.getTitle() + "》交易已完成，欢迎在 " + reviewWindowDays + " 天内评价对方。",
                "ORDER", order.getId());
        notificationService.send(order.getSellerId(), TradeConst.NOTIFY_ORDER, "交易已完成",
                "你与买家的《" + item.getTitle() + "》交易已完成，欢迎在 " + reviewWindowDays + " 天内评价对方。",
                "ORDER", order.getId());
    }

    @Transactional
    public OrderVO dispute(Long orderId, Long userId, String reason) {
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        requireParticipant(order, userId);
        if (!Set.of(TradeConst.ORDER_DELIVERING, TradeConst.ORDER_BUYER_CONFIRMED,
                TradeConst.ORDER_SELLER_CONFIRMED).contains(order.getStatus())) {
            throw BizException.conflict("当前订单状态不能提交争议");
        }
        if (TextUtils.isBlank(reason)) {
            throw BizException.badRequest("请填写争议说明");
        }
        String before = order.getStatus();
        order.setStatus(TradeConst.ORDER_DISPUTE);
        order.setDisputeReason(reason.trim());
        order.setDisputedBy(userId);
        orderMapper.update(order);

        Long other = order.getBuyerId().equals(userId) ? order.getSellerId() : order.getBuyerId();
        notificationService.send(other, TradeConst.NOTIFY_ORDER, "对方提交了交易争议",
                "订单进入争议处理，平台管理员将介入核实： " + reason.trim(), "ORDER", orderId);
        auditService.log("ORDER_DISPUTE", "ORDER", orderId, reason.trim(), before, TradeConst.ORDER_DISPUTE);
        return detailInternal(order, userId);
    }

    /* ------------------------------ 管理端 ------------------------------ */

    @Transactional
    public void onItemTakedown(Item item, String reason, Long adminId) {
        TradeOrder active = orderMapper.findActiveByItem(item.getId());
        if (active == null || TradeConst.ORDER_DISPUTE.equals(active.getStatus())) {
            return;
        }
        String before = active.getStatus();
        active.setStatus(TradeConst.ORDER_DISPUTE);
        active.setDisputeReason("商品被管理员违规下架：" + reason);
        active.setDisputedBy(adminId);
        orderMapper.update(active);
        notificationService.send(active.getBuyerId(), TradeConst.NOTIFY_ORDER, "相关订单进入争议处理",
                "你申请的商品《" + item.getTitle() + "》因违规被下架，订单已转人工处理，请等待管理员核实。",
                "ORDER", active.getId());
        notificationService.send(active.getSellerId(), TradeConst.NOTIFY_ORDER, "相关订单进入争议处理",
                "商品《" + item.getTitle() + "》因违规被下架，相关订单已转人工处理。", "ORDER", active.getId());
        auditService.log("ORDER_DISPUTE_BY_TAKEDOWN", "ORDER", active.getId(),
                "商品违规下架导致订单转争议", before, TradeConst.ORDER_DISPUTE);
    }

    /**
     * 求购需求下架/违规下架时取消尚未被接受的卖家订单。调用方必须已经锁定需求行。
     */
    @Transactional
    public void cancelPendingOffersForDemand(WantedPost demand, Long operatorId, String cancelType,
                                             String cancelReason, String noticeReason) {
        LocalDateTime now = LocalDateTime.now();
        for (TradeOrder pending : orderMapper.findPendingByDemandForUpdate(demand.getId())) {
            if (!TradeConst.ORDER_PENDING_BUYER.equals(pending.getStatus())) {
                continue;
            }
            pending.setStatus(TradeConst.ORDER_CANCELLED);
            pending.setCancelType(cancelType);
            pending.setCancelReason(TextUtils.trimTo(cancelReason, 500));
            pending.setCancelledBy(operatorId);
            pending.setClosedAt(now);
            if (orderMapper.update(pending) == 0) {
                continue;
            }
            notificationService.send(pending.getSellerId(), TradeConst.NOTIFY_ORDER, "求购订单已取消",
                    "求购需求《" + titleOf(pending, demand) + "》" + noticeReason + "，你提出的订单已取消。",
                    "ORDER", pending.getId());
            auditService.log("ORDER_CANCEL", "ORDER", pending.getId(), cancelReason,
                    TradeConst.ORDER_PENDING_BUYER, TradeConst.ORDER_CANCELLED);
        }
    }

    /**
     * 求购需求违规下架：待确认订单取消，已接受且未终结的订单转争议，需求保持违规状态。
     * 调用方必须已经锁定需求行并在同一事务内完成需求状态变更。
     */
    @Transactional
    public void onDemandTakedown(WantedPost demand, String reason, Long adminId) {
        cancelPendingOffersForDemand(demand, adminId, TradeConst.CANCEL_DEMAND_CLOSED,
                "求购需求被管理员违规下架：" + reason, "已被管理员违规下架");

        TradeOrder active = orderMapper.findActiveByDemand(demand.getId());
        if (active == null || TradeConst.ORDER_DISPUTE.equals(active.getStatus())) {
            return;
        }
        String before = active.getStatus();
        active.setStatus(TradeConst.ORDER_DISPUTE);
        active.setDisputeReason(TextUtils.trimTo("求购需求被管理员违规下架：" + reason, 500));
        active.setDisputedBy(adminId);
        orderMapper.update(active);
        String title = titleOf(active, demand);
        String content = "求购需求《" + title + "》因违规被管理员下架，相关订单已转人工处理，请等待管理员核实。";
        notificationService.send(active.getBuyerId(), TradeConst.NOTIFY_ORDER, "求购订单进入争议处理",
                content, "ORDER", active.getId());
        notificationService.send(active.getSellerId(), TradeConst.NOTIFY_ORDER, "求购订单进入争议处理",
                content, "ORDER", active.getId());
        auditService.log("ORDER_DISPUTE_BY_TAKEDOWN", "ORDER", active.getId(),
                "求购需求违规下架导致订单转争议", before, TradeConst.ORDER_DISPUTE);
    }

    /**
     * 举报处理使用：待确认订单取消；已接受未终结订单转争议；已终结订单保持不变。
     */
    @Transactional
    public String handleOrderComplaint(Long orderId, String reason, String ruleBasis, Long adminId, Long reportId) {
        TradeOrder snapshot = requireOrder(orderId);
        TradeOrder order;
        WantedPost demand = null;
        Item item = null;
        if (isDemandOrder(snapshot)) {
            demand = wantedMapper.findByIdForUpdate(snapshot.getDemandId());
            order = orderMapper.findByIdForUpdate(orderId);
        } else {
            item = itemMapper.findByIdForUpdate(snapshot.getItemId());
            order = orderMapper.findByIdForUpdate(orderId);
        }
        if (order == null) {
            return "订单不存在，未执行处置";
        }
        String title = demand != null ? titleOf(order, demand)
                : (item == null ? "订单" : item.getTitle());
        String status = order.getStatus();
        LocalDateTime now = LocalDateTime.now();
        String safeReason = TextUtils.trimTo(reason, 500);
        if (TradeConst.ORDER_PENDING_BUYER.equals(status) || TradeConst.ORDER_PENDING_SELLER.equals(status)) {
            order.setStatus(TradeConst.ORDER_CANCELLED);
            order.setCancelType(TradeConst.CANCEL_ADMIN_CLOSE);
            order.setCancelReason(safeReason);
            order.setCancelledBy(adminId);
            order.setClosedAt(now);
            orderMapper.update(order);
            String content = "订单《" + title + "》因举报成立已被管理员关闭。处理说明：" + safeReason;
            notificationService.send(order.getBuyerId(), TradeConst.NOTIFY_ORDER, "订单已被管理员关闭",
                    content, "ORDER", orderId);
            notificationService.send(order.getSellerId(), TradeConst.NOTIFY_ORDER, "订单已被管理员关闭",
                    content + appealHint(reportId),
                    reportId == null ? "ORDER" : TradeConst.RELATED_APPEAL,
                    reportId == null ? orderId : reportId);
            auditService.log("ORDER_MANAGEMENT_CLOSE", "ORDER", orderId, safeReason, status, order.getStatus());
            return "取消待确认订单《" + title + "》";
        }
        if (Set.of(TradeConst.ORDER_DELIVERING, TradeConst.ORDER_BUYER_CONFIRMED,
                TradeConst.ORDER_SELLER_CONFIRMED).contains(status)) {
            String before = status;
            order.setStatus(TradeConst.ORDER_DISPUTE);
            order.setDisputeReason(safeReason);
            order.setDisputedBy(adminId);
            orderMapper.update(order);
            String content = "订单《" + title + "》相关举报成立，订单已转入争议处理，请等待管理员进一步核实。";
            notificationService.send(order.getBuyerId(), TradeConst.NOTIFY_ORDER, "举报成立，订单转入争议",
                    content, "ORDER", orderId);
            notificationService.send(order.getSellerId(), TradeConst.NOTIFY_ORDER, "举报成立，订单转入争议",
                    content + appealHint(reportId),
                    reportId == null ? "ORDER" : TradeConst.RELATED_APPEAL,
                    reportId == null ? orderId : reportId);
            auditService.log("ORDER_DISPUTE_BY_COMPLAINT", "ORDER", orderId,
                    "举报成立导致订单转争议" + (TextUtils.isBlank(ruleBasis) ? "" : "（依据：" + ruleBasis.trim() + "）"),
                    before, TradeConst.ORDER_DISPUTE);
            return "订单《" + title + "》转入争议处理";
        }
        if (TradeConst.ORDER_DISPUTE.equals(status)) {
            notifyOrderComplaintWithoutStateChange(order, reportId, title, safeReason, adminId);
            return "订单《" + title + "》已处于争议中，等待管理员裁决";
        }
        notifyOrderComplaintWithoutStateChange(order, reportId, title, safeReason, adminId);
        return "订单《" + title + "》已终结，未改变订单状态";
    }

    private String appealHint(Long reportId) {
        return reportId == null ? "" : " 可在「我的申诉」中查看并申诉。";
    }

    private void notifyOrderComplaintWithoutStateChange(TradeOrder order, Long reportId, String title,
                                                        String reason, Long adminId) {
        notificationService.send(order.getSellerId(), TradeConst.NOTIFY_ORDER, "订单举报成立",
                "关于订单《" + title + "》的举报已成立，订单当前状态未发生变化。处理说明：" + reason
                        + "。" + appealHint(reportId),
                reportId == null ? "ORDER" : TradeConst.RELATED_APPEAL,
                reportId == null ? order.getId() : reportId);
        auditService.log("ORDER_COMPLAINT_UPHELD", "ORDER", order.getId(),
                "举报成立；订单已处于" + order.getStatus() + "，状态不变：" + reason,
                order.getStatus(), order.getStatus());
    }

    @Transactional
    public OrderVO adminResolveDispute(Long orderId, String outcome, String reason, Long adminId) {
        TradeOrder snapshot = requireOrder(orderId);
        if (isDemandOrder(snapshot)) {
            return resolveDemandDispute(orderId, outcome, reason, adminId);
        }
        // 固定锁顺序：商品 → 订单，且用当前读判断商品是否已在等待锁期间被违规下架。
        Item item = itemMapper.findByIdForUpdate(snapshot.getItemId());
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        if (!TradeConst.ORDER_DISPUTE.equals(order.getStatus())) {
            throw BizException.conflict("只有争议中的订单可以裁决");
        }
        if (!"COMPLETE".equals(outcome) && !"CLOSE".equals(outcome)) {
            throw BizException.badRequest("裁决结果不合法");
        }
        if (TextUtils.isBlank(reason)) {
            throw BizException.badRequest("请填写裁决理由");
        }
        String before = order.getStatus();
        LocalDateTime now = LocalDateTime.now();
        if ("COMPLETE".equals(outcome)) {
            order.setStatus(TradeConst.ORDER_COMPLETED);
            order.setCompletedAt(now);
            orderMapper.update(order);
            if (item != null) {
                itemMapper.updateStatus(item.getId(), TradeConst.ITEM_SOLD, item.getRejectReason(),
                        item.getAuditBy(), item.getAuditAt(), item.getListedAt());
            }
        } else {
            order.setStatus(TradeConst.ORDER_MANAGEMENT_CLOSED);
            order.setClosedAt(now);
            orderMapper.update(order);
            if (item != null && !TradeConst.ITEM_VIOLATED.equals(item.getStatus())) {
                itemMapper.updateStatus(item.getId(), TradeConst.ITEM_OFF_SHELF, item.getRejectReason(),
                        item.getAuditBy(), item.getAuditAt(), null);
            }
        }
        String label = "COMPLETE".equals(outcome) ? "订单完成" : "订单管理关闭";
        notificationService.send(order.getBuyerId(), TradeConst.NOTIFY_ORDER, "争议订单已裁决",
                "管理员已完成争议裁决：" + label + "。理由：" + reason.trim(), "ORDER", orderId);
        notificationService.send(order.getSellerId(), TradeConst.NOTIFY_ORDER, "争议订单已裁决",
                "管理员已完成争议裁决：" + label + "。理由：" + reason.trim(), "ORDER", orderId);
        auditService.log("ORDER_DISPUTE_RESOLVE", "ORDER", orderId, reason.trim(), before, order.getStatus());
        return detailInternal(order, adminId);
    }

    private OrderVO resolveDemandDispute(Long orderId, String outcome, String reason, Long adminId) {
        TradeOrder snapshot = requireOrder(orderId);
        WantedPost demand = wantedMapper.findByIdForUpdate(snapshot.getDemandId());
        if (demand == null) {
            throw BizException.conflict("求购需求不存在");
        }
        TradeOrder order = orderMapper.findByIdForUpdate(orderId);
        if (!TradeConst.ORDER_DISPUTE.equals(order.getStatus())) {
            throw BizException.conflict("只有争议中的订单可以裁决");
        }
        if (!"COMPLETE".equals(outcome) && !"CLOSE".equals(outcome)) {
            throw BizException.badRequest("裁决结果不合法");
        }
        if (TextUtils.isBlank(reason)) {
            throw BizException.badRequest("请填写裁决理由");
        }
        String before = order.getStatus();
        LocalDateTime now = LocalDateTime.now();
        if ("COMPLETE".equals(outcome)) {
            order.setStatus(TradeConst.ORDER_COMPLETED);
            order.setCompletedAt(now);
            orderMapper.update(order);
            if (!TradeConst.WANT_VIOLATED.equals(demand.getStatus())) {
                wantedMapper.updateStatus(demand.getId(), TradeConst.WANT_FULFILLED, demand.getRejectReason(),
                        demand.getAuditBy(), demand.getAuditAt(), demand.getListedAt());
            }
        } else {
            order.setStatus(TradeConst.ORDER_MANAGEMENT_CLOSED);
            order.setClosedAt(now);
            orderMapper.update(order);
            if (!TradeConst.WANT_VIOLATED.equals(demand.getStatus())) {
                wantedMapper.updateStatus(demand.getId(), TradeConst.WANT_OFF_SHELF, demand.getRejectReason(),
                        demand.getAuditBy(), demand.getAuditAt(), null);
            }
        }
        String label = "COMPLETE".equals(outcome) ? "订单完成" : "订单管理关闭";
        String content = "管理员已完成求购订单争议裁决：" + label + "。理由：" + reason.trim();
        notificationService.send(order.getBuyerId(), TradeConst.NOTIFY_ORDER, "求购订单已裁决",
                content, "ORDER", orderId);
        notificationService.send(order.getSellerId(), TradeConst.NOTIFY_ORDER, "求购订单已裁决",
                content, "ORDER", orderId);
        auditService.log("ORDER_DISPUTE_RESOLVE", "ORDER", orderId, reason.trim(), before, order.getStatus());
        return detailInternal(order, adminId);
    }

    public List<OrderVO> listDisputes(Integer page, Integer size) {
        int p = com.campus.trade.common.PageUtils.page(page);
        int s = com.campus.trade.common.PageUtils.size(size, 10);
        List<TradeOrder> orders = orderMapper.listDisputes(com.campus.trade.common.PageUtils.offset(p, s), s);
        return buildOrders(orders, null);
    }

    public long countDisputes() {
        return orderMapper.countDisputes();
    }

    /* ------------------------------ 查询 ------------------------------ */

    public List<OrderVO> list(Long userId, String role, String status, String source) {
        String normalizedRole = TextUtils.isBlank(role) ? null : role.toUpperCase();
        if (normalizedRole != null && !"BUYER".equals(normalizedRole) && !"SELLER".equals(normalizedRole)) {
            throw BizException.badRequest("角色参数不合法");
        }
        String normalizedSource = TextUtils.isBlank(source) ? null : source.toUpperCase();
        if (normalizedSource != null && !TradeConst.ORDER_SOURCES.contains(normalizedSource)) {
            throw BizException.badRequest("订单来源参数不合法");
        }
        List<TradeOrder> orders = orderMapper.listByUser(userId, normalizedRole,
                TextUtils.isBlank(status) ? null : status, normalizedSource);
        return buildOrders(orders, userId);
    }

    public OrderVO detail(Long orderId, Long userId, boolean admin) {
        TradeOrder order = requireOrder(orderId);
        if (!admin) {
            requireParticipant(order, userId);
        }
        return detailInternal(order, userId);
    }

    public List<HandoverLogVO> handoverLogs(Long orderId, Long userId, boolean admin) {
        TradeOrder order = requireOrder(orderId);
        if (!admin) {
            requireParticipant(order, userId);
        }
        return handoverMapper.listLogs(orderId);
    }

    private OrderVO detailInternal(TradeOrder order, Long viewerId) {
        List<ReviewVO> reviews = reviewMapper.listByOrder(order.getId());
        return buildOrders(List.of(order), viewerId, reviews).get(0);
    }

    private List<OrderVO> buildOrders(List<TradeOrder> orders, Long viewerId) {
        return buildOrders(orders, viewerId, null);
    }

    private List<OrderVO> buildOrders(List<TradeOrder> orders, Long viewerId, List<ReviewVO> sharedReviews) {
        if (orders == null || orders.isEmpty()) {
            return new ArrayList<>();
        }
        Set<Long> itemIds = orders.stream().map(TradeOrder::getItemId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Set<Long> demandIds = orders.stream().map(TradeOrder::getDemandId)
                .filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        List<Long> orderIds = orders.stream().map(TradeOrder::getId).toList();
        Set<Long> userIds = new HashSet<>();
        orders.forEach(order -> {
            userIds.add(order.getBuyerId());
            userIds.add(order.getSellerId());
        });

        Map<Long, Item> itemMap = itemIds.isEmpty() ? new HashMap<>() : itemMapper.findByIds(itemIds).stream()
                .collect(Collectors.toMap(Item::getId, Function.identity()));
        Map<Long, WantedPost> demandMap = demandIds.isEmpty() ? new HashMap<>() :
                wantedMapper.findByIds(demandIds).stream()
                        .collect(Collectors.toMap(WantedPost::getId, Function.identity()));
        Map<Long, User> userMap = userMapper.findByIds(userIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, String> coverMap = new HashMap<>();
        if (!itemIds.isEmpty()) {
            for (ItemImage image : itemImageMapper.findByItemIds(itemIds)) {
                coverMap.putIfAbsent(image.getItemId(), image.getUrl());
            }
        }
        Map<Long, String> demandCoverMap = new HashMap<>();
        if (!demandIds.isEmpty()) {
            for (WantedImage image : wantedImageMapper.findByWantedIds(demandIds)) {
                demandCoverMap.putIfAbsent(image.getWantedId(), image.getUrl());
            }
        }
        Map<Long, List<String>> offerImageMap = new HashMap<>();
        for (OfferImage image : offerImageMapper.findByOrderIds(orderIds)) {
            offerImageMap.computeIfAbsent(image.getOrderId(), key -> new ArrayList<>()).add(image.getUrl());
        }
        Map<Long, HandoverRecord> handoverMap = new HashMap<>();
        for (HandoverRecord record : handoverMapper.findByOrderIds(orderIds)) {
            handoverMap.put(record.getOrderId(), record);
        }

        List<OrderVO> result = new ArrayList<>();
        for (TradeOrder order : orders) {
            Item item = itemMap.get(order.getItemId());
            User buyer = userMap.get(order.getBuyerId());
            User seller = userMap.get(order.getSellerId());

            OrderVO vo = new OrderVO();
            vo.setId(order.getId());
            vo.setOrderNo(order.getOrderNo());
            vo.setSourceType(TextUtils.isBlank(order.getSourceType())
                    ? TradeConst.ORDER_SOURCE_ITEM : order.getSourceType());
            vo.setStatus(order.getStatus());
            vo.setStatusText(TradeConst.orderStatusText(order.getStatus()));
            vo.setCreatedAt(order.getCreatedAt());
            vo.setAcceptedAt(order.getAcceptedAt());
            vo.setExpireAt(order.getExpireAt());
            vo.setBuyerConfirmedAt(order.getBuyerConfirmedAt());
            vo.setSellerConfirmedAt(order.getSellerConfirmedAt());
            vo.setCompletedAt(order.getCompletedAt());
            vo.setRequestRemark(order.getRequestRemark());
            vo.setOfferPrice(order.getOfferPrice());
            vo.setOfferCondition(order.getOfferCondition());
            vo.setOfferConditionText(TradeConst.conditionText(order.getOfferCondition()));
            vo.setOfferDescription(order.getOfferDescription());
            vo.setOfferImages(offerImageMap.getOrDefault(order.getId(), new ArrayList<>()));
            vo.setCancelType(order.getCancelType());
            vo.setCancelTypeText(TradeConst.cancelTypeText(order.getCancelType()));
            vo.setCancelReason(order.getCancelReason());
            vo.setDisputeReason(order.getDisputeReason());
            vo.setMyRole(viewerId != null && order.getBuyerId().equals(viewerId) ? "BUYER" : "SELLER");

            if (item != null) {
                OrderVO.ItemBrief brief = new OrderVO.ItemBrief();
                brief.setId(item.getId());
                brief.setTitle(item.getTitle());
                brief.setCoverUrl(coverMap.get(item.getId()));
                brief.setPrice(item.getPrice());
                vo.setItem(brief);
            }
            WantedPost demand = order.getDemandId() == null ? null : demandMap.get(order.getDemandId());
            if (demand != null && isDemandOrder(order)) {
                OrderVO.DemandBrief brief = new OrderVO.DemandBrief();
                brief.setId(demand.getId());
                brief.setTitle(TextUtils.isBlank(order.getSourceTitle()) ? demand.getTitle() : order.getSourceTitle());
                brief.setCoverUrl(demandCoverMap.get(demand.getId()));
                brief.setBudgetMax(demand.getBudgetMax());
                vo.setDemand(brief);
            }
            vo.setBuyer(toBrief(buyer));
            vo.setSeller(toBrief(seller));

            HandoverRecord handover = handoverMap.get(order.getId());
            if (handover != null) {
                OrderVO.Handover hv = new OrderVO.Handover();
                hv.setHandoverTime(handover.getHandoverTime());
                hv.setArea(handover.getArea());
                hv.setNote(handover.getNote());
                hv.setBuyerConfirmedAt(handover.getBuyerConfirmedAt());
                hv.setSellerConfirmedAt(handover.getSellerConfirmedAt());
                hv.setUpdatedAt(handover.getUpdatedAt());
                vo.setHandover(hv);
            }

            List<ReviewVO> reviews = sharedReviews != null
                    ? sharedReviews
                    : reviewMapper.listByOrder(order.getId());
            vo.setReviews(reviews);
            vo.setMyReview(viewerId == null ? null
                    : reviews.stream().filter(review -> review.getAuthorId().equals(viewerId)).findFirst().orElse(null));
            vo.setActions(buildActions(order, viewerId, vo.getMyReview() != null));
            result.add(vo);
        }
        return result;
    }

    private OrderVO.UserBrief toBrief(User user) {
        if (user == null) {
            return null;
        }
        OrderVO.UserBrief brief = new OrderVO.UserBrief();
        brief.setId(user.getId());
        brief.setNickname(user.getNickname());
        brief.setAvatarUrl(user.getAvatarUrl());
        return brief;
    }

    private OrderVO.Actions buildActions(TradeOrder order, Long viewerId, boolean reviewed) {
        OrderVO.Actions actions = new OrderVO.Actions();
        if (viewerId == null) {
            return actions;
        }
        boolean buyer = order.getBuyerId().equals(viewerId);
        boolean seller = order.getSellerId().equals(viewerId);
        boolean participant = buyer || seller;
        if (!participant) {
            return actions;
        }
        String status = order.getStatus();
        boolean itemPending = TradeConst.ORDER_PENDING_SELLER.equals(status);
        boolean offerPending = TradeConst.ORDER_PENDING_BUYER.equals(status);
        boolean delivering = TradeConst.ORDER_DELIVERING.equals(status);
        boolean buyerConfirmed = TradeConst.ORDER_BUYER_CONFIRMED.equals(status);
        boolean sellerConfirmed = TradeConst.ORDER_SELLER_CONFIRMED.equals(status);

        actions.setCanAccept((seller && itemPending) || (buyer && offerPending));
        actions.setCanReject((seller && itemPending) || (buyer && offerPending));
        actions.setCanCancel((buyer && itemPending) || (seller && offerPending)
                || (delivering && order.getBuyerConfirmedAt() == null
                && order.getSellerConfirmedAt() == null));
        actions.setCanConfirm(delivering || (buyerConfirmed && seller) || (sellerConfirmed && buyer));
        actions.setCanDispute(delivering || buyerConfirmed || sellerConfirmed);
        actions.setCanEditHandover(delivering || buyerConfirmed || sellerConfirmed);
        actions.setCanReview(TradeConst.ORDER_COMPLETED.equals(status) && !reviewed
                && order.getCompletedAt() != null
                && order.getCompletedAt().plusDays(reviewWindowDays).isAfter(LocalDateTime.now()));
        return actions;
    }

    /* ------------------------------ 评价 ------------------------------ */

    @Transactional
    public ReviewVO createReview(Long orderId, Long authorId, OrderDtos.ReviewRequest request) {
        TradeOrder order = requireOrder(orderId);
        requireParticipant(order, authorId);
        if (!TradeConst.ORDER_COMPLETED.equals(order.getStatus())) {
            throw BizException.conflict("只有已完成的订单可以评价");
        }
        if (order.getCompletedAt() == null
                || order.getCompletedAt().plusDays(reviewWindowDays).isBefore(LocalDateTime.now())) {
            throw BizException.conflict("评价窗口已关闭（完成后 " + reviewWindowDays + " 天内可评价）");
        }
        if (reviewMapper.findByOrderAndAuthor(orderId, authorId) != null) {
            throw BizException.conflict("你已评价过该订单，不能重复评价");
        }
        Long targetId = order.getBuyerId().equals(authorId) ? order.getSellerId() : order.getBuyerId();
        Review review = new Review();
        review.setOrderId(orderId);
        review.setAuthorId(authorId);
        review.setTargetId(targetId);
        review.setRating(request.rating());
        review.setContent(TextUtils.trimTo(request.content(), 500));
        reviewMapper.insert(review);

        notificationService.send(targetId, TradeConst.NOTIFY_REVIEW, "收到新的交易评价",
                "对方对本次交易给出了 " + request.rating() + " 星评价。", "ORDER", orderId);
        auditService.log("ORDER_REVIEW", "ORDER", orderId, "用户提交交易评价", null, request.rating() + "星");
        List<ReviewVO> reviews = reviewMapper.listByOrder(orderId);
        return reviews.stream().filter(item -> item.getAuthorId().equals(authorId)).findFirst()
                .orElseThrow(() -> BizException.notFound("评价不存在"));
    }

    public List<ReviewVO> reviews(Long orderId, Long userId, boolean admin) {
        TradeOrder order = requireOrder(orderId);
        if (!admin) {
            requireParticipant(order, userId);
        }
        return reviewMapper.listByOrder(orderId);
    }

    /* ------------------------------ 超时处理 ------------------------------ */

    @Transactional
    public int handleTimeoutOrders() {
        LocalDateTime now = LocalDateTime.now();
        List<TradeOrder> expired = orderMapper.findExpiredPending(now, 100);
        for (TradeOrder order : expired) {
            TradeOrder locked = orderMapper.findByIdForUpdate(order.getId());
            if (locked == null) {
                continue;
            }
            boolean offerPending = TradeConst.ORDER_PENDING_BUYER.equals(locked.getStatus());
            if (!offerPending && !TradeConst.ORDER_PENDING_SELLER.equals(locked.getStatus())) {
                continue;
            }
            String before = locked.getStatus();
            locked.setStatus(TradeConst.ORDER_CANCELLED);
            locked.setCancelType(TradeConst.CANCEL_TIMEOUT);
            locked.setCancelReason("超过 " + timeoutHours + " 小时未处理，系统自动取消");
            locked.setClosedAt(now);
            orderMapper.update(locked);
            if (offerPending) {
                WantedPost demand = wantedMapper.findById(locked.getDemandId());
                String title = titleOf(locked, demand);
                notificationService.send(locked.getBuyerId(), TradeConst.NOTIFY_ORDER, "收到的求购订单已超时取消",
                        "求购需求《" + title + "》的一条卖家订单超过 " + timeoutHours + " 小时未处理，已自动取消。",
                        "ORDER", locked.getId());
                notificationService.send(locked.getSellerId(), TradeConst.NOTIFY_ORDER, "求购订单已超时取消",
                        "你对《" + title + "》提出的订单超过 " + timeoutHours + " 小时未被买家处理，已自动取消。",
                        "ORDER", locked.getId());
                auditService.log("ORDER_TIMEOUT", "ORDER", locked.getId(), "求购订单超时自动取消",
                        before, TradeConst.ORDER_CANCELLED);
            } else {
                Item item = itemMapper.findById(locked.getItemId());
                String title = item == null ? "商品" : item.getTitle();
                notificationService.send(locked.getBuyerId(), TradeConst.NOTIFY_ORDER, "待确认请求已超时取消",
                        "你对《" + title + "》的待确认请求超过 " + timeoutHours + " 小时未确认，已自动取消。",
                        "ORDER", locked.getId());
                notificationService.send(locked.getSellerId(), TradeConst.NOTIFY_ORDER, "待确认请求已超时取消",
                        "商品《" + title + "》的一条待确认请求超时未处理，已自动取消。", "ORDER", locked.getId());
                auditService.log("ORDER_TIMEOUT", "ORDER", locked.getId(), "待确认请求超时自动取消",
                        before, TradeConst.ORDER_CANCELLED);
            }
        }
        return expired.size();
    }

    /* ------------------------------ 工具 ------------------------------ */

    public TradeOrder requireOrder(Long orderId) {
        TradeOrder order = orderMapper.findById(orderId);
        if (order == null) {
            throw BizException.notFound("订单不存在");
        }
        return order;
    }

    private boolean isDemandOrder(TradeOrder order) {
        return TradeConst.ORDER_SOURCE_DEMAND.equals(order.getSourceType()) || order.getDemandId() != null;
    }

    private String titleOf(TradeOrder order, WantedPost demand) {
        if (!TextUtils.isBlank(order.getSourceTitle())) {
            return order.getSourceTitle();
        }
        return demand == null || TextUtils.isBlank(demand.getTitle()) ? "求购需求" : demand.getTitle();
    }

    private void requireTradeableUser(Long userId, String action) {
        User user = userMapper.findById(userId);
        if (user == null) {
            throw BizException.unauthorized("登录状态异常，请重新登录");
        }
        if (TradeConst.ACCOUNT_BANNED.equals(user.getAccountStatus())) {
            throw BizException.forbidden("账户已被封禁，无法" + action);
        }
        if (TradeConst.ACCOUNT_LIMITED.equals(user.getAccountStatus())) {
            throw BizException.forbidden("账户处于限权状态，暂时无法" + action);
        }
        if (!TradeConst.AUTH_VERIFIED.equals(user.getAuthStatus())) {
            throw BizException.forbidden("请先完成校园身份认证");
        }
    }

    private void requireParticipant(TradeOrder order, Long userId) {
        if (!order.getBuyerId().equals(userId) && !order.getSellerId().equals(userId)) {
            throw BizException.forbidden("无权操作该订单");
        }
    }

    private String text(Object value) {
        return value == null ? "未设置" : String.valueOf(value);
    }
}
