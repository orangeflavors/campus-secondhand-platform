<template>
  <div class="page-container detail-page">
    <nav class="breadcrumb">
      <router-link to="/wants">求购广场</router-link>
      <el-icon><ArrowRight /></el-icon>
      <span>求购详情</span>
    </nav>

    <div v-if="loading" class="surface detail-loading">
      <el-skeleton animated>
        <template #template>
          <div class="loading-grid">
            <el-skeleton-item variant="image" class="loading-image" />
            <div class="loading-info">
              <el-skeleton-item variant="h1" style="width: 72%" />
              <el-skeleton-item variant="text" style="width: 30%" />
              <el-skeleton-item variant="text" style="width: 58%" />
              <el-skeleton-item variant="text" style="width: 46%" />
              <el-skeleton-item variant="image" style="width: 100%; height: 92px; margin-top: 18px" />
            </div>
          </div>
        </template>
      </el-skeleton>
    </div>

    <section v-else-if="loadError || !want" class="surface detail-missing">
      <EmptyState
        description="求购不存在、已下架，或你暂时无权查看"
        action-text="返回求购广场"
        @action="router.push('/wants')"
      />
    </section>

    <template v-else>
      <section class="surface detail-card">
        <div class="gallery">
          <div class="main-image">
            <el-image
              v-if="images.length"
              :src="mainImage"
              fit="contain"
              :preview-src-list="images"
              :initial-index="activeIndex"
              preview-teleported
              class="main-image-content"
            >
              <template #error>
                <div class="image-fallback">
                  <el-icon><Picture /></el-icon>
                  <span>暂无图片</span>
                </div>
              </template>
            </el-image>
            <div v-else class="image-fallback image-fallback-empty">
              <el-icon><Sell /></el-icon>
              <span>求购人暂未上传参考图片</span>
              <small>可以点击右侧「向 TA 提出订单」并附上你的物品图片</small>
            </div>
            <StatusTag
              kind="want"
              :value="want.status"
              :text="want.statusText"
              effect="dark"
              class="image-status"
            />
            <span v-if="images.length" class="image-counter">{{ activeIndex + 1 }} / {{ images.length }}</span>
          </div>

          <div v-if="images.length > 1" class="thumb-list">
            <button
              v-for="(image, index) in images"
              :key="`${image}-${index}`"
              type="button"
              class="thumb-button"
              :class="{ active: index === activeIndex }"
              :aria-label="`查看第 ${index + 1} 张图片`"
              @click="activeIndex = index"
            >
              <el-image :src="image" fit="cover" class="thumb-image">
                <template #error>
                  <div class="thumb-fallback"><el-icon><Picture /></el-icon></div>
                </template>
              </el-image>
            </button>
          </div>
        </div>

        <div class="info-panel">
          <div class="title-row">
            <h1 class="want-title">{{ want.title }}</h1>
            <StatusTag kind="want" :value="want.status" :text="want.statusText" />
          </div>

          <div class="budget-row">
            <div class="budget-main">
              <span class="budget-label">预算上限</span>
              <span class="budget-text" :class="{ 'is-free': want.budgetMax === 0 }">
                {{ formatPrice(want.budgetMax) }}
              </span>
            </div>
            <span class="stats">
              <span v-if="want.proposalCount > 0">
                <el-icon><ChatLineSquare /></el-icon>
                待确认报价 {{ want.proposalCount }} 份
              </span>
              <span>
                <el-icon><Clock /></el-icon>
                {{ formatDateTime(want.listedAt || want.createdAt) }}
              </span>
            </span>
          </div>

          <div class="meta-row">
            <span class="meta-item">
              <el-icon><CollectionTag /></el-icon>
              可接受成色：{{ conditionText }}
            </span>
            <span class="meta-item">
              <el-icon><Menu /></el-icon>
              {{ want.categoryName }}
            </span>
            <span class="meta-item">
              <el-icon><Location /></el-icon>
              {{ want.handoverArea || '交付区域面议' }}
            </span>
            <span class="meta-item">
              <el-icon><Clock /></el-icon>
              {{ want.listedAt ? '发布于 ' : '创建于 ' }}{{ formatDateTime(want.listedAt || want.createdAt) }}
            </span>
          </div>

          <div class="buyer-card">
            <UserAvatar :nickname="buyer.nickname" :src="buyer.avatarUrl" :size="50" />
            <div class="buyer-main">
              <div class="buyer-name-row">
                <strong>{{ buyer.nickname }}</strong>
                <el-tag v-if="want.isOwner" size="small" round type="info">我发布的求购</el-tag>
                <StatusTag v-if="buyer.authStatus === 'VERIFIED'" kind="auth" value="VERIFIED" />
              </div>
              <div class="buyer-sub">
                <span>{{ buyer.college || '未填写学院' }}</span>
                <span v-if="buyer.memberSince">加入于 {{ formatDate(buyer.memberSince) }}</span>
                <span>成交 {{ buyer.soldCount }} 笔</span>
              </div>
              <div class="buyer-rating">
                <StarRating :value="buyer.avgRating || 0" show-text />
                <span class="muted small">{{ buyer.reviewCount }} 条评价</span>
              </div>
            </div>
          </div>

          <div v-if="want.isOwner" class="owner-panel">
            <el-alert
              v-if="want.status === 'REJECTED' && want.rejectReason"
              type="error"
              :closable="false"
              show-icon
              class="owner-alert"
            >
              <template #title>审核驳回原因</template>
              {{ want.rejectReason }}
            </el-alert>
            <el-alert
              v-else-if="ownerStatusHint"
              :type="ownerStatusAlertType"
              :closable="false"
              show-icon
              class="owner-alert"
            >
              <template #title>求购状态提示</template>
              {{ ownerStatusHint }}
            </el-alert>

            <div v-if="want.proposalCount > 0 || want.activeOrderId" class="owner-proposal-box">
              <el-icon><ChatLineSquare /></el-icon>
              <div>
                <p v-if="want.proposalCount > 0">
                  当前有 <strong>{{ want.proposalCount }}</strong> 份待确认报价
                </p>
                <p v-else>该求购有进行中的订单</p>
                <p class="muted small">
                  同一求购可收到多份报价，接受其中一份后其余待确认报价会自动取消。
                </p>
              </div>
            </div>

            <div class="owner-actions">
              <el-button v-if="canEdit" type="primary" plain round @click="goEdit">
                <el-icon><Edit /></el-icon>
                编辑求购
              </el-button>
              <el-button
                v-if="canSubmitReview"
                type="success"
                round
                :loading="submitLoading"
                @click="handleSubmitReview"
              >
                <el-icon><DocumentChecked /></el-icon>
                提交审核
              </el-button>
              <el-button
                v-if="canOffShelf"
                type="warning"
                plain
                round
                :loading="offShelfLoading"
                @click="handleOffShelf"
              >
                下架求购
              </el-button>
              <el-button v-if="want.activeOrderId" round @click="goOrder(want.activeOrderId)">
                查看进行中订单
              </el-button>
              <el-button round @click="goReceivedOrders">
                <el-icon><List /></el-icon>
                查看收到的订单
              </el-button>
            </div>
          </div>

          <div v-else class="seller-panel">
            <RiskNotice :text="want.riskNotice || undefined" class="seller-risk" />

            <div class="seller-actions">
              <el-button
                type="primary"
                size="large"
                round
                :disabled="!want.canOffer"
                :loading="offerSubmitting"
                class="offer-button"
                @click="openOfferDialog"
              >
                <el-icon><ShoppingCart /></el-icon>
                向 TA 提出订单
              </el-button>
              <el-button
                v-if="want.myPendingOrderId"
                size="large"
                round
                @click="goOrder(want.myPendingOrderId)"
              >
                查看我的待确认报价
              </el-button>
              <el-button v-if="canConsult" size="large" round :loading="consultLoading" @click="handleConsult">
                <el-icon><ChatDotRound /></el-icon>
                咨询求购人
              </el-button>
            </div>

            <p v-if="!want.canOffer" class="cannot-offer">
              <el-icon><WarningFilled /></el-icon>
              <span>{{ want.cannotOfferReason || '当前暂不可向该求购提出订单' }}</span>
            </p>
            <p v-else class="offer-hint">
              提交报价后等待求购人确认；接受后请与求购人约定时间地点，当面验货并完成线下交付。平台不代管资金，请勿提前转账。
            </p>
            <p v-if="want.myPendingOrderId" class="pending-hint">
              <el-icon><Clock /></el-icon>
              <span>你已向该求购提出订单，等待求购人确认；确认前可在订单详情查看或撤回报价。</span>
            </p>

            <div class="minor-actions">
              <el-button text type="danger" @click="openReportDialog">
                <el-icon><Flag /></el-icon>
                举报求购
              </el-button>
            </div>
          </div>
        </div>
      </section>

      <div class="detail-bottom">
        <section class="surface description-card">
          <h2 class="section-title"><span class="bar"></span>求购说明</h2>
          <p class="description-text">{{ want.description || '求购人暂未填写求购说明。' }}</p>

          <div class="description-meta">
            <span>分类：{{ want.categoryName }}</span>
            <span>可接受成色：{{ conditionText }}</span>
            <span>交付区域：{{ want.handoverArea || '面议' }}</span>
            <span>预算上限：{{ formatPrice(want.budgetMax) }}</span>
            <span>发布时间：{{ formatDateTime(want.listedAt || want.createdAt) }}</span>
          </div>
        </section>

        <aside class="detail-side">
          <section class="surface safety-card">
            <h2 class="section-title"><span class="bar"></span>交易安全</h2>
            <RiskNotice :text="want.riskNotice || undefined" />
            <ul class="safety-list">
              <li>约在图书馆、食堂等校内公共区域当面交易。</li>
              <li>验货后再付款，不向陌生人提前转账。</li>
              <li>发现虚假求购或诱导私下交易，请及时举报。</li>
            </ul>
          </section>
        </aside>
      </div>
    </template>

    <el-dialog
      v-model="offerVisible"
      title="向求购人提出订单"
      width="min(620px, 94vw)"
      :close-on-click-modal="false"
      append-to-body
      @closed="resetOfferForm"
    >
      <div v-if="want" class="dialog-want-summary">
        <div class="dialog-want-mark"><el-icon><Sell /></el-icon></div>
        <div class="dialog-want-info">
          <strong>{{ want.title }}</strong>
          <span class="dialog-budget">预算上限 {{ formatPrice(want.budgetMax) }}</span>
          <span class="muted small">可接受成色：{{ conditionText }} · 求购人：{{ buyer.nickname }}</span>
        </div>
      </div>

      <RiskNotice :text="want?.riskNotice || undefined" class="dialog-risk" />

      <el-form
        ref="offerFormRef"
        :model="offerForm"
        :rules="offerRules"
        label-position="top"
        class="dialog-form"
      >
        <div class="dialog-two-cols">
          <el-form-item label="报价金额（元）" prop="offerPrice">
            <el-input-number
              v-model="offerForm.offerPrice"
              :min="0"
              :max="99999999.99"
              :precision="2"
              :step="1"
              controls-position="right"
              placeholder="请输入你的报价"
              class="full-width"
            />
          </el-form-item>
          <el-form-item label="物品成色" prop="offerCondition">
            <el-select v-model="offerForm.offerCondition" placeholder="请选择物品成色" class="full-width">
              <el-option
                v-for="option in conditionChoices"
                :key="option.value"
                :label="option.label"
                :value="option.value"
              />
            </el-select>
          </el-form-item>
        </div>

        <el-form-item label="报价说明" prop="offerDescription">
          <el-input
            v-model="offerForm.offerDescription"
            type="textarea"
            :rows="4"
            maxlength="1000"
            show-word-limit
            placeholder="请说明可提供物品的成色、版本、配件与交付方式等，方便求购人判断。"
          />
        </el-form-item>

        <el-form-item label="物品图片（选填，最多 6 张）">
          <div class="offer-images-field">
            <ImageUploadGrid v-model="offerForm.offerImages" :max="6" />
            <p class="dialog-tip muted small">
              第一张图片将作为报价封面，支持 png、jpg、jpeg、webp、gif，单张不超过 5MB。
            </p>
          </div>
        </el-form-item>

        <el-form-item label="给求购人的备注（选填）">
          <el-input
            v-model="offerForm.remark"
            type="textarea"
            :rows="2"
            maxlength="255"
            show-word-limit
            placeholder="例如：可约明天中午图书馆门口当面验货付款。"
          />
        </el-form-item>
      </el-form>

      <p class="dialog-tip muted small">
        提交后生成待买家确认的订单；买家接受后，请按约定完成线下交付。买家拒绝或超时未确认时报价将失效。
      </p>

      <template #footer>
        <el-button @click="offerVisible = false">取消</el-button>
        <el-button type="primary" :loading="offerSubmitting" @click="submitOffer">提交报价</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="reportVisible"
      title="举报求购"
      width="min(480px, 94vw)"
      :close-on-click-modal="false"
      append-to-body
    >
      <el-form label-position="top" class="dialog-form">
        <el-form-item label="举报类别" required>
          <el-select v-model="reportForm.category" placeholder="请选择举报类别" class="full-width">
            <el-option
              v-for="option in reportCategoryOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="举报说明" required>
          <el-input
            v-model="reportForm.description"
            type="textarea"
            :rows="4"
            maxlength="1000"
            show-word-limit
            placeholder="请描述具体的违规情况，例如虚假求购、广告引流、诱导私下交易等。"
          />
        </el-form-item>
      </el-form>
      <p class="dialog-tip muted small">
        平台会根据举报内容进行核实。请勿恶意举报，举报信息仅用于平台处理与反馈。
      </p>
      <template #footer>
        <el-button @click="reportVisible = false">取消</el-button>
        <el-button type="danger" :loading="reportSubmitting" @click="submitReport">提交举报</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus'
import type {
  ItemCondition,
  OptionVO,
  PublicProfileVO,
  WantedDetailVO,
  WantedOrderPayload
} from '@/types'
import { metaApi } from '@/api/item'
import { wantApi } from '@/api/want'
import { conversationApi, reportApi } from '@/api/social'
import {
  conditionLabels,
  conditionOptions as fallbackConditionOptions,
  labelOf,
  reportCategoryOptions
} from '@/utils/dict'
import { canEditWant, canSubmitWant, canOffShelfWant } from '@/utils/want'
import { formatDate, formatDateTime, formatPrice } from '@/utils/format'
import EmptyState from '@/components/EmptyState.vue'
import StatusTag from '@/components/StatusTag.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import StarRating from '@/components/StarRating.vue'
import RiskNotice from '@/components/RiskNotice.vue'
import ImageUploadGrid from '@/components/ImageUploadGrid.vue'

interface ReportForm {
  category: string
  description: string
}

interface OfferForm {
  offerPrice: number | null | undefined
  offerCondition: ItemCondition | ''
  offerDescription: string
  offerImages: string[]
  remark: string
}

type AlertType = 'success' | 'warning' | 'info' | 'error'

const route = useRoute()
const router = useRouter()

const want = ref<WantedDetailVO | null>(null)
const loading = ref(true)
const loadError = ref(false)
const activeIndex = ref(0)

const metaConditions = ref<OptionVO[]>([])
const submitLoading = ref(false)
const offShelfLoading = ref(false)
const consultLoading = ref(false)

const offerVisible = ref(false)
const offerSubmitting = ref(false)
const offerFormRef = ref<FormInstance>()
const offerForm = reactive<OfferForm>({
  offerPrice: undefined,
  offerCondition: '',
  offerDescription: '',
  offerImages: [],
  remark: ''
})

const reportVisible = ref(false)
const reportSubmitting = ref(false)
const reportForm = reactive<ReportForm>({ category: '', description: '' })

let detailSeq = 0

const conditionChoices = computed(() =>
  metaConditions.value.length ? metaConditions.value : fallbackConditionOptions
)

const images = computed<string[]>(() => {
  const list = want.value?.images ?? []
  return list.filter((image): image is string => typeof image === 'string' && image.length > 0)
})

const mainImage = computed(() => images.value[activeIndex.value] || images.value[0] || '')

const buyer = computed<PublicProfileVO>(() => {
  const current = want.value
  if (current?.buyer) return current.buyer
  return {
    id: current?.buyerId ?? 0,
    nickname: current?.buyerNickname || '求购人',
    avatarUrl: null,
    college: null,
    authStatus: current?.buyerAuthStatus || 'UNVERIFIED',
    memberSince: null,
    avgRating: 0,
    reviewCount: 0,
    soldCount: 0
  }
})

const conditionText = computed(() => {
  const current = want.value
  if (!current) return '—'
  return current.conditionText || labelOf(conditionLabels, current.acceptableCondition) || '—'
})

const canEdit = computed(() => !!want.value?.isOwner && canEditWant(want.value.status))
const canSubmitReview = computed(() => !!want.value?.isOwner && canSubmitWant(want.value.status))
const canOffShelf = computed(() => !!want.value?.isOwner && canOffShelfWant(want.value.status))
/** 与后端会话规则一致：仅求购中/交易中/已满足的求购允许咨询 */
const canConsult = computed(() => {
  const current = want.value
  if (!current || current.isOwner) return false
  return ['OPEN', 'IN_PROGRESS', 'FULFILLED'].includes(current.status)
})

const ownerStatusHint = computed(() => {
  const current = want.value
  if (!current) return ''
  const hints: Partial<Record<WantedDetailVO['status'], string>> = {
    DRAFT: '求购还是草稿状态，完善信息后可提交审核。',
    PENDING: '求购正在审核中，审核通过后会在求购广场展示，请耐心等待。',
    REJECTED: '审核未通过，请根据驳回原因修改后重新提交审核。',
    OPEN: '求购中。买家接受报价前可收到多份报价；如需修改内容，请先下架，再编辑并重新提交审核。',
    IN_PROGRESS: '该求购有进行中的订单，暂时锁定；请与卖家在订单中完成交付确认。',
    FULFILLED: '求购已满足，感谢你让需求在校园里被满足。',
    OFF_SHELF: '求购已下架，可修改后重新提交审核。',
    VIOLATED: '求购因违规被下架，如有疑问请联系平台处理。'
  }
  return hints[current.status] || ''
})

const ownerStatusAlertType = computed<AlertType>(() => {
  switch (want.value?.status) {
    case 'OPEN':
    case 'FULFILLED':
      return 'success'
    case 'DRAFT':
    case 'PENDING':
    case 'IN_PROGRESS':
    case 'OFF_SHELF':
      return 'info'
    case 'VIOLATED':
      return 'warning'
    default:
      return 'info'
  }
})

const offerRules: FormRules<OfferForm> = {
  offerPrice: [
    {
      required: true,
      validator: (_rule, value, callback) => {
        if (value === null || value === undefined || value === '') {
          callback(new Error('请输入报价金额，0 元表示可免费赠送'))
        } else if (typeof value !== 'number' || Number.isNaN(value) || value < 0) {
          callback(new Error('报价金额必须大于等于 0'))
        } else if (value > 99999999.99) {
          callback(new Error('报价金额不能超过 99999999.99 元'))
        } else {
          callback()
        }
      },
      trigger: ['blur', 'change']
    }
  ],
  offerCondition: [{ required: true, message: '请选择物品成色', trigger: 'change' }],
  offerDescription: [
    {
      required: true,
      validator: (_rule, value, callback) => {
        const text = typeof value === 'string' ? value.trim() : ''
        if (!text) {
          callback(new Error('请填写报价说明'))
        } else if (text.length > 1000) {
          callback(new Error('报价说明不能超过 1000 个字'))
        } else {
          callback()
        }
      },
      trigger: 'blur'
    }
  ]
}

function parseWantId(value: string | string[]): number | null {
  const raw = Array.isArray(value) ? value[0] : value
  if (!raw || !/^\d+$/.test(raw)) return null
  const parsed = Number(raw)
  return Number.isInteger(parsed) && parsed > 0 ? parsed : null
}

async function loadMeta(): Promise<void> {
  if (metaConditions.value.length) return
  try {
    const meta = await metaApi.get()
    metaConditions.value = meta.conditions
  } catch {
    /* 成色选项加载失败时使用内置选项兜底 */
  }
}

async function loadDetail(): Promise<void> {
  const id = parseWantId(route.params.id)
  const seq = ++detailSeq

  loading.value = true
  loadError.value = false
  want.value = null
  activeIndex.value = 0
  offerVisible.value = false
  reportVisible.value = false

  if (id === null) {
    loading.value = false
    loadError.value = true
    return
  }

  try {
    const detail = await wantApi.detail(id)
    if (seq !== detailSeq) return
    want.value = detail
    activeIndex.value = 0
  } catch {
    if (seq === detailSeq) loadError.value = true
  } finally {
    if (seq === detailSeq) loading.value = false
  }
}

async function handleConsult(): Promise<void> {
  const current = want.value
  if (!current || consultLoading.value) return
  consultLoading.value = true
  try {
    const conversation = await conversationApi.createForDemand(current.id)
    await router.push({ path: '/messages', query: { conversation: String(conversation.id) } })
  } catch {
    /* 拦截器已统一提示 */
  } finally {
    consultLoading.value = false
  }
}

function resetOfferForm(): void {
  offerForm.offerPrice = undefined
  offerForm.offerCondition = ''
  offerForm.offerDescription = ''
  offerForm.offerImages = []
  offerForm.remark = ''
  offerSubmitting.value = false
  void nextTick(() => offerFormRef.value?.clearValidate())
}

function openOfferDialog(): void {
  const current = want.value
  if (!current) return
  if (!current.canOffer) {
    ElMessage.warning(current.cannotOfferReason || '当前暂不可向该求购提出订单')
    return
  }
  resetOfferForm()
  offerVisible.value = true
}

async function submitOffer(): Promise<void> {
  const current = want.value
  if (!current || offerSubmitting.value || !offerFormRef.value) return
  const valid = await offerFormRef.value.validate().catch(() => false)
  if (!valid) return

  const price = offerForm.offerPrice
  if (typeof price !== 'number' || Number.isNaN(price) || price < 0) {
    ElMessage.warning('请输入正确的报价金额')
    return
  }
  const description = offerForm.offerDescription.trim()
  if (!description) {
    ElMessage.warning('请填写报价说明')
    return
  }
  if (offerForm.offerImages.length > 6) {
    ElMessage.warning('物品图片最多添加 6 张')
    return
  }

  const payload: WantedOrderPayload = {
    offerPrice: price,
    offerCondition: offerForm.offerCondition,
    offerDescription: description,
    remark: offerForm.remark.trim() || undefined
  }
  if (offerForm.offerImages.length) {
    payload.offerImages = offerForm.offerImages.slice(0, 6)
  }

  offerSubmitting.value = true
  try {
    const order = await wantApi.createOrder(current.id, payload)
    offerVisible.value = false
    ElMessage.success('报价已提交，等待求购人确认')
    await router.push(`/me/orders/${order.id}`)
  } catch {
    /* 拦截器已统一提示，保持弹窗与已填写内容 */
  } finally {
    offerSubmitting.value = false
  }
}

function goEdit(): void {
  const current = want.value
  if (!current) return
  void router.push({ name: 'want-edit', params: { id: current.id } })
}

function goOrder(orderId: number): void {
  void router.push(`/me/orders/${orderId}`)
}

function goReceivedOrders(): void {
  const current = want.value
  if (!current) return
  void router.push({
    path: '/me/orders',
    query: { role: 'BUYER', source: 'DEMAND', wantId: String(current.id) }
  })
}

async function handleSubmitReview(): Promise<void> {
  const current = want.value
  if (!current || submitLoading.value) return
  submitLoading.value = true
  try {
    await wantApi.submit(current.id)
    ElMessage.success('已提交审核，请等待平台审核')
    await loadDetail()
  } catch {
    /* 拦截器已统一提示，保持当前状态 */
  } finally {
    submitLoading.value = false
  }
}

async function handleOffShelf(): Promise<void> {
  const current = want.value
  if (!current || offShelfLoading.value) return
  try {
    await ElMessageBox.confirm(
      '下架后该求购将不再在求购广场展示，已收到的待确认报价会自动取消；你可以在「我的求购」中编辑并重新提交审核。',
      '确认下架求购',
      {
        type: 'warning',
        confirmButtonText: '确认下架',
        cancelButtonText: '取消'
      }
    )
  } catch {
    return
  }

  offShelfLoading.value = true
  try {
    await wantApi.offShelf(current.id)
    ElMessage.success('求购已下架')
    await loadDetail()
  } catch {
    /* 拦截器已统一提示，保持当前状态 */
  } finally {
    offShelfLoading.value = false
  }
}

function openReportDialog(): void {
  reportForm.category = ''
  reportForm.description = ''
  reportVisible.value = true
}

async function submitReport(): Promise<void> {
  const current = want.value
  if (!current || reportSubmitting.value) return
  const description = reportForm.description.trim()
  if (!reportForm.category) {
    ElMessage.warning('请选择举报类别')
    return
  }
  if (description.length < 5) {
    ElMessage.warning('请填写至少 5 个字的举报说明')
    return
  }

  reportSubmitting.value = true
  try {
    await reportApi.create({
      targetType: 'DEMAND',
      targetId: current.id,
      category: reportForm.category,
      description
    })
    reportVisible.value = false
    ElMessage.success('举报已提交，平台会尽快核实处理')
  } catch {
    /* 拦截器已统一提示，保持弹窗与输入内容 */
  } finally {
    reportSubmitting.value = false
  }
}

watch(
  () => route.params.id,
  () => {
    void loadDetail()
  },
  { immediate: true }
)

void loadMeta()
</script>

<style scoped>
.detail-page {
  padding-top: 18px;
}

.breadcrumb {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 14px;
  font-size: 13px;
  color: var(--ink-500);
}

.breadcrumb .el-icon {
  font-size: 12px;
  color: var(--ink-300);
}

.detail-loading {
  padding: 24px;
}

.loading-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 0.85fr);
  gap: 28px;
}

.loading-image {
  width: 100%;
  height: 400px;
  border-radius: 14px;
}

.loading-info {
  display: flex;
  flex-direction: column;
  gap: 16px;
  padding-top: 10px;
}

.detail-missing {
  padding: 30px;
}

.detail-card {
  display: grid;
  grid-template-columns: minmax(0, 1.02fr) minmax(0, 0.98fr);
  gap: 30px;
  padding: 24px;
}

.gallery {
  min-width: 0;
}

.main-image {
  position: relative;
  overflow: hidden;
  border: 1px solid #f0e2c8;
  border-radius: 14px;
  background: linear-gradient(135deg, #fff8ea, #fbfdfc);
  aspect-ratio: 1 / 1;
}

.main-image-content {
  display: block;
  width: 100%;
  height: 100%;
}

.image-fallback {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 10px;
  color: var(--ink-300);
  font-size: 13px;
}

.image-fallback .el-icon {
  font-size: 54px;
}

.image-fallback-empty {
  color: #b08a4a;
  background:
    radial-gradient(circle at 82% 18%, rgba(245, 158, 11, 0.14), transparent 34%),
    linear-gradient(135deg, #fff8ea 0%, #fdfcf8 55%, #eef8f2 100%);
}

.image-fallback-empty small {
  font-size: 12px;
  color: var(--ink-500);
}

.image-status {
  position: absolute;
  top: 12px;
  left: 12px;
}

.image-counter {
  position: absolute;
  right: 12px;
  bottom: 12px;
  padding: 3px 9px;
  border-radius: 12px;
  background: rgba(28, 43, 36, 0.55);
  color: #fff;
  font-size: 11px;
  backdrop-filter: blur(3px);
}

.thumb-list {
  display: flex;
  gap: 10px;
  margin-top: 12px;
  overflow-x: auto;
  padding-bottom: 2px;
}

.thumb-button {
  flex: 0 0 70px;
  width: 70px;
  height: 70px;
  padding: 0;
  overflow: hidden;
  border: 2px solid transparent;
  border-radius: 10px;
  background: var(--brand-50);
  cursor: pointer;
  opacity: 0.7;
  transition: all 0.16s ease;
}

.thumb-button:hover,
.thumb-button.active {
  border-color: var(--brand-500);
  opacity: 1;
}

.thumb-image {
  display: block;
  width: 100%;
  height: 100%;
}

.thumb-fallback {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--ink-300);
  background: var(--brand-50);
}

.info-panel {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.title-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.want-title {
  margin: 0;
  font-size: 24px;
  line-height: 1.4;
  font-weight: 700;
  color: var(--ink-900);
  word-break: break-word;
}

.budget-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 16px;
  padding: 14px 16px;
  border-radius: 12px;
  background: linear-gradient(135deg, #fff7e8, #fffdf9);
  border: 1px solid #f5e6cf;
}

.budget-main {
  display: flex;
  align-items: baseline;
  gap: 8px;
  flex-wrap: wrap;
}

.budget-label {
  font-size: 12px;
  color: var(--ink-500);
}

.budget-text {
  color: #d97706;
  font-size: 28px;
  line-height: 1;
  font-weight: 700;
  font-family: 'DIN Alternate', 'Helvetica Neue', Arial, sans-serif;
}

.budget-text.is-free {
  color: var(--brand-600);
  font-size: 24px;
}

.stats {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
  font-size: 12px;
  color: var(--ink-500);
}

.stats span {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}

.meta-row {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 16px;
}

.meta-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 5px 10px;
  border-radius: 8px;
  background: #fdf6ea;
  color: var(--ink-700);
  font-size: 12px;
}

.meta-item .el-icon {
  color: #c98a1a;
}

.buyer-card {
  display: flex;
  gap: 14px;
  align-items: center;
  margin-top: 20px;
  padding: 14px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #fbfdfc;
}

.buyer-main {
  flex: 1;
  min-width: 0;
}

.buyer-name-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 7px;
}

.buyer-name-row strong {
  font-size: 15px;
  color: var(--ink-900);
}

.buyer-sub {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 5px;
  font-size: 12px;
  color: var(--ink-500);
}

.buyer-rating {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 5px;
}

.owner-panel,
.seller-panel {
  margin-top: 18px;
}

.owner-alert {
  margin-bottom: 12px;
  border-radius: 10px;
}

.owner-proposal-box {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 12px;
  padding: 10px 12px;
  border-radius: 10px;
  background: #fff8ea;
  border: 1px solid #f5e6cf;
  color: #8a5b11;
  font-size: 13px;
  line-height: 1.6;
}

.owner-proposal-box > .el-icon {
  margin-top: 3px;
  flex-shrink: 0;
}

.owner-proposal-box p {
  margin: 0;
}

.owner-proposal-box p + p {
  margin-top: 2px;
}

.owner-actions,
.seller-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 9px;
  align-items: center;
}

.owner-actions .el-button + .el-button,
.seller-actions .el-button + .el-button {
  margin-left: 0;
}

.offer-button {
  min-width: 152px;
}

.seller-risk {
  margin-bottom: 14px;
}

.cannot-offer {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin: 12px 0 0;
  padding: 9px 12px;
  border-radius: 8px;
  background: #fff8e6;
  color: #8a5b11;
  font-size: 12px;
  line-height: 1.6;
}

.cannot-offer .el-icon {
  margin-top: 2px;
  flex-shrink: 0;
}

.offer-hint {
  margin: 10px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--ink-500);
}

.pending-hint {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin: 10px 0 0;
  padding: 8px 11px;
  border-radius: 8px;
  background: var(--brand-50);
  color: var(--brand-700);
  font-size: 12px;
  line-height: 1.6;
}

.pending-hint .el-icon {
  margin-top: 2px;
  flex-shrink: 0;
}

.minor-actions {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px dashed var(--line);
}

.detail-bottom {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: 18px;
  margin-top: 18px;
  align-items: start;
}

.description-card {
  min-height: 240px;
}

.description-text {
  margin: 0;
  min-height: 130px;
  color: var(--ink-700);
  font-size: 14px;
  line-height: 1.9;
  white-space: pre-wrap;
  word-break: break-word;
}

.description-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 18px;
  margin-top: 20px;
  padding-top: 14px;
  border-top: 1px dashed var(--line);
  font-size: 12px;
  color: var(--ink-500);
}

.safety-list {
  margin: 14px 0 0;
  padding-left: 18px;
  color: var(--ink-700);
  font-size: 12px;
  line-height: 1.9;
}

.dialog-want-summary {
  display: flex;
  gap: 12px;
  align-items: center;
  padding: 10px;
  margin-bottom: 14px;
  border-radius: 10px;
  background: #fff8ea;
}

.dialog-want-mark {
  width: 48px;
  height: 48px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 10px;
  background: #fdf1dc;
  color: #c98a1a;
  font-size: 24px;
}

.dialog-want-info {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.dialog-want-info strong {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.dialog-budget {
  color: #b45309;
  font-size: 13px;
  font-weight: 600;
}

.dialog-risk {
  margin-bottom: 14px;
}

.dialog-form {
  margin-top: 2px;
}

.dialog-two-cols {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.offer-images-field {
  width: 100%;
}

.dialog-tip {
  margin: 6px 0 0;
  line-height: 1.7;
}

.full-width {
  width: 100%;
}

@media (max-width: 960px) {
  .detail-card {
    grid-template-columns: 1fr;
    gap: 22px;
  }

  .main-image {
    aspect-ratio: 4 / 3;
  }

  .detail-bottom {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 768px) {
  .detail-page {
    padding-top: 12px;
  }

  .detail-card {
    padding: 14px;
  }

  .want-title {
    font-size: 20px;
  }

  .budget-text {
    font-size: 24px;
  }

  .owner-actions,
  .seller-actions {
    flex-direction: column;
    align-items: stretch;
  }

  .owner-actions .el-button,
  .seller-actions .el-button {
    width: 100%;
  }

  .loading-grid {
    grid-template-columns: 1fr;
  }

  .loading-image {
    height: 250px;
  }

  .buyer-card {
    align-items: flex-start;
  }

  .thumb-button {
    flex-basis: 60px;
    width: 60px;
    height: 60px;
  }

  .dialog-two-cols {
    grid-template-columns: 1fr;
    gap: 0;
  }
}
</style>
