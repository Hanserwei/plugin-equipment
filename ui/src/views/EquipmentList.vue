<script lang="ts" setup>
import {
  deleteEquipment,
  moveEquipment,
  reorderEquipment,
  writeBatch,
  type EquipmentQuery,
} from "@/api/equipment";
import { useEquipmentPage, useGroups, useInvalidateEquipment } from "@/api/queries";
import EquipmentActions from "@/components/EquipmentActions.vue";
import EquipmentEditingModal from "@/components/EquipmentEditingModal.vue";
import EquipmentTypeIcon from "@/components/EquipmentTypeIcon.vue";
import GroupList from "@/components/GroupList.vue";
import LazyImage from "@/components/LazyImage.vue";
import { messages as t } from "@/locales";
import type { DeviceType, Equipment, EquipmentGroup, EquipmentStatus } from "@/types";
import { deviceTypeLabel, deviceTypeOptions, statusOptions } from "@/utils/equipment";
import { canManageEquipment } from "@/utils/permissions";
import {
  Dialog,
  IconArrowLeft,
  IconArrowRight,
  IconComputer,
  IconList,
  Toast,
  VButton,
  VCard,
  VDropdown,
  VDropdownItem,
  VEmpty,
  VFilterBar,
  VFilterDropdown,
  VLoading,
  VPageHeader,
  VPagination,
  VSpace,
} from "@halo-dev/components";
import { useRouteQuery } from "@vueuse/router";
import { computed, ref, watch } from "vue";
import { VueDraggable } from "vue-draggable-plus";

const invalidate = useInvalidateEquipment();
const requestedGroup = useRouteQuery<string>("equipment-group", "");
const { data: groups, isLoading: groupsLoading, isError: groupsFailed } = useGroups();
const activeGroup = computed(
  () =>
    groups.value?.find((group) => group.metadata.name === requestedGroup.value) ??
    groups.value?.find((group) => !group.metadata.deletionTimestamp) ??
    groups.value?.[0],
);
const groupName = computed(() => activeGroup.value?.metadata.name ?? "");
watch(groupName, (name) => {
  requestedGroup.value = name;
});

const page = ref(1);
const size = ref(20);
const keyword = ref("");
const deviceType = ref<DeviceType>();
const status = ref<EquipmentStatus>();
const featured = ref<boolean>();
const filtered = computed(
  () =>
    !!keyword.value.trim() || !!deviceType.value || !!status.value || featured.value !== undefined,
);
const params = computed<EquipmentQuery>(() => ({
  group: groupName.value,
  page: page.value,
  size: size.value,
  keyword: keyword.value.trim() || undefined,
  deviceType: deviceType.value,
  status: status.value,
  featured: featured.value,
}));

// Change the page before Vue Query observes the new key, including when clearing several filters.
watch(
  [groupName, keyword, deviceType, status, featured, size],
  () => {
    page.value = 1;
  },
  { flush: "sync" },
);
const { data, isLoading, isFetching, isError } = useEquipmentPage(params);
const pendingOrder = ref<Equipment[]>();
const items = computed(() => pendingOrder.value ?? data.value?.items ?? []);
const editable = computed(
  () =>
    canManageEquipment() &&
    !!activeGroup.value &&
    !groupsFailed.value &&
    !activeGroup.value.metadata.deletionTimestamp,
);
const busy = ref(false);
const editing = ref(false);
const current = ref<Equipment>();
const selected = ref<string[]>([]);
const selectable = computed(() => items.value.filter((item) => !item.metadata.deletionTimestamp));
const selection = computed(() =>
  selectable.value.filter((item) => selected.value.includes(item.metadata.name)),
);
const destinations = computed(() =>
  groups.value?.filter(
    (group) => group.metadata.name !== groupName.value && !group.metadata.deletionTimestamp,
  ),
);
const checkedAll = computed({
  get: () => !!selectable.value.length && selection.value.length === selectable.value.length,
  set: (checked) => {
    selected.value = checked ? selectable.value.map((item) => item.metadata.name) : [];
  },
});
const canReorder = computed(
  () =>
    editable.value &&
    !busy.value &&
    !isFetching.value &&
    !filtered.value &&
    !selected.value.length &&
    items.value.length > 1 &&
    items.value.length === selectable.value.length,
);

watch(params, () => {
  selected.value = [];
  pendingOrder.value = undefined;
  editing.value = false;
});
watch(data, (result) => {
  if (!result) return;
  const last = Math.max(1, Math.ceil(result.total / size.value));
  if (page.value > last) page.value = last;
  selected.value = selected.value.filter((name) =>
    result.items.some((item) => item.metadata.name === name && !item.metadata.deletionTimestamp),
  );
});

function edit(item?: Equipment) {
  if (!editable.value || busy.value || item?.metadata.deletionTimestamp || !canManageEquipment())
    return;
  current.value = item;
  editing.value = true;
}

const currentIndex = computed(() =>
  selectable.value.findIndex((item) => item.metadata.name === current.value?.metadata.name),
);

function saved() {
  selected.value = [];
  return invalidate(current.value ? "items" : "all");
}

async function runBatch(
  rows: Equipment[],
  write: (item: Equipment) => Promise<unknown>,
  message?: string,
) {
  if (
    !editable.value ||
    !canManageEquipment() ||
    busy.value ||
    !rows.length ||
    rows.some((item) => item.spec.groupName !== groupName.value)
  )
    return;
  busy.value = true;
  try {
    const failed = await writeBatch(rows, write);
    if (failed) Toast.error(t.value.list.batchFailed(failed, rows.length));
    else if (message) Toast.success(message);
  } finally {
    selected.value = [];
    await invalidate();
    busy.value = false;
  }
}

function remove() {
  if (!editable.value || !selection.value.length) return;
  const rows = selection.value;
  Dialog.warning({
    title: t.value.list.confirm,
    description: t.value.list.warning,
    confirmType: "danger",
    onConfirm: () => runBatch(rows, (item) => deleteEquipment(item.metadata.name)),
  });
}

function move(group: EquipmentGroup) {
  if (group.metadata.deletionTimestamp || group.metadata.name === groupName.value) return;
  return runBatch(
    selection.value,
    (item) => moveEquipment(item, group.metadata.name),
    t.value.list.moved,
  );
}

async function reorder(ordered: Equipment[]) {
  if (!canReorder.value || !canManageEquipment() || !data.value) return;
  busy.value = true;
  pendingOrder.value = ordered;
  try {
    await reorderEquipment(groupName.value, data.value, ordered);
  } catch {
    Toast.error(t.value.reorderFailed);
  } finally {
    await invalidate("items");
    pendingOrder.value = undefined;
    busy.value = false;
  }
}
</script>

<template>
  <EquipmentEditingModal
    v-if="editable && editing"
    :equipment="current"
    :group="groupName"
    @close="editing = false"
    @saved="saved"
  >
    <template v-if="current" #append-actions>
      <VButton
        variant="ghost"
        :label="t.list.previous"
        :disabled="currentIndex <= 0"
        @click="edit(selectable[currentIndex - 1])"
      >
        <template #icon><IconArrowLeft /></template>
      </VButton>
      <VButton
        variant="ghost"
        :label="t.list.next"
        :disabled="currentIndex < 0 || currentIndex >= selectable.length - 1"
        @click="edit(selectable[currentIndex + 1])"
      >
        <template #icon><IconArrowRight /></template>
      </VButton>
    </template>
  </EquipmentEditingModal>
  <VPageHeader :title="t.title">
    <template #icon><IconComputer /></template>
  </VPageHeader>
  <div class="equipment-layout">
    <aside>
      <GroupList
        :groups="groups ?? []"
        :selected="groupName"
        :loading="groupsLoading"
        :failed="groupsFailed"
        @select="requestedGroup = $event"
      />
    </aside>
    <VCard :title="activeGroup?.spec.displayName ?? t.title">
      <template v-if="editable && activeGroup" #actions>
        <EquipmentActions v-model:busy="busy" :group="activeGroup" @create="edit()" />
      </template>
      <template v-if="activeGroup" #toolbar>
        <div class="equipment-toolbar">
          <input
            v-if="editable && selectable.length"
            v-model="checkedAll"
            :indeterminate="!!selection.length && !checkedAll"
            type="checkbox"
            :aria-label="t.list.selectAll"
            :disabled="busy"
          />
          <VSpace v-if="editable && selection.length" wrap>
            <span class=":uno: text-xs text-foreground-muted">{{
              t.list.selected(selection.length)
            }}</span>
            <VDropdown v-if="destinations?.length">
              <VButton size="sm" :disabled="busy">{{ t.list.move }}</VButton>
              <template #popper>
                <VDropdownItem
                  v-for="group in destinations"
                  :key="group.metadata.name"
                  @click="move(group)"
                  >{{ group.spec.displayName }}</VDropdownItem
                >
              </template>
            </VDropdown>
            <VButton size="sm" color="danger" :disabled="busy" @click="remove">{{
              t.remove
            }}</VButton>
            <VButton size="sm" variant="ghost" @click="selected = []">{{ t.cancel }}</VButton>
          </VSpace>
          <template v-else>
            <SearchInput v-model="keyword" :placeholder="t.list.keyword" sync />
            <VFilterBar
              :has-external-filters="!!keyword"
              :clear-label="t.list.reset"
              @clear="keyword = ''"
            >
              <VFilterDropdown
                v-model="deviceType"
                :label="t.editor.category"
                :options="deviceTypeOptions"
              />
              <VFilterDropdown v-model="status" :label="t.editor.status" :options="statusOptions" />
              <VFilterDropdown
                v-model="featured"
                :label="t.list.featured"
                :options="[
                  { value: true, label: t.list.featured },
                  { value: false, label: t.list.normal },
                ]"
              />
            </VFilterBar>
          </template>
        </div>
      </template>
      <VLoading v-if="groupsLoading || (activeGroup && isLoading)" />
      <VEmpty v-else-if="!activeGroup" :title="t.group.select" />
      <VEmpty
        v-else-if="isError || !items.length"
        :title="isError ? t.queryFailed : filtered ? t.list.noResults : t.list.empty"
      >
        <template #actions>
          <VButton @click="invalidate('items')">{{ t.refresh }}</VButton>
        </template>
      </VEmpty>
      <VueDraggable
        v-else
        :model-value="items"
        class="equipment-grid"
        :disabled="!canReorder"
        handle=".equipment-handle"
        :animation="150"
        tag="div"
        role="list"
        @update:model-value="reorder"
      >
        <VCard
          v-for="item in items"
          :key="item.metadata.name"
          flush
          role="listitem"
          class="equipment-tile"
          :hoverable="editable && !item.metadata.deletionTimestamp"
          :class="{ 'equipment-selected': editable && selected.includes(item.metadata.name) }"
        >
          <div class="equipment-cover">
            <LazyImage
              v-if="item.spec.cover"
              :src="item.spec.cover"
              :alt="item.spec.displayName"
              class=":uno: size-full"
            >
              <template #loading><VLoading /></template>
              <template #error
                ><span class=":uno: text-xs text-danger">{{ t.list.loadFailed }}</span></template
              >
            </LazyImage>
            <EquipmentTypeIcon v-else :type="item.spec.deviceType" class=":uno: size-12" />
          </div>
          <div class="equipment-info">
            <div
              class=":uno: flex items-center gap-1 justify-between text-xs text-foreground-muted"
            >
              <span>{{ deviceTypeLabel(item.spec.deviceType) }}</span>
              <span v-if="item.metadata.deletionTimestamp" class=":uno: text-danger">{{
                t.deleting
              }}</span>
              <span v-else-if="item.spec.status">{{ t.status[item.spec.status] }}</span>
            </div>
            <p
              class=":uno: truncate my-1 text-sm text-foreground font-medium"
              :title="item.spec.displayName"
            >
              <button
                v-if="editable && !item.metadata.deletionTimestamp"
                type="button"
                class="equipment-edit"
                :disabled="busy"
                @click="edit(item)"
              >
                {{ item.spec.displayName }}
              </button>
              <template v-else>{{ item.spec.displayName }}</template>
            </p>
            <span class=":uno: text-xs text-foreground-muted">
              {{ t.list.summary(item.spec.attributes?.length ?? 0, item.spec.featured) }}
            </span>
          </div>
          <input
            v-if="editable && !item.metadata.deletionTimestamp"
            v-model="selected"
            type="checkbox"
            :value="item.metadata.name"
            :aria-label="t.list.select(item.spec.displayName)"
            class="equipment-check"
            :disabled="busy"
          />
          <span v-if="canReorder" :title="t.reorder" class="equipment-handle"><IconList /></span>
        </VCard>
      </VueDraggable>
      <template v-if="data && data.total > 0" #footer>
        <VPagination
          v-model:page="page"
          v-model:size="size"
          :total="data.total"
          :size-options="[20, 30, 50, 100]"
        />
      </template>
    </VCard>
  </div>
</template>

<style scoped>
.equipment-layout {
  display: grid;
  align-items: start;
  grid-template-columns: minmax(0, 1fr);
  gap: 16px;
  padding: 16px;
}
@media (min-width: 1024px) {
  .equipment-layout {
    grid-template-columns: minmax(240px, 22%) minmax(0, 1fr);
  }
}
.equipment-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;
}
.equipment-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(min(100%, 195px), 1fr));
  gap: 16px;
}
.equipment-tile {
  position: relative;
  min-width: 0;
}
.equipment-cover {
  position: relative;
  display: grid;
  place-items: center;
  aspect-ratio: 16 / 9;
  overflow: hidden;
  background: var(--ui-color-surface-muted);
  color: var(--ui-color-foreground-muted);
}
.equipment-info {
  padding: 12px;
}
.equipment-layout input[type="checkbox"] {
  border-radius: var(--ui-radius-sm);
  border-color: var(--ui-color-border-strong);
  color: var(--ui-color-primary);
  accent-color: var(--ui-color-primary);
  cursor: pointer;
}
.equipment-layout input[type="checkbox"]:not(:checked, :indeterminate) {
  background-color: var(--ui-color-surface);
}
.equipment-edit {
  padding: 0;
  border: none;
  background: transparent;
  color: inherit;
  font: inherit;
  cursor: pointer;
}
.equipment-edit::after {
  position: absolute;
  inset: 0;
  content: "";
}
.equipment-tile:focus-within,
.equipment-selected {
  outline: 2px solid var(--ui-color-ring);
}
.equipment-check,
.equipment-handle {
  position: absolute;
  top: 8px;
}
.equipment-check {
  left: 8px;
}
.equipment-handle {
  display: inline-flex;
  right: 8px;
  padding: 4px;
  border-radius: var(--ui-radius);
  background: var(--ui-color-surface);
  color: var(--ui-color-foreground-secondary);
  touch-action: none;
  cursor: grab;
}
</style>
