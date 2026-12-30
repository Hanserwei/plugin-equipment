<script lang="ts" setup>
import { listAllEquipment, newEquipment, saveEquipment, writeBatch } from "@/api/equipment";
import { useInvalidateEquipment } from "@/api/queries";
import { messages as t } from "@/locales";
import type { EquipmentGroup, EquipmentSpec } from "@/types";
import { attachmentSpec, parseEquipmentList } from "@/utils/equipment";
import { canManageEquipment } from "@/utils/permissions";
import {
  Dialog,
  IconAddCircle,
  IconMore,
  Toast,
  VButton,
  VDropdown,
  VDropdownItem,
  VSpace,
} from "@halo-dev/components";
import type { AttachmentLike } from "@halo-dev/ui-shared";
import { computed, ref, useTemplateRef, watch } from "vue";

const props = defineProps<{ group: EquipmentGroup }>();
const emit = defineEmits<{ create: [] }>();
const busy = defineModel<boolean>("busy", { required: true });
const invalidate = useInvalidateEquipment();
const groupName = computed(() => props.group.metadata.name);
const attachmentsOpen = ref(false);
const input = useTemplateRef<HTMLInputElement>("input");
watch(groupName, () => {
  attachmentsOpen.value = false;
});

async function createAll(specs: EquipmentSpec[]) {
  if (
    busy.value ||
    !canManageEquipment() ||
    props.group.metadata.deletionTimestamp ||
    !specs.length ||
    specs.some((spec) => spec.groupName !== groupName.value)
  )
    return;
  busy.value = true;
  try {
    const failed = await writeBatch(specs, (spec) => saveEquipment(newEquipment(spec)));
    if (failed) Toast.error(t.value.list.batchFailed(failed, specs.length));
    else Toast.success(t.value.list.added(specs.length));
  } finally {
    await invalidate();
    busy.value = false;
  }
}

function onAttachmentsSelect(attachments: AttachmentLike[]) {
  try {
    const specs = attachments.map((item) => attachmentSpec(item, groupName.value));
    return createAll(specs);
  } catch {
    Toast.error(t.value.list.imagesOnly);
  }
}

async function importFile(event: Event) {
  const field = event.target as HTMLInputElement;
  const file = field.files?.[0];
  field.value = "";
  if (!file || busy.value || !canManageEquipment()) return;
  const group = props.group;
  try {
    const specs = parseEquipmentList(await file.text(), group.metadata.name);
    if (group.metadata.name !== groupName.value) return;
    Dialog.warning({
      title: t.value.list.importConfirm(specs.length, group.spec.displayName),
      description: t.value.list.importHint,
      onConfirm: () => createAll(specs),
    });
  } catch (error) {
    Toast.error(error instanceof Error ? error.message : t.value.list.invalidJson);
  }
}

async function exportGroup() {
  if (busy.value || !canManageEquipment()) return;
  const group = groupName.value;
  busy.value = true;
  try {
    const items = await listAllEquipment(group);
    const specs = items.filter((item) => !item.metadata.deletionTimestamp).map((item) => item.spec);
    const json = new Blob([JSON.stringify(specs, null, 2)], { type: "application/json" });
    const link = document.createElement("a");
    link.href = URL.createObjectURL(json);
    link.download = `equipment-${group}.json`;
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href), 0);
  } catch {
    Toast.error(t.value.list.exportFailed);
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <VSpace>
    <VButton color="primary" size="sm" :disabled="busy" @click="emit('create')">
      <template #icon><IconAddCircle /></template>
      {{ t.list.create }}
    </VButton>
    <VDropdown>
      <VButton size="sm" :label="t.list.more" :disabled="busy">
        <template #icon><IconMore /></template>
      </VButton>
      <template #popper>
        <VDropdownItem @click="attachmentsOpen = true">{{ t.list.photos }}</VDropdownItem>
        <VDropdownItem @click="input?.click()">{{ t.list.import }}</VDropdownItem>
        <VDropdownItem @click="exportGroup">{{ t.list.export }}</VDropdownItem>
      </template>
    </VDropdown>
    <input
      ref="input"
      type="file"
      hidden
      accept=".json,application/json"
      :aria-label="t.list.import"
      @change="importFile"
    />
  </VSpace>
  <AttachmentSelectorModal
    v-if="attachmentsOpen"
    :accepts="['image/*']"
    @select="onAttachmentsSelect"
    @close="attachmentsOpen = false"
  />
</template>
