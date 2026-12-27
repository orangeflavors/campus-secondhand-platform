import type { OrderVO } from '@/types'
import { conditionLabels } from '@/utils/dict'
import { formatPrice } from '@/utils/format'

/**
 * 订单来源展示工具：订单可能来自商品（ITEM）或求购报价（DEMAND）。
 * 求购订单没有 item，商品在 item 中；页面所有展示统一经过这里，避免直接读取 order.item。
 */

export function isDemandOrder(order?: Pick<OrderVO, 'sourceType'> | null): boolean {
  return order?.sourceType === 'DEMAND'
}

export function orderSourceLabel(order?: Pick<OrderVO, 'sourceType'> | null): string {
  return isDemandOrder(order) ? '求购订单' : '商品订单'
}

export function orderTargetTitle(order: OrderVO): string {
  if (isDemandOrder(order)) return order.demand?.title || '求购需求'
  return order.item?.title || '商品'
}

export function orderTargetCover(order: OrderVO): string {
  const cover = isDemandOrder(order) ? order.demand?.coverUrl : order.item?.coverUrl
  return cover || '/images/placeholder.svg'
}

export function orderTargetPath(order: OrderVO): string | null {
  if (isDemandOrder(order)) {
    return order.demand?.id ? `/wants/${order.demand.id}` : null
  }
  return order.item?.id ? `/items/${order.item.id}` : null
}

/** 订单展示金额：商品订单取商品价，求购订单优先取卖家报价，其次求购预算。 */
export function orderAmount(order: OrderVO): number | null {
  if (isDemandOrder(order)) {
    if (typeof order.offerPrice === 'number') return order.offerPrice
    if (typeof order.demand?.budgetMax === 'number') return order.demand.budgetMax
    return null
  }
  return typeof order.item?.price === 'number' ? order.item.price : null
}

export function orderAmountCaption(order: OrderVO): string {
  if (isDemandOrder(order)) {
    return typeof order.offerPrice === 'number' ? '卖家报价' : '求购预算'
  }
  return order.myRole === 'BUYER' ? '我买到的' : '我卖出的'
}

/** 用于延续项目里 `.price` 样式（人民币符号由样式 ::before 提供）的金额文本 */
export function orderAmountText(order: OrderVO): string {
  const value = orderAmount(order)
  if (value === null) return '—'
  return Number(value) === 0 ? '免费' : Number(value).toFixed(2)
}

export function orderAmountFree(order: OrderVO): boolean {
  const value = orderAmount(order)
  return value === null || Number(value) === 0
}

/** 带“¥”符号的完整金额文本，用于不套用 `.price` 样式的场景 */
export function formatOrderAmount(order: OrderVO): string {
  const value = orderAmount(order)
  return value === null ? '—' : formatPrice(value)
}

export function orderOfferConditionText(order: OrderVO): string {
  if (order.offerConditionText) return order.offerConditionText
  if (order.offerCondition) {
    return conditionLabels[order.offerCondition] || order.offerCondition
  }
  return ''
}

export function orderOtherParty(order: OrderVO): { label: string; nickname: string } {
  if (order.myRole === 'BUYER') {
    return { label: '卖家', nickname: order.seller.nickname }
  }
  return { label: '买家', nickname: order.buyer.nickname }
}
