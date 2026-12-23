<script setup lang="ts">
import { ChevronLeft, ChevronRight } from "@lucide/vue";
import type { Page } from "../types";
defineProps<{ page?: Page<unknown>; busy: boolean }>();
defineEmits<{ go: [number] }>();
</script>

<template>
  <div v-if="page && page.totalPages > 1" class="pager">
    <button class="icon-btn" :disabled="busy || page.first" aria-label="上一页" @click="$emit('go', page.number-1)"><ChevronLeft /></button>
    {{ page.number + 1 }} / {{ page.totalPages }}
    <button class="icon-btn" :disabled="busy || page.last" aria-label="下一页" @click="$emit('go', page.number+1)"><ChevronRight /></button>
  </div>
</template>

<style scoped>
.pager { display: flex; align-items: center; justify-content: center; gap: 16px; margin-top: 16px; }
</style>
