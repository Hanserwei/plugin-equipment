import { computed } from "vue";
import type { AttachmentLike, AttachmentSimple } from "@halo-dev/ui-shared";
import { messages } from "@/locales";
import type { DeviceType, EquipmentAttribute, EquipmentStatus, EquipmentSpec } from "../types";

function options<T extends string>(labels: Record<T, string>) {
  return (Object.keys(labels) as T[]).map((value) => ({ value, label: labels[value] }));
}

export const deviceTypeOptions = computed(() => options<DeviceType>(messages.value.device));
export const statusOptions = computed(() => options<EquipmentStatus>(messages.value.status));

export function deviceTypeLabel(type?: DeviceType): string {
  return messages.value.device[type ?? "other"] ?? messages.value.device.other;
}

/** Append missing fields so changing a preset never replaces values already entered. */
export function missingPresetAttributes(
  type: DeviceType,
  attributes: EquipmentAttribute[],
): EquipmentAttribute[] {
  const existing = new Set(attributes.map((attribute) => attribute.label.trim()));
  return messages.value.presets[type]
    .filter((label) => !existing.has(label))
    .map((label) => ({ label, value: "" }));
}

/** Blank rows may be discarded, but a partly filled row must never silently lose data. */
export function prepareAttributes(attributes: EquipmentAttribute[]): EquipmentAttribute[] {
  return attributes.flatMap((attribute, index) => {
    const label = attribute.label.trim();
    const value = attribute.value.trim();
    if (!label && !value) return [];
    if (!label || !value) throw new Error(messages.value.editor.incomplete(index + 1));
    return [{ label, value }];
  });
}

export function validLink(value?: string) {
  if (!value?.trim()) return true;
  const link = value.trim();
  if (/[\\\p{Cc}]/u.test(value) || /[\s<>"{}|^]|%(?![0-9a-f]{2})/i.test(link)) return false;
  if (link.startsWith("/")) return !/^\/(?:\/|%2f|%5c)/i.test(link);
  if (!/^https?:\/\/[^/]/i.test(link)) return false;
  try {
    return !!new URL(link).hostname;
  } catch {
    return false;
  }
}

export function attachmentSpec(attachment: AttachmentLike, groupName: string): EquipmentSpec {
  const image: AttachmentSimple =
    typeof attachment === "string"
      ? { url: attachment }
      : "spec" in attachment
        ? {
            url: attachment.status?.permalink ?? "",
            alt: attachment.spec.displayName,
            mediaType: attachment.spec.mediaType,
          }
        : attachment;
  const cover = image.url?.trim();
  if (!cover || !validLink(cover) || (image.mediaType && !/^image\//i.test(image.mediaType))) {
    throw new Error(messages.value.list.imagesOnly);
  }
  const path = new URL(cover, "https://halo.invalid").pathname;
  let file = path.split("/").pop() || "";
  try {
    file = decodeURIComponent(file);
  } catch {
    // Keep a percent-encoded filename if it isn't UTF-8.
  }
  const name = image.alt?.trim() || file.trim();
  const displayName =
    name.replace(/\.(?:avif|bmp|gif|heic|ico|jpe?g|png|svg|tiff?|webp)$/i, "").trim() ||
    messages.value.title;
  return { groupName, displayName, cover };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

// Accept spec arrays as well as Halo resources. Never forward metadata or unrecognized fields.
export function parseEquipmentList(json: string, groupName: string): EquipmentSpec[] {
  const { invalidJson, invalidItem } = messages.value.list;
  let parsed: unknown;
  try {
    parsed = JSON.parse(json);
  } catch {
    throw new Error(invalidJson);
  }
  const rows = isRecord(parsed) && "items" in parsed ? parsed.items : parsed;
  const list: unknown[] = Array.isArray(rows) ? rows : [rows];
  if (!list.length) throw new Error(invalidJson);
  return list.map((row, index) => {
    const invalid = new Error(invalidItem(index + 1));
    if (!isRecord(row) || (row.kind != null && row.kind !== "Equipment")) throw invalid;
    const source = "spec" in row ? row.spec : row;
    if (!isRecord(source) || typeof source.displayName !== "string" || !source.displayName.trim()) {
      throw invalid;
    }
    const spec: EquipmentSpec = { displayName: source.displayName.trim(), groupName };
    for (const field of ["specification", "description", "url", "cover"] as const) {
      const text = source[field];
      if (text == null) continue;
      if (typeof text !== "string") throw invalid;
      spec[field] = text;
    }
    if (!validLink(spec.url) || !validLink(spec.cover)) throw invalid;
    if (source.deviceType != null) {
      const option = deviceTypeOptions.value.find(({ value }) => value === source.deviceType);
      if (!option) throw invalid;
      spec.deviceType = option.value;
    }
    if (source.status != null) {
      const option = statusOptions.value.find(({ value }) => value === source.status);
      if (!option) throw invalid;
      spec.status = option.value;
    }
    if (source.featured != null) {
      if (typeof source.featured !== "boolean") throw invalid;
      spec.featured = source.featured;
    }
    const priority = source.priority;
    if (priority != null) {
      if (
        typeof priority !== "number" ||
        !Number.isInteger(priority) ||
        priority < -2147483648 ||
        priority > 2147483647
      )
        throw invalid;
      spec.priority = priority;
    }
    if (source.attributes != null) {
      if (!Array.isArray(source.attributes)) throw invalid;
      const attributes = source.attributes.map((entry: unknown) => {
        if (!isRecord(entry) || typeof entry.label !== "string" || typeof entry.value !== "string")
          throw invalid;
        return { label: entry.label, value: entry.value };
      });
      try {
        spec.attributes = prepareAttributes(attributes);
      } catch {
        throw invalid;
      }
    }
    return spec;
  });
}
