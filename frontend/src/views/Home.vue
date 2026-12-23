<script setup lang="ts">
import {
  ArrowRight, CalendarDays, Check, CircleAlert, CircleDot, ClipboardList, MapPin,
  MessageSquare, Route, SlidersHorizontal, Sparkles, Users, Wallet, Umbrella, Footprints, Baby, Coins,
} from "@lucide/vue";
import { computed, reactive, ref, watch } from "vue";
import { preferenceOptions, dietaryOptions, hotelLevelOptions, type Profile } from "../services/portal";

import { createTrip, errMessage, isTimeoutError } from "../services/api";
import type { TripPlan, TripRequestPayload, TripRecord } from "../types";
import ChatPanel from "../components/chat-panel/ChatPanel.vue";

const emit = defineEmits<{ generated: [plan: TripPlan]; cancel: [] }>();

// 规划模式:表单式 / 对话式,前端二选一互斥
const mode = ref<"form" | "chat">("form");

// M4 起:对话式生成完成,与表单同路跳 Result
function onChatGenerated(plan: TripPlan) {
  emit("generated", plan);
}

const props = defineProps<{ profile: Profile; revision: TripPlan | null }>();
const strategies = [
  { id: "save", name: "省钱优先", icon: Coins, hint: "先留足往返和住宿费用，优先免费景点与公共交通。" },
  { id: "relax", name: "轻松慢游", icon: Footprints, hint: "每天最多两个主要景点，减少折返，午后留出休息时间。" },
  { id: "rain", name: "雨天备选", icon: Umbrella, hint: "优先室内场馆，每天给出可替换地点。适合提前准备雨天方案。" },
  { id: "family", name: "亲子友好", icon: Baby, hint: "增加互动体验和休息时间，减少长距离步行和换乘。" },
];
const strategy = ref("");
const chosen = computed(() => strategies.find(s => s.id === strategy.value));

function formatDate(d: Date): string {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
}

const today = new Date();
const todayPlus2 = new Date(today);
todayPlus2.setDate(todayPlus2.getDate() + 2);

const form = reactive({
  destination: "大理",
  departure: props.profile.departure,
  startDate: formatDate(today),
  endDate: formatDate(todayPlus2),
  travelers: 2,
  budget: 3200,
  pace: props.profile.pace,
  hotelLevel: props.profile.hotelLevel,
  preferences: [...props.profile.interests],
  dietaryPreferences: [...props.profile.dietary],
  notes: "",
});

// 已手动修改的规划草稿优先于个人中心的新默认值。
watch(() => props.profile, (next, old) => {
  for (const key of ["departure", "pace", "hotelLevel"] as const) {
    if (form[key] === old[key]) form[key] = next[key];
  }
  if (form.preferences.join() === old.interests.join()) form.preferences = [...next.interests];
  if (form.dietaryPreferences.join() === old.dietary.join()) form.dietaryPreferences = [...next.dietary];
});

const isSubmitting = ref(false);
const errorMsg = ref("");

watch(() => props.revision, plan => {
  if (!plan) return;
  strategy.value = errorMsg.value = "";
  Object.assign(form, {
    destination: plan.destination, departure: plan.departure || props.profile.departure,
    startDate: plan.start_date || "", endDate: plan.end_date || "",
    travelers: plan.travelers || 1, budget: plan.budget || 0,
    pace: ["轻松","适中","紧凑"].includes(plan.pace) ? plan.pace : props.profile.pace,
    hotelLevel: props.profile.hotelLevel, dietaryPreferences: [...props.profile.dietary],
    preferences: [...(plan.preferences || [])], notes: plan.special_notes || "",
  });
}, { immediate: true });

const reference = computed(() => {
  const plan = props.revision;
  if (!plan || plan.destination !== form.destination.trim()) return undefined;
  const outline = (plan.days || []).map((day, i) => {
    const places = (day.spots || []).map(s => s.name).filter(Boolean);
    return places.length ? "第" + (i + 1) + "天 " + places.join(" → ") : day.theme;
  }).filter(Boolean).join("；");
  return Array.from(outline).slice(0, 2400).join("") || undefined;
});

const dayCount = computed(() => {
  const s = new Date(form.startDate);
  const e = new Date(form.endDate);
  const diff = e.getTime() - s.getTime();
  return Number.isNaN(diff) ? 0 : Math.max(Math.floor(diff / 86400000) + 1, 0);
});

function toggle(list: string[], value: string) {
  const idx = list.indexOf(value);
  if (idx >= 0) list.splice(idx, 1);
  else list.push(value);
}

/** createTrip 返回 TripRecord;planJson 是完整 TripPlan JSON,解析后回填真实 id/source */
function toPlan(record: TripRecord): TripPlan {
  const plan = JSON.parse(record.planJson || "{}") as TripPlan;
  plan.id = record.id;
  if (record.source && !plan.source) plan.source = record.source;
  return plan;
}

async function submit() {
  if (isSubmitting.value) return;
  errorMsg.value = "";
  if (!form.departure.trim()) {
    errorMsg.value = "请填写出发城市";
    return;
  }
  if (!form.destination.trim()) {
    errorMsg.value = "请填写目的地城市";
    return;
  }
  if (!dayCount.value) {
    errorMsg.value = "请检查出行日期，结束日期不能早于开始日期";
    return;
  }
  const payload: TripRequestPayload = {
    title: null,
    destination: form.destination.trim(),
    departure: form.departure.trim(),
    start_date: form.startDate,
    end_date: form.endDate,
    travelers: form.travelers,
    budget: form.budget,
    preferences: form.preferences,
    pace: strategy.value === "relax" ? "轻松" : form.pace,
    strategy: strategy.value || undefined,
    reference_route: reference.value,
    hotel_level: form.hotelLevel,
    dietary_preferences: form.dietaryPreferences,
    special_notes: form.notes.trim() || null,
  };

  isSubmitting.value = true;
  try {
    const record = await createTrip(payload);
    emit("generated", toPlan(record));
  } catch (e) {
    if (isTimeoutError(e)) {
      errorMsg.value =
        "等待已超过 8 分钟。请先查看历史行程，若没有找到这条记录，请稍后重试或缩短行程。";
    } else {
      errorMsg.value = errMessage(e, "行程生成失败，请确认 AI 服务与后端都在运行");
    }
  } finally {
    isSubmitting.value = false;
  }
}
</script>

<template>
  <section class="page-stack">
    <header class="page-heading">
      <div>
        <h1>{{ revision ? 'AI 重新规划' : '规划新行程' }}</h1>
        <p v-if="revision">基于「{{ revision.title || revision.destination }}」另存新行程。请核对日期，住宿和饮食采用个人偏好。</p>
        <p v-else>{{ mode === 'form' ? '填写出行信息和偏好，让 AI 为你安排每日路线和预算。' : '和 AI 聊聊出行计划，确认信息后即可生成行程。' }}</p>
      </div>
      <button v-if="revision" class="button cancel" :disabled="isSubmitting" @click="emit('cancel')">退出重排</button>
      <div v-else class="segments" role="group" aria-label="规划方式">
        <button :aria-pressed="mode === 'form'" @click="mode = 'form'"><ClipboardList />表单规划</button>
        <button :aria-pressed="mode === 'chat'" @click="mode = 'chat'"><MessageSquare />对话规划</button>
      </div>
    </header>

    <form v-if="mode === 'form'" class="plan-grid" @input="errorMsg = ''" @submit.prevent="submit">
      <div class="page-stack">
        <section class="card strategy">
          <h2 class="card-title"><Sparkles />AI 规划策略 <small>选填 · 再次点击取消</small></h2>
          <div class="chips">
            <button v-for="s in strategies" :key="s.id" type="button" class="chip" :aria-pressed="strategy === s.id"
              @click="strategy = strategy === s.id ? '' : s.id"><component :is="s.icon" />{{ s.name }}</button>
          </div>
          <p v-if="chosen" class="note" aria-live="polite">{{ chosen.hint }}</p>
          <details v-if="reference" class="note"><summary>查看 AI 参考的原路线</summary>{{ reference }}</details>
          <p v-else-if="revision" class="note">目的地已更改或原路线缺失，本次仅按表单生成。</p>
        </section>
        <section class="card">
          <h2 class="card-title"><Route />出行信息</h2>
          <div class="field-grid">
            <label>
              <span class="field-label">出发城市</span>
              <span class="with-icon">
                <CircleDot />
                <input v-model.trim="form.departure" class="control" placeholder="例如，北京" required />
              </span>
            </label>
            <label>
              <span class="field-label">目的地城市</span>
              <span class="with-icon">
                <MapPin />
                <input v-model.trim="form.destination" class="control" placeholder="请输入目的地" required />
              </span>
            </label>
            <label>
              <span class="field-label">开始日期</span>
              <input v-model="form.startDate" type="date" class="control" required />
            </label>
            <label>
              <span class="field-label">结束日期</span>
              <input v-model="form.endDate" type="date" class="control" :min="form.startDate" required />
            </label>
            <label>
              <span class="field-label">出行人数</span>
              <span class="with-icon">
                <Users />
                <input v-model.number="form.travelers" type="number" class="control" min="1" required />
              </span>
            </label>
            <label>
              <span class="field-label">总预算（元）</span>
              <span class="with-icon">
                <Wallet />
                <input v-model.number="form.budget" type="number" class="control" min="0.01" step="any" required />
              </span>
            </label>
          </div>
          <p class="note">总预算包含往返交通费，首日行程会安排前往目的地的交通。</p>
        </section>

        <section class="card">
          <h2 class="card-title"><SlidersHorizontal />旅行偏好</h2>
          <div class="field-grid">
            <label>
              <span class="field-label">旅行节奏</span>
              <select v-if="strategy === 'relax'" class="control" disabled><option>轻松（慢游策略）</option></select>
              <select v-else v-model="form.pace" class="control">
                <option>轻松</option>
                <option>适中</option>
                <option>紧凑</option>
              </select>
            </label>
            <label>
              <span class="field-label">住宿档次</span>
              <select v-model="form.hotelLevel" class="control">
                <option v-for="lv in hotelLevelOptions" :key="lv">{{ lv }}</option>
              </select>
            </label>
          </div>
          <div v-for="group in [
            { title: '兴趣偏好', choices: [...new Set([...preferenceOptions,...(revision?.preferences || [])])], selected: form.preferences },
            { title: '饮食偏好', choices: dietaryOptions, selected: form.dietaryPreferences },
          ]" :key="group.title" class="preference" role="group" :aria-label="group.title">
            <span class="field-label">{{ group.title }} <small>可多选</small></span>
            <div class="chips">
              <button v-for="opt in group.choices" :key="opt" type="button" class="chip"
                :aria-pressed="group.selected.includes(opt)" @click="toggle(group.selected, opt)">
                <Check v-if="group.selected.includes(opt)" />{{ opt }}
              </button>
            </div>
          </div>
          <label class="preference">
            <span class="field-label">其他要求 <small>选填</small></span>
            <textarea v-model="form.notes" class="control" rows="3" placeholder="例如，想在洱海边看日落，尽量少安排早起的行程" />
          </label>
        </section>
      </div>

      <aside class="card preview">
        <div class="preview-cover">
          <img src="/landscapes/hike.webp" alt="" />
          <h2><MapPin /><span>{{ form.destination || "待定目的地" }}</span></h2>
        </div>
        <div class="preview-body">
          <h2 class="card-title">行程概览</h2>
          <dl>
            <div><dt><Route />路线</dt><dd>{{ form.departure || '出发地' }} <ArrowRight /> {{ form.destination || '目的地' }}</dd></div>
            <div><dt><CalendarDays />旅行天数</dt><dd>{{ dayCount }} 天</dd></div>
            <div><dt><Users />出行人数</dt><dd>{{ form.travelers || '—' }} 人</dd></div>
            <div><dt><Wallet />总预算</dt><dd>{{ typeof form.budget === "number" ? '¥' + form.budget.toLocaleString() : '—' }}</dd></div>
            <div v-if="dayCount && form.travelers > 0 && form.budget > 0">
              <dt><Coins />人均每天</dt>
              <dd>约 ¥{{ (form.budget / dayCount / form.travelers).toLocaleString("zh-CN", { maximumFractionDigits: 2 }) }}</dd>
            </div>
          </dl>
          <p v-if="errorMsg" class="error" role="alert"><CircleAlert />{{ errorMsg }}</p>
          <button class="button primary" type="submit" :disabled="isSubmitting">
            <Sparkles />{{ isSubmitting ? "正在生成行程…" : revision ? "生成并另存新行程" : "开始规划" }}
          </button>
          <p class="note">{{ isSubmitting ? "通常需要 1–3 分钟，完成后将自动打开详情" : "生成的行程将自动保存到历史行程" }}</p>
        </div>
      </aside>
    </form>
    <ChatPanel v-else @generated="onChatGenerated" />
  </section>
</template>

<style scoped>
.cancel { flex: none; }
.strategy .card-title { margin-bottom: 16px; }
.strategy summary { cursor: pointer; color: var(--cta); }
.strategy details, .page-heading p { overflow-wrap: anywhere; }
.strategy .chips { gap: 8px; }
@media (max-width: 530px) {
  .strategy .chips { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .strategy .chip { padding-inline: 6px; }
}
.plan-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(318px, 32%);
  gap: var(--gap);
  align-items: start;
}
.field-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 22px;
}
.note, small { color: var(--muted); font-size: 13px; font-weight: 400; }
.note { margin-top: 14px; }
small { margin-left: 4px; }
.preference { display: block; margin-top: 24px; }
.preview { padding: 0; overflow: hidden; position: sticky; top: 100px; }
.preview-cover { height: 158px; position: relative; background: #202024; }
.preview-cover img { height: 100%; width: 100%; object-fit: cover; }
.preview-cover h2 {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 20px var(--pad);
  color: white;
  background: linear-gradient(transparent 36%, rgb(0 0 0 / 68%));
  font-size: 24px;
  line-height: 1.25;
  overflow-wrap: anywhere;
  overflow: hidden;
}
.preview-cover span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.preview-cover .lucide { width: 22px; height: 22px; margin-bottom: 3px; }
.preview-body { padding: var(--pad); }
.preview-body h2 { margin-bottom: 18px; }
dl { display: grid; gap: 16px; margin: 0 0 24px; }
dl > div, dt, dd { display: flex; gap: 8px; align-items: center; }
dl > div { justify-content: space-between; }
dt { color: var(--muted); flex: none; }
dd { margin: 0; font-weight: 500; overflow-wrap: anywhere; text-align: right; }
dd .lucide { width: 15px; color: var(--muted); }
.preview .button { width: 100%; }
.preview .note { text-align: center; font-size: 12px; }
.error { margin-bottom: 16px; }
@media (max-width: 890px), (max-height: 705px) {
  .preview { position: static; }
}
@media (max-width: 890px) {
  .plan-grid { grid-template-columns: minmax(0, 1fr); }
  .preview-cover { display: none; }
}
@media (max-width: 600px) {
  .field-grid { gap: 18px 12px; }
  .control[type="date"] { padding-inline: 5px; font-size: 13px; }
  .with-icon > .lucide { display: none; }
  .with-icon .control { padding-left: 10px; }
}
@media (max-width: 374px) {
  .field-grid { grid-template-columns: minmax(0, 1fr); }
  .control[type="date"] { padding-inline: 12px; font-size: 14px; }
}
</style>
