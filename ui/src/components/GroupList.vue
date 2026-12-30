<script lang="ts" setup>
import { deleteGroup, reorderGroups } from "@/api/equipment";
import { useInvalidateEquipment } from "@/api/queries";
import { messages as t } from "@/locales";
import type { EquipmentGroup } from "@/types";
import { canManageEquipment } from "@/utils/permissions";
import {
  Dialog,
  IconList,
  Toast,
  VButton,
  VCard,
  VDropdownItem,
  VEmpty,
  VEntity,
  VEntityField,
  VLoading,
  VStatusDot,
} from "@halo-dev/components";
import { computed, ref } from "vue";
import { VueDraggable } from "vue-draggable-plus";
import GroupEditingModal from "./GroupEditingModal.vue";

const props = defineProps<{
  groups: EquipmentGroup[];
  selected?: string;
  loading?: boolean;
  failed?: boolean;
}>();
const emit = defineEmits<{ select: [group: string] }>();
const invalidate = useInvalidateEquipment();
const canManage = computed(canManageEquipment);
const editing = ref(false);
const current = ref<EquipmentGroup>();
const saving = ref(false);
const pendingOrder = ref<EquipmentGroup[]>();
const rows = computed(() => pendingOrder.value ?? props.groups);
const canReorder = computed(
  () =>
    canManage.value &&
    !saving.value &&
    !props.failed &&
    rows.value.length > 1 &&
    !rows.value.some((group) => group.metadata.deletionTimestamp),
);

async function reorder(ordered: EquipmentGroup[]) {
  if (!canReorder.value || !canManageEquipment()) return;
  saving.value = true;
  pendingOrder.value = ordered;
  try {
    await reorderGroups(ordered);
  } catch {
    Toast.error(t.value.reorderFailed);
  } finally {
    await invalidate("groups");
    pendingOrder.value = undefined;
    saving.value = false;
  }
}

function remove(group: EquipmentGroup) {
  if (!canManage.value || saving.value || group.metadata.deletionTimestamp) return;
  Dialog.warning({
    title: t.value.group.confirm,
    description: t.value.group.warning,
    confirmType: "danger",
    onConfirm: async () => {
      if (!canManageEquipment() || saving.value || group.metadata.deletionTimestamp) return;
      saving.value = true;
      try {
        await deleteGroup(group.metadata.name);
      } catch {
        Toast.error(t.value.saveFailed);
      } finally {
        await invalidate("groups");
        saving.value = false;
      }
    },
  });
}

function edit(group?: EquipmentGroup) {
  if (!canManage.value || saving.value || group?.metadata.deletionTimestamp) return;
  current.value = group;
  editing.value = true;
}
</script>

<template>
  <GroupEditingModal
    v-if="canManage && editing"
    :group="current"
    @saved="invalidate('groups')"
    @close="editing = false"
  />
  <VCard flush :title="t.group.title">
    <VLoading v-if="loading" />
    <VEmpty v-else-if="failed || !groups.length" :title="failed ? t.queryFailed : t.group.empty">
      <template #actions>
        <VButton size="sm" @click="invalidate('groups')">{{ t.refresh }}</VButton>
      </template>
    </VEmpty>
    <div v-else class=":uno: w-full overflow-x-auto">
      <table class=":uno: w-full border-spacing-0" :aria-label="t.group.title">
        <VueDraggable
          :model-value="rows"
          :disabled="!canReorder"
          class=":uno: divide-y divide-border"
          handle=".equipment-group-handle"
          tag="tbody"
          :animation="150"
          @update:model-value="reorder"
        >
          <VEntity
            v-for="group in rows"
            :key="group.metadata.name"
            :is-selected="selected === group.metadata.name"
            class=":uno: cursor-pointer"
            tabindex="0"
            @click="emit('select', group.metadata.name)"
            @keydown.enter.self="emit('select', group.metadata.name)"
          >
            <template v-if="canReorder" #checkbox>
              <span class="equipment-group-handle" :title="t.reorder" @click.stop>
                <IconList />
              </span>
            </template>
            <template #start>
              <VEntityField
                :title="group.spec.displayName"
                :description="t.group.count(group.status?.equipmentCount ?? 0)"
              />
            </template>
            <template v-if="group.metadata.deletionTimestamp" #end>
              <VStatusDot :label="t.deleting" color="warning" animate />
            </template>
            <template v-if="canManage && !group.metadata.deletionTimestamp" #dropdownItems>
              <VDropdownItem :disabled="saving" @click="edit(group)">{{ t.edit }}</VDropdownItem>
              <VDropdownItem :disabled="saving" type="danger" @click="remove(group)">{{
                t.remove
              }}</VDropdownItem>
            </template>
          </VEntity>
        </VueDraggable>
      </table>
    </div>
    <template v-if="canManage && !loading" #footer>
      <VButton block :disabled="saving" @click="edit()">{{ t.group.create }}</VButton>
    </template>
  </VCard>
</template>

<style scoped>
.equipment-group-handle {
  display: inline-flex;
  color: var(--ui-color-foreground-muted);
  cursor: grab;
  touch-action: none;
}
</style>
