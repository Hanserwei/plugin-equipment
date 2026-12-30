import { axiosInstance } from "@halo-dev/api-client";
import {
  Dialog,
  setComponentsLocale,
  Toast,
  VFilterDropdown,
  VPagination,
} from "@halo-dev/components";
import { utils } from "@halo-dev/ui-shared";
import { QueryClient, VueQueryPlugin } from "@tanstack/vue-query";
import { mount, flushPromises, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import { defineComponent } from "vue";
import { VueDraggable } from "vue-draggable-plus";
import { createMemoryHistory, createRouter } from "vue-router";
import { newEquipment, newGroup, type EquipmentQuery } from "@/api/equipment";
import EquipmentEditingModal from "@/components/EquipmentEditingModal.vue";
import type { Equipment } from "@/types";
import EquipmentList from "../EquipmentList.vue";

vi.mock("@halo-dev/api-client", () => ({
  axiosInstance: { get: vi.fn(), post: vi.fn(), put: vi.fn(), patch: vi.fn(), delete: vi.fn() },
}));
vi.mock("@halo-dev/ui-shared", () => ({ utils: { permission: { has: vi.fn() } } }));

let wrapper: VueWrapper;
let queryClient: QueryClient;
const selector = defineComponent({ name: "AttachmentSelectorModal", template: "<div />" });
const requests = () =>
  vi
    .mocked(axiosInstance.get)
    .mock.calls.filter(([url]) => url.endsWith("/equipments"))
    .map(([, config]) => config!.params as EquipmentQuery);

async function settle() {
  await flushPromises();
  await flushPromises();
}

async function open(canManage: boolean, count = 42) {
  setComponentsLocale("zh-CN");
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: "/han-equipments", component: EquipmentList }],
  });
  await router.push("/han-equipments");
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  vi.mocked(utils.permission.has).mockReturnValue(canManage);
  const groups = ["daily", "travel"].map((name, i) => ({
    ...newGroup(),
    metadata: { name },
    spec: { displayName: i ? "旅行" : "日常分组" },
  }));
  const items = Array.from({ length: count }, (_, priority) => ({
    ...newEquipment({ displayName: "电脑 " + priority, groupName: "daily", priority }),
    metadata: { name: "pc-" + priority, version: 3 },
  }));
  vi.mocked(axiosInstance.get).mockImplementation(async (url, config) => {
    if (url.endsWith("equipmentgroups")) return { data: { items: groups, total: groups.length } };
    const { page, size } = config!.params as EquipmentQuery;
    // Intentionally return the server page even for keywords that do not match the fixture.
    return {
      data: { page, size, items: items.slice((page - 1) * size, page * size), total: items.length },
    };
  });
  vi.mocked(axiosInstance.put).mockResolvedValue({ data: {} });
  vi.mocked(axiosInstance.post).mockResolvedValue({ data: {} });
  wrapper = mount(EquipmentList, {
    global: {
      plugins: [router, [VueQueryPlugin, { queryClient }]],
      components: { AttachmentSelectorModal: selector },
      stubs: {
        SearchInput: {
          props: ["modelValue"],
          template:
            '<input type="search" :value="modelValue" @input="$emit(\'update:modelValue\', $event.target.value)" />',
        },
        EquipmentEditingModal: true,
        GroupEditingModal: true,
        VDropdown: { template: "<div><slot/><slot name='popper'/></div>" },
      },
    },
  });
  await settle();
  expect(wrapper.text()).toContain("日常分组");
  expect(wrapper.text()).toContain("电脑 0");
  expect(utils.permission.has).toHaveBeenCalledWith(["plugin:han-equipment:manage"]);
  return { groups, items, router };
}

async function goToPage(page: number) {
  wrapper.getComponent(VPagination).vm.$emit("update:page", page);
  await settle();
  expect(requests().pop()?.page).toBe(page);
}

function menuItem(text: string) {
  return wrapper.findAll(".dropdown-item-wrapper").find((item) => item.text() === text)!;
}

afterEach(() => {
  wrapper?.unmount();
  queryClient?.clear();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  vi.resetAllMocks();
});

describe("equipment console", () => {
  it("keeps browsing and search available to viewers without mounting any write entry", async () => {
    await open(false);
    expect(wrapper.text()).not.toMatch(/新增|删除|修改|移动|附件库|JSON/);
    expect(
      wrapper
        .find(
          "input[type=checkbox],input[type=file],.equipment-group-handle,.equipment-handle,.equipment-edit",
        )
        .exists(),
    ).toBe(false);
    expect(wrapper.findAllComponents(VueDraggable).every((drag) => drag.props("disabled"))).toBe(
      true,
    );
    expect(wrapper.find('input[type="search"]').exists()).toBe(true);
    await wrapper.get('[role="list"] p').trigger("click");
    expect(wrapper.find("equipment-editing-modal-stub, group-editing-modal-stub").exists()).toBe(
      false,
    );
    expect(wrapper.findComponent(selector).exists()).toBe(false);
    expect(axiosInstance.put).not.toHaveBeenCalled();
    expect(axiosInstance.delete).not.toHaveBeenCalled();
  });

  it("sends each filter to the server on page one, preserving false and the other filters", async () => {
    await open(true);
    await goToPage(2);
    const before = requests().length;
    await wrapper.get('input[type="search"]').setValue("  other  ");
    await settle();
    expect(requests()).toHaveLength(before + 1);
    expect(requests().pop()).toMatchObject({ keyword: "other", group: "daily", page: 1, size: 20 });
    expect(wrapper.text()).toContain("电脑 0");
    for (const [index, value] of ["phone", "standby", false].entries()) {
      await goToPage(2);
      const count = requests().length;
      wrapper.findAllComponents(VFilterDropdown)[index].vm.$emit("update:modelValue", value);
      await settle();
      expect(requests()).toHaveLength(count + 1);
      expect(requests().pop()?.page).toBe(1);
    }
    expect(requests().pop()).toMatchObject({
      keyword: "other",
      deviceType: "phone",
      status: "standby",
      featured: false,
    });
    expect(wrapper.find(".equipment-handle").exists()).toBe(false);
    await goToPage(2);
    wrapper.getComponent(VPagination).vm.$emit("update:size", 30);
    await settle();
    expect(requests().pop()).toMatchObject({ page: 1, size: 30 });
  });

  it("clears a full filter combination in a single query and restores drag handles", async () => {
    await open(true);
    await wrapper.get('input[type="search"]').setValue("pc");
    for (const [index, value] of ["desktop", "in-use", true].entries()) {
      wrapper.findAllComponents(VFilterDropdown)[index].vm.$emit("update:modelValue", value);
    }
    await settle();
    expect(requests().pop()?.featured).toBe(true);
    await goToPage(2);
    const before = requests().length;
    await wrapper.get('button[aria-label="重置筛选"]').trigger("click");
    await settle();
    expect(requests()).toHaveLength(before + 1);
    expect(requests().pop()).toEqual({ group: "daily", page: 1, size: 20 });
    expect(wrapper.find(".equipment-handle").exists()).toBe(true);
  });

  it("confirms deletes and returns to the preceding page when the last page empties", async () => {
    const { items } = await open(true, 21);
    const dialog = vi.spyOn(Dialog, "warning").mockImplementation(() => undefined);
    await goToPage(2);
    await wrapper.get(".equipment-check").setValue(true);
    await wrapper
      .findAll(".equipment-toolbar button")
      .find((button) => button.text() === "删除")!
      .trigger("click");
    expect(axiosInstance.delete).not.toHaveBeenCalled();
    items.pop();
    await dialog.mock.calls[0][0]!.onConfirm!();
    await settle();
    expect(axiosInstance.delete).toHaveBeenCalledWith(
      "/apis/equipment.hanserwei.github.io/v1alpha1/equipments/pc-20",
    );
    expect(requests().pop()?.page).toBe(1);
    expect(wrapper.findAll(".equipment-tile")).toHaveLength(20);
    expect(wrapper.text()).not.toContain("已选");
  });

  it("resets pagination and selection on a group change, including router navigation", async () => {
    const { router } = await open(true);
    await goToPage(2);
    await wrapper.get('input[type="checkbox"]').setValue(true);
    expect(wrapper.text()).toContain("移动");
    await wrapper.findAll("tbody tr")[1].trigger("click");
    await settle();
    expect(requests().pop()).toMatchObject({ page: 1, group: "travel" });
    expect(wrapper.text()).not.toContain("移动");
    await goToPage(2);
    await router.replace({ query: { "equipment-group": "daily" } });
    await settle();
    expect(requests().pop()).toMatchObject({ page: 1, group: "daily" });
  });

  it("invalidates the equipment page only once on edit and does nothing on close", async () => {
    await open(true, 2);
    await wrapper.get(".equipment-edit").trigger("click");
    const modal = wrapper.getComponent(EquipmentEditingModal);
    vi.mocked(axiosInstance.get).mockClear();
    modal.vm.$emit("saved");
    modal.vm.$emit("close");
    await settle();
    expect(axiosInstance.get).toHaveBeenCalledOnce();
    expect(requests()).toHaveLength(1);
    expect(wrapper.findComponent(EquipmentEditingModal).exists()).toBe(false);
  });

  it("writes global priorities after dragging the last page and repairs legacy ties", async () => {
    const { items } = await open(true);
    items[1].spec.priority = 0;
    await goToPage(3);
    const drag = wrapper.findAllComponents(VueDraggable)[1];
    expect(drag.props("disabled")).toBe(false);
    expect(wrapper.findAll(".equipment-handle")).toHaveLength(2);
    drag.vm.$emit("update:modelValue", [...drag.props("modelValue")].reverse());
    await settle();
    const writes = vi.mocked(axiosInstance.put).mock.calls.map(([, body]) => body as Equipment);
    expect(writes.map(({ metadata, spec }) => [metadata.name, spec.priority])).toEqual([
      ["pc-1", 1],
      ["pc-41", 40],
      ["pc-40", 41],
    ]);
    expect(items[40].spec.priority).toBe(40);
  });

  it("does not reorder a stale page or modify filtered priorities", async () => {
    const { items } = await open(true);
    const error = vi.spyOn(Toast, "error").mockReturnValue({ id: "error", close: vi.fn() });
    await goToPage(3);
    items[40] = { ...items[40], metadata: { name: "replaced", version: 4 } };
    const drag = wrapper.findAllComponents(VueDraggable)[1];
    drag.vm.$emit("update:modelValue", [...drag.props("modelValue")].reverse());
    await settle();
    expect(error).toHaveBeenCalledOnce();
    await wrapper.get('input[type="search"]').setValue("search");
    await settle();
    expect(wrapper.find(".equipment-handle").exists()).toBe(false);
    expect(axiosInstance.put).not.toHaveBeenCalled();
  });

  it("opens the selector only on request and posts exactly the EquipmentSpec fields", async () => {
    await open(true, 2);
    vi.spyOn(Toast, "success").mockReturnValue({ id: "done", close: vi.fn() });
    expect(wrapper.findComponent(selector).exists()).toBe(false);
    await menuItem("从附件库选择").trigger("click");
    const modal = wrapper.getComponent(selector);
    modal.vm.$emit("select", ["/uploads/a.jpg", { url: "/uploads/b.png", mediaType: "image/png" }]);
    modal.vm.$emit("close");
    await settle();
    const created = vi
      .mocked(axiosInstance.post)
      .mock.calls.map(([, body]) => (body as Equipment).spec);
    expect(created).toEqual([
      { displayName: "a", cover: "/uploads/a.jpg", groupName: "daily" },
      { displayName: "b", cover: "/uploads/b.png", groupName: "daily" },
    ]);
    expect(wrapper.findComponent(selector).exists()).toBe(false);
  });

  it("validates the entire file before asking to create new equipment", async () => {
    await open(true, 2);
    const warning = vi.spyOn(Dialog, "warning").mockImplementation(() => undefined);
    vi.spyOn(Toast, "success").mockReturnValue({ id: "done", close: vi.fn() });
    const error = vi.spyOn(Toast, "error").mockReturnValue({ id: "error", close: vi.fn() });
    const field = wrapper.get('input[type="file"]');
    const choose = async (json: string) => {
      Object.defineProperty(field.element, "files", {
        configurable: true,
        value: [{ text: async () => json }],
      });
      await field.trigger("change");
      await settle();
    };
    await choose('[{"displayName":"Phone"},{"displayName":""}]');
    expect(error).toHaveBeenCalledOnce();
    expect(warning).not.toHaveBeenCalled();
    await choose('[{"displayName":"Phone","groupName":"old"}]');
    expect(warning).toHaveBeenCalledOnce();
    expect(axiosInstance.post).not.toHaveBeenCalled();
    await warning.mock.calls[0][0]!.onConfirm!();
    expect(axiosInstance.post).toHaveBeenCalledOnce();
    expect(vi.mocked(axiosInstance.post).mock.calls[0][1]).toMatchObject({
      metadata: { name: "", generateName: "equipment-" },
      spec: { displayName: "Phone", groupName: "daily" },
    });
  });
  it("exports every active spec in the group, ignoring the current page and filters", async () => {
    const { items } = await open(true);
    await goToPage(2);
    await wrapper.get('input[type="search"]').setValue("desk");
    await settle();
    const createObjectURL = vi.fn((_blob: Blob) => "blob:gear");
    const click = vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(() => {});
    vi.stubGlobal(
      "URL",
      class extends URL {
        static createObjectURL = createObjectURL;
        static revokeObjectURL = vi.fn();
      },
    );
    await menuItem("导出本组 JSON").trigger("click");
    await settle();
    expect(click).toHaveBeenCalledOnce();
    expect(click.mock.instances[0]).toMatchObject({ download: "equipment-daily.json" });
    expect(requests().pop()).toEqual({ group: "daily", page: 1, size: 1000 });
    const blob = createObjectURL.mock.calls[0][0];
    const reader = new FileReader();
    const text = await new Promise<string>((resolve) => {
      reader.onload = () => resolve(String(reader.result));
      reader.readAsText(blob);
    });
    expect(JSON.parse(text)).toEqual(items.map((item) => item.spec));
  });

  it("moves only checked rows and clears the selection after refreshing", async () => {
    await open(true, 2);
    vi.spyOn(Toast, "success").mockReturnValue({ id: "done", close: vi.fn() });
    await wrapper.get(".equipment-check").setValue(true);
    await menuItem("旅行").trigger("click");
    await settle();
    expect(axiosInstance.patch).toHaveBeenCalledOnce();
    expect(axiosInstance.patch).toHaveBeenCalledWith(
      expect.stringMatching(/equipments\/pc-0$/),
      [
        { op: "test", path: "/spec/groupName", value: "daily" },
        { op: "add", path: "/spec/groupName", value: "travel" },
      ],
      { headers: { "Content-Type": "application/json-patch+json" } },
    );
    expect(wrapper.text()).not.toContain("已选");
  });
});
