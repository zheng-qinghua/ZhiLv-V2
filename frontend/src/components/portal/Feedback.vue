<script setup lang="ts">
import { ref } from "vue";
import { MessageSquareText, Star } from "@lucide/vue";
import { portal, stamp, useList, type Feedback } from "../../services/portal";
import Pager from "../Pager.vue";
const props = defineProps<{ admin: boolean }>();
const pending = ref(false);
const { busy, error, message, run, page, load, refresh } = useList<Feedback>(
  props.admin ? "admin/feedback" : "feedback", () => ({ pending: pending.value }));
const category = ref("功能建议"), content = ref(""), rating = ref(0);
const editing = ref<number>(), reply = ref("");
function send() {
  run(async () => {
    await portal("feedback", "POST", { category: category.value, content: content.value, rating: rating.value });
    content.value = "";
    rating.value = 0;
    await refresh();
  }, "反馈已提交，可在我的反馈中查看回复");
}
function respond() {
  run(async () => {
    await portal("admin/feedback/" + editing.value + "/reply", "PUT", { reply: reply.value });
    editing.value = undefined;
    await refresh(page.value?.number);
  }, "回复已保存，用户可在个人中心查看");
}
</script>

<template>
  <div class="stack">
    <p v-if="error" class="error" role="alert">{{ error }}<button @click="load()">重试</button></p>
    <p v-if="message" role="status">{{ message }}</p>
    <div :class="{ split: !admin }">
      <form v-if="!admin" class="card stack" @submit.prevent="send">
        <h2 class="card-title"><MessageSquareText />提交反馈</h2>
        <label><span class="field-label">反馈类型</span>
          <select class="control" v-model="category"><option>功能建议</option><option>问题反馈</option><option>使用体验</option></select>
        </label>
        <div>
          <span class="field-label">使用评分</span>
          <div class="actions">
            <button type="button" v-for="i in 5" :key="i" class="star" :aria-label="i+' 星'" :aria-pressed="rating === i" @click="rating = i">
              <Star :fill="i <= rating ? 'currentColor' : 'none'" :class="{accent:i <= rating}" />
            </button>
          </div>
        </div>
        <label><span class="field-label">反馈内容</span>
          <textarea v-model="content" rows="5" class="control" placeholder="遇到了什么问题，或希望增加哪些功能？" maxlength="1000" required />
        </label>
        <button class="button primary" :disabled="busy || !rating || !content.trim()">提交反馈</button>
      </form>
      <section class="card">
        <div class="row">
          <h2 class="card-title">{{ admin ? '用户反馈' : '我的反馈' }} <span class="tag">{{ page?.totalElements ?? '…' }}</span></h2>
          <label v-if="admin"><input type="checkbox" v-model="pending" :disabled="busy" @change="load()" /> 只看待回复</label>
        </div>
        <article v-for="item in page?.content" :key="item.id" class="entry">
          <div class="row">
            <div class="actions"><strong>{{ item.category }}</strong><span class="accent">{{ item.rating }} 星</span><span class="tag">{{ item.reply ? '已回复' : '待回复' }}</span></div>
            <small class="hint">{{ admin ? item.username + ' · ' : '' }}{{ stamp(item.createdAt) }}</small>
          </div>
          <p>{{ item.content }}</p>
          <div v-if="item.reply" class="reply">
            <strong>管理员回复</strong> <span v-if="item.repliedAt" class="hint">{{ stamp(item.repliedAt) }}</span>
            <p>{{ item.reply }}</p>
          </div>
          <template v-if="admin">
            <form v-if="editing === item.id" class="stack" @submit.prevent="respond">
              <textarea v-model="reply" class="control" rows="3" required maxlength="1000" aria-label="回复内容" placeholder="输入给用户的回复" />
              <div class="actions">
                <button class="button primary" :disabled="busy || !reply.trim()">发送回复</button>
                <button type="button" class="button" @click="editing = undefined">取消</button>
              </div>
            </form>
            <button v-else class="accent respond" :disabled="busy" @click="editing = item.id; reply = item.reply || ''">{{ item.reply ? '编辑回复' : '回复' }}</button>
          </template>
        </article>
        <p v-if="!page?.content.length && !error" class="empty">{{ busy ? '正在加载…' : pending ? '没有待回复的反馈' : '暂无反馈记录' }}</p>
        <Pager :page="page" :busy="busy" @go="load" />
      </section>
    </div>
  </div>
</template>

<style scoped>
.star { color: var(--muted); padding: 4px; }
.star .lucide { width: 25px; height: 25px; }
.star:hover { color: var(--cta); }
.reply { background: var(--soft); padding: 14px 18px; border-radius: 10px; }
.reply, .respond, .entry form { margin-top: 14px; }
</style>
