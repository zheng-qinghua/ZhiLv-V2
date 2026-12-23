<script setup lang="ts">
import { Bell, History as HistoryIcon, LayoutDashboard, LogOut, Map, Route } from "@lucide/vue";
import ThemeToggle from "./components/ThemeToggle.vue";
import { ref, watch } from "vue";

import { logout, TOKEN_KEY, USER_KEY } from "./services/api";
import { portal, type Account } from "./services/portal";
import Portal from "./views/Portal.vue";
import type { TripPlan } from "./types";
import History from "./views/History.vue";
import Home from "./views/Home.vue";
import Login from "./views/Login.vue";
import Result from "./views/Result.vue";

const authed = ref(!!localStorage.getItem(TOKEN_KEY));
const account = ref<Account>();
const failed = ref(false);
async function identify() {
  failed.value = false;
  try {
    account.value = await portal<Account>("user/me");
  } catch {
    failed.value = true;
  }
}
if (authed.value) void identify();
const currentView = ref<"home" | "result" | "history" | "profile" | "admin" | "notices">("home");
const latestPlan = ref<TripPlan | null>(null);
const revision = ref<TripPlan | null>(null);

function revise(plan: TripPlan) {
  revision.value = { ...plan };
  currentView.value = "home";
}

const tabs = [
  { id: "home", label: "行程规划", icon: Route },
  { id: "result", label: "行程详情", icon: Map },
  { id: "history", label: "历史行程", icon: HistoryIcon },
] as const;

watch(currentView, () => window.scrollTo(0, 0), { flush: "post" });

function onAuthed() {
  void identify();
  authed.value = true;
  currentView.value = "home";
}

function onGenerated(plan: TripPlan) {
  revision.value = null;
  latestPlan.value = plan;
  currentView.value = "result";
}

function onOpenTrip(plan: TripPlan) {
  latestPlan.value = plan;
  currentView.value = "result";
}

function clearAccount() {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
  account.value = undefined;
  authed.value = false;
  latestPlan.value = null;
  revision.value = null;
  currentView.value = "home";
}

async function doLogout() {
  try { await logout(); } finally { clearAccount(); }
}
</script>

<template>
  <Login v-if="!authed" @authed="onAuthed" />

  <div v-else-if="!account" class="page-content">
    <div v-if="failed" class="error">账号信息加载失败
      <button class="button" @click="identify">重试</button>
      <button class="button" @click="clearAccount">返回登录</button>
    </div>
    <p v-else>正在加载个人资料…</p>
  </div>
  <div v-else class="app-shell">
    <header class="nav-bar">
      <div class="nav-bar__inner">
        <button class="brand" @click="currentView = 'home'">智旅云图</button>
        <nav aria-label="主要导航">
          <button v-for="tab in tabs" :key="tab.id"
            :aria-current="currentView === tab.id ? 'page' : undefined"
            :disabled="tab.id === 'result' && !latestPlan" @click="currentView = tab.id">
            <component :is="tab.icon" />{{ tab.label }}
          </button>
        </nav>
        <div class="account">
          <ThemeToggle />
          <button class="icon-btn" title="系统公告" aria-label="系统公告" @click="currentView = 'notices'"><Bell /></button>
          <button v-if="account.admin" class="admin-label" title="管理后台" aria-label="管理后台" @click="currentView = 'admin'">
            <LayoutDashboard /><span>管理后台</span>
          </button>
          <button class="profile-link" aria-label="个人中心" :title="'个人中心 · ' + account.username" @click="currentView = 'profile'">
            <img :src="'/landscapes/' + account.profile.avatar + '.webp'" alt="" />
            <span class="username">{{ account.profile.nickname || account.username }}</span>
          </button>
          <button class="icon-btn" aria-label="退出登录" title="退出登录" @click="doLogout"><LogOut /></button>
        </div>
      </div>
    </header>

    <main class="page-content">
      <!-- KeepAlive:切换 tab 不销毁组件,规划页生成中的 loading/请求得以保留 -->
      <KeepAlive include="Home,History,Result">
        <Home v-if="currentView === 'home'" :key="revision ? 'revise' : 'new'" :revision="revision"
          :profile="account.profile" @generated="onGenerated" @cancel="revision = null" />
        <Result
          v-else-if="currentView === 'result'"
          :plan="latestPlan"
          @revise="revise"
          @back-home="currentView = 'home'"
          @view-history="currentView = 'history'"
        />
        <History v-else-if="currentView === 'history'" @back-home="currentView = 'home'" @open="onOpenTrip" />
        <Portal v-else :key="currentView" :area="currentView" :account="account"
          @saved="account = $event" @sign-out="clearAccount" @back="currentView = 'home'" />
      </KeepAlive>
    </main>
  </div>
</template>

<style scoped>
.nav-bar {
  position: sticky;
  top: 0;
  z-index: 10;
  background: var(--surface);
  border-bottom: 1px solid var(--line);
}
.nav-bar__inner, .page-content {
  width: min(100% - 64px, 1160px);
  margin-inline: auto;
}
.nav-bar__inner {
  display: grid;
  grid-template-columns: 1fr auto 1fr;
  align-items: center;
  min-height: 74px;
  gap: 18px;
}
nav, nav button, .account { display: flex; align-items: center; }
nav { gap: 8px; }
nav button {
  justify-content: center;
  gap: 8px;
  padding: 9px 16px;
  color: var(--muted);
  border-radius: 9px;
  font-weight: 500;
  white-space: nowrap;
}
nav button:hover:enabled, nav button[aria-current] { color: var(--ink); background: var(--soft); }
nav button[aria-current] { font-weight: 600; }
.account { min-width: 0; justify-content: flex-end; gap: 10px; }
.admin-label, .profile-link { display: flex; align-items: center; gap: 6px; border-radius: 9px; padding: 4px; min-height: 38px; }
.admin-label:hover, .profile-link:hover { background: var(--soft); }
.admin-label { color: var(--cta); font-size: 13px; font-weight: 600; white-space: nowrap; padding-inline: 8px; }
.profile-link img { width: 31px; height: 31px; border-radius: 10px; object-fit: cover; }
.username {
  max-width: 92px;
  text-overflow: ellipsis;
  overflow: hidden;
  white-space: nowrap;
}
.page-content { padding: clamp(28px, 3.5vw, 52px) 0 72px; }
@media (max-width: 1160px) {
  .username { display: none; }
  .account { gap: 4px; }
}
@media (max-width: 990px) {
  .nav-bar__inner, .page-content { width: calc(100% - 32px); }
  .nav-bar__inner { grid-template-columns: auto 1fr; gap: 10px; padding: 12px 0 10px; }
  nav { grid-area: 2 / 1 / 3 / -1; gap: 2px; }
  nav button { flex: 1; font-size: 13px; padding: 9px 0; gap: 5px; }
  nav .lucide { width: 16px; height: 16px; }
  .account { gap: 4px; }
}
@media (max-width: 450px) {
  .admin-label span { display: none; }
  .account { gap: 1px; }
  .account .icon-btn { width: 33px; }
}
@media (max-width: 360px) {
  nav .lucide { display: none; }
  .brand::before { display: none; }
}
</style>
