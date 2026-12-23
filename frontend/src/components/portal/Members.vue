<script setup lang="ts">
import { ref } from "vue";
import { Search, Users } from "@lucide/vue";
import { portal, stamp, useList, type Member } from "../../services/portal";
import Pager from "../Pager.vue";
defineProps<{ username: string }>();
const query = ref("");
let keyword = "";
const { page, busy, error, run, load, refresh, message } = useList<Member>("admin/users", () => ({ q: keyword }));
function search() {
  keyword = query.value.trim();
  load();
}
function update(user: Member, field: "admin" | "banned") {
  const action = field === "admin" ? (user.admin ? "撤销管理员权限" : "授予管理员权限") : (user.banned ? "解除封禁" : "封禁账号");
  if (!window.confirm(user.username + " · 确认" + action + "？" + (user.banned ? "" : "该用户当前会话将失效。"))) return;
  run(async () => {
    await portal<Member>("admin/users/" + user.id, "PUT", { field, value: !user[field] });
    await refresh(page.value?.number);
  }, "已更新 " + user.username + " 的账号状态");
}
</script>

<template>
  <section class="card stack">
    <div class="row">
      <h2 class="card-title"><Users />用户管理 <span v-if="page" class="tag">{{ page.totalElements }}</span></h2>
      <form class="finder" @submit.prevent="search">
        <div class="with-icon"><Search /><input v-model="query" type="search" aria-label="搜索用户" class="control" maxlength="50" placeholder="搜索账号或昵称" /></div>
        <button :disabled="busy" class="button">搜索</button>
      </form>
    </div>
    <p v-if="error" class="error" role="alert">{{ error }}<button @click="search">重试</button></p>
    <p v-if="message" class="hint" role="status">{{ message }}</p>
    <div v-if="page?.content.length">
      <div class="member headings hint"><span>账号 / 昵称</span><span>注册时间</span><span>角色</span><span>状态</span><span>操作</span></div>
      <div v-for="u in page.content" :key="u.id" class="member">
        <div class="who"><strong>{{ u.username }}</strong><p v-if="u.nickname" class="hint">{{ u.nickname }}</p></div>
        <span class="hint">{{ stamp(u.createdAt) }}</span>
        <span>{{ u.admin ? '管理员' : '普通用户' }}</span>
        <span :class="{accent:u.banned}">{{ u.banned ? '已封禁' : '正常' }}</span>
        <div v-if="u.username !== username" class="actions">
          <button :disabled="busy || u.banned" @click="update(u,'admin')">{{ u.admin ? '撤销管理员' : '设为管理员' }}</button>
          <button :disabled="busy || u.admin" @click="update(u,'banned')">{{ u.banned ? '解除封禁' : '封禁' }}</button>
        </div>
        <span v-else class="hint">当前账号</span>
      </div>
    </div>
    <p v-else-if="!error" class="empty">{{ busy ? '正在加载…' : '没有找到匹配的用户' }}</p>
    <Pager :page="page" :busy="busy" @go="load" />
  </section>
</template>

<style scoped>
.finder { display: grid; grid-template-columns: minmax(0, 270px) auto; gap: 10px; }
.member { display: grid; grid-template-columns: minmax(0, 1fr) 160px 82px 72px 170px; gap: 12px; align-items: center; padding-block: 16px; border-top: 1px solid var(--line); }
.headings { border: none; padding-top: 0; }
.who { overflow-wrap: anywhere; }
.member button { font-size: 13px; font-weight: 500; min-height: 32px; }
.member button:hover:enabled { color: var(--cta); text-decoration: underline; }
@media(max-width: 870px) {
  .member { grid-template-columns: auto 1fr; gap: 6px 14px; }
  .member .who, .member > :nth-child(2), .member > :last-child { grid-column: 1 / -1; }
  .headings { display: none; }
}
</style>
