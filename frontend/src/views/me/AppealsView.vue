<template>
  <div class="me-page appeals-page">
    <header class="page-head">
      <div>
        <h1 class="page-title">我的申诉</h1>
        <p class="page-subtitle">
          查看平台对你作出的处置与规则依据。对已成立的处置结论有异议时，可在此提交申诉并查看复核结果。
        </p>
      </div>
      <div class="head-actions">
        <el-button :loading="loading" @click="loadRecords">
          <el-icon><Refresh /></el-icon>
          刷新
        </el-button>
      </div>
    </header>

    <div class="notice-strip">
      <el-icon><InfoFilled /></el-icon>
      <span>
        这里只展示针对你本人或你发布商品的已成立处置，不展示举报人信息。每项处置仅可提交一次申诉；
        复核期间原处置仍然有效，结果会通过站内通知告知。
      </span>
    </div>

    <div v-loading="loading" class="appeals-panel">
      <div v-if="records.length" class="appeal-list">
        <article
          v-for="record in records"
          :id="`appeal-card-${record.id}`"
          :key="record.id"
          class="appeal-card"
          :class="{ 'is-highlighted': highlightedId === record.id }"
        >
          <header class="appeal-head">
            <span class="appeal-no">
              <el-icon><Flag /></el-icon>
              {{ record.reportNo }}
            </span>
            <el-tag :type="statusTag(record)" effect="light" size="small" round>
              {{ statusLabel(record) }}
            </el-tag>
          </header>

          <div class="appeal-body">
            <div class="appeal-main">
              <h3 class="appeal-title">
                <el-tag type="info" effect="plain" size="small">
                  {{ record.targetTypeText }}
                </el-tag>
                <span>{{ record.targetSummary || '相关处置对象' }}</span>
              </h3>

              <div class="appeal-meta">
                <span>
                  处置类型：{{ record.categoryText || labelOf(reportCategoryLabels, record.category) }}
                </span>
                <span>处理时间：{{ formatDateTime(record.handledAt) }}</span>
              </div>

              <div class="decision-box">
                <p v-if="record.actionSummary">
                  <span class="decision-label">处置措施</span>
                  <span>{{ record.actionSummary }}</span>
                </p>
                <p v-if="record.handlingResult">
                  <span class="decision-label">处理结论</span>
                  <span>{{ record.handlingResult }}</span>
                </p>
                <p v-if="record.ruleBasis">
                  <span class="decision-label">规则依据</span>
                  <span>{{ record.ruleBasis }}</span>
                </p>
              </div>

              <div v-if="record.appealReason" class="appeal-box">
                <div class="box-title">
                  <span>我的申诉</span>
                  <span class="muted small">提交于 {{ formatDateTime(record.appealAt) }}</span>
                </div>
                <p class="appeal-reason">{{ record.appealReason }}</p>

                <template v-if="record.appealOutcome">
                  <div class="review-result" :class="`is-${record.appealOutcome.toLowerCase()}`">
                    <div class="review-head">
                      <strong>复核结果：{{ record.appealOutcomeText || appealOutcomeLabels[record.appealOutcome] }}</strong>
                      <span class="muted small">{{ formatDateTime(record.appealResolvedAt) }}</span>
                    </div>
                    <p v-if="record.appealReviewReason" class="review-reason">
                      复核说明：{{ record.appealReviewReason }}
                    </p>
                    <p v-if="record.appealOutcome === 'REVOKED'" class="review-hint">
                      <template v-if="record.targetType === 'USER'">
                        相关处置已撤销；如仍有其他生效处置，账户状态以实际通知和账户页为准。
                      </template>
                      <template v-else-if="record.targetType === 'DEMAND'">
                        相关求购已解除违规状态并转为已下架，可重新编辑后提交审核；如有关联订单仍在争议中，请等待管理员继续处理。
                      </template>
                      <template v-else-if="record.targetType === 'ORDER'">
                        相关订单的处置已撤销，订单状态以实际通知与订单页为准。
                      </template>
                      <template v-else>
                        商品已解除违规状态并转为已下架，可重新编辑后提交审核；如有关联订单仍在争议中，请等待管理员继续处理。
                      </template>
                    </p>
                  </div>
                </template>
                <p v-else class="review-pending">
                  <el-icon><Clock /></el-icon>
                  管理员正在复核你的申诉，请留意站内通知。
                </p>
              </div>

              <p v-else-if="record.appealEligible" class="eligible-hint">
                如果你认为该处置有误，可以提交申诉，由管理员复核。
              </p>
            </div>

            <div class="appeal-side">
              <el-button
                v-if="record.appealEligible"
                type="primary"
                size="small"
                @click="openAppeal(record)"
              >
                提交申诉
              </el-button>
              <span v-else-if="record.status === 'PENDING_APPEAL'" class="muted small side-note">
                等待复核
              </span>
              <span v-else class="muted small side-note">已处理</span>
            </div>
          </div>
        </article>
      </div>

      <EmptyState
        v-else-if="!loading"
        description="暂无针对你的处置或申诉记录"
        action-text="去市场逛逛"
        :image-size="100"
        @action="router.push('/')"
      />
    </div>

    <AppPagination v-model:page="page" :size="pageSize" :total="total" @change="handlePageChange" />

    <el-dialog
      v-model="appealVisible"
      title="提交申诉"
      width="min(580px, 92vw)"
      :close-on-click-modal="false"
      destroy-on-close
      @closed="onAppealClosed"
    >
      <template v-if="appealTarget">
        <p class="dialog-tip">
          你正在对处置「{{ appealTarget.targetSummary || '相关处置对象' }}」提交申诉。请说明你认为处置有误的事实与理由。
        </p>
        <el-alert
          type="warning"
          :closable="false"
          show-icon
          title="每项处置仅可申诉一次，提交后不可修改或撤回；复核期间原处置仍然有效。"
          class="dialog-alert"
        />
        <div class="dialog-case">
          <p><span>处置措施</span>{{ appealTarget.actionSummary || '—' }}</p>
          <p><span>处理结论</span>{{ appealTarget.handlingResult || '—' }}</p>
          <p><span>规则依据</span>{{ appealTarget.ruleBasis || '—' }}</p>
        </div>
        <el-form ref="appealFormRef" :model="appealForm" :rules="appealRules" label-position="top">
          <el-form-item label="申诉理由" prop="reason">
            <el-input
              v-model="appealForm.reason"
              type="textarea"
              :rows="5"
              maxlength="500"
              show-word-limit
              placeholder="请写明你认为处置有误的事实和理由（2～500 字）"
            />
          </el-form-item>
        </el-form>
      </template>
      <template #footer>
        <el-button @click="appealVisible = false">取消</el-button>
        <el-button type="primary" :loading="appealSubmitting" @click="submitAppeal">
          提交申诉
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { reportApi } from '@/api/social'
import type { AppealOutcome, MyDispositionVO } from '@/types'
import { formatDateTime } from '@/utils/format'
import { labelOf, reportCategoryLabels, type TagType } from '@/utils/dict'
import AppPagination from '@/components/AppPagination.vue'
import EmptyState from '@/components/EmptyState.vue'

const route = useRoute()
const router = useRouter()

const PAGE_SIZE = 10

const loading = ref(false)
const records = ref<MyDispositionVO[]>([])
const page = ref(1)
const pageSize = PAGE_SIZE
const total = ref(0)

const highlightedId = computed<number | null>(() => {
  const raw = Array.isArray(route.query.report) ? route.query.report[0] : route.query.report
  const value = Number(raw)
  return raw !== undefined && Number.isSafeInteger(value) && value > 0 ? value : null
})

const appealOutcomeLabels: Record<AppealOutcome, string> = {
  MAINTAINED: '维持原处理结论',
  REVOKED: '撤销原处理结论',
  CLOSED: '申诉已关闭'
}

function statusLabel(record: MyDispositionVO): string {
  if (record.appealOutcome === 'REVOKED') return '申诉成立，已撤销处置'
  if (record.appealOutcome === 'MAINTAINED') return '复核维持原处置'
  if (record.appealOutcome === 'CLOSED') return '申诉已结案'
  if (record.status === 'PENDING_APPEAL') return '申诉复核中'
  if (record.appealEligible) return '处置生效，可申诉'
  return record.appealOutcomeText || record.statusText
}

function statusTag(record: MyDispositionVO): TagType {
  if (record.appealOutcome === 'REVOKED') return 'success'
  if (record.appealOutcome === 'MAINTAINED') return 'danger'
  if (record.appealOutcome === 'CLOSED') return 'info'
  if (record.status === 'PENDING_APPEAL') return 'primary'
  if (record.appealEligible) return 'warning'
  return 'info'
}

async function loadRecords(): Promise<void> {
  loading.value = true
  try {
    const result = await reportApi.againstMe({ page: page.value, size: pageSize })
    records.value = result.records
    total.value = result.total
    if (!result.records.length && page.value > 1 && result.total > 0) {
      page.value = Math.max(1, Math.ceil(result.total / pageSize))
      await loadRecords()
    }
  } catch {
    /* 接口错误已由请求拦截器统一提示，保留当前数据 */
  } finally {
    loading.value = false
  }
}

function handlePageChange(value: number): void {
  page.value = value
  void loadRecords()
}

async function scrollToHighlighted(): Promise<void> {
  if (highlightedId.value === null) return
  await nextTick()
  document.getElementById(`appeal-card-${highlightedId.value}`)?.scrollIntoView({
    block: 'center',
    behavior: 'smooth'
  })
}

const appealVisible = ref(false)
const appealTarget = ref<MyDispositionVO | null>(null)
const appealFormRef = ref<FormInstance>()
const appealSubmitting = ref(false)
const appealForm = reactive({ reason: '' })

const appealRules: FormRules = {
  reason: [
    { required: true, message: '请填写申诉理由', trigger: 'blur' },
    { min: 2, max: 500, message: '申诉理由需为 2～500 个字符', trigger: 'blur' }
  ]
}

function openAppeal(record: MyDispositionVO): void {
  appealTarget.value = record
  appealForm.reason = ''
  appealVisible.value = true
  void nextTick(() => appealFormRef.value?.clearValidate())
}

function onAppealClosed(): void {
  appealTarget.value = null
  appealForm.reason = ''
  appealSubmitting.value = false
}

async function submitAppeal(): Promise<void> {
  const target = appealTarget.value
  if (!target || !appealFormRef.value || appealSubmitting.value) return
  const valid = await appealFormRef.value.validate().catch(() => false)
  if (!valid) return
  const reason = appealForm.reason.trim()
  if (reason.length < 2) {
    ElMessage.warning('申诉理由至少需要 2 个字符')
    return
  }
  appealSubmitting.value = true
  try {
    await reportApi.appeal(target.id, reason)
    ElMessage.success('申诉已提交，请等待管理员复核')
    appealVisible.value = false
    await loadRecords()
  } catch {
    /* 接口错误（如状态已变化）由 request 拦截器统一提示 */
  } finally {
    appealSubmitting.value = false
  }
}

onMounted(async () => {
  await loadRecords()
  await scrollToHighlighted()
})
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
  line-height: 1.7;
  color: var(--ink-500);
}

.head-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.notice-strip {
  display: flex;
  align-items: flex-start;
  gap: 9px;
  padding: 12px 14px;
  border: 1px solid #dbe9e1;
  border-radius: 12px;
  background: var(--brand-50);
  color: var(--ink-700);
  font-size: 13px;
  line-height: 1.75;
}

.notice-strip .el-icon {
  flex-shrink: 0;
  margin-top: 4px;
  color: var(--brand-700);
}

.appeals-panel {
  min-height: 220px;
}

.appeal-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.appeal-card {
  padding: 16px 18px;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 14px;
  transition: box-shadow 0.18s ease, border-color 0.18s ease;
}

.appeal-card:hover {
  border-color: #cbe2d6;
  box-shadow: 0 8px 22px rgba(31, 107, 74, 0.08);
}

.appeal-card.is-highlighted {
  border-color: var(--brand-500, #2f8b62);
  box-shadow: 0 0 0 2px rgba(47, 139, 98, 0.12);
}

.appeal-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-bottom: 12px;
  border-bottom: 1px dashed var(--line);
}

.appeal-no {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: var(--ink-500);
  letter-spacing: 0.3px;
}

.appeal-body {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding-top: 12px;
}

.appeal-main {
  flex: 1;
  min-width: 0;
}

.appeal-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 0 0 8px;
  font-size: 14px;
  font-weight: 600;
  color: var(--ink-900);
  word-break: break-word;
}

.appeal-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 16px;
  margin-bottom: 10px;
  font-size: 12px;
  color: var(--ink-500);
}

.decision-box {
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--brand-50);
  font-size: 12px;
  line-height: 1.75;
  color: var(--ink-700);
}

.decision-box p {
  margin: 0;
}

.decision-box p + p {
  margin-top: 4px;
}

.decision-label {
  display: inline-block;
  min-width: 62px;
  margin-right: 8px;
  color: var(--ink-500);
}

.appeal-box {
  margin-top: 10px;
  padding: 12px 14px;
  border: 1px solid #dbe9e1;
  border-radius: 10px;
  background: #fff;
  font-size: 13px;
  line-height: 1.75;
  color: var(--ink-700);
}

.box-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 6px;
  font-size: 12px;
  font-weight: 600;
  color: var(--brand-700);
}

.appeal-reason {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
}

.review-result {
  margin-top: 10px;
  padding: 10px 12px;
  border-radius: 8px;
  background: #f6f8f7;
}

.review-result.is-revoked {
  background: #eef7f1;
  border-left: 3px solid var(--brand-500, #2f8b62);
}

.review-result.is-maintained {
  background: #fff6f4;
  border-left: 3px solid #e06c5b;
}

.review-result.is-closed {
  background: #f5f6f7;
  border-left: 3px solid #a0a8b3;
}

.review-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 6px 12px;
}

.review-reason {
  margin: 6px 0 0;
  white-space: pre-wrap;
  word-break: break-word;
}

.review-hint {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--ink-500);
}

.review-pending {
  display: flex;
  align-items: center;
  gap: 5px;
  margin: 10px 0 0;
  font-size: 12px;
  color: #a76d16;
}

.eligible-hint {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--ink-500);
}

.appeal-side {
  flex-shrink: 0;
  min-width: 72px;
  text-align: right;
}

.side-note {
  white-space: nowrap;
}

.dialog-tip {
  margin: 0 0 12px;
  font-size: 14px;
  line-height: 1.8;
  color: var(--ink-700);
}

.dialog-alert {
  margin-bottom: 12px;
}

.dialog-case {
  margin-bottom: 14px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--brand-50);
  font-size: 13px;
  line-height: 1.75;
  color: var(--ink-700);
}

.dialog-case p {
  margin: 0;
  word-break: break-word;
}

.dialog-case p + p {
  margin-top: 4px;
}

.dialog-case p span {
  display: inline-block;
  min-width: 62px;
  margin-right: 8px;
  color: var(--ink-500);
}

@media (max-width: 768px) {
  .page-head {
    flex-direction: column;
    align-items: stretch;
  }

  .head-actions {
    justify-content: flex-end;
  }

  .appeal-body {
    flex-direction: column;
  }

  .appeal-side {
    width: 100%;
    text-align: right;
  }
}
</style>
