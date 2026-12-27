<template>
  <div class="me-page orders-page">
    <header class="page-head">
      <div>
        <h1 class="page-title">我的订单</h1>
        <p class="page-subtitle">
          查看商品与求购订单，按可执行的操作处理待确认请求、报价撤回与线下交付。
        </p>
      </div>
      <div class="head-actions">
        <span v-if="!loading" class="count-pill">共 {{ orders.length }} 笔</span>
        <el-button :loading="loading" @click="loadOrders">
          <el-icon><Refresh /></el-icon>
          刷新
        </el-button>
      </div>
    </header>

    <div class="surface filter-bar">
      <el-tabs v-model="activeRole" class="role-tabs">
        <el-tab-pane name="BUYER">
          <template #label>
            <span class="tab-label"><el-icon><List /></el-icon>我买到的</span>
          </template>
        </el-tab-pane>
        <el-tab-pane name="SELLER">
          <template #label>
            <span class="tab-label"><el-icon><Goods /></el-icon>我卖出的</span>
          </template>
        </el-tab-pane>
      </el-tabs>

      <div class="filter-actions">
        <el-select v-model="sourceFilter" class="source-select" placeholder="全部来源">
          <el-option
            v-for="option in sourceOptions"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
        <el-select v-model="statusFilter" class="status-select" placeholder="全部状态">
          <el-option
            v-for="option in statusOptions"
            :key="option.value"
            :label="option.label"
            :value="option.value"
          />
        </el-select>
      </div>
    </div>

    <div v-if="effectiveWantId !== null" class="surface want-filter-banner">
      <el-icon><Sell /></el-icon>
      <span>仅展示求购 <strong>#{{ effectiveWantId }}</strong> 收到的订单</span>
      <span class="muted small banner-hint">
        卖家向你提出的报价会显示在这里；接受其中一份后，其余待确认报价会自动取消。
      </span>
      <span class="spacer" />
      <el-button text type="primary" @click="clearWantFilter">查看全部求购订单</el-button>
    </div>

    <div v-loading="loading" class="orders-panel">
      <div v-if="orders.length" class="orders-list">
        <OrderCard v-for="order in orders" :key="order.id" :order="order">
          <template #actions>
            <el-button
              v-if="order.actions.canAccept"
              size="small"
              type="primary"
              :loading="actionId === order.id"
              @click="acceptOrder(order)"
            >
              {{ acceptActionLabel(order) }}
            </el-button>
            <el-button
              v-if="order.actions.canReject"
              size="small"
              :disabled="actionId === order.id"
              @click="openReasonDialog(order, 'reject')"
            >
              {{ rejectActionLabel(order) }}
            </el-button>
            <el-button
              v-if="order.actions.canCancel"
              size="small"
              :disabled="actionId === order.id"
              @click="openReasonDialog(order, 'cancel')"
            >
              {{ cancelActionLabel(order) }}
            </el-button>
            <el-button
              v-if="order.actions.canConfirm"
              size="small"
              type="success"
              :loading="actionId === order.id"
              @click="confirmOrder(order)"
            >
              确认交付
            </el-button>
            <el-button
              v-if="order.actions.canReview"
              size="small"
              type="warning"
              plain
              @click="goDetail(order)"
            >
              去评价
            </el-button>
            <el-button size="small" plain @click="goDetail(order)">查看详情</el-button>
          </template>
        </OrderCard>
      </div>

      <EmptyState
        v-else-if="!loading"
        :description="emptyDescription"
        action-text="刷新列表"
        :image-size="100"
        @action="loadOrders"
      />
    </div>

    <el-dialog
      v-model="reasonDialogVisible"
      :title="reasonDialogTitle"
      width="min(480px, 92vw)"
      :close-on-click-modal="false"
    >
      <p class="dialog-hint">{{ reasonDialogHint }}</p>
      <div v-if="reasonMode === 'cancel' && !isWithdrawDialog" class="preset-row">
        <el-button
          v-for="preset in cancelReasonPresets"
          :key="preset"
          size="small"
          round
          @click="actionReason = preset"
        >
          {{ preset }}
        </el-button>
      </div>
      <el-input
        v-model="actionReason"
        type="textarea"
        :rows="4"
        maxlength="200"
        show-word-limit
        :placeholder="reasonPlaceholder"
      />
      <p class="dialog-tip">理由需为 2-200 字，提交后将通知对方。</p>
      <template #footer>
        <el-button @click="reasonDialogVisible = false">再想想</el-button>
        <el-button
          :type="reasonMode === 'reject' ? 'danger' : 'warning'"
          :loading="reasonSubmitting"
          @click="submitReason"
        >
          {{ reasonConfirmText }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { orderApi } from '@/api/order'
import { cancelReasonPresets, orderStatusLabels } from '@/utils/dict'
import type { OrderSourceType, OrderStatus, OrderVO } from '@/types'
import EmptyState from '@/components/EmptyState.vue'
import OrderCard from '@/components/OrderCard.vue'

type OrderRole = 'BUYER' | 'SELLER'
type ReasonMode = 'reject' | 'cancel'

const SOURCE_VALUES: OrderSourceType[] = ['ITEM', 'DEMAND']
const ORDER_STATUS_VALUES = Object.keys(orderStatusLabels) as OrderStatus[]

const route = useRoute()
const router = useRouter()

function queryString(value: unknown): string {
  if (Array.isArray(value)) {
    const first = value[0]
    return first === null || first === undefined ? '' : String(first)
  }
  return value === null || value === undefined ? '' : String(value)
}

function parsePositiveInt(value: string): number | null {
  if (!/^\d+$/.test(value)) return null
  const parsed = Number(value)
  return Number.isInteger(parsed) && parsed > 0 ? parsed : null
}

function parseSource(value: string): OrderSourceType | '' {
  return (SOURCE_VALUES as string[]).includes(value) ? (value as OrderSourceType) : ''
}

function parseStatus(value: string): OrderStatus | '' {
  return (ORDER_STATUS_VALUES as string[]).includes(value) ? (value as OrderStatus) : ''
}

const activeRole = ref<string>(queryString(route.query.role) === 'SELLER' ? 'SELLER' : 'BUYER')
const sourceFilter = ref<OrderSourceType | ''>(parseSource(queryString(route.query.source)))
const statusFilter = ref<OrderStatus | ''>(parseStatus(queryString(route.query.status)))
const wantIdFilter = ref<number | null>(parsePositiveInt(queryString(route.query.wantId)))

const orders = ref<OrderVO[]>([])
const loading = ref(false)
const actionId = ref<number | null>(null)

const reasonDialogVisible = ref(false)
const reasonMode = ref<ReasonMode>('reject')
const reasonTarget = ref<OrderVO | null>(null)
const actionReason = ref('')
const reasonSubmitting = ref(false)

let requestSeq = 0

const statusOptions: { value: OrderStatus | ''; label: string }[] = [
  { value: '', label: '全部状态' },
  ...(Object.entries(orderStatusLabels) as [OrderStatus, string][]).map(([value, label]) => ({
    value,
    label
  }))
]

const sourceOptions: { value: OrderSourceType | ''; label: string }[] = [
  { value: '', label: '全部来源' },
  { value: 'ITEM', label: '商品订单' },
  { value: 'DEMAND', label: '求购订单' }
]

const currentRole = computed<OrderRole>(() => (activeRole.value === 'SELLER' ? 'SELLER' : 'BUYER'))

/** 仅当处在「买家 + 求购订单」上下文时，才启用以求购维度过滤收到的订单 */
const effectiveWantId = computed<number | null>(() => {
  if (wantIdFilter.value === null) return null
  if (currentRole.value !== 'BUYER' || sourceFilter.value !== 'DEMAND') return null
  return wantIdFilter.value
})

const emptyDescription = computed(() => {
  const roleText = currentRole.value === 'SELLER' ? '卖出' : '买到'
  const kindText =
    sourceFilter.value === 'DEMAND' ? '求购' : sourceFilter.value === 'ITEM' ? '商品' : ''
  if (effectiveWantId.value !== null) {
    return statusFilter.value ? '该求购当前状态下暂无订单' : '该求购还没有收到的订单'
  }
  if (statusFilter.value) {
    return `当前筛选条件下暂无${roleText}的${kindText}订单`
  }
  return `还没有${roleText}的${kindText}订单`
})

function isDemandPendingBuyer(order: OrderVO): boolean {
  return order.sourceType === 'DEMAND' && order.status === 'PENDING_BUYER'
}

function isSellerWithdraw(order: OrderVO): boolean {
  return isDemandPendingBuyer(order) && order.myRole === 'SELLER'
}

function acceptActionLabel(order: OrderVO): string {
  return isDemandPendingBuyer(order) ? '接受报价' : '接受'
}

function rejectActionLabel(order: OrderVO): string {
  return isDemandPendingBuyer(order) ? '拒绝报价' : '拒绝'
}

function cancelActionLabel(order: OrderVO): string {
  return isSellerWithdraw(order) ? '撤回报价' : '取消订单'
}

const isWithdrawDialog = computed(
  () =>
    reasonMode.value === 'cancel' &&
    !!reasonTarget.value &&
    isSellerWithdraw(reasonTarget.value)
)

const reasonDialogTitle = computed(() => {
  if (reasonMode.value === 'reject') {
    return reasonTarget.value && isDemandPendingBuyer(reasonTarget.value)
      ? '拒绝求购报价'
      : '拒绝购买请求'
  }
  return isWithdrawDialog.value ? '撤回报价' : '取消订单'
})

const reasonDialogHint = computed(() => {
  if (reasonMode.value === 'reject') {
    return reasonTarget.value && isDemandPendingBuyer(reasonTarget.value)
      ? '拒绝后该报价请求将被取消，并通知卖家。求购仍开放时其他卖家可以继续报价，请说明拒绝原因。'
      : '拒绝后该购买请求将被取消，并通知买家。请说明拒绝原因。'
  }
  if (isWithdrawDialog.value) {
    return '撤回后该报价将失效并通知买家。求购仍开放时，你可以重新向求购人提出订单。'
  }
  if (reasonTarget.value?.sourceType === 'DEMAND') {
    return '取消后该求购订单将关闭，求购需求会恢复为求购中，可继续接收卖家报价。'
  }
  return '取消后订单将关闭，商品状态以服务端处理结果为准。'
})

const reasonPlaceholder = computed(() => {
  if (reasonMode.value === 'reject') {
    return reasonTarget.value && isDemandPendingBuyer(reasonTarget.value)
      ? '请说明拒绝该报价的原因（2-200 字）'
      : '请说明拒绝原因（2-200 字）'
  }
  return isWithdrawDialog.value ? '请说明撤回报价的原因（2-200 字）' : '请说明取消原因（2-200 字）'
})

const reasonConfirmText = computed(() => {
  if (reasonMode.value === 'reject') {
    return reasonTarget.value && isDemandPendingBuyer(reasonTarget.value)
      ? '确认拒绝报价'
      : '确认拒绝'
  }
  return isWithdrawDialog.value ? '确认撤回' : '确认取消'
})

function syncQuery(): void {
  const query: Record<string, string> = {}
  if (activeRole.value === 'SELLER') query.role = 'SELLER'
  if (sourceFilter.value) query.source = sourceFilter.value
  if (statusFilter.value) query.status = statusFilter.value
  if (effectiveWantId.value !== null) query.wantId = String(effectiveWantId.value)
  void router.replace({ path: route.path, query })
}

async function loadOrders(): Promise<void> {
  const seq = ++requestSeq
  loading.value = true
  try {
    const list = await orderApi.list({
      role: currentRole.value,
      status: statusFilter.value || undefined,
      source: sourceFilter.value || undefined
    })
    if (seq !== requestSeq) return
    let rows: OrderVO[] = Array.isArray(list) ? list : []
    // 双重保险：后端未按 source 过滤时，前端仍只展示对应来源的订单
    if (sourceFilter.value === 'DEMAND') {
      rows = rows.filter((order) => order.sourceType === 'DEMAND')
    } else if (sourceFilter.value === 'ITEM') {
      rows = rows.filter((order) => order.sourceType !== 'DEMAND')
    }
    if (effectiveWantId.value !== null) {
      rows = rows.filter((order) => order.demand?.id === effectiveWantId.value)
    }
    orders.value = rows
  } catch {
    /* 接口错误已由请求拦截器统一提示，保留当前列表 */
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function clearWantFilter(): void {
  wantIdFilter.value = null
}

async function runAction(
  orderId: number,
  action: () => Promise<OrderVO>,
  successMessage: string
): Promise<void> {
  actionId.value = orderId
  try {
    await action()
    ElMessage.success(successMessage)
    await loadOrders()
  } catch {
    /* 接口错误已由请求拦截器统一提示 */
  } finally {
    actionId.value = null
  }
}

async function acceptOrder(order: OrderVO): Promise<void> {
  const demandQuote = isDemandPendingBuyer(order)
  try {
    await ElMessageBox.confirm(
      demandQuote
        ? `确认接受订单 ${order.orderNo} 的求购报价吗？接受后该求购的其他待确认报价将自动取消，订单进入待交付阶段。`
        : `确认接受订单 ${order.orderNo} 的购买请求吗？接受后商品将被锁定，其他待确认请求会自动取消。`,
      demandQuote ? '接受求购报价' : '接受购买请求',
      {
        type: 'warning',
        confirmButtonText: demandQuote ? '确认接受报价' : '确认接受',
        cancelButtonText: '再想想'
      }
    )
  } catch {
    return
  }
  await runAction(
    order.id,
    () => orderApi.accept(order.id),
    demandQuote ? '已接受该求购报价，请与卖家约定交付' : '已接受该购买请求'
  )
}

async function confirmOrder(order: OrderVO): Promise<void> {
  try {
    await ElMessageBox.confirm(
      '请确认你已当面验货并完成线下交付。双方都确认后，订单才会标记为已完成。',
      '确认交付',
      { type: 'warning', confirmButtonText: '确认已交付', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  await runAction(order.id, () => orderApi.confirm(order.id), '已确认交付')
}

function openReasonDialog(order: OrderVO, mode: ReasonMode): void {
  reasonTarget.value = order
  reasonMode.value = mode
  actionReason.value = ''
  reasonDialogVisible.value = true
}

async function submitReason(): Promise<void> {
  const target = reasonTarget.value
  if (!target) return
  const reason = actionReason.value.trim()
  if (reason.length < 2 || reason.length > 200) {
    ElMessage.warning('请填写 2-200 字的理由')
    return
  }

  const withdraw = isWithdrawDialog.value
  const demandQuote = isDemandPendingBuyer(target)
  reasonSubmitting.value = true
  try {
    if (reasonMode.value === 'reject') {
      await orderApi.reject(target.id, reason)
      ElMessage.success(demandQuote ? '已拒绝该求购报价' : '已拒绝该购买请求')
    } else {
      await orderApi.cancel(target.id, reason)
      ElMessage.success(withdraw ? '报价已撤回' : '订单已取消')
    }
    reasonDialogVisible.value = false
    await loadOrders()
  } catch {
    /* 接口错误已由请求拦截器统一提示 */
  } finally {
    reasonSubmitting.value = false
  }
}

function goDetail(order: OrderVO): void {
  void router.push(`/me/orders/${order.id}`)
}

watch([activeRole, statusFilter, sourceFilter, wantIdFilter], () => {
  syncQuery()
  void loadOrders()
})

onMounted(loadOrders)
</script>

<style scoped>
.me-page {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
}

.page-title {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  color: var(--ink-900);
}

.page-subtitle {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--ink-500);
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.count-pill {
  padding: 5px 12px;
  border-radius: 999px;
  background: var(--brand-100);
  font-size: 12px;
  color: var(--brand-700);
}

.filter-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 4px 16px;
}

.role-tabs {
  flex: 1;
  min-width: 0;
}

.role-tabs :deep(.el-tabs__header) {
  margin: 0;
}

.role-tabs :deep(.el-tabs__nav-wrap::after) {
  height: 0;
}

.tab-label {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.filter-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.source-select {
  width: 132px;
}

.status-select {
  width: 158px;
}

.want-filter-banner {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  padding: 11px 16px;
  border-color: #f0e2c8;
  background: #fffaf1;
  color: #8a5b11;
  font-size: 13px;
}

.want-filter-banner > .el-icon {
  color: #d9a441;
  font-size: 16px;
}

.want-filter-banner .banner-hint {
  color: #a98448;
}

.orders-panel {
  min-height: 220px;
}

.orders-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.orders-list :deep(.order-actions) {
  flex-wrap: wrap;
}

.orders-list :deep(.order-actions .el-button) {
  margin-left: 0;
}

.dialog-hint {
  margin: 0 0 12px;
  font-size: 13px;
  line-height: 1.7;
  color: var(--ink-500);
}

.preset-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 12px;
}

.preset-row .el-button {
  margin-left: 0;
}

.dialog-tip {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--ink-300);
}

@media (max-width: 768px) {
  .page-head {
    flex-direction: column;
    align-items: stretch;
  }

  .head-actions {
    justify-content: flex-end;
  }

  .filter-bar {
    flex-direction: column;
    align-items: stretch;
    gap: 10px;
    padding: 10px 12px;
  }

  .filter-actions {
    justify-content: flex-end;
  }

  .source-select,
  .status-select {
    width: 100%;
  }

  .filter-actions :deep(.el-select) {
    flex: 1;
  }
}
</style>
