<script lang="ts" setup>
import { ref, watch } from "vue";

const props = defineProps<{ src: string; alt: string }>();
const state = ref<"loading" | "ready" | "error">("loading");
watch(
  () => props.src,
  () => {
    state.value = "loading";
  },
);
</script>

<template>
  <div>
    <div v-if="state === 'loading'" class=":uno: absolute inset-0"><slot name="loading" /></div>
    <slot v-if="state === 'error'" name="error" />
    <img
      v-else
      :key="src"
      :class="{ ':uno: opacity-0': state === 'loading' }"
      class=":uno: size-full object-cover"
      :src="src"
      :alt="alt"
      loading="lazy"
      decoding="async"
      @load="state = 'ready'"
      @error="state = 'error'"
    />
  </div>
</template>
