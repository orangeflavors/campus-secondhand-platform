<template>
  <div class="admin-page">
    <div class="page-head">
      <div class="head-text">
        <h1 class="page-title">求购审核</h1>
        <p class="page-desc">审核待发布的求购需求，处理违规求购，并查看求购完整资料。</p>
      </div>
      <div class="head-actions">
        <el-tag type="warning" effect="plain" round>当前列表共 {{ total }} 条</el-tag>
      </div>
    </div>

    <div class="surface filter-surface">
      <el-tabs
        :model-value="activeTab"
        class="status-tabs"
        @update:model-value="handleTabUpdate"
      >
        <el-tab-pane v-for="tab in tabs" :key="tab.value" :label="tab.label" :name="tab.value" />
      </el-tabs>

      <div class="toolbar search-toolbar">
        <el-input
          v-model="keyword"
          clearable
          class="keyword-input"
          placeholder="搜索求购标题或求购人昵称"
          @keyup.enter="handleSearch"
          @clear="handleSearch"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-button type="primary" @click="handleSearch">
          <el-icon><Search /></el-icon>
          <span>搜索</span>
        </el-button>
        <el-button @click="handleReset">重置</el-button>
        <div class="spacer" />
        <el-button text :loading="loading" @click="loadWants">
          <el-icon><Refresh /></el-icon>
          <span>刷新</span>
        </el-button>
      </div>
    </div>

    <div class="surface table-surface">
      <el-table v-loading="loading" :data="wants" row-key="id" class="audit-table">
        <el-table-column label="封面" width="78">
          <template #default="{ row }">
            <el-image
              v-if="row.coverUrl"
              :src="row.coverUrl"
              fit="cover"
              class="cover-thumb"
              :preview-src-list="[row.coverUrl]"
              preview-teleported
            >
              <template #error>
                <div class="thumb-fallback">
                  <el-icon><Sell /></el-icon>
                </div>
              </template>
            </el-image>
            <div v-else class="thumb-fallback thumb-placeholder">
              <el-icon><Sell /></el-icon>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="求购" min-width="230">
          <template #default="{ row }">
            <div class="item-cell">
              <span class="item-title" :title="row.title">{{ row.title }}</span>
              <span class="muted small">求购编号 #{{ row.id }}</span>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="求购人" min-width="140">
          <template #default="{ row }">
            <div class="buyer-cell">
              <UserAvatar :size="26" :nickname="row.buyerNickname" />
              <span class="buyer-name" :title="row.buyerNickname">{{ row.buyerNickname }}</span>
              <el-tooltip
                v-if="row.buyerAuthStatus === 'VERIFIED'"
                content="已完成校园认证"
                placement="top"
              >
                <el-icon class="verified"><CircleCheckFilled /></el-icon>
              </el-tooltip>
            </div>
          </template>
        </el-table-column>

        <el-table-column label="预算上限" width="112">
          <template #default="{ row }">
            <span class="budget-text" :class="{ 'is-free': row.budgetMax === 0 }">
              {{ formatPrice(row.budgetMax) }}
            </span>
          </template>
        </el-table-column>

        <el-table-column prop="categoryName" label="分类" width="104" show-overflow-tooltip />

        <el-table-column prop="conditionText" label="可接受成色" width="120" show-overflow-tooltip />

        <el-table-column prop="handoverArea" label="交付区域" width="108" show-overflow-tooltip />

        <el-table-column label="提交时间" width="150">
          <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
        </el-table-column>

        <el-table-column label="状态" width="108">
          <template #default="{ row }">
            <StatusTag kind="want" :value="row.status" :text="row.statusText" />
          </template>
        </el-table-column>

        <el-table-column label="操作" width="242" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" link @click="openDetail(row)">详情</el-button>
            <el-button
              v-if="canAudit(row.status)"
              size="small"
              type="success"
              link
              :loading="busyId === row.id"
              @click="approveWant(row)"
            >
              批准
            </el-button>
            <el-button
              v-if="canAudit(row.status)"
              size="small"
              type="danger"
              link
              @click="openReject(row)"
            >
              驳回
            </el-button>
            <el-button
              v-if="canTakedown(row.status)"
              size="small"
              type="warning"
              link
              @click="openTakedown(row)"
            >
              违规下架
            </el-button>
          </template>
        </el-table-column>

        <template #empty>
          <EmptyState description="当前筛选条件下暂无求购" :image-size="90" />
        </template>
      </el-table>

      <AppPagination
        v-model:page="page"
        :size="pageSize"
        :total="total"
        @change="handlePageChange"
      />
    </div>

    <el-drawer
      v-model="detailVisible"
      :with-header="false"
      size="min(620px, 94vw)"
      class="detail-drawer"
      @closed="onDetailClosed"
    >
      <div v-if="selected" class="drawer-body">
        <div class="drawer-head">
          <el-image
            v-if="selected.coverUrl"
            :src="selected.coverUrl"
            fit="cover"
            class="drawer-cover"
          >
            <template #error>
              <div class="thumb-fallback large">
                <el-icon><Sell /></el-icon>
              </div>
            </template>
          </el-image>
          <div v-else class="drawer-cover drawer-cover-placeholder">
            <el-icon><Sell /></el-icon>
          </div>
          <div class="drawer-head-main">
            <div class="drawer-title-row">
              <h3 class="drawer-title">{{ selected.title }}</h3>
              <StatusTag kind="want" :value="selected.status" :text="selected.statusText" />
            </div>
            <p class="muted drawer-meta">
              求购编号 #{{ selected.id }} · {{ selected.categoryName }} ·
              {{ formatDateTime(selected.createdAt) }}
            </p>
            <div class="drawer-budget">
              <span class="muted small">预算上限</span>
              {{ formatPrice(selected.budgetMax) }}
            </div>
          </div>
          <el-button text circle class="drawer-close" @click="detailVisible = false">
            <el-icon><Close /></el-icon>
          </el-button>
        </div>

        <el-alert
          v-if="selected.rejectReason"
          type="error"
          :closable="false"
          show-icon
          title="审核驳回原因"
          :description="selected.rejectReason"
          class="reject-alert"
        />

        <el-descriptions :column="2" border size="small" class="detail-desc">
          <el-descriptions-item label="求购人">{{ selected.buyerNickname || '—' }}</el-descriptions-item>
          <el-descriptions-item label="求购人认证">
            <StatusTag kind="auth" :value="selected.buyerAuthStatus || 'UNVERIFIED'" />
          </el-descriptions-item>
          <el-descriptions-item label="可接受成色">
            {{ selected.conditionText || '—' }}
          </el-descriptions-item>
          <el-descriptions-item label="交付区域">
            {{ selected.handoverArea || '面议' }}
          </el-descriptions-item>
          <el-descriptions-item label="提交时间">
            {{ formatDateTime(selected.createdAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="审核时间">
            {{ formatDateTime(selected.auditAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="上架时间">
            {{ formatDateTime(selected.listedAt) }}
          </el-descriptions-item>
          <el-descriptions-item label="当前状态">
            <StatusTag kind="want" :value="selected.status" :text="selected.statusText" />
          </el-descriptions-item>
        </el-descriptions>

        <section class="drawer-section">
          <h4 class="section-heading">求购说明</h4>
          <p class="description-text">{{ selected.description || '求购人暂未填写求购说明' }}</p>
        </section>

        <section class="drawer-section">
          <h4 class="section-heading">参考图片</h4>
          <div v-if="detailImages.length" class="image-grid">
            <el-image
              v-for="(image, index) in detailImages"
              :key="`${image}-${index}`"
              :src="image"
              fit="cover"
              class="gallery-image"
              :preview-src-list="detailImages"
              :initial-index="index"
              preview-teleported
            >
              <template #error>
                <div class="gallery-fallback">
                  <el-icon><Picture /></el-icon>
                </div>
              </template>
            </el-image>
          </div>
          <EmptyState v-else description="求购人未上传参考图片" :image-size="70" />
        </section>

        <section class="drawer-section">
          <h4 class="section-heading">求购人信息</h4>
          <div class="buyer-card">
            <UserAvatar :size="44" :nickname="selected.buyerNickname" />
            <div class="buyer-card-main">
              <div class="buyer-card-name">
                <strong>{{ selected.buyerNickname || '—' }}</strong>
                <StatusTag kind="auth" :value="selected.buyerAuthStatus || 'UNVERIFIED'" />
              </div>
              <p class="muted small">
                求购人编号 #{{ selected.buyerId }} · 联系方式仅在交易双方之间按平台规则展示
              </p>
            </div>
          </div>
        </section>

        <section class="drawer-section">
          <h4 class="section-heading">审核信息</h4>
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="审核状态">
              <StatusTag kind="want" :value="selected.status" :text="selected.statusText" />
            </el-descriptions-item>
            <el-descriptions-item label="提交时间">
              {{ formatDateTime(selected.createdAt) }}
            </el-descriptions-item>
            <el-descriptions-item label="审核时间">
              {{ formatDateTime(selected.auditAt) }}
            </el-descriptions-item>
            <el-descriptions-item label="驳回原因">
              {{ selected.rejectReason || '—' }}
            </el-descriptions-item>
          </el-descriptions>
        </section>
      </div>

      <template #footer>
        <div v-if="selected" class="drawer-footer">
          <el-button @click="detailVisible = false">关闭</el-button>
          <div class="spacer" />
          <el-button
            v-if="canTakedown(selected.status)"
            type="warning"
            plain
            @click="takedownFromDetail"
          >
            违规下架
          </el-button>
          <el-button
            v-if="canAudit(selected.status)"
            type="danger"
            plain
            @click="rejectFromDetail"
          >
            驳回
          </el-button>
          <el-button
            v-if="canAudit(selected.status)"
            type="primary"
            :loading="busyId === selected.id"
            @click="approveFromDetail"
          >
            批准发布
          </el-button>
        </div>
      </template>
    </el-drawer>

    <el-dialog
      v-model="rejectVisible"
      title="驳回求购"
      width="min(520px, 94vw)"
      :close-on-click-modal="false"
      destroy-on-close
      @closed="onRejectClosed"
    >
      <p class="dialog-tip">
        驳回「{{ rejectTarget?.title }}」，求购人将收到驳回原因，可在修改后重新提交审核。
      </p>
      <el-form
        ref="rejectFormRef"
        :model="rejectForm"
        :rules="rejectRules"
        label-position="top"
      >
        <el-form-item label="驳回原因" prop="reason">
          <el-input
            v-model="rejectForm.reason"
            type="textarea"
            :rows="4"
            maxlength="200"
            show-word-limit
            placeholder="请说明驳回原因，便于求购人修改"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="rejectVisible = false">取消</el-button>
        <el-button type="danger" :loading="rejectSubmitting" @click="submitReject">
          确认驳回
        </el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="takedownVisible"
      title="违规下架求购"
      width="min(560px, 94vw)"
      :close-on-click-modal="false"
      destroy-on-close
      @closed="onTakedownClosed"
    >
      <p class="dialog-tip">
        违规下架「{{ takedownTarget?.title }}」。下架后该求购的待确认报价将自动取消；若存在已接受且未终结的订单，相关订单将转入争议处理并通知买卖双方。
      </p>
      <el-form
        ref="takedownFormRef"
        :model="takedownForm"
        :rules="takedownRules"
        label-position="top"
      >
        <el-form-item label="下架理由" prop="reason">
          <el-input
            v-model="takedownForm.reason"
            type="textarea"
            :rows="3"
            maxlength="500"
            show-word-limit
            placeholder="请说明违规事实与下架理由"
          />
        </el-form-item>
        <el-form-item label="规则依据" prop="ruleBasis">
          <el-input
            v-model="takedownForm.ruleBasis"
            type="textarea"
            :rows="2"
            maxlength="500"
            show-word-limit
            placeholder="选填，如《校园集市求购发布规范》第 3 条"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="takedownVisible = false">取消</el-button>
        <el-button type="warning" :loading="takedownSubmitting" @click="submitTakedown">
          确认下架
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import { adminWantApi } from '@/api/admin'
import type { AdminWantedVO, WantStatus } from '@/types'
import { wantStatusLabels } from '@/utils/dict'
import { formatDateTime, formatPrice } from '@/utils/format'
import AppPagination from '@/components/AppPagination.vue'
import EmptyState from '@/components/EmptyState.vue'
import StatusTag from '@/components/StatusTag.vue'
import UserAvatar from '@/components/UserAvatar.vue'

type AuditTab = WantStatus | 'ALL'

interface StatusTab {
  value: AuditTab
  label: string
}

interface RejectForm {
  reason: string
}

interface TakedownForm {
  reason: string
  ruleBasis: string
}

const tabs: StatusTab[] = [
  { value: 'PENDING', label: '待审核' },
  { value: 'ALL', label: '全部' },
  { value: 'OPEN', label: '求购中' },
  { value: 'IN_PROGRESS', label: '交易中' },
  { value: 'FULFILLED', label: '已满足' },
  { value: 'REJECTED', label: '已驳回' },
  { value: 'OFF_SHELF', label: '已下架' },
  { value: 'VIOLATED', label: '违规下架' }
]

const activeTab = ref<AuditTab>('PENDING')
const keyword = ref('')
const wants = ref<AdminWantedVO[]>([])
const total = ref(0)
const page = ref(1)
const pageSize = 10
const loading = ref(false)
const busyId = ref<number | null>(null)

let requestSeq = 0

function currentStatus(): WantStatus | '' {
  return activeTab.value === 'ALL' ? '' : activeTab.value
}

function handleTabUpdate(value: string | number): void {
  const next = tabs.find((tab) => tab.value === value)
  if (!next || next.value === activeTab.value) return
  activeTab.value = next.value
  page.value = 1
  void loadWants()
}

async function loadWants(): Promise<void> {
  const seq = (requestSeq += 1)
  loading.value = true
  try {
    const result = await adminWantApi.list({
      status: currentStatus(),
      keyword: keyword.value.trim() || undefined,
      page: page.value,
      size: pageSize
    })
    if (seq !== requestSeq) return
    wants.value = result.records
    total.value = result.total
  } catch {
    /* 接口错误由 request 拦截器统一提示，页面保留已有数据 */
  } finally {
    if (seq === requestSeq) loading.value = false
  }
}

function handleSearch(): void {
  page.value = 1
  void loadWants()
}

function handleReset(): void {
  keyword.value = ''
  page.value = 1
  void loadWants()
}

function handlePageChange(value: number): void {
  page.value = value
  void loadWants()
}

async function refreshAfterAction(): Promise<void> {
  if (wants.value.length === 1 && page.value > 1) {
    page.value -= 1
  }
  await loadWants()
}

function canAudit(status?: WantStatus | null): boolean {
  return status === 'PENDING'
}

function canTakedown(status?: WantStatus | null): boolean {
  // 违规处置优先于交易结果：除已违规下架外均可执行，已满足的求购也可被追溯处置
  return !!status && status !== 'VIOLATED'
}

/* ------------------------------- 详情抽屉 ------------------------------- */

const detailVisible = ref(false)
const selected = ref<AdminWantedVO | null>(null)

function openDetail(row: AdminWantedVO): void {
  selected.value = row
  detailVisible.value = true
}

function onDetailClosed(): void {
  selected.value = null
}

const detailImages = computed<string[]>(() => {
  const images = selected.value?.images ?? []
  if (images.length) return images
  const cover = selected.value?.coverUrl
  return cover ? [cover] : []
})

/* ------------------------------- 同步更新 ------------------------------- */

/** 将接口返回的最新求购对象合并到列表和详情抽屉；兼容接口返回空数据的情况 */
function syncWant(updated: AdminWantedVO | null | undefined, targetId: number): void {
  if (!updated || typeof updated !== 'object') return
  const index = wants.value.findIndex((item) => item.id === targetId)
  if (index >= 0) {
    wants.value[index] = { ...wants.value[index], ...updated }
  }
  if (selected.value?.id === targetId) {
    selected.value = { ...selected.value, ...updated }
  }
}

/** 接口未返回对象时的本地状态兜底，随后仍会刷新列表 */
function applyLocalStatus(targetId: number, status: WantStatus): void {
  const patch: Partial<AdminWantedVO> = {
    status,
    statusText: wantStatusLabels[status]
  }
  const index = wants.value.findIndex((item) => item.id === targetId)
  if (index >= 0) {
    wants.value[index] = { ...wants.value[index], ...patch }
  }
  if (selected.value?.id === targetId) {
    selected.value = { ...selected.value, ...patch }
  }
}

/* -------------------------------- 审核动作 ------------------------------- */

async function approveWant(row: AdminWantedVO): Promise<void> {
  if (busyId.value !== null) return
  try {
    await ElMessageBox.confirm(
      `确认批准求购「${row.title}」发布吗？批准后求购将公开展示在求购广场，卖家可主动提出报价。`,
      '批准求购',
      { confirmButtonText: '批准发布', cancelButtonText: '取消', type: 'success' }
    )
  } catch {
    return
  }
  busyId.value = row.id
  try {
    const updated = await adminWantApi.approve(row.id)
    ElMessage.success('已批准，求购已发布到求购广场')
    if (updated) {
      syncWant(updated, row.id)
    } else {
      applyLocalStatus(row.id, 'OPEN')
    }
    await refreshAfterAction()
  } catch {
    /* 接口错误由 request 拦截器统一提示 */
  } finally {
    busyId.value = null
  }
}

const rejectVisible = ref(false)
const rejectTarget = ref<AdminWantedVO | null>(null)
const rejectFormRef = ref<FormInstance>()
const rejectForm = reactive<RejectForm>({ reason: '' })
const rejectSubmitting = ref(false)

const rejectRules: FormRules = {
  reason: [
    { required: true, message: '请填写驳回原因', trigger: 'blur' },
    { min: 2, max: 200, message: '驳回原因需为 2-200 个字符', trigger: 'blur' }
  ]
}

function openReject(row: AdminWantedVO): void {
  rejectTarget.value = row
  rejectForm.reason = ''
  rejectVisible.value = true
  void nextTick(() => rejectFormRef.value?.clearValidate())
}

function onRejectClosed(): void {
  rejectForm.reason = ''
  rejectTarget.value = null
  rejectSubmitting.value = false
  void nextTick(() => rejectFormRef.value?.clearValidate())
}

async function submitReject(): Promise<void> {
  const target = rejectTarget.value
  if (!target || !rejectFormRef.value || rejectSubmitting.value) return
  const valid = await rejectFormRef.value.validate().catch(() => false)
  if (!valid) return
  const reason = rejectForm.reason.trim()
  if (reason.length < 2) {
    ElMessage.warning('驳回原因至少需要 2 个字符')
    return
  }
  rejectSubmitting.value = true
  try {
    const updated = await adminWantApi.reject(target.id, reason)
    ElMessage.success('已驳回该求购并通知求购人')
    if (updated) {
      syncWant(updated, target.id)
    } else {
      applyLocalStatus(target.id, 'REJECTED')
    }
    rejectVisible.value = false
    await refreshAfterAction()
  } catch {
    /* 接口错误由 request 拦截器统一提示 */
  } finally {
    rejectSubmitting.value = false
  }
}

const takedownVisible = ref(false)
const takedownTarget = ref<AdminWantedVO | null>(null)
const takedownFormRef = ref<FormInstance>()
const takedownForm = reactive<TakedownForm>({ reason: '', ruleBasis: '' })
const takedownSubmitting = ref(false)

const takedownRules: FormRules = {
  reason: [
    { required: true, message: '请填写下架理由', trigger: 'blur' },
    { min: 2, max: 500, message: '下架理由需为 2-500 个字符', trigger: 'blur' }
  ],
  ruleBasis: [{ max: 500, message: '规则依据不能超过 500 个字符', trigger: 'blur' }]
}

function openTakedown(row: AdminWantedVO): void {
  takedownTarget.value = row
  takedownForm.reason = ''
  takedownForm.ruleBasis = ''
  takedownVisible.value = true
  void nextTick(() => takedownFormRef.value?.clearValidate())
}

function onTakedownClosed(): void {
  takedownForm.reason = ''
  takedownForm.ruleBasis = ''
  takedownTarget.value = null
  takedownSubmitting.value = false
  void nextTick(() => takedownFormRef.value?.clearValidate())
}

async function submitTakedown(): Promise<void> {
  const target = takedownTarget.value
  if (!target || !takedownFormRef.value || takedownSubmitting.value) return
  const valid = await takedownFormRef.value.validate().catch(() => false)
  if (!valid) return
  const reason = takedownForm.reason.trim()
  if (reason.length < 2) {
    ElMessage.warning('下架理由至少需要 2 个字符')
    return
  }
  takedownSubmitting.value = true
  try {
    const updated = await adminWantApi.takedown(target.id, {
      reason,
      ruleBasis: takedownForm.ruleBasis.trim() || undefined
    })
    ElMessage.success('求购已违规下架')
    if (updated) {
      syncWant(updated, target.id)
    } else {
      applyLocalStatus(target.id, 'VIOLATED')
    }
    takedownVisible.value = false
    await refreshAfterAction()
  } catch {
    /* 接口错误由 request 拦截器统一提示 */
  } finally {
    takedownSubmitting.value = false
  }
}

function approveFromDetail(): void {
  if (selected.value) void approveWant(selected.value)
}

function rejectFromDetail(): void {
  if (selected.value) openReject(selected.value)
}

function takedownFromDetail(): void {
  if (selected.value) openTakedown(selected.value)
}

onMounted(() => {
  void loadWants()
})
</script>

<style scoped>
.admin-page {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.page-title {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
  color: var(--ink-900);
}

.page-desc {
  margin: 6px 0 0;
  font-size: 13px;
  color: var(--ink-500);
}

.filter-surface {
  padding-bottom: 16px;
}

.status-tabs {
  margin-bottom: 4px;
}

:deep(.status-tabs .el-tabs__header) {
  margin: 0 0 12px;
}

:deep(.status-tabs .el-tabs__nav-wrap::after) {
  height: 1px;
  background: var(--line);
}

.search-toolbar {
  margin-bottom: 0;
}

.keyword-input {
  width: 280px;
  max-width: 100%;
}

.table-surface {
  min-width: 0;
}

.audit-table {
  width: 100%;
}

.cover-thumb {
  width: 54px;
  height: 54px;
  border-radius: 8px;
  display: block;
  border: 1px solid var(--line);
  background: linear-gradient(135deg, #fff7e8, #f3faf6);
}

.thumb-placeholder {
  width: 54px;
  height: 54px;
  border-radius: 8px;
  border: 1px solid var(--line);
  background: linear-gradient(135deg, #fff7e8, #f3faf6);
  color: #d9a441;
  font-size: 22px;
}

.thumb-fallback {
  width: 100%;
  height: 100%;
  min-height: 52px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #fff7e8, #f3faf6);
  color: #d9a441;
  font-size: 20px;
}

.thumb-fallback.large {
  min-height: 96px;
  font-size: 30px;
}

.item-cell {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.item-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-900);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.buyer-cell {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.buyer-name {
  font-size: 13px;
  color: var(--ink-700);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.verified {
  color: var(--brand-500);
  flex-shrink: 0;
}

.budget-text {
  color: #d97706;
  font-weight: 600;
  font-size: 14px;
}

.budget-text.is-free {
  color: var(--brand-600);
}

.drawer-body {
  padding: 4px 4px 12px;
}

.drawer-head {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding: 6px 34px 16px 0;
  border-bottom: 1px solid var(--line);
  margin-bottom: 16px;
}

.drawer-cover {
  width: 96px;
  height: 96px;
  flex-shrink: 0;
  border-radius: 10px;
  border: 1px solid var(--line);
  background: linear-gradient(135deg, #fff7e8, #f3faf6);
}

.drawer-cover-placeholder {
  display: flex;
  align-items: center;
  justify-content: center;
  color: #d9a441;
  font-size: 38px;
}

.drawer-head-main {
  min-width: 0;
}

.drawer-title-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  flex-wrap: wrap;
}

.drawer-title {
  margin: 0;
  font-size: 17px;
  line-height: 1.45;
  color: var(--ink-900);
  word-break: break-word;
}

.drawer-meta {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.6;
}

.drawer-budget {
  margin-top: 8px;
  color: #d97706;
  font-weight: 700;
  font-size: 20px;
  font-family: 'DIN Alternate', 'Helvetica Neue', Arial, sans-serif;
}

.drawer-budget .muted {
  font-family: var(--el-font-family);
  font-size: 12px;
  font-weight: 400;
  margin-right: 4px;
}

.drawer-close {
  position: absolute;
  top: 0;
  right: -4px;
}

.reject-alert {
  margin-bottom: 16px;
}

.detail-desc {
  margin-bottom: 18px;
}

.drawer-section {
  margin-bottom: 20px;
}

.section-heading {
  margin: 0 0 10px;
  padding-left: 8px;
  border-left: 3px solid #d9a441;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-900);
  line-height: 1.2;
}

.description-text {
  margin: 0;
  padding: 12px 14px;
  border-radius: 10px;
  background: #fff8ea;
  font-size: 13px;
  line-height: 1.8;
  color: var(--ink-700);
  white-space: pre-wrap;
  word-break: break-word;
}

.image-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}

.gallery-image {
  width: 100%;
  height: 96px;
  border-radius: 8px;
  border: 1px solid var(--line);
  background: var(--brand-50);
  cursor: zoom-in;
}

.gallery-fallback {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--brand-50);
  color: var(--ink-300);
  font-size: 24px;
}

.buyer-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 14px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #fbfdfc;
}

.buyer-card-main {
  min-width: 0;
}

.buyer-card-name {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
}

.buyer-card-main p {
  margin: 0;
  line-height: 1.6;
}

.drawer-footer {
  display: flex;
  align-items: center;
  gap: 8px;
}

.dialog-tip {
  margin: 0 0 16px;
  font-size: 13px;
  line-height: 1.7;
  color: var(--ink-500);
}

:deep(.audit-table .el-table__inner-wrapper::before) {
  display: none;
}

@media (max-width: 768px) {
  .page-head {
    flex-direction: column;
    align-items: flex-start;
  }

  .keyword-input {
    width: 100%;
  }

  .search-toolbar {
    gap: 8px;
  }

  .image-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .drawer-head {
    flex-direction: column;
  }

  .drawer-cover {
    width: 100%;
    height: 180px;
  }
}
</style>
