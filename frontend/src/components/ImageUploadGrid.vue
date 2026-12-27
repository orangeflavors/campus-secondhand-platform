<template>
  <div class="image-uploader">
    <div class="image-grid">
      <div v-for="(image, index) in modelValue" :key="`${image}-${index}`" class="image-item">
        <el-image
          :src="image"
          fit="cover"
          :preview-src-list="modelValue"
          :initial-index="index"
          preview-teleported
          class="image-preview"
        >
          <template #error>
            <div class="image-error"><el-icon><Picture /></el-icon></div>
          </template>
        </el-image>
        <span v-if="index === 0" class="cover-badge">{{ coverLabel }}</span>
        <button
          v-if="!disabled"
          type="button"
          class="image-remove"
          title="删除图片"
          @click="removeImage(index)"
        >
          <el-icon><Close /></el-icon>
        </button>
      </div>

      <el-upload
        v-if="modelValue.length < max && !disabled"
        class="upload-tile"
        :auto-upload="false"
        :show-file-list="false"
        :disabled="uploading"
        accept="image/png,image/jpeg,image/webp,image/gif"
        :on-change="handleFileChange"
      >
        <div class="upload-trigger">
          <el-icon v-if="uploading" class="is-loading"><Loading /></el-icon>
          <el-icon v-else><Plus /></el-icon>
          <span>{{ uploading ? '上传中…' : '上传图片' }}</span>
        </div>
      </el-upload>
    </div>

    <div v-if="!disabled" class="url-add">
      <el-input
        v-model="imageUrlInput"
        placeholder="或粘贴图片地址，如 /uploads/… 或 https://…"
        clearable
        @keyup.enter="addImageUrl"
      />
      <el-button :disabled="modelValue.length >= max" @click="addImageUrl">添加</el-button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref } from 'vue'
import { ElMessage, type UploadFile } from 'element-plus'
import { fileApi } from '@/api/file'

const props = withDefaults(
  defineProps<{
    modelValue: string[]
    max?: number
    disabled?: boolean
    coverLabel?: string
  }>(),
  { max: 6, disabled: false, coverLabel: '封面' }
)

const emit = defineEmits<{ 'update:modelValue': [value: string[]] }>()

const imageUrlInput = ref('')
const uploading = ref(false)

const ALLOWED_IMAGE_TYPES = ['image/png', 'image/jpeg', 'image/webp', 'image/gif']
const MAX_IMAGE_SIZE = 5 * 1024 * 1024

function updateImages(next: string[]): void {
  emit('update:modelValue', next)
}

function isAllowedImage(raw: File): boolean {
  const typeOk = ALLOWED_IMAGE_TYPES.includes(raw.type)
  const extOk = /\.(png|jpe?g|webp|gif)$/i.test(raw.name)
  return typeOk || extOk
}

async function handleFileChange(uploadFile: UploadFile): Promise<void> {
  const raw = uploadFile.raw
  if (!raw || uploading.value || props.disabled) return
  if (props.modelValue.length >= props.max) {
    ElMessage.warning(`最多添加 ${props.max} 张图片`)
    return
  }
  if (!isAllowedImage(raw)) {
    ElMessage.warning('仅支持 png、jpg、jpeg、webp、gif 格式的图片')
    return
  }
  if (raw.size > MAX_IMAGE_SIZE) {
    ElMessage.warning('单张图片不能超过 5MB')
    return
  }

  uploading.value = true
  try {
    const result = await fileApi.upload(raw)
    if (!result.url) {
      ElMessage.warning('图片上传失败，请重试')
      return
    }
    if (props.modelValue.includes(result.url)) {
      ElMessage.info('该图片已添加')
      return
    }
    if (props.modelValue.length >= props.max) {
      ElMessage.warning(`最多添加 ${props.max} 张图片`)
      return
    }
    updateImages([...props.modelValue, result.url])
    ElMessage.success('图片上传成功')
  } catch {
    /* 拦截器已统一提示 */
  } finally {
    uploading.value = false
  }
}

function addImageUrl(): void {
  if (props.disabled) return
  if (props.modelValue.length >= props.max) {
    ElMessage.warning(`最多添加 ${props.max} 张图片`)
    return
  }
  const url = imageUrlInput.value.trim()
  if (!url) {
    ElMessage.warning('请输入图片地址')
    return
  }
  if (!url.startsWith('/') && !/^https?:\/\//i.test(url)) {
    ElMessage.warning('图片地址需以 / 或 http(s):// 开头')
    return
  }
  if (url.length > 255) {
    ElMessage.warning('图片地址不能超过 255 个字符')
    return
  }
  if (props.modelValue.includes(url)) {
    ElMessage.info('该图片已添加')
    return
  }
  updateImages([...props.modelValue, url])
  imageUrlInput.value = ''
  ElMessage.success('图片已添加')
}

function removeImage(index: number): void {
  if (props.disabled) return
  updateImages(props.modelValue.filter((_, current) => current !== index))
}
</script>

<style scoped>
.image-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 9px;
}

.image-item {
  position: relative;
  overflow: hidden;
  aspect-ratio: 1 / 1;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--brand-50);
}

.image-preview {
  display: block;
  width: 100%;
  height: 100%;
}

.image-error {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--ink-300);
  font-size: 22px;
}

.cover-badge {
  position: absolute;
  left: 6px;
  bottom: 6px;
  padding: 2px 7px;
  border-radius: 8px;
  background: rgba(47, 130, 89, 0.88);
  color: #fff;
  font-size: 10px;
}

.image-remove {
  position: absolute;
  top: 4px;
  right: 4px;
  width: 22px;
  height: 22px;
  padding: 0;
  border: none;
  border-radius: 50%;
  background: rgba(28, 43, 36, 0.65);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  font-size: 12px;
}

.image-remove:hover {
  background: var(--el-color-danger);
}

.upload-tile {
  aspect-ratio: 1 / 1;
  border: 1px dashed #b9d8c8;
  border-radius: 10px;
  background: #fbfefc;
  overflow: hidden;
}

.upload-tile :deep(.el-upload) {
  width: 100%;
  height: 100%;
  display: block;
}

.upload-trigger {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: var(--brand-600);
  font-size: 12px;
  cursor: pointer;
  transition: background 0.16s ease;
}

.upload-trigger:hover {
  background: var(--brand-50);
}

.upload-trigger .el-icon {
  font-size: 22px;
}

.url-add {
  display: flex;
  gap: 8px;
  margin-top: 12px;
}

.url-add .el-input {
  flex: 1;
  min-width: 0;
}

@media (max-width: 480px) {
  .url-add {
    flex-direction: column;
  }
}
</style>
