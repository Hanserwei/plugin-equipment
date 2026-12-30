<script lang="ts" setup>
import { readAnnotations, type AnnotationsForm } from "@/utils/annotations";
import { messages as t } from "@/locales";
import type { EquipmentGroup } from "@/types";
import { equipmentGroup, newGroup, saveGroup } from "@/api/equipment";
import { canManageEquipment } from "@/utils/permissions";
import { Toast, VButton, VModal, VSpace } from "@halo-dev/components";
import { cloneDeep } from "lodash-es";
import "./forms.css";
import { computed, ref, useTemplateRef } from "vue";

const props = defineProps<{ group?: EquipmentGroup }>();
const emit = defineEmits<{ close: []; saved: [] }>();
const canManage = computed(canManageEquipment);
const formState = ref<EquipmentGroup>(props.group ? cloneDeep(props.group) : newGroup());
const isSubmitting = ref(false);
const modal = useTemplateRef<InstanceType<typeof VModal> | null>("modal");

const isUpdateMode = computed(() => {
  return !!formState.value.metadata.name;
});
const modalTitle = computed(() => {
  return isUpdateMode.value ? t.value.group.edit : t.value.group.create;
});
const annotationsGroupFormRef = useTemplateRef<AnnotationsForm>("annotationsGroupFormRef");

const handleCreateOrUpdateGroup = async () => {
  if (!canManage.value || isSubmitting.value || formState.value.metadata.deletionTimestamp) return;
  if (!formState.value.spec.displayName?.trim()) {
    Toast.error(t.value.editor.invalidName);
    return;
  }
  isSubmitting.value = true;
  try {
    const annotations = await readAnnotations(annotationsGroupFormRef.value);
    if (!annotations || !canManageEquipment()) return;
    formState.value.metadata.annotations = annotations;
    formState.value.spec.displayName = formState.value.spec.displayName.trim();
    await saveGroup(formState.value);
    emit("saved");
    modal.value?.close();
  } catch {
    Toast.error(t.value.saveFailed);
  } finally {
    isSubmitting.value = false;
  }
};
</script>
<template>
  <VModal v-if="canManage" ref="modal" :width="600" :title="modalTitle" @close="emit('close')">
    <FormKit
      id="equipment-group-form"
      v-model="formState.spec"
      name="equipment-group-form"
      type="form"
      :actions="false"
      @submit="handleCreateOrUpdateGroup"
    >
      <div class=":uno: md:grid md:grid-cols-4 md:gap-6">
        <div class=":uno: md:col-span-1">
          <div class=":uno: sticky top-0">
            <span class=":uno: text-base text-foreground font-medium">
              {{ t.editor.general }}
            </span>
          </div>
        </div>
        <div class=":uno: mt-5 md:col-span-3 md:mt-0 divide-y divide-border">
          <FormKit
            name="displayName"
            :label="t.group.name"
            type="text"
            validation="required"
          ></FormKit>
          <FormKit name="description" :label="t.group.description" type="textarea"></FormKit>
        </div>
      </div>
    </FormKit>
    <div class=":uno: py-5">
      <div class=":uno: border-t border-border"></div>
    </div>
    <div class=":uno: md:grid md:grid-cols-4 md:gap-6">
      <div class=":uno: md:col-span-1">
        <div class=":uno: sticky top-0">
          <span class=":uno: text-base text-foreground font-medium"> {{ t.editor.metadata }} </span>
        </div>
      </div>
      <div class=":uno: mt-5 md:col-span-3 md:mt-0 divide-y divide-border">
        <AnnotationsForm
          :key="formState.metadata.name"
          ref="annotationsGroupFormRef"
          :value="formState.metadata.annotations"
          kind="EquipmentGroup"
          :group="equipmentGroup"
        />
      </div>
    </div>
    <template #footer>
      <VSpace>
        <VButton
          :loading="isSubmitting"
          color="primary"
          @click="$formkit.submit('equipment-group-form')"
        >
          {{ t.save }}
        </VButton>
        <VButton @click="emit('close')">{{ t.cancel }}</VButton>
      </VSpace>
    </template>
  </VModal>
</template>
