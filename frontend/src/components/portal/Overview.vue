<script setup lang="ts">
import { computed, ref } from "vue";
import { ArrowUpRight, Download, MapPinned, Megaphone, MessageSquareText, RefreshCw, Route, Users } from "@lucide/vue";
import { portal, useAction, type Stats } from "../../services/portal";
defineEmits<{ open: [number] }>();
const { busy, error, run } = useAction();
const stats = ref<Stats>();
const maximum = computed(() => Math.max(1, ...(stats.value?.trend.flatMap(d => [d.users, d.trips]) || [])));
const period = ref(7);
const selectedDay = ref<Stats["trend"][number]>();
const totals = computed(() => (stats.value?.trend || []).reduce((s, d) => ({
  trips: s.trips + d.trips, users: s.users + d.users, chat: s.chat + d.chat,
  form: s.form + d.form, favorites: s.favorites + d.favorites,
}), { trips: 0, users: 0, chat: 0, form: 0, favorites: 0 }));

function load(days = period.value) {
  run(async () => {
    stats.value = await portal<Stats>("admin/overview", "GET", undefined, { days });
    period.value = days;
    selectedDay.value = stats.value.trend[days - 1];
  });
}
function download() {
  if (!stats.value) return;
  const rows = stats.value.trend.map(d => [d.date, d.users, d.trips, d.form, d.chat, d.favorites].join(","));
  const csv = ["日期,新增用户,新增行程,表单规划,对话规划,新增行程中当前已收藏", ...rows].join("\r\n");
  const link = document.createElement("a");
  link.href = URL.createObjectURL(new Blob(["\uFEFF", csv], { type: "text/csv;charset=utf-8" }));
  link.download = "智旅云图_每日统计_" + stats.value.trend[0].date + "_近" + period.value + "天.csv";
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
}
load();
</script>

<template>
  <section class="page-stack">
    <div v-if="error" class="error">{{ error }}<button class="button" @click="load()">重试</button></div>
    <template v-if="stats">
      <div class="card summary">
        <component v-for="item in [
          { name: '注册用户', value: stats.users, icon: Users, tab: 1 },
          { name: '已保存行程', value: stats.trips, icon: Route, tab: 0 },
          { name: '待回复反馈', value: stats.pending, icon: MessageSquareText, tab: 2 },
          { name: '已发布公告', value: stats.published, icon: Megaphone, tab: 3 },
        ]" :key="item.name" :is="item.tab ? 'button' : 'div'" class="metric" @click="item.tab && $emit('open',item.tab)">
          <span><component :is="item.icon" />{{ item.name }}<ArrowUpRight v-if="item.tab" class="arrow" /></span>
          <strong>{{ item.value.toLocaleString() }}</strong>
        </component>
      </div>
      <div class="row">
        <div class="chips">
          <button v-for="n in [7,30]" :key="n" class="chip" :disabled="busy" :aria-pressed="n === period" @click="load(n)">近 {{ n }} 天</button>
        </div>
        <div class="actions">
          <button class="button" :disabled="busy" @click="download"><Download />导出日报 CSV</button>
          <button class="icon-btn" title="刷新统计" aria-label="刷新统计" :disabled="busy" @click="load()"><RefreshCw /></button>
        </div>
      </div>
      <div class="charts" :aria-busy="busy">
        <section class="card stack">
          <div class="row">
            <h2 class="card-title">近 {{ period }} 天趋势</h2>
            <span class="hint">新增 {{ totals.users }} 位用户 · {{ totals.trips }} 条行程</span>
          </div>
          <div class="legend hint"><i />新增用户<i />新增行程</div>
          <div class="plot" :class="{ month: period === 30 }">
            <button v-for="(d,i) in stats.trend" :key="d.date" class="day"
              @mouseenter="selectedDay = d" @click="selectedDay = d" @focus="selectedDay = d"
              :aria-pressed="selectedDay?.date === d.date"
              :aria-label="d.date + ' 新增用户 ' + d.users + ' 新增行程 ' + d.trips">
              <span class="bars">
                <span v-for="key in (['users','trips'] as const)" :key="key" :style="{height: (d[key] / maximum * 85) + '%'}"><b>{{ d[key] }}</b></span>
              </span>
              <small v-if="period === 7 || i % 5 === 0">{{ d.date.slice(5).replace('-', '/') }}</small>
            </button>
          </div>
          <div v-if="selectedDay" class="hint day-detail" aria-live="polite">
            {{ selectedDay.date }}　新增用户 {{ selectedDay.users }} · 新增行程 {{ selectedDay.trips }}
          </div>
          <div class="summary-line">
            <span>表单规划 <b>{{ totals.form }}</b></span>
            <span>对话规划 <b>{{ totals.chat }}</b></span>
            <span>其中已收藏 <b>{{ totals.favorites }}</b></span>
          </div>
        </section>
        <section class="card stack">
          <div class="row"><h2 class="card-title"><MapPinned />热门目的地</h2><span class="hint">行程数</span></div>
          <div v-for="(d,i) in stats.destinations" :key="d.name" class="rank">
            <span class="hint">0{{ i+1 }}</span>
            <div>
              <div class="row"><span>{{ d.name }}</span><strong>{{ d.count }}</strong></div>
              <div class="track"><div :style="{width: (100*d.count/stats.destinations[0].count)+'%'}" /></div>
            </div>
          </div>
          <p v-if="!stats.destinations.length" class="empty">本期暂无行程数据</p>
          <button class="row ratings" @click="$emit('open',2)">
            <strong>本期反馈 {{ stats.ratings.count }} 条 <ArrowUpRight /></strong>
            <span class="hint">{{ stats.ratings.average == null ? '暂无评分' : '平均 ' + stats.ratings.average.toFixed(1) + ' 星' }} · 待回复 {{ stats.ratings.pending }} 条</span>
          </button>
        </section>
      </div>
    </template>
    <p v-else-if="busy" class="empty">正在汇总数据…</p>
  </section>
</template>

<style scoped>
.summary { display: grid; grid-template-columns: repeat(4,1fr); padding: 22px 0; }
.metric { text-align: left; padding-inline: var(--pad); border-left: 1px solid var(--line); }
.metric:first-child { border: none; }
.metric span, .legend { display: flex; align-items: center; gap: 8px; color: var(--muted); }
.arrow { margin-left: auto; width: 16px; }
button.metric:hover span, button.metric:hover strong { color: var(--cta); }
.metric strong { display: block; margin-top: 8px; font-size: clamp(28px, 3vw, 38px); letter-spacing: -.04em; line-height: 1.2; }
.charts { display: grid; grid-template-columns: minmax(0,1.6fr) minmax(0,1fr); gap: var(--gap); }
.legend i, .bars span { background: var(--cta); }
.legend i { height: 9px; width: 9px; border-radius: 3px; }
.legend i + i { margin-left: 16px; }
.legend i + i, .bars span + span { background: var(--muted); }
.plot { display: flex; padding-top: 4px; }
.month { padding: 8px 0 0; }
.month .day { min-width: 0; display: flex; flex-direction: column; align-items: stretch; }
.month small { display: block; width: 0; white-space: nowrap; }
.month .bars b { display: none; }
.day[aria-pressed=true] { background: var(--soft); color: var(--ink); }
.day-detail { background: var(--soft); padding: 8px 12px; border-radius: 8px; }
.summary-line { display: flex; gap: 16px; flex-wrap: wrap; color: var(--muted); font-size: 13px; }
.summary-line b { color: var(--ink); font-size: 16px; margin-left: 4px; }
.ratings { padding-top: 14px; border-top: 1px solid var(--line); }
.ratings strong { display: flex; align-items: center; gap: 4px; }
.ratings:hover { color: var(--cta); }
.day { text-align: center; flex: 1; color: var(--muted); }
.bars { display: flex; justify-content: center; gap: 5%; align-items: flex-end; height: 186px; border-bottom: 1px solid var(--line); background: repeating-linear-gradient(to top, transparent 0 calc(25% - 1px), var(--soft) calc(25% - 1px) 25%); margin-bottom: 8px; }
.bars span { position: relative; width: 28%; max-width: 26px; border-radius: 5px 5px 0 0; min-height: 1px; }
.bars b { font-size: 11px; position: absolute; bottom: 100%; left: 50%; transform: translateX(-50%); color: var(--text); }
.rank { display: grid; grid-template-columns: 26px 1fr; gap: 8px; align-items: baseline; }
.rank .row span { overflow-wrap: anywhere; }
.track, .track div { height: 5px; background: var(--soft); border-radius: 3px; margin-top: 8px; }
.track div { background: var(--cta); }
@media(max-width: 820px) {
  .charts { grid-template-columns: minmax(0,1fr); }
  .summary { grid-template-columns: 1fr 1fr; row-gap: 24px; }
  .metric:nth-child(odd) { border: none; }
  .metric { padding-inline: 14px; font-size: 13px; }
}
@media(max-width: 440px) {
  .arrow { display: none; }
  .day small, .bars b { font-size: 10px; }
}
</style>
