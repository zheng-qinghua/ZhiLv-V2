<script setup lang="ts">
import { computed, ref } from "vue";
import { Moon, Sun } from "@lucide/vue";

const root = document.documentElement;
const dark = ref(root.dataset.theme === "dark");
const label = computed(() => dark.value ? "切换至浅色模式" : "切换至深色模式");

function toggle() {
  dark.value = !dark.value;
  root.dataset.theme = dark.value ? "dark" : "light";
  localStorage.setItem("zhilv_theme", root.dataset.theme);
}
</script>

<template>
  <button type="button" class="icon-btn theme" :aria-label="label" :title="label" @click="toggle">
    <Sun v-if="dark" /><Moon v-else />
  </button>
</template>

<style scoped>
.theme {
  border: 1px solid var(--line);
  background: var(--surface);
  box-shadow: var(--shadow);
}
</style>
