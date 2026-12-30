import { useQuery, useQueryClient } from "@tanstack/vue-query";
import { computed, type ComputedRef } from "vue";
import { listEquipment, listGroups, type EquipmentQuery } from "./equipment";

const root = ["plugin:han-equipment"] as const;
const keys = {
  all: root,
  groups: [...root, "groups"],
  items: [...root, "items"],
} as const;

export function useInvalidateEquipment() {
  const client = useQueryClient();
  return (scope: keyof typeof keys = "all") => client.invalidateQueries({ queryKey: keys[scope] });
}

function pollDeleting(items?: { metadata: { deletionTimestamp?: string | null } }[]) {
  return items?.some((item) => item.metadata.deletionTimestamp) ? 1000 : false;
}

export function useGroups() {
  return useQuery({
    queryKey: keys.groups,
    queryFn: ({ signal }) => listGroups(signal),
    refetchInterval: (rows) => pollDeleting(rows),
    refetchOnWindowFocus: false,
  });
}

export function useEquipmentPage(params: ComputedRef<EquipmentQuery>) {
  return useQuery({
    queryKey: computed(() => [...keys.items, params.value] as const),
    enabled: computed(() => !!params.value.group),
    queryFn: ({ queryKey, signal }) => listEquipment(queryKey[2], signal),
    refetchInterval: (result) => pollDeleting(result?.items),
    refetchOnWindowFocus: false,
  });
}
