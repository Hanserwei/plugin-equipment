import { getComponentsLocale } from "@halo-dev/components";
import { computed } from "vue";
import { en } from "./en";
import { zhCN } from "./zh-CN";

export type Messages = typeof zhCN;

// Halo sets the component library locale when the console language changes.
export const messages = computed<Messages>(() =>
  getComponentsLocale().startsWith("zh") ? zhCN : en,
);
