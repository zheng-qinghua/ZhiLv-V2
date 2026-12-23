<script setup lang="ts">
import { ArrowRight, CalendarDays, ChevronDown, CircleAlert, Map as MapIcon, Plus, Search, Star, Trash2 } from "@lucide/vue";
import { computed, onActivated, onDeactivated, ref, watch } from "vue";
import Pager from "../components/Pager.vue";
import { deleteTrip, errMessage, exportTrip, listTrips, setFavorite } from "../services/api";
import type { Page, TripPlan, TripRecord } from "../types";

const emit = defineEmits<{ open: [plan: TripPlan]; backHome: [] }>();
const page = ref<Page<TripRecord>>();
const loading = ref(false);
const errorMsg = ref("");
const search = ref("");
const actionError = ref("");
const collapsed = ref(new Set<string>());
const favorites = ref(false);
const source = ref("");
const saving = ref(new Set<number>());
const filtered = computed(() => Boolean(favorites.value || source.value || search.value.trim()));

function toggleDate(date: string) {
  if (collapsed.value.has(date)) collapsed.value.delete(date);
  else collapsed.value.add(date);
}

const filteredGroups = computed(() => {
  const map = new Map<string, TripRecord[]>();
  for (const trip of page.value?.content || []) {
    const date = trip.createdAt?.slice(0, 10) || "未分类";
    const list = map.get(date) || [];
    list.push(trip);
    map.set(date, list);
  }
  return [...map].map(([date, items]) => ({ date, items }));
});

let version = 0;
let timer: number | undefined;
async function load(index = 0) {
  window.clearTimeout(timer);
  const request = ++version;
  loading.value = true;
  actionError.value = errorMsg.value = "";
  try {
    const result = await listTrips(index, 12, search.value.trim(), favorites.value, source.value);
    if (request !== version) return;
    if (index && !result.content.length) return load(Math.max(0, result.totalPages - 1));
    page.value = result;
  } catch (e) {
    if (request === version) errorMsg.value = errMessage(e, "加载历史失败");
  } finally {
    if (request === version) loading.value = false;
  }
}

function reset() {
  search.value = source.value = "";
  favorites.value = false;
}

watch([search, source, favorites], () => {
  collapsed.value.clear();
  loading.value = true;
  version++;
  window.clearTimeout(timer);
  timer = window.setTimeout(() => load(), 230);
});
onDeactivated(() => window.clearTimeout(timer));

async function toggleFavorite(trip: TripRecord) {
  if (saving.value.has(trip.id)) return;
  saving.value.add(trip.id);
  actionError.value = "";
  try {
    trip.favorite = await setFavorite(trip.id, !trip.favorite);
    if (loading.value || favorites.value || !page.value?.content.includes(trip)) {
      await load(loading.value ? 0 : page.value?.number);
    }
  } catch (e) {
    actionError.value = errMessage(e, "收藏更新失败，请重试");
  } finally {
    saving.value.delete(trip.id);
  }
}

async function viewTrip(id: number) {
  try {
    emit("open", await exportTrip(id));
  } catch (e) {
    actionError.value = errMessage(e, "无法加载行程详情，请稍后重试");
  }
}

async function remove(id: number) {
  if (!window.confirm("确认删除这条行程？")) return;
  try {
    await deleteTrip(id);
    await load(page.value?.number);
  } catch (e) {
    actionError.value = errMessage(e, "删除失败，请稍后重试");
  }
}

onActivated(() => load(page.value?.number));
</script>

<template>
  <section class="page-stack">
    <header class="page-heading">
      <div>
        <h1>历史行程</h1>
        <p>按创建日期查看已保存的行程。</p>
      </div>
      <div class="with-icon search">
        <Search />
        <input v-model="search" class="control" type="search" aria-label="搜索历史行程"
          placeholder="搜索标题、目的地、备注或日期" />
      </div>
    </header>
    <div class="chips filters">
      <button v-for="[key,label] in [['','全部来源'],['FORM','表单规划'],['CHAT','对话规划']]" :key="key"
        class="chip" :aria-pressed="source === key" @click="source = key">{{ label }}</button>
      <button class="chip" :aria-pressed="favorites" @click="favorites = !favorites">
        <Star :fill="favorites ? 'currentColor' : 'none'" />只看收藏
      </button>
      <span v-if="page && !loading && !errorMsg">共 {{ page.totalElements }} 条</span>
    </div>
    <p v-if="actionError" class="error" role="alert"><CircleAlert />{{ actionError }}</p>
    <div v-if="loading" class="card hint" role="status">正在加载行程…</div>
    <div v-else-if="errorMsg" class="card hint" role="alert">
      <CircleAlert />{{ errorMsg }}<button class="button" @click="load()">重新加载</button>
    </div>
    <div v-else-if="!filteredGroups.length" class="card hint">
      <template v-if="filtered">
        <Search /><h2>{{ favorites ? "没有符合条件的收藏" : "没有找到匹配的行程" }}</h2>
        <button class="button" @click="reset">清除筛选</button>
      </template>
      <template v-else>
        <MapIcon /><h2>还没有保存的行程</h2>
        <button class="button primary" @click="emit('backHome')"><Plus />规划新行程</button>
      </template>
    </div>
    <template v-else>
      <section v-for="group in filteredGroups" :key="group.date" class="folder">
        <button class="folder-head" :aria-expanded="!collapsed.has(group.date)" @click="toggleDate(group.date)">
          <CalendarDays />{{ group.date }} <span>{{ group.items.length }} 条</span><ChevronDown />
        </button>
        <div v-if="!collapsed.has(group.date)" class="records">
          <article v-for="t in group.items" :key="t.id" class="card record">
            <div>
              <h2>{{ t.title || t.destination + '旅行计划' }}
                <span v-if="t.source" class="tag">{{ t.source === "CHAT" ? "对话规划" : t.source === "FORM" ? "表单规划" : t.source }}</span>
              </h2>
              <p>{{ t.destination }} · {{ t.startDate }} 至 {{ t.endDate }} · {{ t.dayCount }} 天 ·
                {{ t.travelers }} 人 · 预算 ¥{{ Number(t.budget).toLocaleString() }}</p>
            </div>
            <div class="actions">
              <button class="icon-btn favorite" :aria-pressed="t.favorite" :disabled="saving.has(t.id)"
                :title="t.favorite ? '取消收藏' : '收藏行程'" :aria-label="(t.favorite ? '取消收藏 ' : '收藏 ') + t.title"
                @click="toggleFavorite(t)"><Star :fill="t.favorite ? 'currentColor' : 'none'" /></button>
              <button class="button" @click="viewTrip(t.id)">查看详情<ArrowRight /></button>
              <button class="icon-btn" title="删除行程" :aria-label="'删除行程 ' + t.title" @click="remove(t.id)"><Trash2 /></button>
            </div>
          </article>
        </div>
      </section>
      <Pager :page="page" :busy="loading" @go="load" />
    </template>
  </section>
</template>

<style scoped>
.search { width: min(100%, 360px); }
.hint {
  display: grid;
  place-items: center;
  align-content: center;
  gap: 18px;
  min-height: 300px;
  color: var(--muted);
  text-align: center;
  overflow-wrap: anywhere;
}
.hint .lucide { width: 32px; height: 32px; }
.hint .button .lucide { width: 18px; height: 18px; }
.folder-head, .record, .actions, h2 { display: flex; align-items: center; gap: 10px; }
.folder-head { width: 100%; padding: 6px 2px; font-size: 15px; font-weight: 600; }
.folder-head span, .record p { font-size: 13px; color: var(--muted); font-weight: 400; }
.folder-head .lucide:last-child { margin-left: auto; transition: transform .2s; }
.folder-head[aria-expanded="false"] .lucide:last-child { transform: rotate(-90deg); }
.records { display: grid; gap: 14px; margin-top: 10px; }
.record { justify-content: space-between; padding-block: 24px; overflow-wrap: anywhere; }
.record p { margin-top: 8px; }
h2 { flex-wrap: wrap; font-size: 17px; color: var(--ink); }
.actions { flex: none; }
.actions .icon-btn { color: var(--muted); }
.actions .favorite[aria-pressed="true"], .actions .favorite:hover { color: var(--cta); }
.filters span { margin-left: auto; color: var(--muted); font-size: 13px; align-self: center; }
.record > div:first-child { min-width: 0; }
@media (max-width: 540px) {
  .filters { gap: 6px; }
  .filters .chip { padding: 0 9px; font-size: 12px; }
}
@media (max-width: 700px) {
  .search { width: 100%; }
  .record { flex-direction: column; align-items: stretch; gap: 18px; }
  .actions { justify-content: space-between; }
}
</style>
