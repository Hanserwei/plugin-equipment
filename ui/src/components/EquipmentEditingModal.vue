<script lang="ts" setup>
import { readAnnotations, type AnnotationsForm } from "@/utils/annotations";
import { messages as t } from "@/locales";
import type { Equipment, EquipmentAttribute } from "@/types";
import {
  deviceTypeOptions,
  missingPresetAttributes,
  prepareAttributes,
  statusOptions,
  validLink,
} from "@/utils/equipment";
import { equipmentGroup, newEquipment, saveEquipment } from "@/api/equipment";
import { canManageEquipment } from "@/utils/permissions";
import { VueDraggable } from "vue-draggable-plus";
import { IconList, Toast, VSpace, VButton, VModal } from "@halo-dev/components";
import { cloneDeep } from "lodash-es";
import "./forms.css";
import { computed, ref, useTemplateRef, watch } from "vue";

const props = withDefaults(defineProps<{ equipment?: Equipment; group?: string }>(), {
  equipment: undefined,
  group: undefined,
});
const emit = defineEmits<{
  (event: "close"): void;
  (event: "saved", equipment: Equipment): void;
}>();

const canManage = computed(
  () => canManageEquipment() && !props.equipment?.metadata.deletionTimestamp,
);

function initialForm() {
  return props.equipment
    ? cloneDeep(props.equipment)
    : newEquipment({
        displayName: "",
        deviceType: "desktop",
        status: "in-use",
        featured: false,
        groupName: props.group ?? "",
      });
}

type AttributeRow = EquipmentAttribute & { id: number };
let rowId = 0;
function attributeRows() {
  return (props.equipment?.spec.attributes ?? []).map((row) => ({ ...row, id: rowId++ }));
}
const attributes = ref<AttributeRow[]>(attributeRows());
const formError = ref("");
const errorMessage = useTemplateRef<HTMLParagraphElement>("errorMessage");
watch(
  formError,
  (message) => {
    if (message) errorMessage.value?.focus();
  },
  { flush: "post" },
);
const formState = ref<Equipment>(initialForm());
const isSubmitting = ref(false);
const modal = useTemplateRef<InstanceType<typeof VModal> | null>("modal");
const annotationsFormRef = useTemplateRef<AnnotationsForm>("annotationsFormRef");
const isUpdateMode = computed(() => !!formState.value.metadata.name);
const modalTitle = computed(() =>
  isUpdateMode.value ? t.value.editor.edit : t.value.editor.create,
);

watch([() => props.equipment, () => props.group], () => {
  formState.value = initialForm();
  attributes.value = attributeRows();
  formError.value = "";
});

function addAttribute() {
  attributes.value.push({ id: rowId++, label: "", value: "" });
}

function applyPreset() {
  const fields = missingPresetAttributes(
    formState.value.spec.deviceType || "other",
    attributes.value,
  );
  attributes.value.push(...fields.map((field) => ({ ...field, id: rowId++ })));
  if (!fields.length) Toast.info(t.value.editor.presetExists);
}

function moveAttribute(index: number, direction: number) {
  const destination = index + direction;
  if (destination < 0 || destination >= attributes.value.length) return;
  const [row] = attributes.value.splice(index, 1);
  attributes.value.splice(destination, 0, row);
}

async function handleSaveEquipment() {
  if (!canManage.value || isSubmitting.value) return;
  formError.value = "";
  const equipment = cloneDeep(formState.value);
  const { spec } = equipment;
  if (!spec.displayName?.trim()) {
    formError.value = t.value.editor.invalidName;
    return;
  }
  spec.displayName = spec.displayName.trim();
  if (!spec.groupName || /\s/.test(spec.groupName)) {
    formError.value = t.value.editor.invalidGroup;
    return;
  }
  if (!validLink(spec.cover) || !validLink(spec.url)) {
    formError.value = t.value.editor.invalidLink;
    return;
  }
  if (!spec.deviceType) delete spec.deviceType;
  if (!spec.status) delete spec.status;
  try {
    const rows = prepareAttributes(attributes.value);
    if (rows.length || props.equipment?.spec.attributes) spec.attributes = rows;
  } catch (error) {
    formError.value = (error as Error).message;
    return;
  }
  isSubmitting.value = true;
  try {
    const annotations = await readAnnotations(annotationsFormRef.value);
    if (
      !annotations ||
      !canManageEquipment() ||
      equipment.metadata.name !== formState.value.metadata.name ||
      equipment.spec.groupName !== formState.value.spec.groupName
    )
      return;
    equipment.metadata.annotations = annotations;
    const saved = await saveEquipment(equipment);
    emit("saved", saved);
    modal.value?.close();
  } catch {
    Toast.error(t.value.saveFailed);
  } finally {
    isSubmitting.value = false;
  }
}
</script>

<template>
  <VModal v-if="canManage" ref="modal" :title="modalTitle" :width="880" @close="emit('close')">
    <template #actions><slot v-if="!isSubmitting" name="append-actions" /></template>
    <FormKit
      :key="formState.metadata.name"
      id="equipment-form"
      v-model="formState.spec"
      name="equipment-form"
      :actions="false"
      :config="{ validationVisibility: 'submit' }"
      type="form"
      @submit="handleSaveEquipment"
    >
      <section class="equipment-editor-section">
        <div class="equipment-editor-heading">
          <h3>{{ t.editor.info }}</h3>
          <p>{{ t.editor.intro }}</p>
        </div>
        <div class="equipment-editor-grid">
          <FormKit
            name="displayName"
            :label="t.editor.name"
            type="text"
            validation="required"
            :placeholder="t.editor.nameHint"
          />
          <FormKit
            name="deviceType"
            :label="t.editor.category"
            type="select"
            :options="deviceTypeOptions"
            :placeholder="t.editor.unspecified"
          />
          <FormKit
            name="status"
            :label="t.editor.status"
            type="select"
            :placeholder="t.editor.unspecified"
            :options="statusOptions"
          />
          <FormKit
            name="specification"
            :label="t.editor.specification"
            type="text"
            :placeholder="t.editor.summaryHint"
          />
        </div>
        <FormKit
          name="description"
          :label="t.editor.description"
          type="textarea"
          :placeholder="t.editor.usageHint"
        />
        <FormKit
          name="cover"
          :label="t.editor.cover"
          type="attachment"
          :accepts="['image/*']"
          :help="t.editor.coverHint"
        />
        <FormKit name="url" :label="t.editor.url" type="text" :placeholder="t.editor.linkHint" />
        <FormKit
          name="featured"
          :label="t.editor.featured"
          type="checkbox"
          :help="t.editor.featuredHint"
        />
      </section>

      <section class="equipment-editor-section">
        <div class="equipment-editor-heading">
          <h3>
            {{ t.editor.attributes }} <span>{{ attributes.length }}</span>
          </h3>
          <p>{{ t.editor.attributesHint }}</p>
        </div>
        <div class="equipment-editor-actions">
          <VButton
            v-if="formState.spec.deviceType && formState.spec.deviceType !== 'other'"
            size="sm"
            @click="applyPreset"
            >{{ t.editor.preset }}</VButton
          >
          <VButton size="sm" @click="addAttribute">{{ t.editor.custom }}</VButton>
        </div>
        <p v-if="!attributes.length" class="equipment-editor-empty">
          {{ t.editor.noAttributes }}
        </p>
        <VueDraggable
          v-model="attributes"
          handle=".equipment-attribute-handle"
          :disabled="isSubmitting || attributes.length < 2"
          :animation="150"
        >
          <div
            v-for="(attribute, index) in attributes"
            :key="attribute.id"
            class="equipment-attribute-row"
          >
            <span class="equipment-attribute-handle" :title="t.reorder">
              <IconList />
            </span>
            <label>
              <span class="equipment-editor-sr-only">{{ t.editor.label(index + 1) }}</span>
              <input v-model="attribute.label" type="text" :placeholder="t.editor.labelHint" />
            </label>
            <label>
              <span class="equipment-editor-sr-only">{{ t.editor.value(index + 1) }}</span>
              <textarea v-model="attribute.value" rows="2" :placeholder="t.editor.valueHint" />
            </label>
            <div class="equipment-attribute-actions">
              <button
                type="button"
                :disabled="index === 0"
                :aria-label="t.editor.action(t.editor.up, index + 1)"
                :title="t.editor.up"
                @click="moveAttribute(index, -1)"
              >
                ↑
              </button>
              <button
                type="button"
                :disabled="index === attributes.length - 1"
                :aria-label="t.editor.action(t.editor.down, index + 1)"
                :title="t.editor.down"
                @click="moveAttribute(index, 1)"
              >
                ↓
              </button>
              <button
                type="button"
                :aria-label="t.editor.action(t.remove, index + 1)"
                :title="t.remove"
                @click="attributes.splice(index, 1)"
              >
                {{ t.remove }}
              </button>
            </div>
          </div>
        </VueDraggable>
        <p
          v-if="formError"
          ref="errorMessage"
          tabindex="-1"
          class="equipment-editor-error"
          role="alert"
        >
          {{ formError }}
        </p>
      </section>
    </FormKit>

    <details class="equipment-editor-metadata">
      <summary>{{ t.editor.metadata }}</summary>
      <AnnotationsForm
        :key="formState.metadata.name"
        ref="annotationsFormRef"
        :value="formState.metadata.annotations"
        kind="Equipment"
        :group="equipmentGroup"
      />
    </details>
    <template #footer>
      <VSpace>
        <VButton
          :loading="isSubmitting"
          color="primary"
          @click="$formkit.submit('equipment-form')"
          >{{ t.save }}</VButton
        >
        <VButton @click="modal?.close()">{{ t.cancel }}</VButton>
      </VSpace>
    </template>
  </VModal>
</template>

<style scoped>
.equipment-editor-section:first-child {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 16px;
}
.equipment-editor-section:first-child .equipment-editor-heading {
  margin: 0;
}
.equipment-editor-section + .equipment-editor-section {
  margin-top: 24px;
  padding-top: 24px;
  border-top: 1px solid var(--ui-color-border);
}
.equipment-editor-heading {
  margin-bottom: 18px;
}
.equipment-editor-heading h3 {
  margin: 0;
  color: var(--ui-color-foreground);
  font-size: 15px;
  font-weight: 600;
}
.equipment-editor-heading h3 span {
  margin-left: 6px;
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
}
.equipment-editor-heading p,
.equipment-editor-empty {
  margin: 6px 0 0;
  color: var(--ui-color-foreground-muted);
  font-size: 13px;
  line-height: 1.7;
}
.equipment-editor-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px 20px;
}
.equipment-editor-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}
.equipment-editor-empty {
  border: 1px dashed var(--ui-color-border-strong);
  border-radius: 8px;
  padding: 24px;
  text-align: center;
}
.equipment-attribute-row {
  display: grid;
  grid-template-columns: auto minmax(100px, 1fr) minmax(0, 2.4fr) auto;
  align-items: start;
  gap: 10px;
  margin-bottom: 10px;
}
.equipment-attribute-handle {
  display: inline-flex;
  color: var(--ui-color-foreground-muted);
  cursor: grab;
  touch-action: none;
  padding: 10px 0;
}
.equipment-attribute-row label {
  min-width: 0;
}
.equipment-attribute-row input,
.equipment-attribute-row textarea {
  box-sizing: border-box;
  width: 100%;
  border: 1px solid var(--ui-color-input);
  border-radius: var(--ui-radius);
  padding: 8px 10px;
  font: inherit;
  font-size: 13px;
  line-height: 1.5;
  background: var(--ui-color-surface);
  color: var(--ui-color-foreground);
}
.equipment-attribute-row textarea {
  resize: vertical;
  min-height: 38px;
}
.equipment-attribute-row input:focus,
.equipment-attribute-row textarea:focus {
  outline: 2px solid var(--ui-color-ring);
  outline-offset: 1px;
}
.equipment-attribute-actions {
  display: flex;
  gap: 4px;
  padding-top: 5px;
}
.equipment-attribute-actions button {
  border: 0;
  border-radius: 4px;
  padding: 5px 8px;
  background: var(--ui-color-surface-muted);
  color: var(--ui-color-foreground-secondary);
  cursor: pointer;
  font-size: 12px;
}
.equipment-attribute-actions button:hover:enabled {
  background: var(--ui-color-surface-hover);
  color: var(--ui-color-foreground);
}
.equipment-attribute-actions button:disabled {
  opacity: var(--ui-opacity-disabled);
  cursor: default;
}
.equipment-attribute-actions button:focus-visible {
  outline: 2px solid var(--ui-color-ring);
  outline-offset: 2px;
}
.equipment-editor-error {
  color: var(--ui-color-danger);
  font-size: 13px;
}
.equipment-editor-metadata {
  margin-top: 24px;
  border-top: 1px solid var(--ui-color-border);
  padding-top: 16px;
}
.equipment-editor-metadata summary {
  margin-bottom: 16px;
  cursor: pointer;
  color: var(--ui-color-foreground-muted);
  font-size: 13px;
}
.equipment-editor-sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
  white-space: nowrap;
}
@media (max-width: 640px) {
  .equipment-editor-grid {
    grid-template-columns: minmax(0, 1fr);
  }
  .equipment-attribute-row {
    grid-template-columns: auto minmax(0, 1fr) minmax(0, 2fr);
  }
  .equipment-attribute-actions {
    grid-column: 1 / -1;
    justify-content: flex-end;
    padding-top: 0;
  }
}
</style>
