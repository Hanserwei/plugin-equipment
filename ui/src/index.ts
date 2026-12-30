import { messages } from "./locales";
import { viewPermission } from "./utils/permissions";
import { definePlugin } from "@halo-dev/ui-shared";
import { markRaw } from "vue";
import { IconComputer } from "@halo-dev/components";
import "uno.css";

export default definePlugin({
  routes: [
    {
      parentName: "Root",
      route: {
        path: "/han-equipments",
        name: "HanEquipments",
        component: () => import("@/views/EquipmentList.vue"),
        meta: {
          permissions: [viewPermission],
          menu: {
            name: messages.menu,
            group: "content",
            icon: markRaw(IconComputer),
          },
        },
      },
    },
  ],
});
