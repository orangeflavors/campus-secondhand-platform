<template>
  <router-link
    :to="`/wants/${want.id}`"
    class="want-card"
    :class="{ 'is-inactive': want.status !== 'OPEN' }"
  >
    <div class="cover">
      <el-image v-if="want.coverUrl" :src="want.coverUrl" fit="cover" class="cover-img">
        <template #error>
          <div class="cover-fallback"><el-icon><Sell /></el-icon><span>求购需求</span></div>
        </template>
      </el-image>
      <div v-else class="cover-fallback">
        <el-icon><Sell /></el-icon>
        <span>求购需求</span>
      </div>
      <StatusTag
        v-if="want.status !== 'OPEN'"
        kind="want"
        :value="want.status"
        :text="want.statusText"
        effect="dark"
        class="status"
      />
      <span class="condition">可接受 · {{ want.conditionText }}</span>
    </div>

    <div class="body">
      <h3 class="title" :title="want.title">{{ want.title }}</h3>
      <div class="meta">
        <span>{{ want.categoryName }}</span>
        <template v-if="want.handoverArea">
          <span class="dot">·</span>
          <span>{{ want.handoverArea }}</span>
        </template>
      </div>

      <div class="budget-row">
        <div class="budget">
          <span class="budget-label">预算上限</span>
          <strong class="budget-value" :class="{ 'is-free': want.budgetMax === 0 }">
            {{ formatPrice(want.budgetMax) }}
          </strong>
        </div>
        <span class="buyer">
          <UserAvatar :nickname="want.buyerNickname" :size="22" />
          <span class="buyer-name">{{ want.buyerNickname }}</span>
          <el-tooltip
            v-if="want.buyerAuthStatus === 'VERIFIED'"
            content="已完成校园认证"
            placement="top"
          >
            <el-icon class="verified"><CircleCheckFilled /></el-icon>
          </el-tooltip>
        </span>
      </div>

      <div class="sub">
        <span>{{ formatDate(want.listedAt || want.createdAt) }} 发布</span>
        <span class="cta">查看详情 →</span>
      </div>
    </div>
  </router-link>
</template>

<script setup lang="ts">
import type { WantedCardVO } from '@/types'
import { formatDate, formatPrice } from '@/utils/format'
import StatusTag from './StatusTag.vue'
import UserAvatar from './UserAvatar.vue'

defineProps<{ want: WantedCardVO }>()
</script>

<style scoped>
.want-card {
  display: flex;
  flex-direction: column;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 14px;
  overflow: hidden;
  transition: transform 0.18s ease, box-shadow 0.18s ease, border-color 0.18s ease;
  color: inherit;
}

.want-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 12px 28px rgba(217, 119, 6, 0.12);
  border-color: #f0dec1;
}

.want-card.is-inactive {
  opacity: 0.82;
}

.cover {
  position: relative;
  aspect-ratio: 16 / 9;
  background: linear-gradient(135deg, #fff7e8, #fdfcfa 60%, #f3faf6);
  overflow: hidden;
}

.cover-img {
  width: 100%;
  height: 100%;
  display: block;
}

.cover-fallback {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: #d9a441;
  font-size: 13px;
  letter-spacing: 1px;
  background:
    radial-gradient(circle at 82% 18%, rgba(245, 158, 11, 0.16), transparent 34%),
    linear-gradient(135deg, #fff8ea 0%, #fdfcf8 55%, #eef8f2 100%);
}

.cover-fallback .el-icon {
  font-size: 34px;
}

.status {
  position: absolute;
  top: 10px;
  left: 10px;
}

.condition {
  position: absolute;
  right: 10px;
  bottom: 10px;
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.9);
  color: #a16207;
  backdrop-filter: blur(2px);
  max-width: calc(100% - 20px);
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.body {
  padding: 12px 14px 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex: 1;
}

.title {
  margin: 0;
  font-size: 15px;
  line-height: 1.45;
  font-weight: 600;
  color: var(--ink-900);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  min-height: 43px;
}

.meta {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
  font-size: 12px;
  color: var(--ink-500);
}

.dot {
  color: var(--ink-300);
}

.budget-row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  margin-top: auto;
}

.budget {
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.budget-label {
  font-size: 10px;
  color: var(--ink-500);
  letter-spacing: 0.3px;
}

.budget-value {
  color: #d97706;
  font-size: 19px;
  line-height: 1.25;
  font-weight: 700;
  font-family: 'DIN Alternate', 'Helvetica Neue', Arial, sans-serif;
}

.budget-value.is-free {
  color: var(--brand-600);
  font-size: 17px;
}

.buyer {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-width: 0;
  max-width: 56%;
  font-size: 12px;
  color: var(--ink-500);
}

.buyer-name {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.verified {
  color: var(--brand-500);
  flex-shrink: 0;
}

.sub {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--line);
  font-size: 11px;
  color: var(--ink-300);
}

.cta {
  color: #b45309;
  flex-shrink: 0;
}
</style>
