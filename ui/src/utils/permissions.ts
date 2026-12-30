import { utils } from "@halo-dev/ui-shared";

export const viewPermission = "plugin:han-equipment:view";

export function canManageEquipment() {
  return utils.permission.has(["plugin:han-equipment:manage"]);
}
