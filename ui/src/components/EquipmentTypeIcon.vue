<script setup lang="ts">
import { messages } from "@/locales";
import type { DeviceType } from "@/types";
import { computed } from "vue";

const props = defineProps<{ type?: DeviceType }>();
const icon = computed(() =>
  props.type && Object.prototype.hasOwnProperty.call(messages.value.device, props.type)
    ? props.type
    : "other",
);
</script>

<template>
  <svg
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    stroke-width="1.5"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
  >
    <use :href="`/plugins/han-equipment/assets/static/equipment-icons.svg#${icon}`" />
  </svg>
</template>
