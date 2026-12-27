<template>
  <el-dialog
    :model-value="modelValue"
    title="举报用户"
    width="min(520px, 94vw)"
    :close-on-click-modal="false"
    :show-close="!submitting"
    append-to-body
    destroy-on-close
    @update:model-value="onVisibleChange"
    @closed="onClosed"
  >
    <template v-if="user">
      <div class="report-target">
        <el-icon><UserFilled /></el-icon>
        <div>
          <span class="muted small">举报对象</span>
          <strong>{{ user.nickname }}</strong>
        </div>
      </div>

      <el-alert
        type="warning"
        :closable="false"
        show-icon
        title="请基于真实发生的情况说明对方的具体违规行为；恶意举报或捏造事实将不被支持。"
        class="report-alert"
      />

      <el-form ref="formRef" :model="form" :rules="rules" label-position="top">
        <el-form-item label="举报类别" prop="category">
          <el-select v-model="form.category" placeholder="请选择举报类别" class="full-width">
            <el-option
              v-for="option in categoryOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="举报说明" prop="description">
          <el-input
            v-model="form.description"
            type="textarea"
            :rows="5"
            maxlength="1000"
            show-word-limit
            placeholder="请描述对方的具体违规行为、发生时间与经过（至少 5 个字）"
          />
        </el-form-item>
      </el-form>

      <p class="report-note muted small">
        提交后可在“我的举报”中查看处理进度；举报信息仅用于平台处理与反馈。
      </p>
    </template>

    <template #footer>
      <el-button :disabled="submitting" @click="closeDialog">取消</el-button>
      <el-button type="danger" :loading="submitting" :disabled="!user" @click="submitReport">
        提交举报
      </el-button>
    </template>
  </el-dialog>
</template>

<script setup lang="ts">
import { nextTick, reactive, ref, watch } from 'vue'
import { ElMessage, type FormInstance, type FormRules } from 'element-plus'
import { reportApi } from '@/api/social'
import { reportCategoryOptions } from '@/utils/dict'
import type { ReportVO } from '@/types'

interface ReportTargetUser {
  id: number
  nickname: string
}

const props = defineProps<{
  modelValue: boolean
  user: ReportTargetUser | null
}>()

const emit = defineEmits<{
  'update:modelValue': [value: boolean]
  submitted: [report: ReportVO]
}>()

// 对用户举报时，“违禁物品”属于商品维度的类别，留在商品举报入口即可。
const categoryOptions = reportCategoryOptions.filter((option) => option.value !== 'PROHIBITED')

const formRef = ref<FormInstance>()
const submitting = ref(false)
const form = reactive({ category: '', description: '' })

const rules: FormRules = {
  category: [{ required: true, message: '请选择举报类别', trigger: 'change' }],
  description: [
    { required: true, message: '请填写举报说明', trigger: 'blur' },
    { min: 5, max: 1000, message: '举报说明需为 5～1000 个字符', trigger: 'blur' }
  ]
}

function closeDialog(): void {
  if (!submitting.value) emit('update:modelValue', false)
}

function onVisibleChange(value: boolean): void {
  if (!submitting.value) emit('update:modelValue', value)
}

function onClosed(): void {
  form.category = ''
  form.description = ''
  submitting.value = false
}

watch(
  () => props.modelValue,
  (visible) => {
    if (!visible) return
    form.category = ''
    form.description = ''
    submitting.value = false
    void nextTick(() => formRef.value?.clearValidate())
  }
)

async function submitReport(): Promise<void> {
  const target = props.user
  if (!target || !formRef.value || submitting.value) return
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  const description = form.description.trim()
  if (description.length < 5) {
    ElMessage.warning('举报说明至少需要 5 个字符')
    return
  }

  submitting.value = true
  try {
    const report = await reportApi.create({
      targetType: 'USER',
      targetId: target.id,
      category: form.category,
      description
    })
    ElMessage.success('举报已提交，平台会尽快核实处理')
    emit('submitted', report)
    emit('update:modelValue', false)
  } catch {
    /* 接口错误已由请求拦截器统一提示，保留弹窗与输入内容 */
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.report-target {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--brand-50);
}

.report-target > .el-icon {
  color: var(--brand-700);
  font-size: 22px;
}

.report-target div {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.report-target strong {
  color: var(--ink-900);
  font-size: 14px;
}

.report-alert {
  margin-bottom: 14px;
}

.report-note {
  margin: 0;
  line-height: 1.7;
}
</style>
