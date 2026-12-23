<script setup lang="ts">
import { computed, ref, watch } from "vue";
import {
  ArrowLeft, BedDouble, BusFront, CalendarDays, CheckCircle2, CloudSun, Download,
  History, Map, MapPin, ReceiptText, Route, Sparkles, Utensils, Wallet,
} from "@lucide/vue";
import { marked } from "marked";

import { fetchWeatherForecast } from "../services/api";
import type { TripDay, TripPlan, WeatherForecastResponse } from "../types";
import AmapTripMap from "../components/AmapTripMap.vue";
import BudgetChart from "../components/BudgetChart.vue";

const props = defineProps<{ plan: TripPlan | null }>();
const emit = defineEmits<{ backHome: []; viewHistory: []; revise: [plan: TripPlan] }>();

/** 行程来源标签:后端落库后 source=FORM/CHAT,结果页据此提示该条怎么来的 */
const sourceLabel = computed(() =>
  props.plan?.source === "CHAT" ? "对话式生成" : props.plan?.source === "FORM" ? "表单式生成" : ""
);

function money(n: number | undefined | null): string {
  if (n == null || Number.isNaN(Number(n))) return "-";
  return `¥${Number(n).toLocaleString("zh-CN", { maximumFractionDigits: 2 })}`;
}

/** null/undefined/非数一律当 0,便于按天汇总 */
function costNum(n: number | null | undefined): number {
  return n == null || Number.isNaN(Number(n)) ? 0 : Number(n);
}

/** 按天花费只对新生成(每天带 hotel)的行程渲染,旧数据提示 */
const hasDayCosts = computed(() => {
  const days = props.plan?.days;
  return !!days && days.length > 0 && days.some((d) => d.hotel != null);
});

/** 每天四项 + 合计:门票=Σ景点 estimated_cost,餐饮=Σ餐厅,交通=transport,住宿=hotel */
const dayCosts = computed(() => {
  const plan = props.plan;
  if (!plan || !hasDayCosts.value) return [];
  return (plan.days ?? []).map((day) => {
    const tickets = (day.spots ?? []).reduce((s, sp) => s + costNum(sp.estimated_cost), 0);
    const meals = (day.meals ?? []).reduce((s, m) => s + costNum(m.estimated_cost), 0);
    const transport = costNum(day.transport?.estimated_cost);
    const hotel = costNum(day.hotel?.estimated_cost);
    return {
      key: dayKey(day, day.day_index - 1),
      title: `第${day.day_index}天`,
      subtitle: day.theme || "",
      tickets,
      meals,
      transport,
      hotel,
      total: tickets + meals + transport + hotel,
    };
  });
});

/* ===== 天气(照源项目 Result.vue:按目的地拉高德天气,展示逐日预报) ===== */

const weather = ref<WeatherForecastResponse | null>(null);
const weatherLoading = ref(false);
const weatherError = ref("");

const WEATHER_WEEK: Record<string, string> = {
  "1": "周一", "2": "周二", "3": "周三", "4": "周四",
  "5": "周五", "6": "周六", "7": "周日",
};

function fmtWeatherDate(date?: string | null, week?: string | null): string {
  const md = date && date.length >= 10 ? date.slice(5) : "";
  const wk = week ? (WEATHER_WEEK[week] || "") : "";
  return md ? `${md} ${wk}`.trim() : wk || "待定";
}

async function loadWeather() {
  const dest = props.plan?.destination?.trim();
  if (!dest) {
    weather.value = null;
    return;
  }
  weatherLoading.value = true;
  weatherError.value = "";
  try {
    weather.value = await fetchWeatherForecast(dest);
  } catch {
    weather.value = null;
    weatherError.value = "天气信息加载失败,请稍后重试。";
  } finally {
    weatherLoading.value = false;
  }
}

watch(() => props.plan?.destination, () => { void loadWeather(); }, { immediate: true });

/** transport 兼容字符串或 {mode, note} 两种形状 */
function fmtTransport(transport: TripDay["transport"] | string | null): string {
  if (!transport) return "";
  if (typeof transport === "string") return transport;
  const parts = [transport.mode, transport.note].filter(Boolean);
  return parts.join(" · ");
}

function fmtLocation(spot: { location: { lat?: number | null; lng?: number | null } | null }): string {
  const loc = spot.location;
  if (!loc) return "";
  if (loc.lat != null && loc.lng != null) return `${loc.lat.toFixed(4)}, ${loc.lng.toFixed(4)}`;
  return "";
}

function dayKey(day: TripDay, i: number): string {
  return `${day.day_index ?? i + 1}-${day.date ?? i}`;
}

/* ===== 地图点位明细 ===== */

type PointCat = "spot" | "meal" | "hotel";

interface PointInfo {
  key: string;
  dayIndex: number;
  date: string;
  name: string;
  address: string;
  latitude: number | null;
  longitude: number | null;
  imageUrl: string | null;
  desc: string;
  cat: PointCat;
}

const POINT_CAT_LABEL: Record<PointCat, string> = {
  spot: "景点",
  meal: "餐饮",
  hotel: "住宿",
};

function pointCatLabel(cat: PointCat): string {
  return POINT_CAT_LABEL[cat];
}

/** 把每天 景点/餐饮/住宿 拉平成点位列表(模块6;坐标等由后端生成时用高德补全) */
const mapPoints = computed<PointInfo[]>(() => {
  const plan = props.plan;
  if (!plan) return [];
  const points: PointInfo[] = [];
  for (const day of plan.days ?? []) {
    const date = day.date || "";
    for (const s of day.spots ?? []) {
      points.push({
        key: `d${day.day_index}-spot-${s.name}`,
        dayIndex: day.day_index ?? 0,
        date,
        name: s.name,
        address: s.address || "待补充",
        latitude: s.location?.lat ?? null,
        longitude: s.location?.lng ?? null,
        imageUrl: s.image_url || null,
        desc: s.description || "暂无说明",
        cat: "spot",
      });
    }
    for (const m of day.meals ?? []) {
      points.push({
        key: `d${day.day_index}-meal-${m.name}`,
        dayIndex: day.day_index ?? 0,
        date,
        name: m.name,
        address: m.address || "待补充",
        latitude: m.location?.lat ?? null,
        longitude: m.location?.lng ?? null,
        imageUrl: m.image_url || null,
        desc: m.notes || "暂无说明",
        cat: "meal",
      });
    }
    const h = day.hotel;
    if (h) {
      points.push({
        key: `d${day.day_index}-hotel-${h.name}`,
        dayIndex: day.day_index ?? 0,
        date,
        name: h.name,
        address: h.address || "待补充",
        latitude: h.location?.lat ?? null,
        longitude: h.location?.lng ?? null,
        imageUrl: h.image_url || null,
        desc: h.level ? `住宿档次:${h.level}` : "当晚住宿",
        cat: "hotel",
      });
    }
  }
  return points;
});

const brokenPointImgs = ref(new Set<string>());

function pointImgBroken(key: string): boolean {
  return brokenPointImgs.value.has(key);
}

function markPointImgBroken(key: string): void {
  brokenPointImgs.value = new Set(brokenPointImgs.value).add(key);
}

/* ===== 景点地图(模块7,只标景点,坐标由模块6落库时高德补全) ===== */

interface MapSpotPoint {
  key: string;
  dayIndex: number;
  date: string;
  theme: string;
  name: string;
  address: string;
  latitude: number | null;
  longitude: number | null;
  imageUrl: string | null;
  description: string;
}

const mapSpots = computed<MapSpotPoint[]>(() => {
  const plan = props.plan;
  if (!plan) return [];
  const out: MapSpotPoint[] = [];
  for (const day of plan.days ?? []) {
    for (const s of day.spots ?? []) {
      out.push({
        key: `map-d${day.day_index}-${s.name}`,
        dayIndex: day.day_index ?? 0,
        date: day.date || "",
        theme: day.theme || "",
        name: s.name,
        address: s.address || "待补充",
        latitude: s.location?.lat ?? null,
        longitude: s.location?.lng ?? null,
        imageUrl: s.image_url || null,
        description: s.description || "",
      });
    }
  }
  return out;
});

/* ===== 导出 Markdown ===== */

function mdYuan(n: number | null | undefined): string {
  if (n == null || Number.isNaN(Number(n))) return "¥0";
  return `¥${Number(n).toLocaleString("zh-CN", { maximumFractionDigits: 2 })}`;
}

function mdPushCost(lines: string[], label: string, n: number | null | undefined): void {
  if (n != null && !Number.isNaN(Number(n))) lines.push(`  - ${label}:${mdYuan(n)}`);
}

function buildMarkdown(plan: TripPlan): string {
  const L: string[] = [];
  const dest = plan.destination || "未知目的地";

  L.push(`# ${dest} 行程单`, "");
  L.push(`- 行程 ID:${plan.id ?? "-"}`);
  L.push(`- 目的地:${dest}`);
  if (plan.departure?.trim()) L.push(`- 出发地:${plan.departure.trim()}`);
  L.push(`- 出行日期:${plan.start_date ?? "-"} ~ ${plan.end_date ?? "-"}`);
  L.push(`- 行程天数:${plan.day_count ?? plan.days?.length ?? 0} 天`);
  L.push(`- 出行人数:${plan.travelers ?? "-"} 人`);
  L.push(`- 出行节奏:${plan.pace || "适中"}`);
  if (plan.budget != null) L.push(`- 预算:${mdYuan(plan.budget)}`);
  if (plan.preferences?.length) L.push(`- 偏好:${plan.preferences.join("、")}`);

  L.push("", "## 行程概述");
  L.push(plan.summary?.trim() || "（暂无概述）");

  L.push("", "## 每日安排");
  for (const day of plan.days ?? []) {
    L.push("", `### Day ${day.day_index} ${day.theme?.trim() || "今日行程"}`.trimEnd());
    L.push(`- 日期:${day.date || "待定"}`);
    for (const sp of day.spots ?? []) {
      L.push(`- 主要景点:${sp.name}`);
      if (sp.duration?.trim()) L.push(`  - 游玩时长:${sp.duration.trim()}`);
      mdPushCost(L, "门票估算", sp.estimated_cost);
      L.push(`  - 说明:${sp.description?.trim() || "无"}`);
    }
    for (const meal of day.meals ?? []) {
      L.push(`- 餐饮建议:${meal.name}`);
      mdPushCost(L, "一餐/人均估算", meal.estimated_cost);
      L.push(`  - 说明:${meal.notes?.trim() || "无"}`);
    }
    if (day.hotel) {
      const cost = day.hotel.estimated_cost != null ? `(${mdYuan(day.hotel.estimated_cost)}/晚)` : "";
      L.push(`- 住宿安排:${day.hotel.name}(${day.hotel.level || "未标注档次"})${cost}`);
    }
    const tr = day.transport;
    if (tr?.mode?.trim()) {
      const notePart = tr.note?.trim() ? `;${tr.note.trim()}` : "";
      const cost = tr.estimated_cost != null ? `(${mdYuan(tr.estimated_cost)})` : "";
      L.push(`- 交通安排:${tr.mode.trim()}${notePart}${cost}`);
    }
    if (day.note?.trim()) L.push(`- 备注:${day.note.trim()}`);
  }

  L.push("", "## 预算拆分");
  if (plan.budget_breakdown) {
    const bb = plan.budget_breakdown;
    L.push(`- 门票:${mdYuan(bb.tickets)}`);
    L.push(`- 住宿:${mdYuan(bb.hotel)}`);
    L.push(`- 餐饮:${mdYuan(bb.meals)}`);
    L.push(`- 交通:${mdYuan(bb.transport)}`);
    if (plan.estimated_budget != null) L.push(`- 预估总花费:${mdYuan(plan.estimated_budget)}`);
  } else {
    L.push(`- 总预算:${mdYuan(plan.budget)}`);
  }

  if (plan.tips?.length) {
    L.push("", "## 旅行提示");
    for (const tip of plan.tips) {
      if (tip?.trim()) L.push(`- ${tip.trim()}`);
    }
  }

  return L.join("\n").trimEnd() + "\n";
}

function escapeHtml(s: string): string {
  return s
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

/** 预览页里渲染的是 LLM 产出文本,落库后可能夹带原始 HTML,渲染前剥离 script/iframe 与事件属性 */
function sanitizeMdHtml(html: string): string {
  return html
    .replace(/<script\b[^>]*>[\s\S]*?<\/script>/gi, "")
    .replace(/<iframe\b[^>]*>[\s\S]*?<\/iframe>/gi, "")
    .replace(/(<[a-z][a-z0-9]*)([^>]*>)/gi, (_whole, open: string, attrs: string) => {
      const clean = attrs.replace(/\s+on[a-z]+\s*=\s*("[^"]*"|'[^']*'|[^\s>]+)/gi, "");
      return `${open}${clean}`;
    })
    .replace(/javascript\s*:/gi, "");
}

function buildPreviewDoc(md: string, filename: string, title: string): string {
  const palette = getComputedStyle(document.documentElement);
  const colors = ["page", "surface", "soft", "ink", "muted", "line", "cta", "on-cta"]
    .map(name => `--${name}:${palette.getPropertyValue("--" + name)}`).join(";");
  const jsFilename = JSON.stringify(filename);
  const bodyHtml = sanitizeMdHtml(marked.parse(md) as string);
  return `<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1" />
<title>${escapeHtml(title)}</title>
<style>
  :root { ${colors} }
  body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", "Microsoft YaHei", sans-serif; background: var(--page); color: var(--ink); }
  .wrap { max-width: 860px; margin: 0 auto; padding: 24px 20px 60px; }
  .head { background: var(--surface); border: 1px solid var(--line); border-radius: 14px; padding: 20px 24px; margin-bottom: 16px; }
  .head h1 { margin: 0 0 6px; font-size: 18px; }
  .head p { margin: 0; font-size: 13px; color: var(--muted); }
  /* 渲染区:仿 VS Code markdown 预览 */
  .md-body { background: var(--surface); border: 1px solid var(--line); border-radius: 14px; padding: 26px 32px 30px; font-size: 15px; line-height: 1.7; overflow-wrap: break-word; }
  .md-body h1, .md-body h2, .md-body h3, .md-body h4, .md-body h5, .md-body h6 { margin: 26px 0 10px; line-height: 1.3; font-weight: 600; color: var(--ink); }
  .md-body h1:first-child, .md-body h2:first-child { margin-top: 0; }
  .md-body h1 { font-size: 30px; border-bottom: 1px solid var(--line); padding-bottom: 12px; }
  .md-body h2 { font-size: 24px; border-bottom: 1px solid var(--line); padding-bottom: 9px; }
  .md-body h3 { font-size: 19px; }
  .md-body h4 { font-size: 16px; }
  .md-body h5 { font-size: 14px; }
  .md-body h6 { font-size: 13px; color: var(--muted); }
  .md-body p { margin: 10px 0; }
  .md-body ul, .md-body ol { margin: 10px 0; padding-left: 26px; }
  .md-body li { margin: 3px 0; }
  .md-body li > p { margin: 4px 0; }
  .md-body blockquote { margin: 12px 0; padding: 2px 16px; border-left: 4px solid var(--line); color: var(--muted); background: var(--soft); border-radius: 0 6px 6px 0; }
  .md-body code { font-family: ui-monospace, SFMono-Regular, "SF Mono", Menlo, Consolas, monospace; font-size: 13px; background: rgba(175, 184, 193, 0.2); border-radius: 4px; padding: 2px 5px; }
  .md-body pre { background: var(--soft); border: 1px solid var(--line); border-radius: 8px; padding: 14px 16px; overflow-x: auto; margin: 12px 0; }
  .md-body pre code { background: none; padding: 0; font-size: 13px; line-height: 1.6; }
  .md-body hr { border: none; border-top: 2px solid var(--line); margin: 26px 0; }
  .md-body a { color: var(--ink); text-decoration: underline; }
  .md-body a:hover { color: var(--muted); }
  .md-body img { max-width: 100%; border-radius: 6px; }
  .md-body table { border-collapse: collapse; margin: 12px 0; width: 100%; font-size: 14px; }
  .md-body th, .md-body td { border: 1px solid var(--line); padding: 6px 12px; text-align: left; }
  .md-body th { background: var(--soft); font-weight: 600; }
  .md-body input[type="checkbox"] { margin-right: 6px; }
  .dl-wrap { text-align: center; margin: 24px 0 8px; }
  .dl { border: none; border-radius: 12px; padding: 12px 34px; font-size: 15px; font-weight: 600; color: var(--on-cta); background: var(--cta); cursor: pointer; }
  .dl:active { transform: scale(0.98); }
</style>
</head>
<body>
  <div class="wrap">
    <div class="head">
      <h1>${escapeHtml(title)}</h1>
      <p>在页面底部可下载 Markdown 原文件。</p>
    </div>
    <div class="md-body">${bodyHtml}</div>
    <textarea id="raw" hidden>${escapeHtml(md)}</textarea>
    <div class="dl-wrap"><button class="dl" id="dl">下载 Markdown</button></div>
  </div>
<script>
(function () {
  var raw = document.getElementById('raw');
  var btn = document.getElementById('dl');
  var filename = ${jsFilename};
  if (raw && btn) {
    btn.addEventListener('click', function () {
      var blob = new Blob([raw.value], { type: 'text/markdown;charset=utf-8' });
      var url = URL.createObjectURL(blob);
      var a = document.createElement('a');
      a.href = url;
      a.download = filename;
      document.body.appendChild(a);
      a.click();
      setTimeout(function () { URL.revokeObjectURL(url); if (a.parentNode) a.parentNode.removeChild(a); }, 200);
    });
  }
})();
<\/script>
</body>
</html>`;
}

function jumpTo(id: string) {
  document.getElementById(id)?.scrollIntoView();
}

function exportMarkdown(): void {
  const plan = props.plan;
  if (!plan) return;
  const dest = plan.destination || "行程";
  const filename = `${dest.replace(/[\\/:*?"<>|]/g, "")}行程单.md`;
  const title = `${plan.title || dest} · Markdown 预览`;
  const win = window.open("", "_blank");
  if (!win) {
    window.alert("浏览器拦截了弹窗,请允许本站打开新窗口后再试一次。");
    return;
  }
  win.document.write(buildPreviewDoc(buildMarkdown(plan), filename, title));
  win.document.close();
}
</script>

<template>
  <section v-if="!plan" class="empty-state">
    <div class="card empty-card">
      <h2>还没有生成结果</h2>
      <p class="empty-tip">返回规划页生成行程，完成后可在历史行程中查看。</p>
      <button class="button primary" @click="emit('backHome')">返回规划页</button>
    </div>
  </section>

  <section v-else class="result-page">
    <aside class="sidebar card">
      <button class="side-btn" @click="emit('backHome')"><ArrowLeft />返回规划</button>
      <button class="side-btn" @click="emit('viewHistory')"><History />历史行程</button>
      <nav aria-label="行程目录">
        <button class="side-btn" @click="jumpTo('overview')"><Route />行程概览</button>
        <button class="side-btn" @click="jumpTo('days')"><CalendarDays />每日行程</button>
        <button class="side-btn" @click="jumpTo('budget')"><Wallet />预算明细</button>
        <button class="side-btn" @click="jumpTo('weather')"><CloudSun />天气信息</button>
        <button class="side-btn" @click="jumpTo('map')"><Map />景点地图</button>
      </nav>
      <button class="button primary" @click="exportMarkdown"><Download />导出 Markdown</button>
      <div class="saved"><CheckCircle2 />已自动保存<span v-if="plan.id"> · ID {{ plan.id }}</span></div>
    </aside>

    <!-- 主内容 -->
    <div class="page-stack result-content">
      <!-- 行程概览 -->
      <div class="card overview" id="overview">
        <div class="overview-head">
          <h1 class="overview-title">{{ plan.title || `${plan.destination}旅行计划` }}</h1>
          <div class="chips">
            <span v-if="sourceLabel" class="tag">{{ sourceLabel }}</span>
            <button class="button" @click="emit('revise', plan)"><Sparkles />AI 重新规划</button>
          </div>
        </div>
        <div class="info-grid">
          <div v-if="plan.departure" class="info-row"><span class="info-label">出发地</span><span>{{ plan.departure }}</span></div>
          <div class="info-row"><span class="info-label">目的地</span><span>{{ plan.destination }}</span></div>
          <div class="info-row date"><span class="info-label">日期</span><span>{{ plan.start_date }} ~ {{ plan.end_date }}</span></div>
          <div class="info-row"><span class="info-label">天数</span><span>{{ plan.day_count }} 天</span></div>
          <div class="info-row"><span class="info-label">人数</span><span>{{ plan.travelers }} 人</span></div>
          <button class="info-row budget-link" @click="jumpTo('budget')">
            <span class="info-label">预算明细 ↓</span><span>{{ money(plan.budget) }}</span>
          </button>
          <div class="info-row"><span class="info-label">节奏</span><span>{{ plan.pace || "-" }}</span></div>
        </div>
        <div v-if="plan.preferences?.length" class="chip-line">
          <span v-for="p in plan.preferences" :key="p" class="tag">{{ p }}</span>
        </div>

        <p v-if="plan.special_notes" class="notes-line"><span class="info-label">特别备注　</span>{{ plan.special_notes }}</p>

        <p v-if="plan.summary" class="summary">{{ plan.summary }}</p>

        <div v-if="plan.tips?.length" class="tips-box">
          <div class="tips-title">旅行提示</div>
          <ul>
            <li v-for="(tip, i) in plan.tips" :key="i">{{ tip }}</li>
          </ul>
        </div>
      </div>

      <!-- 每日行程 -->
      <div class="card" id="days">
        <h2 class="card-title"><CalendarDays />每日行程</h2>
        <p v-if="!plan.days || plan.days.length === 0" class="empty-tip">该行程暂无每日安排。</p>

        <div v-else class="day-list">
          <details
            v-for="(day, i) in plan.days"
            :key="dayKey(day, i)"
            class="day-item"
            :open="day.day_index === 1 || plan.days.length === 1"
          >
            <summary class="day-head">
              <span>第{{ day.day_index ?? i + 1 }}天 · {{ day.theme || "今日行程" }}</span>
              <span class="muted">{{ day.date || "" }}</span>
            </summary>

            <div class="day-body">
              <!-- 景点 -->
              <div v-if="day.spots?.length" class="block">
                <div class="block-label"><MapPin />景点安排</div>
                <div v-for="(spot, si) in day.spots" :key="si" class="spot">
                  <div class="spot-head">
                    <span class="spot-name">{{ si + 1 }}. {{ spot.name }}</span>
                    <span v-if="spot.duration" class="tag">{{ spot.duration }}</span>
                  </div>
                  <p v-if="spot.description" class="spot-desc">{{ spot.description }}</p>
                  <p v-if="fmtLocation(spot)" class="muted small">坐标:{{ fmtLocation(spot) }}</p>
                </div>
              </div>

              <!-- 餐饮 -->
              <div v-if="day.meals?.length" class="block">
                <div class="block-label"><Utensils />餐饮建议</div>
                <ul class="plain-list">
                  <li v-for="(meal, mi) in day.meals" :key="mi">
                    <span class="meal-name">{{ meal.name }}</span>
                    <span v-if="meal.notes" class="muted"> — {{ meal.notes }}</span>
                  </li>
                </ul>
              </div>

              <!-- 交通 -->
              <div v-if="fmtTransport(day.transport)" class="block">
                <div class="block-label"><BusFront />交通</div>
                <p class="body-text">{{ fmtTransport(day.transport) }}</p>
              </div>

              <!-- 住宿安排 -->
              <div v-if="day.hotel" class="block">
                <div class="block-label"><BedDouble />住宿安排</div>
                <p class="body-text hotel-line">
                  <span class="hotel-name">{{ day.hotel.name }}</span>
                  <span v-if="day.hotel.level" class="tag">{{ day.hotel.level }}</span>
                </p>
              </div>

              <!-- 备注 -->
              <p v-if="day.note" class="day-note">{{ day.note }}</p>
            </div>
          </details>
        </div>
      </div>

      <!-- 预算明细 -->
      <div class="card" id="budget">
        <h2 class="card-title"><Wallet />预算明细</h2>
        <BudgetChart :plan="plan" />
      </div>

      <!-- 按天花费 -->
      <div class="card">
        <h2 class="card-title"><ReceiptText />按天花费</h2>
        <template v-if="hasDayCosts">
          <div class="day-cost-grid">
            <div v-for="c in dayCosts" :key="c.key" class="day-cost-cell">
              <div class="day-cost-head">
                <span>{{ c.title }}</span>
                <span class="muted">{{ c.subtitle }}</span>
              </div>
              <div class="day-cost-body">
                <div class="cost-row"><span>门票</span><span class="cost-amt">{{ money(c.tickets) }}</span></div>
                <div class="cost-row"><span>餐饮</span><span class="cost-amt">{{ money(c.meals) }}</span></div>
                <div class="cost-row"><span>交通</span><span class="cost-amt">{{ money(c.transport) }}</span></div>
                <div class="cost-row"><span>住宿</span><span class="cost-amt">{{ money(c.hotel) }}</span></div>
                <div class="cost-row cost-row--total">
                  <span>当日合计</span>
                  <span class="cost-amt">{{ money(c.total) }}</span>
                </div>
              </div>
            </div>
          </div>
        </template>
        <p v-else class="old-tip">这条行程暂无每日花费记录。</p>
      </div>

      <!-- 天气信息 -->
      <div class="card" id="weather">
        <h2 class="card-title"><CloudSun />天气信息<span v-if="weather?.city" class="weather-city">· {{ weather.city }}</span></h2>
        <p v-if="weatherLoading" class="old-tip">正在加载天气…</p>
        <p v-else-if="weatherError" class="old-tip">{{ weatherError }}</p>
        <div v-else-if="weather?.days?.length" class="weather-grid">
          <div v-for="(d, wi) in weather.days" :key="d.date || wi" class="weather-item">
            <div class="weather-item__date">{{ fmtWeatherDate(d.date, d.week) }}</div>
            <div class="weather-item__temp">{{ d.dayTemp || "-" }}° / {{ d.nightTemp || "-" }}°</div>
            <div class="weather-item__desc">
              {{ d.dayWeather || "未知" }} / {{ d.nightWeather || "未知" }}
            </div>
          </div>
        </div>
        <p v-else class="old-tip">暂无该城市天气信息。</p>
        <p v-if="weather?.reportTime" class="weather-report">预报发布于 {{ weather.reportTime }}</p>
      </div>

      <!-- 景点地图(模块7) -->
      <div class="card" id="map">
        <h2 class="card-title"><Map />景点地图<span class="card-sub">点击标记查看景点详情</span></h2>
        <div class="map-holder">
          <AmapTripMap :points="mapSpots" />
        </div>
      </div>

      <!-- 地图点位明细 -->
      <div class="card">
        <h2 class="card-title"><MapPin />地图点位明细<span class="card-sub">景点、餐饮和住宿</span></h2>
        <div v-if="mapPoints.length" class="point-grid">
          <div v-for="p in mapPoints" :key="p.key" class="point-cell">
            <div class="point-top">
              <span class="point-day">第{{ p.dayIndex }}天</span>
              <span class="tag">{{ pointCatLabel(p.cat) }}</span>
              <span class="point-name">{{ p.name }}</span>
            </div>
            <img
              v-if="p.imageUrl && !pointImgBroken(p.key)"
              class="point-img"
              :src="p.imageUrl"
              :alt="p.name"
              loading="lazy"
              @error="markPointImgBroken(p.key)"
            />
            <div v-else class="point-img point-img--empty"><MapPin />暂无图片</div>
            <p class="point-line"><span class="muted">地址:</span>{{ p.address }}</p>
            <p class="point-desc">{{ p.desc }}</p>
            <p v-if="p.latitude != null && p.longitude != null" class="point-line point-coord">
              <span class="muted">坐标:</span>{{ Number(p.longitude).toFixed(5) }}, {{ Number(p.latitude).toFixed(5) }}
            </p>
          </div>
        </div>
        <p v-else class="old-tip">暂无地点信息。</p>
      </div>

    </div>
  </section>
</template>

<style scoped>
.result-page {
  display: grid;
  grid-template-columns: 234px minmax(0, 1fr);
  gap: var(--gap);
  align-items: start;
  overflow-wrap: anywhere;
}
.sidebar { position: sticky; top: 98px; padding: 18px; }
.sidebar nav { margin: 14px 0 20px; padding-block: 14px; border-block: 1px solid var(--line); }
.side-btn, .saved, .overview-head, .chip-line, .day-head, .block-label,
.spot-head, .hotel-line, .cost-row, .day-cost-head, .point-top {
  display: flex;
  align-items: center;
  gap: 10px;
}
.side-btn {
  width: 100%;
  padding: 11px 14px;
  border-radius: 8px;
  color: var(--text);
}
.side-btn:hover { background: var(--soft); color: var(--ink); }
.sidebar .button { width: 100%; font-size: 14px; padding-inline: 12px; }
.saved { justify-content: center; gap: 5px; margin-top: 14px; font-size: 12px; color: var(--muted); }
.saved .lucide { width: 15px; }
.result-content { min-width: 0; }
.card[id] { scroll-margin-top: 98px; }
.card-title, .overview-head, .chip-line, .point-top, .spot-head, .hotel-line { flex-wrap: wrap; }
.overview-head, .cost-row, .day-cost-head { justify-content: space-between; }
.overview-head { margin-bottom: 26px; }
.info-grid, .weather-grid, .point-grid, .day-cost-grid {
  display: grid;
  gap: 14px;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 200px), 1fr));
}
.info-grid {
  grid-template-columns: repeat(4, minmax(0, 1fr));
  padding: 20px;
  gap: 20px;
  border-radius: 10px;
  background: var(--soft);
}
.info-row, .weather-item { display: grid; align-content: start; gap: 5px; }
.budget-link { text-align: left; color: var(--cta); }
.budget-link:hover { text-decoration: underline; }
.info-row { font-weight: 500; }
.info-row.date { grid-column: span 2; }
.info-label, .muted, .weather-report, .card-sub, .weather-city, .weather-item__desc,
.old-tip, .point-coord, .point-day, .empty-tip {
  font-size: 13px;
  font-weight: 400;
  color: var(--muted);
}
.chip-line, .notes-line, .summary, .tips-box { margin-top: 18px; }
.summary, .tips-box, .spot-desc, .body-text, .plain-list, .day-note { color: var(--text); line-height: 1.85; }
.tips-box { border-top: 1px solid var(--line); padding-top: 18px; }
.tips-title, .block-label, .spot-name, .hotel-name, .point-name, .cost-row--total { font-weight: 600; color: var(--ink); }
.tips-box ul, .plain-list { padding-left: 20px; margin: 6px 0 0; }
.day-list, .day-body, .block, .day-cost-body, .point-cell { display: grid; gap: 12px; }
.day-item, .day-cost-cell, .point-cell { border-radius: 12px; border: 1px solid var(--line); }
.day-head, .day-cost-head { padding: 16px 18px; font-weight: 600; background: var(--soft); border-radius: 11px; }
.day-head { cursor: pointer; list-style: none; font-size: 15px; }
.day-head::-webkit-details-marker { display: none; }
.day-head:hover { background: var(--hover); }
.day-head .muted { margin-left: auto; flex: none; }
.day-head::after {
  content: "";
  flex: none;
  width: 7px;
  height: 7px;
  margin: 0 4px;
  border: solid var(--muted);
  border-width: 0 1.5px 1.5px 0;
  transform: rotate(45deg);
  transition: transform .2s;
}
.day-item[open] .day-head::after { transform: rotate(225deg); }
.day-item[open] .day-head, .day-cost-head { border-radius: 11px 11px 0 0; }
.day-body { gap: 24px; padding: 22px; }
.block { gap: 8px; }
.block-label { font-size: 15px; }
.spot, .day-note { padding: 14px 18px; background: var(--soft); border-radius: 9px; }
.spot-desc, .small { margin-top: 6px; }
.small, .weather-report { font-size: 12px; }
.weather-grid { grid-template-columns: repeat(auto-fit, minmax(min(100%, 154px), 1fr)); }
.weather-item { background: var(--soft); border-radius: 10px; padding: 18px; }
.weather-item__temp { font-size: 19px; font-weight: 600; }
.day-cost-head > span:first-child { flex: none; }
.day-cost-body { padding: 18px; gap: 9px; color: var(--text); }
.cost-row--total { border-top: 1px solid var(--line); padding-top: 10px; }
.weather-report { margin-top: 16px; }
.map-holder { height: clamp(300px, 42dvh, 440px); isolation: isolate; }
.point-grid { grid-template-columns: repeat(auto-fit, minmax(min(100%, 245px), 1fr)); }
.point-cell { align-content: start; padding: 16px; gap: 10px; font-size: 13px; color: var(--text); }
.point-top { gap: 7px; }
.point-name { font-size: 15px; }
.point-img { width: 100%; height: 145px; object-fit: cover; border-radius: 8px; }
.point-img--empty {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 72px;
  color: var(--muted);
  background: var(--soft);
}
.empty-card { display: grid; gap: 18px; max-width: 480px; margin: 60px auto; text-align: center; }
@media (max-width: 960px), (max-height: 650px) {
  .card[id] { scroll-margin-top: 128px; }
  .result-page { grid-template-columns: minmax(0, 1fr); }
  .sidebar { position: static; display: flex; align-items: center; gap: 12px; flex-wrap: wrap; padding: 12px; }
  .sidebar nav { display: none; }
  .sidebar .button, .side-btn { width: auto; }
  .sidebar .button { margin-left: auto; min-height: 40px; }
  .saved { margin: 0; }
}
@media (max-width: 700px) {
  .sidebar { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
  .sidebar .button { margin-left: 0; font-size: 12px; padding: 6px; }
  .side-btn { justify-content: center; padding: 8px 4px; }
  .sidebar .lucide { width: 16px; }
  .info-grid, .weather-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
  .info-grid, .weather-item, .day-body, .day-head, .spot { padding: 14px; }
  .day-head { flex-wrap: wrap; gap: 6px; }
  .day-head .muted { order: 1; flex-basis: 100%; }
  .day-head::after { margin-left: auto; }
  .day-head span:first-child { max-width: calc(100% - 24px); }
}
</style>
