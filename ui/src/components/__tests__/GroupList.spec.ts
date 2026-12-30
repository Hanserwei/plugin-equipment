import { axiosInstance } from "@halo-dev/api-client";
import { Dialog, setComponentsLocale } from "@halo-dev/components";
import { utils } from "@halo-dev/ui-shared";
import { QueryClient, VueQueryPlugin } from "@tanstack/vue-query";
import { mount, flushPromises, type VueWrapper } from "@vue/test-utils";
import { afterEach, describe, expect, it, vi } from "vitest";
import { VueDraggable } from "vue-draggable-plus";
import { newGroup } from "@/api/equipment";
import type { EquipmentGroup } from "@/types";
import GroupEditingModal from "../GroupEditingModal.vue";
import GroupList from "../GroupList.vue";

vi.mock("@halo-dev/api-client", () => ({ axiosInstance: { put: vi.fn(), delete: vi.fn() } }));
vi.mock("@halo-dev/ui-shared", () => ({ utils: { permission: { has: vi.fn() } } }));

let wrapper: VueWrapper;
function open(canManage: boolean, deleting = false) {
  setComponentsLocale("zh-CN");
  const client = new QueryClient();
  const invalidate = vi.spyOn(client, "invalidateQueries");
  vi.mocked(utils.permission.has).mockReturnValue(canManage);
  const groups: EquipmentGroup[] = ["daily", "office", "travel"].map((name, priority) => ({
    ...newGroup(),
    metadata: { name, version: 4, finalizers: ["keep"] },
    spec: { displayName: name, priority },
    status: { equipmentCount: 12 },
  }));
  if (deleting) groups[0].metadata.deletionTimestamp = "2026-01-01T00:00:00Z";
  wrapper = mount(GroupList, {
    props: { groups, selected: "daily" },
    global: {
      plugins: [[VueQueryPlugin, { queryClient: client }]],
      stubs: {
        GroupEditingModal: true,
        VDropdown: { template: "<div><slot/><slot name='popper'/></div>" },
      },
    },
  });
  return { groups, invalidate };
}

function action(text: string) {
  return wrapper.findAll(".dropdown-item-wrapper").find((entry) => entry.text() === text)!;
}

afterEach(() => {
  wrapper?.unmount();
  vi.restoreAllMocks();
  vi.resetAllMocks();
});

describe("GroupList", () => {
  it("saves only changed positions, preserving metadata and omitting server counts", async () => {
    const { groups, invalidate } = open(true);
    vi.mocked(axiosInstance.put).mockResolvedValue({ data: {} });
    const drag = wrapper.getComponent(VueDraggable);
    expect(drag.props("disabled")).toBe(false);
    expect(wrapper.findAll(".equipment-group-handle")).toHaveLength(3);
    drag.vm.$emit("update:modelValue", [groups[1], groups[0], groups[2]]);
    await flushPromises();
    const calls = vi.mocked(axiosInstance.put).mock.calls;
    expect(calls).toHaveLength(2);
    expect(calls[0][0]).toMatch(/equipmentgroups\/office$/);
    expect(calls[0][1]).toMatchObject({
      metadata: { version: 4, finalizers: ["keep"] },
      spec: { priority: 0 },
    });
    expect(calls[0][1]).not.toHaveProperty("status");
    expect(calls[1][1]).toMatchObject({ spec: { priority: 1 } });
    expect(groups[1].spec.priority).toBe(1);
    expect(invalidate).toHaveBeenCalledOnce();
  });

  it("confirms cascade deletion and calls the console endpoint once", async () => {
    const { invalidate } = open(true);
    const dialog = vi.spyOn(Dialog, "warning").mockImplementation(() => undefined);
    await action("删除").trigger("click");
    expect(axiosInstance.delete).not.toHaveBeenCalled();
    const options = dialog.mock.calls[0][0]!;
    expect(options.description).toContain("所有设备");
    await options.onConfirm!();
    expect(axiosInstance.delete).toHaveBeenCalledWith(
      "/apis/console.api.equipment.hanserwei.github.io/v1alpha1/equipmentgroups/daily",
    );
    expect(invalidate).toHaveBeenCalledOnce();
  });

  it("does not refetch on cancel or double invalidate when an edit closes", async () => {
    const { invalidate } = open(true);
    await action("修改").trigger("click");
    wrapper.getComponent(GroupEditingModal).vm.$emit("close");
    await flushPromises();
    expect(invalidate).not.toHaveBeenCalled();
    await action("修改").trigger("click");
    const editor = wrapper.getComponent(GroupEditingModal);
    editor.vm.$emit("saved");
    editor.vm.$emit("close");
    await flushPromises();
    expect(invalidate).toHaveBeenCalledOnce();
  });

  it("allows selection but hides all write controls and rejects drag events for viewers", async () => {
    const { groups } = open(false);
    expect(wrapper.text()).toContain("12 个设备");
    expect(wrapper.text()).not.toMatch(/新增分组|修改|删除/);
    expect(wrapper.find(".equipment-group-handle,group-editing-modal-stub").exists()).toBe(false);
    await wrapper.findAll("tr")[1].trigger("click");
    expect(wrapper.emitted("select")).toEqual([["office"]]);
    const drag = wrapper.getComponent(VueDraggable);
    expect(drag.props("disabled")).toBe(true);
    drag.vm.$emit("update:modelValue", [...groups].reverse());
    expect(axiosInstance.put).not.toHaveBeenCalled();
    expect(axiosInstance.delete).not.toHaveBeenCalled();
  });

  it("disables sorting and actions on a deleting group", () => {
    open(true, true);
    expect(wrapper.find(".equipment-group-handle").exists()).toBe(false);
    expect(wrapper.get("tr").text()).toContain("删除中");
    expect(wrapper.get("tr").find(".dropdown-item-wrapper").exists()).toBe(false);
  });
});
