<script lang="ts" setup>
import LazyImage from "@/components/LazyImage.vue";
import EquipmentEditingModal from "@/components/EquipmentEditingModal.vue";
import EquipmentTypeIcon from "@/components/EquipmentTypeIcon.vue";
import { deviceTypeLabel } from "@/utils/equipment";
import type { Equipment, EquipmentGroup, EquipmentSpec, EquipmentList } from "@/types";
import { axiosInstance } from "@halo-dev/api-client";
import {
  Dialog,
  IconAddCircle,
  IconArrowLeft,
  IconArrowRight,
  IconCheckboxFill,
  IconComputer,
  Toast,
  VButton,
  VCard,
  VDropdown,
  VDropdownItem,
  VEmpty,
  VLoading,
  VPageHeader,
  VPagination,
  VSpace,
} from "@halo-dev/components";
import { utils, type AttachmentLike } from "@halo-dev/ui-shared";
import { useQuery } from "@tanstack/vue-query";
import { messages as t } from "@/locales";
import { canManageEquipment } from "@/utils/permissions";
import { computed, ref, useTemplateRef, watch } from "vue";
import GroupList from "../components/GroupList.vue";
import { VueDraggable } from "vue-draggable-plus";

const canManage = computed(canManageEquipment);
const groups = ref<EquipmentGroup[]>([]);
const groupListRef = useTemplateRef("groupListRef");
const selectedGroup = ref<string>();
const selectedEquipment = ref<Equipment>();
const selectedEquipmentNames = ref<string[]>([]);
const editingModal = ref(false);
const attachmentModal = ref(false);
const saving = ref(false);
const page = ref(1);
const size = ref(20);
const keyword = ref("");
const equipments = ref<Equipment[]>([]);
const api = "/apis/equipment.hanserwei.github.io/v1alpha1/equipments";

const { data, isLoading, refetch } = useQuery({
  queryKey: ["plugin:han-equipment:data", page, size, keyword, selectedGroup],
  enabled: computed(() => !!selectedGroup.value),
  queryFn: async () => {
    const response = await axiosInstance.get<EquipmentList>(
      "/apis/console.api.equipment.hanserwei.github.io/v1alpha1/equipments",
      {
        params: {
          page: page.value,
          size: size.value,
          keyword: keyword.value,
          group: selectedGroup.value,
          sort: "spec.priority,asc",
        },
      },
    );
    return response.data;
  },
  refetchInterval: (result) =>
    result?.items.some((item) => item.metadata.deletionTimestamp) ? 1000 : false,
  refetchOnWindowFocus: false,
});

watch(
  data,
  (result) => {
    equipments.value = [...(result?.items ?? [])];
    selectedEquipmentNames.value = [];
  },
  { immediate: true },
);
watch([selectedGroup, keyword, size], () => {
  page.value = 1;
});

const editable = computed(
  () =>
    canManage.value &&
    groups.value.some(
      (group) => group.metadata.name === selectedGroup.value && !group.metadata.deletionTimestamp,
    ),
);
const selectable = computed(() =>
  equipments.value.filter((item) => !item.metadata.deletionTimestamp),
);
const checkedAll = computed({
  get: () =>
    !!selectable.value.length && selectedEquipmentNames.value.length === selectable.value.length,
  set: (checked) => {
    selectedEquipmentNames.value = checked
      ? selectable.value.map((item) => item.metadata.name)
      : [];
  },
});
const canReorder = computed(
  () =>
    editable.value &&
    !saving.value &&
    !keyword.value &&
    data.value?.total === selectable.value.length,
);

function handleOpenEditingModal(item?: Equipment) {
  if (!editable.value || item?.metadata.deletionTimestamp) return;
  selectedEquipment.value = item;
  editingModal.value = true;
}

function navigate(step: number) {
  const items = selectable.value;
  const index = items.findIndex(
    (item) => item.metadata.name === selectedEquipment.value?.metadata.name,
  );
  const next = items[index + step];
  if (next || step < 0) selectedEquipment.value = next;
}

async function pageRefetch() {
  selectedEquipmentNames.value = [];
  await Promise.all([groupListRef.value?.refetch(), refetch()]);
}

function handleDeleteInBatch() {
  if (!editable.value) return;
  const names = [...selectedEquipmentNames.value];
  Dialog.warning({
    title: t.list.confirm,
    description: t.list.warning,
    confirmType: "danger",
    onConfirm: async () => {
      try {
        await Promise.all(names.map((name) => axiosInstance.delete(`${api}/${name}`)));
      } finally {
        await pageRefetch();
      }
    },
  });
}

async function handleMoveInBatch(group: EquipmentGroup) {
  if (!editable.value || group.metadata.deletionTimestamp) return;
  try {
    const patch = [{ op: "add", path: "/spec/groupName", value: group.metadata.name }];
    await Promise.all(
      selectedEquipmentNames.value.map((name) =>
        axiosInstance.patch(`${api}/${name}`, patch, {
          headers: { "Content-Type": "application/json-patch+json" },
        }),
      ),
    );
    Toast.success(t.list.moved);
  } finally {
    await pageRefetch();
  }
}

async function onAttachmentsSelect(attachments: AttachmentLike[]) {
  if (!editable.value || !attachments.length) return;
  const groupName = selectedGroup.value;
  if (!groupName) return;
  const specs: EquipmentSpec[] = [];
  for (const attachment of attachments) {
    const image = utils.attachment.convertToSimple(attachment);
    if (!image?.url || !image.mediaType?.startsWith("image/")) {
      Toast.error(t.list.imagesOnly);
      return;
    }
    const name = image.alt || image.url.split("/").pop() || t.title;
    specs.push({
      groupName,
      displayName: name.replace(/\.[^/.]+$/, "") || name,
      cover: image.url,
    });
  }
  try {
    await Promise.all(
      specs.map((spec) =>
        axiosInstance.post<Equipment>(api, {
          metadata: { name: "", generateName: "equipment-" },
          spec,
          kind: "Equipment",
          apiVersion: "equipment.hanserwei.github.io/v1alpha1",
        }),
      ),
    );
    Toast.success(t.list.added(specs.length));
  } finally {
    await pageRefetch();
  }
}

async function handleSaveInBatch() {
  if (!canReorder.value) return;
  saving.value = true;
  try {
    await Promise.all(
      equipments.value.map((item, priority) =>
        axiosInstance.put(`${api}/${item.metadata.name}`, {
          ...item,
          spec: { ...item.spec, priority },
        }),
      ),
    );
  } catch {
    Toast.error(t.saveFailed);
  } finally {
    const result = await refetch();
    equipments.value = [...(result.data?.items ?? [])];
    saving.value = false;
  }
}
</script>
<template>
  <EquipmentEditingModal
    v-if="editable && editingModal"
    :equipment="selectedEquipment"
    :group="selectedGroup"
    @close="editingModal = false"
    @saved="pageRefetch"
  >
    <template #append-actions>
      <span @click="navigate(-1)">
        <IconArrowLeft />
      </span>
      <span @click="navigate(1)">
        <IconArrowRight />
      </span>
    </template>
  </EquipmentEditingModal>
  <AttachmentSelectorModal
    v-if="editable"
    v-model:visible="attachmentModal"
    :accepts="['image/*']"
    @select="onAttachmentsSelect"
  />
  <VPageHeader :title="t.title">
    <template #icon>
      <IconComputer />
    </template>
  </VPageHeader>
  <div class=":uno: p-4">
    <div class=":uno: flex flex-col gap-2 lg:flex-row">
      <div class=":uno: w-full flex-none lg:w-96">
        <GroupList
          ref="groupListRef"
          v-model:groups="groups"
          :can-manage="canManage"
          @select="selectedGroup = $event"
        />
      </div>
      <div class=":uno: min-w-0 flex-1 shrink">
        <VCard>
          <template #header>
            <div class=":uno: block w-full bg-surface-subtle px-4 py-3">
              <div class=":uno: relative flex flex-col items-start sm:flex-row sm:items-center">
                <div
                  v-if="editable && selectable.length"
                  class=":uno: mr-4 hidden items-center sm:flex"
                >
                  <input v-model="checkedAll" type="checkbox" :aria-label="t.list.selectAll" />
                </div>
                <div class=":uno: w-full flex flex-1 sm:w-auto">
                  <SearchInput
                    v-if="!editable || !selectedEquipmentNames.length"
                    v-model="keyword"
                  />
                  <VSpace v-else>
                    <VButton color="danger" @click="handleDeleteInBatch">{{ t.remove }}</VButton>
                    <VDropdown>
                      <VButton color="neutral">{{ t.list.move }}</VButton>
                      <template #popper>
                        <template v-for="group in groups" :key="group.metadata.name">
                          <VDropdownItem
                            v-if="
                              group.metadata.name !== selectedGroup &&
                              !group.metadata.deletionTimestamp
                            "
                            @click="handleMoveInBatch(group)"
                          >
                            {{ group.spec?.displayName }}
                          </VDropdownItem>
                        </template>
                      </template>
                    </VDropdown>
                  </VSpace>
                </div>
                <div v-if="editable" class=":uno: mt-4 flex sm:mt-0">
                  <VDropdown>
                    <VButton size="xs">{{ t.create }}</VButton>
                    <template #popper>
                      <VDropdownItem @click="handleOpenEditingModal()">{{
                        t.create
                      }}</VDropdownItem>
                      <VDropdownItem @click="attachmentModal = true">{{
                        t.list.photos
                      }}</VDropdownItem>
                    </template>
                  </VDropdown>
                </div>
              </div>
            </div>
          </template>
          <VLoading v-if="selectedGroup && isLoading" />
          <Transition v-else-if="!selectedGroup" appear name="fade">
            <VEmpty :title="t.group.select"></VEmpty>
          </Transition>
          <Transition v-else-if="!equipments.length" appear name="fade">
            <VEmpty :message="t.list.refresh" :title="t.list.empty">
              <template #actions>
                <VSpace>
                  <VButton @click="refetch()">{{ t.refresh }}</VButton>
                  <VButton v-if="editable" color="primary" @click="handleOpenEditingModal()">
                    <template #icon>
                      <IconAddCircle class=":uno: size-full" />
                    </template>
                    {{ t.list.create }}
                  </VButton>
                </VSpace>
              </template>
            </VEmpty>
          </Transition>
          <Transition v-else appear name="fade">
            <VueDraggable
              v-model="equipments"
              class=":uno: grid grid-cols-1 mt-2 gap-x-2 gap-y-3 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-5"
              :disabled="!canReorder"
              handle=".drag-element"
              tag="div"
              role="list"
              @update="handleSaveInBatch"
            >
              <VCard
                v-for="equipment in equipments"
                :key="equipment.metadata.name"
                flush
                :hoverable="editable && !equipment.metadata.deletionTimestamp"
                :class="{
                  'equipment-selected':
                    editable && selectedEquipmentNames.includes(equipment.metadata.name),
                  'equipment-deleting': equipment.metadata.deletionTimestamp,
                  ':uno: cursor-pointer': editable && !equipment.metadata.deletionTimestamp,
                  'drag-element': canReorder,
                }"
                @click="editable && handleOpenEditingModal(equipment)"
              >
                <div class=":uno: group relative bg-surface">
                  <div
                    class=":uno: block aspect-16/9 size-full overflow-hidden bg-surface-muted relative"
                  >
                    <LazyImage
                      v-if="equipment.spec.cover"
                      :key="equipment.metadata.name"
                      :alt="equipment.spec.displayName"
                      :src="equipment.spec.cover"
                      class=":uno: size-full pointer-events-none group-hover:opacity-75"
                    >
                      <template #loading>
                        <div class=":uno: h-full flex justify-center">
                          <VLoading></VLoading>
                        </div>
                      </template>
                      <template #error>
                        <div class=":uno: h-full flex items-center justify-center object-cover">
                          <span class=":uno: text-xs text-danger">{{ t.list.loadFailed }}</span>
                        </div>
                      </template>
                    </LazyImage>
                    <div
                      v-else
                      class=":uno: h-full flex flex-col items-center justify-center gap-2 text-foreground-muted"
                    >
                      <EquipmentTypeIcon :type="equipment.spec.deviceType" class=":uno: size-10" />
                      <span class=":uno: text-xs">{{
                        deviceTypeLabel(equipment.spec.deviceType)
                      }}</span>
                    </div>
                  </div>

                  <p
                    v-tooltip="equipment.spec.displayName"
                    class=":uno: block truncate px-2 py-1 text-center text-xs text-foreground font-medium"
                  >
                    {{ equipment.spec.displayName }}
                  </p>
                  <p class=":uno: m-0 px-2 pb-2 text-center text-xs text-foreground-muted">
                    {{
                      t.list.summary(
                        equipment.spec.attributes?.length ?? 0,
                        equipment.spec.featured,
                      )
                    }}
                  </p>

                  <div
                    v-if="equipment.metadata.deletionTimestamp"
                    class=":uno: absolute top-1 right-1 text-xs text-danger"
                  >
                    {{ t.deleting }}
                  </div>

                  <div
                    v-if="editable && !equipment.metadata.deletionTimestamp"
                    :class="{
                      ':uno: !flex': selectedEquipmentNames.includes(equipment.metadata.name),
                    }"
                    class=":uno: absolute left-0 top-0 hidden h-1/3 w-full cursor-pointer justify-end bg-scrim ease-in-out group-hover:flex"
                    @click.stop="
                      selectedEquipmentNames.includes(equipment.metadata.name)
                        ? selectedEquipmentNames.splice(
                            selectedEquipmentNames.indexOf(equipment.metadata.name),
                            1,
                          )
                        : selectedEquipmentNames.push(equipment.metadata.name)
                    "
                  >
                    <IconCheckboxFill
                      :class="{
                        ':uno: !text-primary': selectedEquipmentNames.includes(
                          equipment.metadata.name,
                        ),
                      }"
                      class=":uno: hover:text-primary mr-1 mt-1 h-6 w-6 cursor-pointer text-foreground-inverse transition-all"
                    />
                  </div>
                </div>
              </VCard>
            </VueDraggable>
          </Transition>

          <template #footer>
            <VPagination
              v-if="data"
              v-model:page="page"
              v-model:size="size"
              :total="data.total"
              :size-options="[20, 30, 50, 100]"
            />
          </template>
        </VCard>
      </div>
    </div>
  </div>
</template>

<style scoped>
.equipment-selected {
  outline: 2px solid var(--ui-color-primary);
}
.equipment-deleting {
  outline: 1px solid var(--ui-color-danger);
}
</style>
