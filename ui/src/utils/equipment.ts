import { messages } from "@/locales";
import type { DeviceType, EquipmentAttribute, EquipmentStatus } from "../types";

function options<T extends string>(labels: Record<T, string>) {
  return (Object.keys(labels) as T[]).map((value) => ({ value, label: labels[value] }));
}

export const deviceTypeOptions = options<DeviceType>(messages.device);
export const statusOptions = options<EquipmentStatus>(messages.status);

export function deviceTypeLabel(type?: DeviceType): string {
  return messages.device[type ?? "other"] ?? messages.device.other;
}

/** Append missing fields so changing a preset never replaces values already entered. */
export function missingPresetAttributes(
  type: DeviceType,
  attributes: EquipmentAttribute[],
): EquipmentAttribute[] {
  const existing = new Set(attributes.map((attribute) => attribute.label.trim()));
  return messages.presets[type]
    .filter((label) => !existing.has(label))
    .map((label) => ({ label, value: "" }));
}

/** Blank rows may be discarded, but a partly filled row must never silently lose data. */
export function prepareAttributes(attributes: EquipmentAttribute[]): EquipmentAttribute[] {
  return attributes.flatMap((attribute, index) => {
    const label = attribute.label.trim();
    const value = attribute.value.trim();
    if (!label && !value) return [];
    if (!label || !value) throw new Error(messages.editor.incomplete(index + 1));
    return [{ label, value }];
  });
}
