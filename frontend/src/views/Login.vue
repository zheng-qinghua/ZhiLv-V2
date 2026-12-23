<script setup lang="ts">
import { ArrowLeft, ArrowRight, CircleAlert, Eye, EyeOff, LockKeyhole, MapPin, UserRound } from "@lucide/vue";
import ThemeToggle from "../components/ThemeToggle.vue";
import { reactive, ref } from "vue";

import { errMessage, login as apiLogin, register as apiRegister, TOKEN_KEY, USER_KEY } from "../services/api";

const emit = defineEmits<{ authed: [username: string] }>();

const mode = ref<"login" | "register">("login");
const form = reactive({ username: "", password: "" });
const busy = ref(false);
const errorMsg = ref("");

async function submit() {
  errorMsg.value = "";
  const { username, password } = form;
  if (!username.trim() || !password) {
    errorMsg.value = "用户名和密码不能为空";
    return;
  }
  busy.value = true;
  try {
    if (mode.value === "register") {
      await apiRegister(username.trim(), password);
    }
    const res = await apiLogin(username.trim(), password);
    localStorage.setItem(TOKEN_KEY, res.token);
    localStorage.setItem(USER_KEY, res.username);
    emit("authed", res.username);
  } catch (e) {
    errorMsg.value = errMessage(e, mode.value === "register" ? "注册失败" : "登录失败");
  } finally {
    busy.value = false;
  }
}
const reveal = ref(false);
const slide = ref(0);
const scenes = [
  { image: "moraine", place: "加拿大 · 梦莲湖" },
  { image: "kyoto", place: "日本 · 京都" },
  { image: "manarola", place: "意大利 · 马纳罗拉" },
];

function switchMode() {
  mode.value = mode.value === "login" ? "register" : "login";
  errorMsg.value = "";
  reveal.value = false;
}
</script>

<template>
  <main class="login-page">
    <section class="cover" aria-label="旅行风景">
      <img v-for="(scene, i) in scenes" :key="scene.image"
        :src="'/landscapes/' + scene.image + '.webp'" alt="" :fetchpriority="i === 0 ? 'high' : 'low'"
        :class="{ visible: slide === i }" />
      <div class="brand">智旅云图</div>
      <div class="cover-copy">
        <h2>下一站，去哪里？</h2>
        <p>从灵感到行程，让 AI 帮你规划每一天。</p>
      </div>
      <div class="cover-footer">
        <span aria-live="polite"><MapPin />{{ scenes[slide].place }}</span>
        <div class="controls">
          <button class="icon-btn" aria-label="上一张风景" @click="slide = (slide + scenes.length - 1) % scenes.length"><ArrowLeft /></button>
          <button class="icon-btn" aria-label="下一张风景" @click="slide = (slide + 1) % scenes.length"><ArrowRight /></button>
        </div>
      </div>
    </section>
    <ThemeToggle class="login-theme" />

    <section class="auth">
      <div class="auth-content">
        <h1>{{ mode === "login" ? "欢迎回来" : "创建账号" }}</h1>
        <p class="subtitle">{{ mode === "login" ? "登录智旅云图，继续规划你的旅程" : "注册智旅云图，开始规划你的第一段旅程" }}</p>
        <form @input="errorMsg = ''" @submit.prevent="submit">
          <div>
            <label for="username" class="field-label">用户名</label>
            <div class="with-icon">
              <UserRound />
              <input id="username" v-model.trim="form.username" class="control" autocomplete="username" placeholder="请输入用户名" />
            </div>
          </div>
          <div>
            <label for="password" class="field-label">密码</label>
            <div class="with-icon">
              <LockKeyhole />
              <input id="password" v-model="form.password" :type="reveal ? 'text' : 'password'" class="control password"
                :autocomplete="mode === 'login' ? 'current-password' : 'new-password'"
                :placeholder="mode === 'login' ? '请输入密码' : '请设置密码'" />
              <button type="button" class="icon-btn reveal" :aria-label="reveal ? '隐藏密码' : '显示密码'" @click="reveal = !reveal">
                <EyeOff v-if="reveal" /><Eye v-else />
              </button>
            </div>
          </div>
          <p v-if="errorMsg" class="error" role="alert"><CircleAlert />{{ errorMsg }}</p>
          <button type="submit" class="button primary" :disabled="busy">
            {{ busy ? "请稍候…" : mode === "login" ? "登录" : "注册并登录" }}<ArrowRight v-if="!busy" />
          </button>
        </form>
        <p class="switch">
          {{ mode === "login" ? "还没有账号？" : "已有账号？" }}
          <button :disabled="busy" @click="switchMode">{{ mode === "login" ? "立即注册" : "返回登录" }}</button>
        </p>
      </div>
    </section>
  </main>
</template>

<style scoped>
.login-page {
  min-height: 100dvh;
  display: grid;
  grid-template-columns: 51% 1fr;
  padding: 18px;
  background: var(--surface);
}
.cover {
  isolation: isolate;
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  overflow: hidden;
  background: #313134;
  color: white;
  padding: clamp(32px, 3.8vw, 72px);
  border-radius: 24px;
}
.cover img, .cover::after {
  position: absolute;
  z-index: -2;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  opacity: 0;
  transition: opacity .45s;
}
.cover .visible, .cover::after { opacity: 1; }
.cover::after {
  content: "";
  z-index: -1;
  background: radial-gradient(ellipse 55% 32% at top left, rgb(0 0 0 / 48%), transparent),
    linear-gradient(180deg, rgb(0 0 0 / 48%), transparent 28%, transparent 45%, rgb(0 0 0 / 75%));
}
.brand { font-size: 23px; gap: 12px; }
.brand::before { width: 36px; height: 36px; }
.cover-copy { margin-top: auto; padding-top: 90px; }
.cover-copy h2 { font-size: clamp(36px, 3.5vw, 64px); line-height: 1.35; letter-spacing: .02em; }
.cover-copy p { margin-top: 14px; font-size: clamp(15px, 1.2vw, 19px); color: #e3e3e4; }
.cover-footer, .cover-footer span, .controls { display: flex; align-items: center; gap: 10px; }
.cover-footer { width: 100%; justify-content: space-between; margin-top: clamp(42px, 8vh, 100px); }
.cover-footer span { font-size: 13px; gap: 7px; }
.cover-footer span .lucide { width: 16px; }
.controls .icon-btn {
  width: 40px;
  height: 40px;
  border: 1px solid rgb(255 255 255 / 48%);
  border-radius: 50%;
  color: white;
}
.controls .icon-btn:hover { background: rgb(255 255 255 / 18%); }
.login-theme { position: absolute; top: 32px; right: 36px; }
.auth { display: grid; place-items: center; padding: 84px 36px; }
.auth-content { width: min(100%, 390px); }
h1 { font-size: 34px; }
.subtitle, .switch { color: var(--muted); }
.subtitle { margin-top: 10px; font-size: 15px; }
form { display: grid; gap: 22px; margin-top: 36px; }
.control, .primary { height: 48px; }
.password { padding-right: 48px; }
.reveal { position: absolute; right: 6px; color: var(--muted); }
.primary { margin-top: 6px; }
.switch { margin-top: 26px; text-align: center; }
.switch button { color: var(--ink); font-weight: 600; margin-left: 2px; }
.switch button:hover { text-decoration: underline; text-underline-offset: 4px; }

@media (max-width: 820px) {
  .login-page { display: flex; flex-direction: column; padding: 12px; }
  .cover { height: clamp(180px, 30dvh, 280px); padding: 22px; border-radius: 18px; }
  .brand { font-size: 18px; gap: 7px; }
  .brand::before { width: 28px; height: 28px; }
  .login-theme { top: 30px; right: 32px; width: 34px; height: 34px; }
  .cover-copy { padding: 0; }
  .cover-copy h2 { font-size: 26px; }
  .cover-copy p, .cover-footer span { display: none; }
  .cover-footer { margin: 0; position: absolute; width: auto; bottom: 23px; right: 20px; }
  .controls { gap: 6px; }
  .controls .icon-btn { width: 32px; height: 32px; }
  .auth { flex: 1; padding: 36px 16px 48px; }
  h1 { font-size: 28px; }
  .subtitle { font-size: 14px; margin-top: 6px; }
  form { gap: 18px; margin-top: 26px; }
  .switch { margin-top: 20px; }
}
@media (max-width: 360px) {
  .cover-copy h2 { font-size: 21px; }
}
</style>
