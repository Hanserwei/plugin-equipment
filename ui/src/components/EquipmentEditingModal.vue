<script lang="ts" setup>
import { readAnnotations, type AnnotationsForm } from "@/utils/annotations";
import { messages as t } from "@/locales";
import type { Equipment, EquipmentAttribute } from "@/types";
import {
  deviceTypeOptions,
  missingPresetAttributes,
  prepareAttributes,
  statusOptions,
} from "@/utils/equipment";
import { axiosInstance } from "@halo-dev/api-client";
import { Toast, VSpace, VButton, VModal } from "@halo-dev/components";
import { cloneDeep } from "lodash-es";
import { computed, ref, useTemplateRef, watch } from "vue";

const props = withDefaults(defineProps<{ equipment?: Equipment; group?: string }>(), {
  equipment: undefined,
  group: undefined,
});
const emit = defineEmits<{
  (event: "close"): void;
  (event: "saved", equipment: Equipment): void;
}>();

const initialFormState: Equipment = {
  metadata: { name: "", generateName: "equipment-" },
  spec: {
    displayName: "",
    cover: "",
    deviceType: "desktop",
    status: "in-use",
    featured: false,
    groupName: props.group || "",
  },
  kind: "Equipment",
  apiVersion: "equipment.hanserwei.github.io/v1alpha1",
};

type AttributeRow = EquipmentAttribute & { id: number };
let rowId = 0;
const attributes = ref<AttributeRow[]>([]);
const attributeError = ref("");
const formState = ref<Equipment>(cloneDeep(initialFormState));
const isSubmitting = ref(false);
const modal = useTemplateRef<InstanceType<typeof VModal> | null>("modal");
const annotationsFormRef = useTemplateRef<AnnotationsForm>("annotationsFormRef");
const isUpdateMode = computed(() => !!formState.value.metadata.name);
const modalTitle = computed(() => (isUpdateMode.value ? t.editor.edit : t.editor.create));

watch(
  () => props.equipment,
  (equipment) => {
    formState.value = cloneDeep(equipment || initialFormState);
    attributes.value = (equipment?.spec.attributes || []).map((attribute) => ({
      ...attribute,
      id: rowId++,
    }));
    attributeError.value = "";
  },
  { immediate: true },
);

function addAttribute() {
  attributes.value.push({ id: rowId++, label: "", value: "" });
}

function applyPreset() {
  const fields = missingPresetAttributes(
    formState.value.spec.deviceType || "other",
    attributes.value,
  );
  attributes.value.push(...fields.map((field) => ({ ...field, id: rowId++ })));
  if (!fields.length) Toast.info(t.editor.presetExists);
}

function moveAttribute(index: number, direction: number) {
  const destination = index + direction;
  if (destination < 0 || destination >= attributes.value.length) return;
  const [row] = attributes.value.splice(index, 1);
  attributes.value.splice(destination, 0, row);
}

async function handleSaveEquipment() {
  if (isSubmitting.value) return;
  attributeError.value = "";
  let preparedAttributes: EquipmentAttribute[];
  try {
    preparedAttributes = prepareAttributes(attributes.value);
  } catch (error) {
    attributeError.value = (error as Error).message;
    return;
  }
  const equipment = cloneDeep(formState.value);
  equipment.spec.attributes = preparedAttributes;
  if (!isUpdateMode.value && props.group) equipment.spec.groupName = props.group;

  isSubmitting.value = true;
  try {
    const annotations = await readAnnotations(annotationsFormRef.value);
    if (!annotations || equipment.metadata.name !== formState.value.metadata.name) return;
    equipment.metadata.annotations = annotations;
    const { data } = equipment.metadata.name
      ? await axiosInstance.put<Equipment>(
          `/apis/equipment.hanserwei.github.io/v1alpha1/equipments/${equipment.metadata.name}`,
          equipment,
        )
      : await axiosInstance.post<Equipment>(
          "/apis/equipment.hanserwei.github.io/v1alpha1/equipments",
          equipment,
        );
    emit("saved", data);
    modal.value?.close();
  } catch (error) {
    console.error(error);
    Toast.error(t.saveFailed);
  } finally {
    isSubmitting.value = false;
  }
}
</script>

<template>
  <VModal ref="modal" :title="modalTitle" :width="880" @close="emit('close')">
    <template #actions><slot name="append-actions" /></template>
    <FormKit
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
            validation="required"
          />
          <FormKit name="status" :label="t.editor.status" type="select" :options="statusOptions" />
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
          <VButton size="sm" @click="applyPreset">{{ t.editor.preset }}</VButton>
          <VButton size="sm" @click="addAttribute">{{ t.editor.custom }}</VButton>
        </div>
        <p v-if="!attributes.length" class="equipment-editor-empty">
          {{ t.editor.noAttributes }}
        </p>
        <div
          v-for="(attribute, index) in attributes"
          :key="attribute.id"
          class="equipment-attribute-row"
        >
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
        <p v-if="attributeError" class="equipment-editor-error" role="alert">
          {{ attributeError }}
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
        group="equipment.hanserwei.github.io"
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
  gap: 0 20px;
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
  grid-template-columns: minmax(100px, 1fr) minmax(0, 2.4fr) auto;
  align-items: start;
  gap: 10px;
  margin-bottom: 10px;
}
.equipment-attribute-row label {
  min-width: 0;
}
.equipment-attribute-row input,
.equipment-attribute-row textarea {
  box-sizing: border-box;
  width: 100%;
  border: 1px solid var(--ui-color-border-strong);
  border-radius: 6px;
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
  padding: 4px 6px;
  background: var(--ui-color-surface-muted);
  color: var(--ui-color-foreground-secondary);
  cursor: pointer;
  font-size: 12px;
}
.equipment-attribute-actions button:disabled {
  opacity: 0.35;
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
    grid-template-columns: minmax(0, 1fr) minmax(0, 2fr);
  }
  .equipment-attribute-actions {
    grid-column: 1 / -1;
    justify-content: flex-end;
    padding-top: 0;
  }
}
</style>
