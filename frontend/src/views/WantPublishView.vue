<template>
  <PageContainer :title="isEdit ? '编辑求购' : '发布求购'" :subtitle="pageSubtitle">
    <template #actions>
      <el-button text @click="goBack">
        <el-icon><ArrowLeft /></el-icon>
        返回
      </el-button>
    </template>

    <div v-if="loading" class="surface publish-loading">
      <el-skeleton animated :rows="10" />
    </div>

    <section v-else-if="notFound || forbidden" class="surface publish-missing">
      <EmptyState
        :description="forbidden ? '你无权编辑该求购' : '求购不存在或已被删除'"
        action-text="返回我的求购"
        @action="router.push('/me/wants')"
      />
    </section>

    <template v-else>
      <el-form
        ref="formRef"
        :model="form"
        :rules="rules"
        label-position="top"
        class="publish-form"
        :disabled="readonly"
      >
        <div v-if="isEdit && currentStatus" class="edit-status-bar surface">
          <span class="status-label">当前状态</span>
          <StatusTag kind="want" :value="currentStatus" />
          <span class="muted small">{{ statusDescription }}</span>
          <span class="spacer" />
          <el-button
            v-if="canSubmitFromPage && !readonly"
            size="small"
            type="primary"
            plain
            round
            :loading="submitting"
            @click="handleSubmitReview"
          >
            直接提交审核
          </el-button>
        </div>

        <el-alert v-if="metaError" type="error" :closable="false" show-icon class="form-alert">
          <template #title>分类与区域数据加载失败</template>
          <div class="alert-line">
            <span>下拉选项暂不可用，你仍可填写其他内容。</span>
            <el-button link type="primary" @click="loadMeta">重新加载</el-button>
          </div>
        </el-alert>

        <el-alert v-if="isEdit && readonly" type="warning" :closable="false" show-icon class="form-alert">
          <template #title>当前状态不可编辑</template>
          <span>{{ readonlyReason }}</span>
        </el-alert>

        <el-alert v-if="isEdit && currentStatus === 'OPEN' && readonly" type="info" :closable="false" show-icon class="form-alert">
          <template #title>求购中不可直接编辑，请先下架</template>
          <span>请前往「我的求购」下架该求购后，再进入编辑页修改并重新提交审核。</span>
          <el-button link type="primary" @click="router.push('/me/wants')">前往我的求购</el-button>
        </el-alert>

        <el-alert v-if="rejectReason" type="error" :closable="false" show-icon class="form-alert">
          <template #title>审核驳回原因</template>
          <span>{{ rejectReason }}</span>
        </el-alert>

        <div class="form-grid">
          <div class="form-main">
            <section class="surface form-section">
              <h2 class="section-title"><span class="bar"></span>基本信息</h2>

              <el-form-item label="求购标题" prop="title">
                <el-input
                  v-model="form.title"
                  maxlength="100"
                  show-word-limit
                  placeholder="例如：求购高等数学（第七版）教材，九成新以上"
                />
              </el-form-item>

              <div class="two-cols">
                <el-form-item label="求购分类" prop="categoryId">
                  <el-select v-model="form.categoryId" placeholder="请选择分类" class="full-width" :loading="metaLoading">
                    <el-option
                      v-for="category in categories"
                      :key="category.id"
                      :label="category.name"
                      :value="category.id"
                    />
                  </el-select>
                </el-form-item>

                <el-form-item label="可接受成色" prop="acceptableCondition">
                  <el-select v-model="form.acceptableCondition" placeholder="请选择可接受成色" class="full-width">
                    <el-option
                      v-for="option in conditionChoices"
                      :key="option.value"
                      :label="option.label"
                      :value="option.value"
                    />
                  </el-select>
                </el-form-item>
              </div>

              <div class="two-cols">
                <el-form-item label="预算上限（元）" prop="budgetMax">
                  <el-input-number
                    v-model="form.budgetMax"
                    :min="0"
                    :max="99999999.99"
                    :precision="2"
                    :step="1"
                    controls-position="right"
                    placeholder="0 表示可接受免费赠送"
                    class="full-width"
                  />
                </el-form-item>

                <el-form-item label="交付区域" prop="handoverArea">
                  <el-select
                    v-model="form.handoverArea"
                    filterable
                    allow-create
                    default-first-option
                    clearable
                    :value-on-clear="''"
                    placeholder="选择或输入校内交付区域"
                    class="full-width"
                  >
                    <el-option v-for="areaItem in areaChoices" :key="areaItem" :label="areaItem" :value="areaItem" />
                  </el-select>
                </el-form-item>
              </div>

              <el-form-item label="求购说明" prop="description">
                <el-input
                  v-model="form.description"
                  type="textarea"
                  :rows="7"
                  maxlength="2000"
                  show-word-limit
                  placeholder="请描述你想要的物品、版本、成色要求、交付时间等，至少 10 个字。"
                />
              </el-form-item>
            </section>
          </div>

          <aside class="form-side">
            <section class="surface form-section">
              <div class="side-title-row">
                <h2 class="section-title"><span class="bar"></span>参考图片</h2>
                <span class="muted small">{{ form.images.length }} / 6</span>
              </div>
              <p class="field-tip">
                第一张图片将作为求购封面（选填）。支持 png、jpg、jpeg、webp、gif，单张不超过 5MB。
              </p>

              <ImageUploadGrid v-model="form.images" :max="6" :disabled="readonly" />

              <p v-if="!readonly && !form.images.length" class="muted small image-hint">
                参考图选填，最多 6 张；未上传图片时求购广场会展示默认占位图。
              </p>
            </section>

            <section class="surface form-section tips-card">
              <h2 class="section-title"><span class="bar"></span>发布须知</h2>
              <ul class="tips-list">
                <li>请如实描述求购物品与预算，避免引起误解。</li>
                <li>求购审核通过后将在求购广场展示，卖家可主动向你提出订单。</li>
                <li>同一求购可收到多份报价，由你选择接受其中一份；接受后其余待确认报价将自动取消。</li>
                <li>平台不提供在线支付与物流，请在校内公共区域当面交易。</li>
                <li>禁止发布违禁物品、虚假求购或与交易无关的广告。</li>
              </ul>
            </section>
          </aside>
        </div>
      </el-form>

      <div class="form-actions surface">
        <div class="actions-info">
          <StatusTag v-if="currentStatus" kind="want" :value="currentStatus" />
          <span class="muted small">{{ actionHint }}</span>
        </div>
        <div class="actions-buttons">
          <el-button v-if="readonly" size="large" @click="router.push('/me/wants')">返回我的求购</el-button>
          <template v-else>
            <el-button size="large" :loading="draftSaving" :disabled="submitting" @click="handleSaveDraft">
              保存草稿
            </el-button>
            <el-button
              type="primary"
              size="large"
              :loading="submitting"
              :disabled="draftSaving"
              @click="handleSubmitReview"
            >
              提交审核
            </el-button>
          </template>
        </div>
      </div>
    </template>
  </PageContainer>
</template>

<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import type {
  CategoryVO,
  ItemCondition,
  OptionVO,
  WantedDetailVO,
  WantedUpsertPayload,
  WantStatus
} from '@/types'
import { metaApi } from '@/api/item'
import { wantApi } from '@/api/want'
import {
  areas as fallbackAreas,
  conditionOptions as fallbackConditionOptions
} from '@/utils/dict'
import { canSubmitWant, canEditWant } from '@/utils/want'
import PageContainer from '@/components/PageContainer.vue'
import EmptyState from '@/components/EmptyState.vue'
import StatusTag from '@/components/StatusTag.vue'
import ImageUploadGrid from '@/components/ImageUploadGrid.vue'

interface WantPublishForm {
  title: string
  categoryId: number | null
  acceptableCondition: ItemCondition | ''
  budgetMax: number | null | undefined
  handoverArea: string
  description: string
  images: string[]
}

const route = useRoute()
const router = useRouter()

const formRef = ref<FormInstance>()
const form = reactive<WantPublishForm>(createEmptyForm())

const categories = ref<CategoryVO[]>([])
const metaConditions = ref<OptionVO[]>([])
const metaAreas = ref<string[]>([])
const metaLoading = ref(false)
const metaError = ref(false)

const loading = ref(true)
const notFound = ref(false)
const forbidden = ref(false)
const readonly = ref(false)
const currentStatus = ref<WantStatus | ''>('')
const rejectReason = ref('')
const currentWantId = ref<number | null>(null)

const draftSaving = ref(false)
const submitting = ref(false)

const isEdit = computed(() => route.name === 'want-edit')

const pageSubtitle = computed(() =>
  isEdit.value
    ? '修改求购信息；草稿、审核驳回或已下架的求购可修改后重新提交审核'
    : '填写求购需求，保存草稿或提交平台审核后在求购广场展示'
)

const conditionChoices = computed(() =>
  metaConditions.value.length ? metaConditions.value : fallbackConditionOptions
)

const areaChoices = computed(() => {
  const base = metaAreas.value.length ? [...metaAreas.value] : [...fallbackAreas]
  if (form.handoverArea && !base.includes(form.handoverArea)) base.push(form.handoverArea)
  return base
})

const canSubmitFromPage = computed(
  () => !!currentStatus.value && canSubmitWant(currentStatus.value) && !readonly.value
)

const readonlyReason = computed(() => {
  switch (currentStatus.value) {
    case 'PENDING':
      return '求购正在审核中，暂不能编辑。审核完成后可再修改。'
    case 'OPEN':
      return '求购正在求购广场展示中，暂不能直接编辑。请先在「我的求购」下架，再编辑并重新提交审核。'
    case 'IN_PROGRESS':
      return '该求购已有进行中的订单，暂不能编辑。'
    case 'FULFILLED':
      return '该求购已满足，不能再编辑。'
    case 'VIOLATED':
      return '该求购因违规被下架，暂不能编辑。如有疑问请联系平台。'
    default:
      return '当前状态下的求购不支持编辑。'
  }
})

const statusDescription = computed(() => {
  switch (currentStatus.value) {
    case 'DRAFT':
      return '完善信息后可提交审核。'
    case 'PENDING':
      return '平台审核中，请耐心等待。'
    case 'REJECTED':
      return '请根据驳回原因修改后重新提交。'
    case 'OPEN':
      return '求购中，等待卖家向你提出订单；如需修改请先下架再编辑重审。'
    case 'IN_PROGRESS':
      return '已有进行中的订单，求购暂时锁定。'
    case 'FULFILLED':
      return '求购已满足。'
    case 'OFF_SHELF':
      return '已下架，可修改后重新提交审核。'
    case 'VIOLATED':
      return '因违规被下架。'
    default:
      return ''
  }
})

const actionHint = computed(() => {
  if (readonly.value) return '当前状态不可编辑'
  return '保存草稿不会提交审核，可稍后继续编辑；提交审核后由平台审核展示'
})

const rules: FormRules<WantPublishForm> = {
  title: [
    {
      required: true,
      validator: (_rule, value, callback) => {
        const text = typeof value === 'string' ? value.trim() : ''
        if (!text) {
          callback(new Error('请输入求购标题'))
        } else if (text.length < 2 || text.length > 100) {
          callback(new Error('标题长度须为 2-100 个字符'))
        } else {
          callback()
        }
      },
      trigger: 'blur'
    }
  ],
  categoryId: [{ required: true, message: '请选择求购分类', trigger: 'change' }],
  acceptableCondition: [{ required: true, message: '请选择可接受成色', trigger: 'change' }],
  budgetMax: [
    {
      required: true,
      validator: (_rule, value, callback) => {
        if (value === null || value === undefined || value === '') {
          callback(new Error('请输入预算上限，0 元表示可接受免费赠送'))
        } else if (typeof value !== 'number' || Number.isNaN(value) || value < 0) {
          callback(new Error('预算上限必须大于等于 0'))
        } else if (value > 99999999.99) {
          callback(new Error('预算上限不能超过 99999999.99 元'))
        } else {
          callback()
        }
      },
      trigger: ['blur', 'change']
    }
  ],
  handoverArea: [
    {
      required: true,
      validator: (_rule, value, callback) => {
        const text = typeof value === 'string' ? value.trim() : ''
        if (!text) {
          callback(new Error('请选择或输入交付区域'))
        } else if (text.length > 50) {
          callback(new Error('交付区域不能超过 50 个字符'))
        } else {
          callback()
        }
      },
      trigger: 'change'
    }
  ],
  description: [
    {
      required: true,
      validator: (_rule, value, callback) => {
        const text = typeof value === 'string' ? value.trim() : ''
        if (!text) {
          callback(new Error('请填写求购说明'))
        } else if (text.length < 10) {
          callback(new Error('求购说明至少需要 10 个字'))
        } else if (text.length > 2000) {
          callback(new Error('求购说明不能超过 2000 个字'))
        } else {
          callback()
        }
      },
      trigger: 'blur'
    }
  ]
}

function createEmptyForm(): WantPublishForm {
  return {
    title: '',
    categoryId: null,
    acceptableCondition: '',
    budgetMax: undefined,
    handoverArea: '',
    description: '',
    images: []
  }
}

function resetForm(): void {
  Object.assign(form, createEmptyForm())
}

function fillForm(detail: WantedDetailVO): void {
  form.title = detail.title
  form.categoryId = detail.categoryId
  form.acceptableCondition = (detail.acceptableCondition || '') as ItemCondition | ''
  form.budgetMax = detail.budgetMax
  form.handoverArea = detail.handoverArea || ''
  form.description = detail.description || ''
  form.images = Array.isArray(detail.images) ? detail.images.slice(0, 6) : []
}

function parseWantId(value: string | string[]): number | null {
  const raw = Array.isArray(value) ? value[0] : value
  if (!raw || !/^\d+$/.test(raw)) return null
  const parsed = Number(raw)
  return Number.isInteger(parsed) && parsed > 0 ? parsed : null
}

async function loadMeta(): Promise<void> {
  metaLoading.value = true
  metaError.value = false
  try {
    const meta = await metaApi.get()
    categories.value = meta.categories
    metaConditions.value = meta.conditions
    metaAreas.value = meta.areas
  } catch {
    metaError.value = true
  } finally {
    metaLoading.value = false
  }
}

let initSeq = 0

async function initialize(): Promise<void> {
  const seq = ++initSeq
  loading.value = true
  notFound.value = false
  forbidden.value = false
  readonly.value = false
  currentStatus.value = ''
  rejectReason.value = ''
  currentWantId.value = null
  resetForm()
  formRef.value?.clearValidate()

  if (!categories.value.length && !metaLoading.value) {
    void loadMeta()
  }

  if (!isEdit.value) {
    loading.value = false
    return
  }

  const id = parseWantId(route.params.id)
  if (id === null) {
    loading.value = false
    notFound.value = true
    return
  }

  try {
    const detail = await wantApi.detail(id)
    if (seq !== initSeq) return
    if (!detail.isOwner) {
      forbidden.value = true
      return
    }
    currentWantId.value = detail.id
    currentStatus.value = detail.status
    rejectReason.value = detail.rejectReason || ''
    readonly.value = !canEditWant(detail.status)
    fillForm(detail)
  } catch {
    if (seq === initSeq) notFound.value = true
  } finally {
    if (seq === initSeq) loading.value = false
  }
}

async function validateForm(): Promise<boolean> {
  if (!formRef.value) return false
  try {
    await formRef.value.validate()
    return true
  } catch {
    return false
  }
}

function buildPayload(): WantedUpsertPayload {
  return {
    title: form.title.trim(),
    categoryId: form.categoryId,
    acceptableCondition: form.acceptableCondition,
    budgetMax: form.budgetMax ?? null,
    handoverArea: (form.handoverArea || '').trim(),
    description: form.description.trim(),
    images: form.images.slice(0, 6)
  }
}

async function persistForm(): Promise<WantedDetailVO | null> {
  const payload = buildPayload()
  const saved =
    currentWantId.value !== null
      ? await wantApi.update(currentWantId.value, payload)
      : await wantApi.create(payload)
  currentWantId.value = saved.id
  currentStatus.value = saved.status
  rejectReason.value = saved.rejectReason || ''
  return saved
}

async function handleSaveDraft(): Promise<void> {
  if (draftSaving.value || submitting.value) return
  const valid = await validateForm()
  if (!valid) return

  draftSaving.value = true
  try {
    const saved = await persistForm()
    if (!saved) return
    if (saved.status === 'PENDING') {
      ElMessage.success('修改已提交审核，请等待审核结果')
    } else {
      ElMessage.success('求购信息已保存')
    }
    await router.push('/me/wants')
  } catch {
    /* 拦截器已统一提示，保留表单内容 */
  } finally {
    draftSaving.value = false
  }
}

async function handleSubmitReview(): Promise<void> {
  if (submitting.value || draftSaving.value) return

  const valid = await validateForm()
  if (!valid) return

  if (form.images.length > 6) {
    ElMessage.warning('参考图最多添加 6 张')
    return
  }

  submitting.value = true
  try {
    const saved = await persistForm()
    if (!saved) return

    if (saved.status === 'PENDING') {
      ElMessage.success('修改已提交审核，请等待审核结果')
    } else if (saved.status === 'OPEN') {
      ElMessage.success('求购信息已保存，当前仍为求购中状态')
    } else {
      const submitted = await wantApi.submit(saved.id)
      currentStatus.value = submitted.status
      ElMessage.success('已提交审核，请等待平台审核')
    }
    await router.push('/me/wants')
  } catch {
    /* 拦截器已统一提示，页面停留在当前表单以便重试 */
  } finally {
    submitting.value = false
  }
}

function goBack(): void {
  router.back()
}

watch(
  [() => route.name, () => route.params.id],
  () => {
    void initialize()
  },
  { immediate: true }
)
</script>

<style scoped>
.publish-loading,
.publish-missing {
  padding: 24px;
}

.publish-form {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.edit-status-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  padding: 12px 18px;
}

.status-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-700);
}

.form-alert {
  border-radius: 10px;
}

.alert-line {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.form-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 16px;
  align-items: start;
}

.form-main,
.form-side {
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.form-section {
  padding: 20px 22px;
}

.two-cols {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
}

.full-width {
  width: 100%;
}

.side-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.side-title-row .section-title {
  margin-bottom: 0;
}

.field-tip {
  margin: 8px 0 12px;
  font-size: 12px;
  line-height: 1.7;
  color: var(--ink-500);
}

.image-hint {
  margin: 10px 0 0;
  line-height: 1.7;
}

.tips-list {
  margin: 0;
  padding-left: 18px;
  color: var(--ink-700);
  font-size: 12px;
  line-height: 1.9;
}

.form-actions {
  position: sticky;
  bottom: 10px;
  z-index: 5;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 16px;
  padding: 14px 20px;
  box-shadow: 0 8px 24px rgba(31, 107, 74, 0.12);
}

.actions-info {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.actions-buttons {
  display: flex;
  gap: 9px;
}

.actions-buttons .el-button + .el-button {
  margin-left: 0;
}

@media (max-width: 980px) {
  .form-grid {
    grid-template-columns: 1fr;
  }

  .form-side {
    display: grid;
    grid-template-columns: 1fr 1fr;
    align-items: start;
  }
}

@media (max-width: 768px) {
  .two-cols {
    grid-template-columns: 1fr;
  }

  .form-side {
    display: flex;
  }

  .form-section {
    padding: 16px;
  }

  .form-actions {
    position: static;
    flex-direction: column;
    align-items: stretch;
  }

  .actions-buttons {
    flex-direction: column;
  }

  .actions-buttons .el-button {
    width: 100%;
  }
}
</style>
