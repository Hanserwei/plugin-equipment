import { axiosInstance } from "@halo-dev/api-client";
import type {
  DeviceType,
  Equipment,
  EquipmentGroup,
  EquipmentGroupList,
  EquipmentList,
  EquipmentSpec,
  EquipmentStatus,
  ListResult,
} from "@/types";

export const equipmentGroup = "equipment.hanserwei.github.io";
const apiVersion = `${equipmentGroup}/v1alpha1`;
const resourceApi = `/apis/${apiVersion}`;
const consoleApi = `/apis/console.api.${apiVersion}`;
const equipments = `${resourceApi}/equipments`;
const groups = `${resourceApi}/equipmentgroups`;

export interface EquipmentQuery {
  group: string;
  page: number;
  size: number;
  keyword?: string;
  deviceType?: DeviceType;
  status?: EquipmentStatus;
  featured?: boolean;
}

export function newEquipment(spec: EquipmentSpec): Equipment {
  return {
    apiVersion,
    kind: "Equipment",
    metadata: { name: "", generateName: "equipment-" },
    spec,
  };
}

export function newGroup(): EquipmentGroup {
  return {
    apiVersion,
    kind: "EquipmentGroup",
    metadata: { name: "", generateName: "equipment-group-" },
    spec: { displayName: "", priority: 0 },
  };
}

export async function listEquipment(params: EquipmentQuery, signal?: AbortSignal) {
  const { data } = await axiosInstance.get<EquipmentList>(`${consoleApi}/equipments`, {
    params,
    signal,
  });
  return data;
}

// Halo limits each page to 1,000 rows. A changing result set is unsafe for exports and ordering.
async function collectPages<T extends Equipment | EquipmentGroup>(
  getPage: (page: number, size: number) => Promise<ListResult<T>>,
): Promise<T[]> {
  const items: T[] = [];
  let total: number | undefined;
  for (let page = 1; ; page++) {
    const result = await getPage(page, 1000);
    total ??= result.total;
    items.push(...result.items);
    if (
      !Number.isSafeInteger(total) ||
      result.total !== total ||
      items.length > total ||
      (!result.items.length && items.length < total)
    ) {
      throw new Error("List changed during pagination");
    }
    if (items.length === total) break;
  }
  if (new Set(items.map((item) => item.metadata.name)).size !== total) {
    throw new Error("Duplicate resources across pages");
  }
  return items;
}

export function listGroups(signal?: AbortSignal) {
  return collectPages(async (page, size) => {
    const { data } = await axiosInstance.get<EquipmentGroupList>(`${consoleApi}/equipmentgroups`, {
      params: { page, size },
      signal,
    });
    return data;
  });
}

export function listAllEquipment(group: string) {
  return collectPages((page, size) => listEquipment({ group, page, size }));
}

async function save<T extends Equipment | EquipmentGroup>(url: string, resource: T) {
  const { name } = resource.metadata;
  const { data } = name
    ? await axiosInstance.put<T>(`${url}/${encodeURIComponent(name)}`, resource)
    : await axiosInstance.post<T>(url, resource);
  return data;
}

export function saveEquipment(item: Equipment) {
  return save(equipments, item);
}

export function saveGroup({ metadata, apiVersion, kind, spec }: EquipmentGroup) {
  // status.equipmentCount is reconciled by the server.
  return save<EquipmentGroup>(groups, { metadata, apiVersion, kind, spec });
}

export function deleteGroup(name: string) {
  return axiosInstance.delete<EquipmentGroup>(
    `${consoleApi}/equipmentgroups/${encodeURIComponent(name)}`,
  );
}

export function deleteEquipment(name: string) {
  return axiosInstance.delete<Equipment>(`${equipments}/${encodeURIComponent(name)}`);
}

export function moveEquipment(item: Equipment, groupName: string) {
  return axiosInstance.patch<Equipment>(
    `${equipments}/${encodeURIComponent(item.metadata.name)}`,
    [
      { op: "test", path: "/spec/groupName", value: item.spec.groupName },
      { op: "add", path: "/spec/groupName", value: groupName },
    ],
    { headers: { "Content-Type": "application/json-patch+json" } },
  );
}

// Limit concurrent writes and wait for every pending request before invalidating the cache.
export async function writeBatch<T>(items: T[], write: (item: T) => Promise<unknown>) {
  const concurrency = 6;
  let failed = 0;
  for (let i = 0; i < items.length; i += concurrency) {
    const results = await Promise.allSettled(items.slice(i, i + concurrency).map(write));
    failed += results.filter((result) => result.status === "rejected").length;
  }
  return failed;
}

async function saveOrder<T extends Equipment | EquipmentGroup>(
  items: T[],
  write: (item: T) => Promise<unknown>,
) {
  if (items.some((item) => item.metadata.deletionTimestamp))
    throw new Error("Deletion in progress");
  const changed = items.flatMap((item, priority) =>
    item.spec.priority === priority ? [] : [{ ...item, spec: { ...item.spec, priority } }],
  );
  if (await writeBatch(changed, write)) throw new Error("Order update failed");
}

export function reorderGroups(ordered: EquipmentGroup[]) {
  return saveOrder(ordered, saveGroup);
}

export async function reorderEquipment(
  group: string,
  { page, size, items, total }: EquipmentList,
  ordered: Equipment[],
) {
  const start = (page - 1) * size;
  const names = new Set(ordered.map((item) => item.metadata.name));
  if (
    ordered.length !== items.length ||
    names.size !== items.length ||
    items.some((item) => !names.has(item.metadata.name))
  ) {
    throw new Error("Invalid equipment order");
  }
  // Legacy priorities can be negative, sparse or tied. Check the full unfiltered order before
  // assigning global positions so even the first drag repairs collisions across page boundaries.
  const all = total === items.length ? [...items] : await listAllEquipment(group);
  if (
    all.length !== total ||
    all.some((item) => item.spec.groupName !== group) ||
    items.some(({ metadata }, index) => {
      const actual = all[start + index]?.metadata;
      return actual?.name !== metadata.name || actual.version !== metadata.version;
    })
  ) {
    throw new Error("Equipment page changed");
  }
  all.splice(start, ordered.length, ...ordered);
  await saveOrder(all, saveEquipment);
}
