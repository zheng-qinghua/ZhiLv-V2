<script setup lang="ts">
import { ArrowLeft, ChartNoAxesCombined, KeyRound, Megaphone, MessageSquareText, UserRound, Users } from "@lucide/vue";
import { ref } from "vue";
import type { Account } from "../services/portal";
import Profile from "../components/portal/Profile.vue";
import Overview from "../components/portal/Overview.vue";
import Members from "../components/portal/Members.vue";
import Feedback from "../components/portal/Feedback.vue";
import Notices from "../components/portal/Notices.vue";

const props = defineProps<{ area: "profile" | "admin" | "notices"; account: Account }>();
defineEmits<{ saved: [Account]; signOut: []; back: [] }>();
const admin = props.area === "admin" && props.account.admin;
const tabs = admin ? [
  ["数据概览", ChartNoAxesCombined], ["用户管理", Users], ["用户反馈", MessageSquareText], ["公告管理", Megaphone],
] as const : [
  ["个人资料", UserRound], ["修改密码", KeyRound], ["意见反馈", MessageSquareText], ["系统公告", Megaphone],
] as const;
const tab = ref(props.area === "notices" ? 3 : 0);
</script>

<template>
  <div class="portal page-stack">
    <div class="page-heading">
      <h1>{{ admin ? "管理后台" : "个人中心" }}</h1>
      <button class="back" @click="$emit('back')"><ArrowLeft />返回规划</button>
    </div>
    <nav aria-label="中心导航" class="sections">
      <button v-for="([name, icon], i) in tabs" :key="name" :aria-current="tab === i ? 'page' : undefined"
        @click="tab = i"><component :is="icon" />{{ name }}</button>
    </nav>
    <Overview v-if="admin && tab === 0" @open="tab = $event" />
    <Members v-else-if="admin && tab === 1" :username="account.username" />
    <Profile v-else-if="tab < 2" :key="tab" :password="tab === 1" :account="account"
      @saved="$emit('saved', $event)" @sign-out="$emit('signOut')" />
    <Feedback v-else-if="tab === 2" :admin="admin" />
    <Notices v-else :admin="admin" />
  </div>
</template>

<style>
.portal .page-heading { flex-direction: row; align-items: center; margin: 0; }
.portal .sections, .portal .sections button, .portal .back, .portal .row, .portal .actions {
  display: flex; align-items: center; gap: 10px;
}
.portal .sections { gap: clamp(16px, 3vw, 42px); border-bottom: 1px solid var(--line); }
.portal .sections button { padding: 2px 0 14px; margin-bottom: -1px; color: var(--muted); border-bottom: 2px solid transparent; }
.portal .sections button[aria-current] { color: var(--cta); border-color: currentColor; font-weight: 600; }
.portal .back, .portal .hint { color: var(--muted); font-size: 13px; }
.portal .back:hover, .portal .sections button:hover { color: var(--ink); }
.portal .row { justify-content: space-between; flex-wrap: wrap; }
.portal .actions { flex-wrap: wrap; }
.portal .stack { display: grid; grid-template-columns: minmax(0, 1fr); gap: 18px; align-content: start; }
.portal .split { display: grid; grid-template-columns: minmax(280px, 0.8fr) minmax(0, 1.3fr); align-items: start; gap: var(--gap); }
.portal .card-title { margin-bottom: 0; }
.portal .entry { padding-block: 20px; border-bottom: 1px solid var(--line); overflow-wrap: anywhere; }
.portal .entry:last-child { padding-bottom: 0; border-bottom: 0; }
.portal .entry p { white-space: pre-wrap; color: var(--text); margin-top: 10px; line-height: 1.85; }
.portal .accent { color: var(--cta); font-weight: 600; }
.portal .empty { padding: 42px 0; color: var(--muted); text-align: center; }
.portal .pair { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.portal .tag { max-width: 100%; }
@media (max-width: 760px) {
  .portal .split { grid-template-columns: minmax(0,1fr); }
  .portal .sections { justify-content: space-between; gap: 4px; }
  .portal .sections button { gap: 5px; font-size: 13px; }
}
@media (max-width: 490px) {
  .portal .sections button .lucide { display: none; }
  .portal .sections button { padding: 4px 3px 12px; }
}
</style>
