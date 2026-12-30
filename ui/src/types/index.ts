import type { Metadata } from "@halo-dev/api-client";

export interface EquipmentGroupSpec {
  displayName: string;
  description?: string;
  priority?: number;
}

export interface EquipmentGroupStatus {
  equipmentCount: number;
}

export type DeviceType =
  "desktop" | "laptop" | "phone" | "tablet" | "peripheral" | "system" | "other";
export type EquipmentStatus = "in-use" | "standby" | "retired";

export interface EquipmentAttribute {
  label: string;
  value: string;
}

export interface EquipmentSpec {
  displayName: string;
  deviceType?: DeviceType;
  status?: EquipmentStatus;
  featured?: boolean;
  attributes?: EquipmentAttribute[];
  specification?: string;
  description?: string;
  url?: string;
  cover?: string;
  priority?: number;
  groupName: string;
}

export interface Equipment {
  spec: EquipmentSpec;
  apiVersion: string;
  kind: string;
  metadata: Metadata;
}

export interface EquipmentGroup {
  spec: EquipmentGroupSpec;
  apiVersion: string;
  kind: string;
  metadata: Metadata;
  status?: EquipmentGroupStatus;
}

export interface ListResult<T> {
  page: number;
  size: number;
  total: number;
  totalPages: number;
  items: T[];
  first: boolean;
  last: boolean;
  hasNext: boolean;
  hasPrevious: boolean;
}

export type EquipmentList = ListResult<Equipment>;
export type EquipmentGroupList = ListResult<EquipmentGroup>;
