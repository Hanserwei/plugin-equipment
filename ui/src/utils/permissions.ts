import { utils } from "@halo-dev/ui-shared";

export const viewPermission = "plugin:han-equipment:view";
export const managePermission = "plugin:han-equipment:manage";

export function canManageEquipment() {
  return utils.permission.has([managePermission]);
}
