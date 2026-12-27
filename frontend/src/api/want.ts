import { del, get, post, put } from '@/utils/request'
import type {
  OrderVO,
  PageResult,
  WantedCardVO,
  WantedDetailVO,
  WantedOrderPayload,
  WantedSearchParams,
  WantedUpsertPayload,
  WantStatus
} from '@/types'

export const wantApi = {
  search: (params: WantedSearchParams) => get<PageResult<WantedCardVO>>('/wants', params as Record<string, unknown>),
  detail: (id: number) => get<WantedDetailVO>(`/wants/${id}`),
  create: (data: WantedUpsertPayload) => post<WantedDetailVO>('/wants', data),
  update: (id: number, data: WantedUpsertPayload) => put<WantedDetailVO>(`/wants/${id}`, data),
  remove: (id: number) => del<void>(`/wants/${id}`),
  submit: (id: number) => post<WantedDetailVO>(`/wants/${id}/submit`),
  offShelf: (id: number) => post<WantedDetailVO>(`/wants/${id}/off-shelf`),
  /** 卖家向求购提出订单（报价） */
  createOrder: (id: number, data: WantedOrderPayload) => post<OrderVO>(`/wants/${id}/orders`, data),
  mine: (params: { status?: WantStatus | ''; page?: number; size?: number }) =>
    get<PageResult<WantedCardVO>>('/me/wants', params as Record<string, unknown>)
}
