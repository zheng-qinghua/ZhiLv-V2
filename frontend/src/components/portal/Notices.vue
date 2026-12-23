<script setup lang="ts">
import { ref } from "vue";
import { Megaphone } from "@lucide/vue";
import { portal, stamp, useList, type Announcement } from "../../services/portal";
import Pager from "../Pager.vue";

const props = defineProps<{ admin: boolean }>();
const path = props.admin ? "admin/announcements" : "announcements";
const { page, busy, message, error, run, load, refresh } = useList<Announcement>(path);
const title = ref(""), content = ref("");
const editing = ref<Announcement>();
function edit(item?: Announcement) {
  editing.value = item;
  title.value = item?.title || "";
  content.value = item?.content || "";
  if (item) document.getElementById("notice-title")?.focus();
}
function save(published: boolean, existing?: Announcement) {
  const item = existing || editing.value;
  const data = existing || { title: title.value, content: content.value };
  const action = published ? (item?.publishedAt ? "更新公告" : "发布公告") : item?.publishedAt ? "撤回公告" : "保存草稿";
  if ((published || item?.publishedAt) && !window.confirm("确认" + action + "《" + data.title + "》？")) return;
  run(async () => {
    await portal(item ? path + "/" + item.id : path, item ? "PUT" : "POST",
      { title: data.title, content: data.content, published });
    if (!existing || editing.value?.id === item?.id) edit();
    await refresh(item ? page.value?.number : 0);
  }, action + "成功");
}
</script>

<template>
  <div class="stack">
    <p v-if="error" role="alert" class="error">{{ error }}<button @click="load()">重试</button></p>
    <p v-if="message" role="status">{{ message }}</p>
    <div :class="{split:admin}">
      <form v-if="admin" class="card stack" @submit.prevent="save(true)">
        <h2 class="card-title"><Megaphone />{{ editing ? '编辑公告' : '新建公告' }}</h2>
        <label><span class="field-label">公告标题</span>
          <input id="notice-title" v-model="title" class="control" required maxlength="60" placeholder="例如，系统维护通知" />
        </label>
        <label><span class="field-label">公告正文</span>
          <textarea v-model="content" class="control" rows="7" required maxlength="2000" placeholder="请输入公告内容" />
        </label>
        <p class="hint">发布后所有登录用户均可在顶部铃铛中查看。</p>
        <div class="actions">
          <button class="button primary" :disabled="busy || !title.trim() || !content.trim()">{{ editing?.publishedAt ? '更新公告' : '发布公告' }}</button>
          <button type="button" v-if="!editing?.publishedAt" class="button" :disabled="busy || !title.trim() || !content.trim()" @click="save(false)">保存草稿</button>
          <button type="button" v-if="editing" @click="edit()">取消编辑</button>
        </div>
      </form>
      <section class="card">
        <h2 class="card-title">{{ admin ? '公告管理' : '系统公告' }} <span class="tag">{{ page?.totalElements ?? '…' }}</span></h2>
        <article v-for="item in page?.content" :key="item.id" class="entry">
          <div class="row">
            <h3>{{ item.title }}</h3>
            <span class="hint">{{ item.publishedAt ? '发布于 ' : '草稿 · ' }}{{ stamp(item.publishedAt || item.createdAt) }}</span>
          </div>
          <p>{{ item.content }}</p>
          <div class="actions" v-if="admin">
            <button class="accent" :disabled="busy" @click="edit(item)">编辑</button>
            <button :disabled="busy" @click="save(!item.publishedAt, item)">{{ item.publishedAt ? '撤回' : '发布' }}</button>
          </div>
        </article>
        <p v-if="!page?.content.length && !error" class="empty">{{ busy ? '正在加载…' : '暂无系统公告' }}</p>
        <Pager :page="page" :busy="busy" @go="load" />
      </section>
    </div>
  </div>
</template>

<style scoped>
.actions { margin-top: 10px; gap: 18px; }
#notice-title { scroll-margin-top: 200px; }
</style>
