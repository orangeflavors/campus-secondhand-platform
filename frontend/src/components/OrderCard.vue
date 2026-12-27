<template>
  <div class="order-card">
    <div class="order-head">
      <div class="order-head-left">
        <span class="order-no">订单号 {{ order.orderNo }}</span>
        <el-tag
          size="small"
          :type="isDemand ? 'warning' : 'success'"
          effect="plain"
          round
        >
          {{ sourceLabel }}
        </el-tag>
        <el-tag size="small" type="info" effect="plain" round>
          {{ order.myRole === 'BUYER' ? '我买到的' : '我卖出的' }}
        </el-tag>
      </div>
      <StatusTag kind="order" :value="order.status" :text="order.statusText" />
    </div>
    <router-link :to="`/me/orders/${order.id}`" class="order-body">
      <el-image :src="targetCover" fit="cover" class="thumb">
        <template #error>
          <div class="thumb-fallback">
            <el-icon>
              <Sell v-if="isDemand" />
              <Picture v-else />
            </el-icon>
          </div>
        </template>
      </el-image>
      <div class="info">
        <h4 :title="targetTitle">{{ targetTitle }}</h4>
        <p class="muted small">{{ order.statusText }}</p>
        <p class="muted small">
          {{ otherParty.label }}：{{ otherParty.nickname }} ·
          {{ formatDateTime(order.createdAt) }}
        </p>
        <p v-if="isDemand" class="muted small demand-line">
          求购预算 {{ formatPrice(order.demand?.budgetMax) }}
          <template v-if="offerConditionText"> · 报价成色 {{ offerConditionText }}</template>
        </p>
      </div>
      <div class="amount">
        <span class="price" :class="{ 'is-free': amountFree }">{{ amountText }}</span>
        <span class="role">{{ amountCaption }}</span>
      </div>
    </router-link>
    <div v-if="$slots.actions" class="order-actions">
      <slot name="actions" />
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import type { OrderVO } from '@/types'
import { formatDateTime, formatPrice } from '@/utils/format'
import {
  isDemandOrder,
  orderAmountCaption,
  orderAmountFree,
  orderAmountText,
  orderOfferConditionText,
  orderOtherParty,
  orderSourceLabel,
  orderTargetCover,
  orderTargetTitle
} from '@/utils/order'
import StatusTag from './StatusTag.vue'

const props = defineProps<{ order: OrderVO }>()

const isDemand = computed(() => isDemandOrder(props.order))
const sourceLabel = computed(() => orderSourceLabel(props.order))
const targetTitle = computed(() => orderTargetTitle(props.order))
const targetCover = computed(() => orderTargetCover(props.order))
const otherParty = computed(() => orderOtherParty(props.order))
const amountText = computed(() => orderAmountText(props.order))
const amountFree = computed(() => orderAmountFree(props.order))
const amountCaption = computed(() => orderAmountCaption(props.order))
const offerConditionText = computed(() => orderOfferConditionText(props.order))
</script>

<style scoped>
.order-card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 14px;
  padding: 16px 18px;
  transition: box-shadow 0.18s ease;
}

.order-card:hover {
  box-shadow: 0 8px 22px rgba(31, 107, 74, 0.08);
}

.order-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-bottom: 12px;
  border-bottom: 1px dashed var(--line);
}

.order-head-left {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 7px;
  min-width: 0;
}

.order-no {
  font-size: 12px;
  color: var(--ink-500);
  letter-spacing: 0.3px;
}

.order-body {
  display: flex;
  gap: 14px;
  align-items: center;
  padding: 14px 0 4px;
  color: inherit;
}

.thumb {
  width: 76px;
  height: 76px;
  border-radius: 10px;
  overflow: hidden;
  flex-shrink: 0;
  background: var(--brand-50);
}

.thumb-fallback {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--ink-300);
  font-size: 24px;
  background: linear-gradient(135deg, #fff7e8, #f3faf6);
}

.info {
  flex: 1;
  min-width: 0;
}

.info h4 {
  margin: 0 0 6px;
  font-size: 15px;
  font-weight: 600;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.info p {
  margin: 4px 0;
}

.demand-line {
  color: #a16207;
}

.amount {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 4px;
  flex-shrink: 0;
}

.amount .price {
  font-size: 17px;
  color: #d9480f;
  font-weight: 700;
  white-space: nowrap;
}

.amount .price.is-free {
  color: var(--brand-600);
}

.role {
  font-size: 11px;
  color: var(--ink-500);
}

.order-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  padding-top: 12px;
  border-top: 1px dashed var(--line);
  margin-top: 8px;
}

@media (max-width: 640px) {
  .order-head {
    align-items: flex-start;
    flex-direction: column;
  }

  .order-body {
    flex-wrap: wrap;
  }

  .amount {
    width: 100%;
    flex-direction: row;
    align-items: center;
    justify-content: space-between;
  }
}
</style>
