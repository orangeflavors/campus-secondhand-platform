import type { WantStatus } from '@/types'

/** 我的求购状态页签顺序（与业务状态流转一致） */
export const WANT_STATUSES: WantStatus[] = [
  'DRAFT',
  'PENDING',
  'OPEN',
  'IN_PROGRESS',
  'FULFILLED',
  'REJECTED',
  'OFF_SHELF',
  'VIOLATED'
]

/** 仅草稿、驳回、已下架的求购可直接编辑（OPEN 需先下架再编辑重审） */
export const WANT_EDITABLE_STATUSES: WantStatus[] = ['DRAFT', 'REJECTED', 'OFF_SHELF']
/** 可提交审核的状态 */
export const WANT_SUBMITTABLE_STATUSES: WantStatus[] = ['DRAFT', 'REJECTED', 'OFF_SHELF']

export function isWantStatus(value: string): value is WantStatus {
  return (WANT_STATUSES as string[]).includes(value)
}

export function canEditWant(status: WantStatus): boolean {
  return WANT_EDITABLE_STATUSES.includes(status)
}

export function canSubmitWant(status: WantStatus): boolean {
  return WANT_SUBMITTABLE_STATUSES.includes(status)
}

export function canOffShelfWant(status: WantStatus): boolean {
  return status === 'OPEN'
}

export function canDeleteWant(status: WantStatus): boolean {
  return WANT_SUBMITTABLE_STATUSES.includes(status)
}
