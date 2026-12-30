import { axiosInstance } from "@halo-dev/api-client";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { Equipment, EquipmentList } from "@/types";
import {
  listAllEquipment,
  listGroups,
  newEquipment,
  newGroup,
  reorderEquipment,
  writeBatch,
} from "../equipment";

vi.mock("@halo-dev/api-client", () => ({ axiosInstance: { get: vi.fn(), put: vi.fn() } }));

afterEach(() => vi.resetAllMocks());

function equipment(priority: number): Equipment {
  const name = "pc-" + priority;
  return {
    ...newEquipment({ groupName: "daily", displayName: name, priority }),
    metadata: { name, version: 2 },
  };
}

function page(items: Equipment[], total: number): EquipmentList {
  return {
    items,
    total,
    page: 1,
    size: items.length,
    totalPages: Math.ceil(total / items.length),
    first: true,
    last: total === items.length,
    hasNext: total > items.length,
    hasPrevious: false,
  };
}

describe("equipment client", () => {
  it("reads all pages past the Halo page size limit without losing a group filter", async () => {
    const items = Array.from({ length: 1001 }, (_, index) => equipment(index));
    vi.mocked(axiosInstance.get)
      .mockResolvedValueOnce({ data: { items: items.slice(0, 1000), total: items.length } })
      .mockResolvedValueOnce({ data: { items: items.slice(1000), total: items.length } });
    expect(await listAllEquipment("daily")).toEqual(items);
    expect(vi.mocked(axiosInstance.get).mock.calls.map(([, config]) => config!.params)).toEqual([
      { page: 1, size: 1000, group: "daily" },
      { page: 2, size: 1000, group: "daily" },
    ]);
  });

  it("rejects duplicate groups from different pages instead of offering a partial order", async () => {
    const group = { ...newGroup(), metadata: { name: "group" } };
    vi.mocked(axiosInstance.get).mockResolvedValue({ data: { items: [group], total: 2 } });
    await expect(listGroups()).rejects.toThrow("Duplicate");
  });

  it("rejects a concurrent deletion or version change before writing any positions", async () => {
    const items = [equipment(0), equipment(1)];
    const later = equipment(2);
    later.metadata.deletionTimestamp = "2026-01-01T00:00:00Z";
    vi.mocked(axiosInstance.get)
      .mockResolvedValueOnce({ data: { items: [...items, later], total: 3 } })
      .mockResolvedValueOnce({
        data: {
          items: [{ ...items[0], metadata: { name: "pc-0", version: 5 } }, items[1], equipment(2)],
          total: 3,
        },
      });
    await expect(reorderEquipment("daily", page(items, 3), [...items].reverse())).rejects.toThrow(
      "Deletion",
    );
    await expect(reorderEquipment("daily", page(items, 3), [...items].reverse())).rejects.toThrow(
      "changed",
    );
    expect(axiosInstance.put).not.toHaveBeenCalled();
  });

  it("normalizes historical negative and sparse values without mutating cached resources", async () => {
    const items = [equipment(-10), equipment(8), equipment(99)];
    const snapshot = structuredClone(items);
    vi.mocked(axiosInstance.put).mockResolvedValue({ data: {} });
    await reorderEquipment("daily", page(items, 3), [items[2], items[0], items[1]]);
    expect(axiosInstance.get).not.toHaveBeenCalled();
    const writes = vi.mocked(axiosInstance.put).mock.calls.map(([, value]) => value as Equipment);
    expect(writes.map((item) => [item.metadata.name, item.spec.priority])).toEqual([
      ["pc-99", 0],
      ["pc--10", 1],
      ["pc-8", 2],
    ]);
    expect(items).toEqual(snapshot);
  });

  it("waits for pending requests and returns the exact number of failures", async () => {
    const completed: number[] = [];
    const failures = await writeBatch([1, 2, 3, 4, 5, 6, 7], async (n) => {
      if (n === 2 || n === 7) throw new Error("Conflict");
      await Promise.resolve();
      completed.push(n);
    });
    expect(failures).toBe(2);
    expect(completed).toEqual([1, 3, 4, 5, 6]);
  });
});
