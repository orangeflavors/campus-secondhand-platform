<template>
  <div class="me-page wants-page">
    <header class="page-head">
      <div>
        <h1 class="page-title">我的求购</h1>
        <p class="page-subtitle">管理你发布的求购需求，追踪审核进度，及时处理卖家报价与成交。</p>
      </div>
      <div class="head-actions">
        <el-button :loading="loading" @click="loadWants">
          <el-icon><Refresh /></el-icon>
          刷新
        </el-button>
        <el-button type="primary" @click="router.push('/wants/publish')">
          <el-icon><Plus /></el-icon>
          发布求购
        </el-button>
      </div>
    </header>

    <div class="surface tabs-bar">
      <el-tabs v-model="activeStatus" class="status-tabs">
        <el-tab-pane v-for="tab in statusTabs" :key="tab.value" :label="tab.label" :name="tab.value" />
      </el-tabs>
    </div>

    <div v-loading="loading" class="wants-panel">
      <div v-if="wants.length" class="want-list">
        <article v-for="want in wants" :key="want.id" class="want-row">
          <router-link :to="`/wants/${want.id}`" class="cover">
            <el-image v-if="want.coverUrl" :src="want.coverUrl" fit="cover" class="cover-img">
              <template #error>
                <div class="cover-fallback"><el-icon><Sell /></el-icon></div>
              </template>
            </el-image>
            <div v-else class="cover-fallback"><el-icon><Sell /></el-icon></div>
            <span class="condition">{{ want.conditionText }}</span>
          </router-link>

          <div class="want-main">
            <div class="title-line">
              <router-link :to="`/wants/${want.id}`" class="want-title" :title="want.title">
                {{ want.title }}
              </router-link>
              <StatusTag kind="want" :value="want.status" :text="want.statusText" />
              <el-tooltip v-if="want.status === 'REJECTED'" content="点击查看审核驳回原因" placement="top">
                <span class="reason-entry" @click="openReason(want)">
                  <el-tag type="danger" effect="plain" size="small">查看驳回原因</el-tag>
                </span>
              </el-tooltip>
            </div>

            <div class="want-meta">
              <span>{{ want.categoryName }}</span>
              <span class="dot">·</span>
              <span>可接受 {{ want.conditionText }}</span>
              <template v-if="want.handoverArea">
                <span class="dot">·</span>
                <span>{{ want.handoverArea }}</span>
              </template>
            </div>

            <div class="want-stats">
              <span class="want-budget">
                <span class="budget-label">预算上限</span>
                {{ formatPrice(want.budgetMax) }}
              </span>
              <span>
                <el-icon><Clock /></el-icon>
                {{ want.listedAt ? `发布于 ${formatDateTime(want.listedAt)}` : `创建于 ${formatDateTime(want.createdAt)}` }}
              </span>
            </div>

            <p v-if="want.status === 'OPEN'" class="open-tip muted small">
              求购中不可直接编辑；如需修改请先下架，再编辑并重新提交审核。
            </p>
          </div>

          <div class="want-actions">
            <el-button size="small" @click="router.push(`/wants/${want.id}`)">查看</el-button>
            <el-button
              v-if="canEdit(want)"
              size="small"
              @click="router.push({ name: 'want-edit', params: { id: want.id } })"
            >
              <el-icon><Edit /></el-icon>
              编辑
            </el-button>
            <el-button
              v-if="canSubmit(want)"
              size="small"
              type="primary"
              :loading="actingId === want.id"
              @click="submitWant(want)"
            >
              提交审核
            </el-button>
            <el-button
              v-if="canOffShelf(want)"
              size="small"
              :loading="actingId === want.id"
              @click="offShelfWant(want)"
            >
              下架
            </el-button>
            <el-button size="small" type="primary" plain @click="goReceivedOrders(want)">
              收到的订单
            </el-button>
            <el-button
              v-if="canDelete(want)"
              size="small"
              type="danger"
              plain
              :loading="actingId === want.id"
              @click="deleteWant(want)"
            >
              删除
            </el-button>
          </div>
        </article>
      </div>

      <EmptyState
        v-else-if="!loading"
        :description="emptyDescription"
        :action-text="emptyActionText"
        :image-size="100"
        @action="handleEmptyAction"
      />
    </div>

    <AppPagination v-model:page="page" :size="pageSize" :total="total" @change="loadWants" />

    <el-dialog v-model="reasonVisible" title="审核驳回原因" width="min(520px, 92vw)">
      <div v-loading="reasonLoading" class="reason-body">
        <p class="reason-title">{{ reasonWant?.title || '' }}</p>
        <p class="reason-text">{{ rejectReason || '平台未提供具体的驳回说明，请参考站内通知或联系管理员。' }}</p>
      </div>
      <template #footer>
        <el-button @click="reasonVisible = false">关闭</el-button>
        <el-button v-if="reasonWant && canEdit(reasonWant)" type="primary" @click="goEditFromReason">
          去修改
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { wantApi } from '@/api/want'
import { wantStatusLabels } from '@/utils/dict'
import {
  WANT_STATUSES,
  canDeleteWant,
  canEditWant,
  canOffShelfWant,
  canSubmitWant,
  isWantStatus
} from '@/utils/want'
import { formatDateTime, formatPrice } from '@/utils/format'
import type { WantedCardVO, WantStatus } from '@/types'
import AppPagination from '@/components/AppPagination.vue'
import EmptyState from '@/components/EmptyState.vue'
import StatusTag from '@/components/StatusTag.vue'

const router = useRouter()

const statusTabs: { value: string; label: string }[] = [
  { value: 'ALL', label: '全部' },
  ...WANT_STATUSES.map((status) => ({ value: status, label: wantStatusLabels[status] }))
]

const activeStatus = ref('ALL')
const wants = ref<WantedCardVO[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = 8
const loading = ref(false)
const actingId = ref<number | null>(null)

const reasonVisible = ref(false)
const reasonLoading = ref(false)
const reasonWant = ref<WantedCardVO | null>(null)
const rejectReason = ref('')

let requestSeq = 0

const currentTabLabel = computed(
  () => statusTabs.find((tab) => tab.value === activeStatus.value)?.label || '全部'
)

const emptyDescription = computed(() =>
  activeStatus.value === 'ALL'
    ? '你还没有发布过求购，去发布第一条求购需求吧'
    : `「${currentTabLabel.value}」状态下暂无求购`
)

const emptyActionText = computed(() => (activeStatus.value === 'ALL' ? '发布求购' : '查看全部求购'))

function canEdit(want: WantedCardVO): boolean {
  return canEditWant(want.status)
}

function canSubmit(want: WantedCardVO): boolean {
  return canSubmitWant(want.status)
}

function canOffShelf(want: WantedCardVO): boolean {
  return canOffShelfWant(want.status)
}

function canDelete(want: WantedCardVO): boolean {
  return canDeleteWant(want.status)
}

function currentStatusParam(): WantStatus | '' {
  if (activeStatus.value === 'ALL' || !isWantStatus(activeStatus.value)) return ''
  return activeStatus.value
}

async function loadWants(): Promise<void> {
  const seq = ++requestSeq
  loading.value = true
  try {
    const result = await wantApi.mine({
      status: currentStatusParam(),
      page: page.value,
      size: pageSize
    })
    if (seq !== requestSeq) return
    wants.value = result.records
    total.value = result.total
  } catch {
    /* 接口错误已由请求拦截器统一提示，保留当前列表 */
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

/** 状态变化或删除后当前页可能为空，回退到最后一个有效页 */
async function reloadSafely(): Promise<void> {
  await loadWants()
  if (wants.value.length === 0 && total.value > 0 && page.value > 1) {
    page.value = Math.max(1, Math.ceil(total.value / pageSize))
    await loadWants()
  }
}

async function submitWant(want: WantedCardVO): Promise<void> {
  actingId.value = want.id
  try {
    await wantApi.submit(want.id)
    ElMessage.success('已提交审核，请等待平台审核')
    await reloadSafely()
  } catch {
    /* 接口错误已由请求拦截器统一提示 */
  } finally {
    actingId.value = null
  }
}

async function offShelfWant(want: WantedCardVO): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确定下架求购「${want.title}」吗？下架后求购将从求购广场撤下，已收到的待确认报价会自动取消；你可以修改后重新提交审核。`,
      '下架求购',
      { type: 'warning', confirmButtonText: '确认下架', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  actingId.value = want.id
  try {
    await wantApi.offShelf(want.id)
    ElMessage.success('求购已下架，可在「已下架」中编辑后重新提交审核')
    await reloadSafely()
  } catch {
    /* 接口错误已由请求拦截器统一提示 */
  } finally {
    actingId.value = null
  }
}

async function deleteWant(want: WantedCardVO): Promise<void> {
  try {
    await ElMessageBox.confirm(
      `确定删除求购「${want.title}」吗？删除后不可恢复；如果该求购已产生过报价或订单记录，将无法删除。`,
      '删除求购',
      { type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  actingId.value = want.id
  try {
    await wantApi.remove(want.id)
    ElMessage.success('求购已删除')
    if (wants.value.length === 1 && page.value > 1) {
      page.value -= 1
    }
    await reloadSafely()
  } catch {
    /* 接口错误已由请求拦截器统一提示 */
  } finally {
    actingId.value = null
  }
}

function goReceivedOrders(want: WantedCardVO): void {
  void router.push({
    path: '/me/orders',
    query: { role: 'BUYER', source: 'DEMAND', wantId: String(want.id) }
  })
}

async function openReason(want: WantedCardVO): Promise<void> {
  reasonWant.value = want
  rejectReason.value = ''
  reasonVisible.value = true
  reasonLoading.value = true
  try {
    const detail = await wantApi.detail(want.id)
    rejectReason.value =
      detail.rejectReason || '平台未提供具体的驳回说明，请参考站内通知或联系管理员。'
  } catch {
    rejectReason.value = '驳回原因加载失败，请稍后重试。'
  } finally {
    reasonLoading.value = false
  }
}

function goEditFromReason(): void {
  const want = reasonWant.value
  if (!want) return
  reasonVisible.value = false
  void router.push({ name: 'want-edit', params: { id: want.id } })
}

function handleEmptyAction(): void {
  if (activeStatus.value === 'ALL') {
    void router.push('/wants/publish')
  } else {
    activeStatus.value = 'ALL'
  }
}

watch(activeStatus, () => {
  page.value = 1
  void loadWants()
})

onMounted(loadWants)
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
  gap: 8px;
  flex-wrap: wrap;
}

.tabs-bar {
  padding: 4px 16px 0;
}

.status-tabs :deep(.el-tabs__header) {
  margin: 0;
}

.status-tabs :deep(.el-tabs__nav-wrap::after) {
  height: 0;
}

.wants-panel {
  min-height: 200px;
}

.want-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.want-row {
  display: flex;
  gap: 16px;
  padding: 14px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 14px;
  transition: box-shadow 0.18s ease, border-color 0.18s ease;
}

.want-row:hover {
  border-color: #f0dec1;
  box-shadow: 0 8px 22px rgba(161, 98, 7, 0.08);
}

.cover {
  position: relative;
  width: 132px;
  height: 99px;
  flex-shrink: 0;
  overflow: hidden;
  border-radius: 10px;
  background: linear-gradient(135deg, #fff7e8, #f3faf6);
}

.cover-img {
  display: block;
  width: 100%;
  height: 100%;
}

.cover-fallback {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  font-size: 32px;
  color: #d9a441;
}

.condition {
  position: absolute;
  right: 8px;
  bottom: 8px;
  max-width: calc(100% - 16px);
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  padding: 1px 7px;
  border-radius: 9px;
  background: rgba(255, 255, 255, 0.9);
  font-size: 11px;
  color: #a16207;
}

.want-main {
  display: flex;
  flex: 1;
  min-width: 0;
  flex-direction: column;
  gap: 7px;
}

.title-line {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.want-title {
  max-width: 100%;
  overflow: hidden;
  color: var(--ink-900);
  font-size: 15px;
  font-weight: 600;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.reason-entry {
  cursor: pointer;
}

.want-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  font-size: 12px;
  color: var(--ink-500);
}

.dot {
  color: var(--ink-300);
}

.want-stats {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px;
  margin-top: auto;
  font-size: 12px;
  color: var(--ink-500);
}

.want-stats > span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.want-budget {
  color: #d97706;
  font-size: 16px;
  font-weight: 700;
  font-family: 'DIN Alternate', 'Helvetica Neue', Arial, sans-serif;
}

.budget-label {
  font-family: var(--el-font-family);
  font-size: 11px;
  font-weight: 400;
  color: var(--ink-500);
}

.open-tip {
  margin: 0;
  line-height: 1.6;
  color: #a16207;
}

.want-actions {
  display: grid;
  grid-template-columns: repeat(2, minmax(96px, auto));
  gap: 7px;
  align-content: start;
  flex-shrink: 0;
}

.want-actions .el-button {
  margin-left: 0;
  min-width: 0;
  justify-content: center;
}

.reason-body {
  min-height: 80px;
}

.reason-title {
  margin: 0 0 12px;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-900);
}

.reason-text {
  margin: 0;
  padding: 12px 14px;
  border-radius: 10px;
  background: var(--brand-50);
  font-size: 13px;
  line-height: 1.8;
  color: var(--ink-700);
  word-break: break-word;
}

@media (max-width: 980px) {
  .want-row {
    flex-wrap: wrap;
  }

  .want-actions {
    width: 100%;
    grid-template-columns: repeat(3, minmax(0, 1fr));
    padding-top: 10px;
    border-top: 1px dashed var(--line);
  }
}

@media (max-width: 768px) {
  .page-head {
    flex-direction: column;
    align-items: stretch;
  }

  .head-actions {
    justify-content: flex-end;
  }

  .cover {
    width: 104px;
    height: 78px;
  }

  .want-actions {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .tabs-bar {
    padding: 4px 10px 0;
  }
}
</style>
