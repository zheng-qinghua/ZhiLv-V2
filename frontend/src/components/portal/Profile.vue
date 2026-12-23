<script setup lang="ts">
import { reactive, ref } from "vue";
import { Check, KeyRound, SlidersHorizontal, UserRound } from "@lucide/vue";
import { dietaryOptions, hotelLevelOptions, portal, preferenceOptions, useAction, type Account } from "../../services/portal";

const props = defineProps<{ account: Account; password: boolean }>();
const emit = defineEmits<{ saved: [Account]; signOut: [] }>();
const { busy, error, message, run } = useAction();
const p = props.account.profile;
const form = reactive({ ...p, interests: [...p.interests], dietary: [...p.dietary] });
const current = ref(""), next = ref(""), confirm = ref("");
const avatars = { moraine: "梦莲湖", kyoto: "京都", manarola: "马纳罗拉", hike: "山野" };
const groups = [
  { name: "兴趣偏好", choices: preferenceOptions, selected: form.interests },
  { name: "饮食偏好", choices: dietaryOptions, selected: form.dietary },
];
function save() {
  run(async () => {
    emit("saved", await portal<Account>("user/me", "PUT", form));
  }, "资料已保存");
}
function change() {
  if (confirm.value !== next.value) {
    error.value = "两次输入的新密码不一致";
    return;
  }
  run(async () => {
    await portal("user/password", "PUT", { current: current.value, next: next.value });
    current.value = next.value = confirm.value = "";
    window.alert("密码已更新，请使用新密码重新登录。");
    emit("signOut");
  });
}
</script>

<template>
  <form v-if="password" class="card stack security" @submit.prevent="change">
    <h2 class="card-title"><KeyRound />修改密码</h2>
    <p class="hint">更新后，所有设备都需要重新登录。</p>
    <input hidden autocomplete="username" :value="account.username" />
    <label><span class="field-label">当前密码</span><input v-model="current" class="control" type="password" required autocomplete="current-password" /></label>
    <label><span class="field-label">新密码</span><input v-model="next" class="control" type="password" required minlength="8" maxlength="72" placeholder="至少 8 个字符" autocomplete="new-password" /></label>
    <label><span class="field-label">确认新密码</span><input v-model="confirm" class="control" type="password" required autocomplete="new-password" /></label>
    <p v-if="error" class="error" role="alert">{{ error }}</p>
    <button class="button primary" :disabled="busy">更新密码</button>
  </form>
  <form v-else class="split" @submit.prevent="save" @input="message = ''">
    <section class="card stack">
      <h2 class="card-title"><UserRound />账号资料</h2>
      <div class="identity">
        <img :src="'/landscapes/' + form.avatar + '.webp'" alt="" />
        <div><strong>{{ account.username }}</strong><p class="hint">{{ account.admin ? "管理员" : "普通用户" }} · {{ account.createdAt.slice(0,10) }} 注册</p></div>
      </div>
      <div>
        <span class="field-label">选择头像</span>
        <div class="actions">
          <button v-for="(name, key) in avatars" :key="key" type="button" class="avatar" :aria-label="name"
            :aria-pressed="form.avatar === key" @click="form.avatar = key; message = ''">
            <img :src="'/landscapes/' + key + '.webp'" alt="" />
          </button>
        </div>
      </div>
      <label><span class="field-label">昵称</span><input v-model.trim="form.nickname" class="control" maxlength="24" placeholder="留空时显示登录账号" /></label>
      <label><span class="field-label">常用出发城市</span><input v-model.trim="form.departure" class="control" maxlength="50" placeholder="例如，杭州" /></label>
    </section>
    <section class="card stack">
      <h2 class="card-title"><SlidersHorizontal />旅行偏好</h2>
      <p class="hint">新建表单时自动填入，单次行程仍可单独调整。</p>
      <div class="pair">
        <label><span class="field-label">旅行节奏</span><select v-model="form.pace" class="control"><option>轻松</option><option>适中</option><option>紧凑</option></select></label>
        <label><span class="field-label">住宿档次</span><select v-model="form.hotelLevel" class="control"><option v-for="lv in hotelLevelOptions" :key="lv">{{ lv }}</option></select></label>
      </div>
      <div v-for="group in groups" :key="group.name">
        <span class="field-label">{{ group.name }}</span>
        <div class="chips">
          <button v-for="item in group.choices" :key="item" type="button" class="chip" :aria-pressed="group.selected.includes(item)"
            @click="message = ''; group.selected.includes(item) ? group.selected.splice(group.selected.indexOf(item),1) : group.selected.push(item)">
            <Check v-if="group.selected.includes(item)" />{{ item }}
          </button>
        </div>
      </div>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <div class="actions"><button class="button primary" :disabled="busy">保存全部资料</button><span role="status">{{ message }}</span></div>
    </section>
  </form>
</template>

<style scoped>
.security { max-width: 540px; }
.identity { display: flex; gap: 16px; align-items: center; overflow-wrap: anywhere; margin-block: 4px; }
.identity img { width: 68px; height: 68px; border-radius: 20px; object-fit: cover; }
.avatar, .avatar img { display: block; width: 44px; height: 44px; border-radius: 12px; object-fit: cover; }
.avatar[aria-pressed="true"] { outline: 2px solid var(--cta); outline-offset: 3px; }
</style>
