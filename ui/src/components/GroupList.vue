<script lang="ts" setup>
import { messages as t } from "@/locales";
import type { EquipmentGroup, EquipmentGroupList } from "@/types";
import { axiosInstance } from "@halo-dev/api-client";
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
import { useQuery } from "@tanstack/vue-query";
import { useRouteQuery } from "@vueuse/router";
import { computed, ref, watch } from "vue";
import { VueDraggable } from "vue-draggable-plus";
import GroupEditingModal from "./GroupEditingModal.vue";

const props = defineProps<{ canManage: boolean }>();
const emit = defineEmits<{ select: [group?: string] }>();
const groups = defineModel<EquipmentGroup[]>("groups", { required: true });
const selectedGroup = useRouteQuery<string>("equipment-group");
const editing = ref(false);
const current = ref<EquipmentGroup>();
const saving = ref(false);

const { data, refetch, isLoading } = useQuery({
  queryKey: ["plugin:han-equipment:groups"],
  queryFn: async () => {
    const response = await axiosInstance.get<EquipmentGroupList>(
      "/apis/console.api.equipment.hanserwei.github.io/v1alpha1/equipmentgroups",
      { params: { sort: "spec.priority,asc" } },
    );
    return response.data;
  },
  refetchInterval: (result) =>
    result?.items.some((item) => item.metadata.deletionTimestamp) ? 1000 : false,
  refetchOnWindowFocus: false,
});

function select(name: string) {
  selectedGroup.value = name;
  emit("select", name);
}

watch(
  data,
  (result) => {
    if (!result) return;
    groups.value = [...result.items];
    const selected = result.items.find((group) => group.metadata.name === selectedGroup.value);
    select((selected ?? result.items[0])?.metadata.name ?? "");
  },
  { immediate: true },
);

const canReorder = computed(
  () =>
    props.canManage &&
    !saving.value &&
    data.value?.total === groups.value.length &&
    !groups.value.some((group) => group.metadata.deletionTimestamp),
);

async function reorder() {
  if (!canReorder.value) return;
  saving.value = true;
  try {
    await Promise.all(
      groups.value.map((group, priority) =>
        axiosInstance.put(
          `/apis/equipment.hanserwei.github.io/v1alpha1/equipmentgroups/${group.metadata.name}`,
          { ...group, spec: { ...group.spec, priority } },
        ),
      ),
    );
  } catch {
    Toast.error(t.saveFailed);
  } finally {
    const result = await refetch();
    if (result.data) groups.value = [...result.data.items];
    saving.value = false;
  }
}

function remove(group: EquipmentGroup) {
  if (!props.canManage || group.metadata.deletionTimestamp) return;
  Dialog.warning({
    title: t.group.confirm,
    description: t.group.warning,
    confirmType: "danger",
    onConfirm: async () => {
      await axiosInstance.delete(
        `/apis/console.api.equipment.hanserwei.github.io/v1alpha1/equipmentgroups/${group.metadata.name}`,
      );
      await refetch();
    },
  });
}

function edit(group?: EquipmentGroup) {
  if (!props.canManage || group?.metadata.deletionTimestamp) return;
  current.value = group;
  editing.value = true;
}

defineExpose({ refetch });
</script>

<template>
  <GroupEditingModal
    v-if="canManage && editing"
    :group="current"
    @close="
      editing = false;
      refetch();
    "
  />
  <VCard flush :title="t.group.title">
    <VLoading v-if="isLoading" />
    <VEmpty v-else-if="!groups.length" :message="t.group.refresh" :title="t.group.empty">
      <template #actions>
        <VButton size="sm" @click="refetch()">{{ t.refresh }}</VButton>
      </template>
    </VEmpty>
    <div v-else class=":uno: w-full overflow-x-auto">
      <table class=":uno: w-full border-spacing-0">
        <VueDraggable
          v-model="groups"
          :disabled="!canReorder"
          class=":uno: divide-y divide-border"
          handle=".equipment-group-handle"
          tag="tbody"
          @update="reorder"
        >
          <VEntity
            v-for="group in groups"
            :key="group.metadata.name"
            :is-selected="selectedGroup === group.metadata.name"
            class="group"
            @click="select(group.metadata.name)"
          >
            <template v-if="canReorder" #prepend>
              <div
                class=":uno: equipment-group-handle absolute inset-y-0 left-0 hidden w-3.5 cursor-move items-center bg-surface-muted transition-all group-hover:flex hover:bg-surface-hover"
              >
                <IconList class=":uno: size-3.5" />
              </div>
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
              <VDropdownItem @click="edit(group)">{{ t.edit }}</VDropdownItem>
              <VDropdownItem type="danger" @click="remove(group)">{{ t.remove }}</VDropdownItem>
            </template>
          </VEntity>
        </VueDraggable>
      </table>
    </div>
    <template v-if="canManage && !isLoading" #footer>
      <VButton block color="primary" @click="edit()">{{ t.group.create }}</VButton>
    </template>
  </VCard>
</template>
