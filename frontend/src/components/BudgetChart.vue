<script setup lang="ts">
import { computed } from "vue";
import type { TripPlan } from "../types";

const props = defineProps<{ plan: TripPlan }>();
const categories = [
  ["transport", "交通", "var(--cta)"], ["hotel", "住宿", "#40968e"],
  ["meals", "餐饮", "#738ac0"], ["tickets", "门票", "#d7ad57"],
] as const;
function amount(n: number | null | undefined) {
  return n != null && Number.isFinite(Number(n)) && n >= 0 ? Number(n) : null;
}
function yuan(n: number | null) {
  return n == null ? "暂无" : "¥" + n.toLocaleString("zh-CN", { maximumFractionDigits: 2 });
}
const parts = computed(() => categories.map(([key, name, color]) =>
  ({ name, color, value: amount(props.plan.budget_breakdown?.[key]) })));
const sum = computed(() => parts.value.every(i => i.value != null)
  ? parts.value.reduce((s, p) => s + (p.value ?? 0), 0) : null);
const total = computed(() => amount(props.plan.estimated_budget) ?? sum.value);
const balance = computed(() => total.value != null && props.plan.budget > 0
  ? Math.round((props.plan.budget - total.value) * 100) / 100 : null);
const difference = computed(() => sum.value != null && total.value != null
  ? Math.round(Math.abs(sum.value - total.value) * 100) / 100 : 0);
const ring = computed(() => {
  if (!sum.value) return "var(--soft)";
  let end = 0;
  const stops = parts.value.map(p => {
    const start = end;
    end += 100 * (p.value ?? 0) / sum.value!;
    return p.color + " " + start + "% " + end + "%";
  });
  return "conic-gradient(" + stops.join(",") + ")";
});
</script>

<template>
  <section v-if="plan.budget_breakdown || total != null" class="budget">
    <div class="breakdown">
      <div class="ring" :style="{ background: ring }">
        <div>
          <span>{{ amount(plan.estimated_budget) == null ? '明细合计' : '预估总费用' }}</span>
          <strong>{{ yuan(total) }}</strong>
        </div>
      </div>
      <div v-if="plan.budget_breakdown" class="legend">
        <div v-for="p in parts" :key="p.name" class="part">
          <i :style="{ background: p.color }" />{{ p.name }}
          <b>{{ yuan(p.value) }}</b>
          <span>{{ sum && p.value != null ? (100 * p.value / sum).toFixed(1) + '%' : '—' }}</span>
        </div>
      </div>
      <p v-else>这条行程缺少分类明细。</p>
    </div>
    <p v-if="difference" class="warning">明细合计 {{ yuan(sum) }}，与预估总费用相差 {{ yuan(difference) }}。占比按明细合计计算，请核对费用。</p>
    <p v-else-if="plan.budget_breakdown && sum == null">部分费用缺失，暂不计算占比。</p>
    <div v-if="total != null" class="metrics">
      <div v-if="plan.travelers > 0">人均预估<b>{{ yuan(total / plan.travelers) }}</b></div>
      <div v-if="plan.day_count > 0">全员日均<b>{{ yuan(total / plan.day_count) }}</b></div>
      <div v-if="balance != null" :class="{ warning: balance < 0 }">
        {{ balance < 0 ? "预计超支" : "预计结余" }}<b>{{ yuan(Math.abs(balance)) }}</b>
      </div>
    </div>
    <p>费用为规划估算，实际价格以预订时为准。</p>
  </section>
  <p v-else>这条行程暂无预算明细。</p>
</template>

<style scoped>
.budget { display: grid; gap: 18px; color: var(--muted); font-size: 13px; }
.breakdown { display: grid; grid-template-columns: 2fr 3fr; align-items: center; gap: 8%; }
.ring { width: min(100%, 182px); aspect-ratio: 1; border-radius: 50%; padding: 14px; justify-self: center; }
.ring > div { display: grid; align-content: center; text-align: center; height: 100%; border-radius: 50%; background: var(--surface); }
strong { color: var(--ink); font-size: 21px; overflow-wrap: anywhere; }
.part { display: grid; grid-template-columns: 10px 1fr auto 54px; gap: 12px; align-items: center; padding: 10px 0; }
.part + .part { border-top: 1px solid var(--line); }
.part i { width: 10px; height: 10px; border-radius: 3px; }
.part b { color: var(--ink); font-size: 15px; }
.part span { text-align: right; }
.metrics { display: flex; flex-wrap: wrap; gap: 14px; padding: 16px 20px; background: var(--soft); border-radius: 12px; }
.metrics div { flex: 1 0 auto; }
.metrics b { display: block; font-size: 18px; color: var(--ink); }
.warning, .warning b { color: var(--cta); }
@media(max-width: 640px) {
  .breakdown { grid-template-columns: 1fr; gap: 12px; }
  .metrics { padding: 14px; }
  .metrics b { font-size: 15px; }
}
</style>
