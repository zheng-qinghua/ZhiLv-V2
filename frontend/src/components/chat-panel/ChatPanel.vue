<script setup lang="ts">
import { ClipboardList, LoaderCircle, MessageCircle, Plus, Send, Sparkles } from "@lucide/vue";
import { computed, nextTick, ref, watch } from "vue";

import { createChatSession, errMessage, streamChatMessage, USER_KEY } from "../../services/api";
import type { ChatTurnResponse, TripPlan, TripRecord } from "../../types";

// M4 接通用:对话生成完成后携带 TripPlan 通知父级跳 Result
const emit = defineEmits<{ generated: [plan: TripPlan] }>();

// 确认生成返回 TripRecord,planJson 是完整 TripPlan,解析后回填真实 id/source(与表单同路)
function toPlan(record: TripRecord): TripPlan {
  const plan = JSON.parse(record.planJson || "{}") as TripPlan;
  plan.id = record.id;
  if (record.source && !plan.source) plan.source = record.source;
  return plan;
}

interface ChatMsg {
  role: "user" | "ai";
  content: string;
  intent?: string | null; // supervisor 的路由结果,仅用于气泡小标签
}

/** 意图 → 中文标签。纯展示:认不出的意图就不显示标签,不影响任何逻辑。 */
const INTENT_LABEL: Record<string, string> = {
  chitchat: "闲聊",
  collect: "信息收集",
  guide: "攻略专家",
  weather: "天气专家",
  budget: "预算专家",
  plan: "行程生成",
  revise: "行程修订",
};

const messages = ref<ChatMsg[]>([]);
const input = ref("");
const sending = ref(false);
const scrollEl = ref<HTMLElement | null>(null);
const sessionId = ref<number | null>(null);
const streamStatus = ref("");

/** 已了解行程信息条:每轮按后端返回的 params 实时刷新。
 * 说过的字段显示用户给的值(isDefault=false);没说的才标记为默认(isDefault=true)。
 * 预算尤其注意:用户给过就显示给的值(哪怕只给人均也如实显示),没给才显示"将自动估算"。 */
interface ParamItem {
  label: string;
  value: string;
  isDefault?: boolean;
}

function defaultItems(): ParamItem[] {
  return [
    { label: "出发地", value: "待说明" },
    { label: "目的地", value: "待说明" },
    { label: "出行时间", value: "待说明" },
    { label: "人数", value: "3 人", isDefault: true },
    { label: "预算", value: "自动估算，含往返交通", isDefault: true },
  ];
}

const paramItems = ref<ParamItem[]>(defaultItems());

function fmtMoney(n: number): string {
  return "¥" + n.toLocaleString("zh-CN");
}

/** 把后端本轮 params(只含用户明说过的)映射到参数条芯片;null/未给字段保持默认位。 */
function applyParams(p: Record<string, unknown> | null | undefined) {
  lastParams.value = p ?? null;
  const items = defaultItems();
  if (!p) {
    paramItems.value = items;
    return;
  }
  const dep = p.departure;
  if (typeof dep === "string" && dep) {
    items[0] = { label: "出发地", value: dep };
  }
  const dest = p.destination;
  if (typeof dest === "string" && dest) {
    items[1] = { label: "目的地", value: dest };
  }
  const s = p.start_date;
  const e = p.end_date;
  const days = p.total_days;
  if (typeof s === "string" && s && typeof e === "string" && e) {
    items[2] = { label: "出行时间", value: `${s} ~ ${e}` };
  } else if (typeof days === "number" && days > 0) {
    items[2] = { label: "出行时间", value: `${days} 天` };
  }
  const tr = p.travelers;
  if (typeof tr === "number" && tr > 0) {
    items[3] = { label: "人数", value: `${tr} 人` };
  }
  const b = p.budget;
  if (typeof b === "number" && b > 0) {
    const unit = p.budget_unit === "per_person" ? "/人" : "";
    items[4] = { label: "预算", value: fmtMoney(b) + unit };
  }
  paramItems.value = items;
}

/** 同步预算拦截状态:后端 ready=false(预算低于路线最低花费)时,按钮下方给醒目提示 */
function applyBudgetFlag(t: ChatTurnResponse) {
  lowBudget.value = !!t.lowBudget;
  minBudget.value = typeof t.minBudget === "number" ? t.minBudget : null;
}

// M4:对话式生成闭环 —— 参数条没到 ready 时按钮禁用;ready(出发地+目的地+时间齐)才可点
const confirmReady = ref(false); // 最近一轮后端是否判定可确认
const generating = ref(false); // 点「确认行程」后正在生成
const generatedDone = ref(false); // 已成功生成过一条,防止重复点确认
const lastParams = ref<Record<string, unknown> | null>(null); // 最近一轮后端参数(日期提示用)
const lowBudget = ref(false); // 预算低于路线最低花费:确认被按灰,提示加预算/接受压缩
const minBudget = ref<number | null>(null); // ai-service 给的预估最低总额(含往返大交通)
const DRAFT_PREFIX = "zhilv_chat_draft_";

function draftKey(): string {
  const user = localStorage.getItem(USER_KEY) || "anonymous";
  return DRAFT_PREFIX + user;
}

function persistDraft() {
  const draft = {
    sessionId: sessionId.value,
    messages: messages.value,
    paramItems: paramItems.value,
    confirmReady: confirmReady.value,
    generatedDone: generatedDone.value,
    lastParams: lastParams.value,
    lowBudget: lowBudget.value,
    minBudget: minBudget.value,
  };
  localStorage.setItem(draftKey(), JSON.stringify(draft));
}

function restoreDraft() {
  try {
    const raw = localStorage.getItem(draftKey());
    if (!raw) {
      startNewConversation();
      return;
    }
    const draft = JSON.parse(raw) as {
      sessionId?: number | null;
      messages?: ChatMsg[];
      paramItems?: ParamItem[];
      confirmReady?: boolean;
      generatedDone?: boolean;
      lastParams?: Record<string, unknown> | null;
      lowBudget?: boolean;
      minBudget?: number | null;
    };
    if (!draft.messages?.length) {
      startNewConversation();
      return;
    }
    messages.value = draft.messages;
    sessionId.value = draft.sessionId ?? null;
    paramItems.value = draft.paramItems?.length ? draft.paramItems : defaultItems();
    confirmReady.value = !!draft.confirmReady;
    generatedDone.value = !!draft.generatedDone;
    lastParams.value = draft.lastParams ?? null;
    lowBudget.value = !!draft.lowBudget;
    minBudget.value = draft.minBudget ?? null;
    input.value = "";
    sending.value = false;
    generating.value = false;
    streamStatus.value = "";
    scrollToBottom();
  } catch {
    startNewConversation();
  }
}

const confirmEnabled = computed(
  () => confirmReady.value && !sending.value && !generating.value && !generatedDone.value
);
const confirmLabel = computed(() => {
  if (generating.value) return "AI 生成中(通常 1~3 分钟)…";
  if (generatedDone.value) return "已生成";
  return "确认行程";
});

/** 只说了大概天数、没给具体起止日期时,提示生成会默认从今天起(口径透明,不靠猜) */
const dateNotice = computed(() => {
  const p = lastParams.value;
  if (!p) return "";
  const s = p.start_date;
  const e = p.end_date;
  const hasExact =
    typeof s === "string" && !!s && typeof e === "string" && !!e;
  if (hasExact) return "";
  const d = p.total_days;
  if (typeof d === "number" && d > 0) {
    return `你只说了大概天数,没给具体起止日期:将默认从今天起生成 ${d} 天行程。想固定日期就把「几月几号到几号」补清楚再点确认。`;
  }
  return "";
});

function scrollToBottom() {
  nextTick(() => {
    const el = scrollEl.value;
    if (el) el.scrollTop = el.scrollHeight;
  });
}

function startNewConversation() {
  messages.value = [
    {
      role: "ai",
      content:
        "你好，想去哪里旅行？告诉我从哪座城市出发、什么时候去，我会帮你整理行程。也可以一起说说人数和预算。",
    },
  ];
  input.value = "";
  sessionId.value = null;
  streamStatus.value = "";
  paramItems.value = defaultItems();
  confirmReady.value = false;
  generating.value = false;
  generatedDone.value = false;
  lastParams.value = null;
  lowBudget.value = false;
  minBudget.value = null;
  persistDraft();
  scrollToBottom();
}

async function onSend() {
  const text = input.value.trim();
  if (!text || sending.value || generating.value) return;
  messages.value.push({ role: "user", content: text });
  input.value = "";
  sending.value = true;
  confirmReady.value = false; // 这轮还没回来前,先收掉"可确认"态
  generatedDone.value = false; // 用户继续补充/改口径,视为想重新规划
  lowBudget.value = false; // 预算拦截状态等这轮服务端返回再刷新
  scrollToBottom(); // 立即滚到底,让"正在准备回复"加载气泡可见
  try {
    if (!sessionId.value) {
      const created = await createChatSession();
      sessionId.value = created.id;
    }
    streamStatus.value = "正在识别你的需求…";
    const turn = await streamChatMessage(sessionId.value, text, "chat", {
      onProgress: (event) => {
        streamStatus.value = event.label || "正在处理…";
      },
    });
    streamStatus.value = "";
    if (turn.reply) messages.value.push({ role: "ai", content: turn.reply, intent: turn.intent });
    applyParams(turn.params);
    confirmReady.value = !!turn.ready;
    applyBudgetFlag(turn);
  } catch (e) {
    messages.value.push({ role: "ai", content: "出错了：" + errMessage(e, "对话服务不可用,请确认 ai-service(8100)与后端(8080)都在运行") });
  } finally {
    sending.value = false;
    streamStatus.value = "";
    scrollToBottom();
  }
}

/** 点「确认行程」:让 ai-service 按对话参数生成完整行程,后端落库成 CHAT 行程后跳 Result */
async function onConfirm() {
  if (!sessionId.value || !confirmEnabled.value) return;
  generatedDone.value = false;
  generating.value = true;
  streamStatus.value = "正在生成逐日行程…";
  scrollToBottom();
  try {
    const turn = await streamChatMessage(sessionId.value, "", "confirm", {
      onProgress: (event) => {
        streamStatus.value = event.label || "正在生成行程…";
      },
    });
    streamStatus.value = "";
    if (turn.status === "generated" && turn.trip) {
      generatedDone.value = true; // 防止 KeepAlive 切回后误重复点确认
      lowBudget.value = false;
      emit("generated", toPlan(turn.trip)); // 父级切到 Result 展示
      return;
    }
    // 没成功生成(如预算不足/生成失败):展示原因并保持继续聊
    if (turn.reply) messages.value.push({ role: "ai", content: turn.reply, intent: turn.intent });
    applyParams(turn.params);
    confirmReady.value = !!turn.ready;
    applyBudgetFlag(turn);
  } catch (e) {
    messages.value.push({
      role: "ai",
      content:
        "生成出错：" +
        errMessage(e, "行程生成失败,请稍后重试(跨城市/天数太多时可能较久或超时)"),
    });
  } finally {
    generating.value = false;
    streamStatus.value = "";
    scrollToBottom();
  }
}

/** 加载气泡文案:确认生成那轮耗时以分钟计,文案要说明清楚 */
const loadingText = computed(() =>
  streamStatus.value ||
  (generating.value ? "正在按对话整理生成完整行程,通常 1~3 分钟…" : "正在准备回复…")
);

function onKeydown(e: KeyboardEvent) {
  if (e.key === "Enter" && !e.shiftKey && !e.isComposing) {
    e.preventDefault();
    void onSend();
  }
}

watch(
  [messages, sessionId, paramItems, confirmReady, generatedDone, lastParams, lowBudget, minBudget],
  persistDraft,
  { deep: true }
);

restoreDraft();
</script>

<template>
  <section class="chat-panel">
    <div class="card chat-card">
      <header>
        <h2 class="card-title"><MessageCircle />旅行助手</h2>
        <button class="button reset" :disabled="sending || generating" @click="startNewConversation"><Plus />新对话</button>
      </header>
      <div ref="scrollEl" class="chat-scroll" role="log" aria-label="对话记录">
        <div v-for="(m, i) in messages" :key="i" class="bubble" :class="{ user: m.role === 'user' }">
          <span v-if="m.role === 'ai' && m.intent && INTENT_LABEL[m.intent]" class="badge">{{ INTENT_LABEL[m.intent] }}</span>{{ m.content }}
        </div>
        <div v-if="sending || generating" class="bubble typing"><LoaderCircle />{{ loadingText }}</div>
      </div>
      <div class="composer">
        <input v-model="input" class="control" aria-label="发送旅行需求"
          placeholder="例如，从北京出发，带爸妈去大理玩 5 天" @keydown="onKeydown" />
        <button class="button" :disabled="sending || generating || !input.trim()" @click="onSend">
          <Send />发送
        </button>
      </div>
    </div>

    <aside class="card">
      <h2 class="card-title"><ClipboardList />行程信息</h2>
      <dl>
        <div v-for="p in paramItems" :key="p.label">
          <dt>{{ p.label }}</dt>
          <dd>{{ p.value }} <span v-if="p.isDefault" class="tag">默认</span></dd>
        </div>
      </dl>
      <details>
        <summary>默认设置与预算说明</summary>
        <p>未指定时按 3 人、适中节奏和舒适型住宿规划。预算按每人每天约 200 元当地花费，另加每人约 800 元往返交通费估算。你可以随时在对话里调整。</p>
      </details>
      <p v-if="dateNotice && !generatedDone" class="error">{{ dateNotice }}</p>
      <p v-if="lowBudget && !generatedDone" class="error">
        路线最低花费约为 {{ fmtMoney(minBudget ?? 0) }}，含往返交通。请增加预算，或回复「就按最省的吧」调整行程。
      </p>
      <p v-if="generatedDone">行程已保存，可在历史行程中查看。点击「新对话」开始下一次规划。</p>
      <button class="button primary" :disabled="!confirmEnabled" @click="onConfirm"><Sparkles />{{ confirmLabel }}</button>
      <p v-if="!confirmEnabled && !generatedDone && !lowBudget && !generating && !sending" class="hint">补充出发地、目的地和时间后即可确认</p>
    </aside>
  </section>
</template>

<style scoped>
.chat-panel {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(318px, 32%);
  gap: var(--gap);
  align-items: start;
}
header, .composer, .typing, dl div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
header { padding-bottom: 20px; border-bottom: 1px solid var(--line); }
header h2 { margin: 0; }
.reset { font-size: 13px; min-height: 34px; padding-inline: 12px; gap: 5px; }
.chat-scroll {
  height: clamp(275px, 45dvh, 620px);
  display: flex;
  flex-direction: column;
  gap: 18px;
  overflow-y: auto;
  padding: 24px 6px 24px 0;
}
.bubble {
  align-self: flex-start;
  padding: 14px 18px;
  max-width: min(85%, 34em);
  border-radius: 14px 14px 14px 4px;
  background: var(--soft);
  line-height: 1.8;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.user {
  align-self: flex-end;
  background: var(--ink);
  color: var(--surface);
  border-radius: 14px 14px 4px;
}
.badge { display: block; color: var(--muted); font-size: 12px; margin-bottom: 5px; }
.typing .lucide { animation: spin .9s linear infinite; }
@keyframes spin { to { transform: rotate(360deg); } }
.composer { border-top: 1px solid var(--line); padding-top: 22px; }
.composer .button { flex: none; min-height: 44px; background: var(--ink); color: var(--surface); }
.composer .button:hover:enabled { background: var(--text); }
dl { margin: 0; display: grid; gap: 18px; }
dt { flex: none; color: var(--muted); }
dd { margin: 0; text-align: right; overflow-wrap: anywhere; }
.tag { padding: 1px 6px; font-size: 11px; }
details { padding-top: 18px; border-top: 1px solid var(--line); margin-top: 20px; color: var(--muted); font-size: 13px; }
summary { cursor: pointer; }
p { margin-top: 12px; font-size: 13px; line-height: 1.7; }
.primary { margin-top: 24px; width: 100%; }
.hint { font-size: 12px; text-align: center; color: var(--muted); }
@media (max-width: 890px) {
  .chat-panel { grid-template-columns: minmax(0, 1fr); }
  .chat-scroll { height: 36dvh; }
  .composer .button { padding-inline: 12px; }
  .composer .lucide { display: none; }
}
</style>
