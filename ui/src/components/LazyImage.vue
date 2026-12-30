<script lang="ts" setup>
import { ref, useTemplateRef, watch } from "vue";

const props = defineProps<{ src: string; alt: string }>();
const image = useTemplateRef<HTMLImageElement>("image");
const state = ref<"loading" | "ready" | "error">("loading");

watch(
  () => props.src,
  (src) => {
    state.value = src ? "loading" : "error";
  },
  { immediate: true },
);

function finish(event: Event) {
  // An earlier request can finish after the cover has been replaced.
  if (event.target === image.value) state.value = event.type === "load" ? "ready" : "error";
}
</script>

<template>
  <div class="equipment-image">
    <slot v-if="state === 'loading'" name="loading" />
    <slot v-if="state === 'error'" name="error" />
    <img
      v-else
      :key="src"
      ref="image"
      :class="{ ':uno: opacity-0': state === 'loading' }"
      :src="src"
      :alt="alt"
      loading="lazy"
      decoding="async"
      @load="finish"
      @error="finish"
    />
  </div>
</template>

<style scoped>
.equipment-image {
  position: relative;
  display: grid;
  place-items: center;
}
.equipment-image img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
}
</style>
