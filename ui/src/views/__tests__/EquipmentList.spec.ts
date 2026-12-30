import { axiosInstance } from "@halo-dev/api-client";
import { utils } from "@halo-dev/ui-shared";
import { QueryClient, VueQueryPlugin } from "@tanstack/vue-query";
import { mount, flushPromises, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import { createMemoryHistory, createRouter } from "vue-router";
import EquipmentList from "../EquipmentList.vue";

vi.mock("@halo-dev/api-client", () => ({
  axiosInstance: { get: vi.fn(), post: vi.fn(), put: vi.fn(), patch: vi.fn(), delete: vi.fn() },
}));
vi.mock("@halo-dev/ui-shared", () => ({ utils: { permission: { has: vi.fn() } } }));

let wrapper: VueWrapper;
let queryClient: QueryClient;

async function open(canManage: boolean, total = 1) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [{ path: "/han-equipments", component: EquipmentList }],
  });
  await router.push("/han-equipments");
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  vi.mocked(utils.permission.has).mockReturnValue(canManage);
  vi.mocked(axiosInstance.get).mockImplementation(async (url) => {
    const group = url.endsWith("equipmentgroups");
    const item = group
      ? {
          metadata: { name: "daily" },
          spec: { displayName: "日常分组" },
          status: { equipmentCount: total },
        }
      : { metadata: { name: "computer" }, spec: { displayName: "主力电脑", groupName: "daily" } };
    return { data: { items: [item], total: group ? 1 : total } };
  });

  wrapper = mount(EquipmentList, {
    global: {
      plugins: [router, [VueQueryPlugin, { queryClient }]],
      directives: { tooltip: () => {} },
      stubs: {
        SearchInput: true,
        AttachmentSelectorModal: true,
        EquipmentEditingModal: true,
        GroupEditingModal: true,
        VDropdown: { template: "<div><slot/><slot name='popper'/></div>" },
        VueDraggable: {
          props: ["disabled", "tag", "modelValue"],
          template: '<component :is="tag" :data-disabled="disabled"><slot/></component>',
        },
      },
    },
  });
  await flushPromises();
  await flushPromises();
  expect(wrapper.text()).toContain("日常分组");
  expect(wrapper.text()).toContain("主力电脑");
  expect(utils.permission.has).toHaveBeenCalledWith(["plugin:han-equipment:manage"]);
}

afterEach(() => {
  wrapper?.unmount();
  queryClient?.clear();
  vi.clearAllMocks();
});

describe("Console management permissions", () => {
  it("allows browsing but hides group actions, checkboxes, editors and drag handles for viewers", async () => {
    await open(false);
    expect(wrapper.text()).not.toMatch(/新增|删除|修改|移动|从附件库选择/);
    expect(
      wrapper.find("input[type=checkbox], .equipment-group-handle, .drag-element").exists(),
    ).toBe(false);
    expect(wrapper.findAll('[data-disabled="true"]')).toHaveLength(2);
    expect(wrapper.find("search-input-stub").exists()).toBe(true);
    await wrapper.get('[role="list"] p').trigger("click");
    expect(
      wrapper
        .find(
          "equipment-editing-modal-stub, group-editing-modal-stub, attachment-selector-modal-stub",
        )
        .exists(),
    ).toBe(false);
    expect(axiosInstance.put).not.toHaveBeenCalled();
    expect(axiosInstance.delete).not.toHaveBeenCalled();
  });

  it("allows managers to reorder, select and edit items", async () => {
    await open(true);
    expect(wrapper.text()).toContain("新增分组");
    expect(wrapper.text()).toContain("修改");
    expect(wrapper.findAll('[data-disabled="false"]')).toHaveLength(2);
    expect(wrapper.find(".equipment-group-handle").exists()).toBe(true);
    await wrapper.get("input[type=checkbox]").setValue(true);
    expect(wrapper.text()).toContain("移动");
    await wrapper.get(".drag-element").trigger("click");
    expect(wrapper.find("equipment-editing-modal-stub").exists()).toBe(true);
  });

  it("does not reassign priorities using a partial page", async () => {
    await open(true, 21);
    expect(wrapper.get('[role="list"]').attributes("data-disabled")).toBe("true");
    expect(wrapper.find(".drag-element").exists()).toBe(false);
  });
});
