import { setComponentsLocale } from "@halo-dev/components";
import { beforeEach, describe, expect, it } from "vitest";
import {
  missingPresetAttributes,
  prepareAttributes,
  attachmentSpec,
  deviceTypeLabel,
  deviceTypeOptions,
  parseEquipmentList,
  statusOptions,
  validLink,
} from "../equipment";

beforeEach(() => setComponentsLocale("zh-CN"));

describe("equipment configuration editing", () => {
  it("adds missing preset fields without overwriting custom values or order", () => {
    const existing = [
      { label: "  处理器  ", value: "Intel Core i9-14900K" },
      { label: "散热", value: "风冷" },
    ];
    const snapshot = structuredClone(existing);
    const additions = missingPresetAttributes("desktop", existing);
    expect(additions.map((field) => field.label)).not.toContain("处理器");
    expect(additions.map((field) => field.label)).toContain("显卡");
    expect(existing).toEqual(snapshot);
    expect(missingPresetAttributes("desktop", [...existing, ...additions])).toEqual([]);
  });

  it("offers fields suitable for phones and standalone operating systems", () => {
    expect(missingPresetAttributes("phone", []).map((field) => field.label)).toContain("相机");
    expect(missingPresetAttributes("system", []).map((field) => field.label)).toContain("桌面环境");
    expect(missingPresetAttributes("other", [])).toEqual([]);
  });

  it("trims entries and drops blank rows while preserving order, newlines and duplicate labels", () => {
    expect(
      prepareAttributes([
        { label: " ", value: "\n" },
        { label: " 硬盘 ", value: " KIOXIA 1 TB " },
        { label: "硬盘", value: "TOPMORE 2 TB\nNVMe SSD" },
      ]),
    ).toEqual([
      { label: "硬盘", value: "KIOXIA 1 TB" },
      { label: "硬盘", value: "TOPMORE 2 TB\nNVMe SSD" },
    ]);
  });

  it.each([
    { label: "内存", value: " " },
    { label: " ", value: "48 GB" },
  ])("rejects partly filled rows instead of losing entered data", (attribute) => {
    expect(() => prepareAttributes([attribute])).toThrow("第 1 项参数需要同时填写名称和内容");
  });
});

describe("equipment imports", () => {
  it("supports all attachment formats, including URLs without a MIME type", () => {
    expect(
      attachmentSpec(
        {
          apiVersion: "storage.halo.run/v1alpha1",
          kind: "Attachment",
          metadata: { name: "file" },
          spec: { displayName: " Desktop.webp ", mediaType: "image/webp" },
          status: { permalink: "/files/a.webp" },
        },
        "daily",
      ),
    ).toEqual({ displayName: "Desktop", groupName: "daily", cover: "/files/a.webp" });
    const url = "/files/%E6%89%8B%E6%9C%BA.jpg?width=800#image";
    expect(attachmentSpec(url, "daily")).toEqual({
      displayName: "手机",
      groupName: "daily",
      cover: url,
    });
    expect(attachmentSpec({ url: "https://example.org/", alt: " " }, "daily").displayName).toBe(
      "装备",
    );
    expect(attachmentSpec({ url: "/photo", alt: "Phone" }, "daily").displayName).toBe("Phone");
    expect(() => attachmentSpec({ url: "/file", mediaType: "video/mp4" }, "daily")).toThrow();
    expect(() => attachmentSpec({ url: "" }, "daily")).toThrow();
  });

  it("round trips ordered specs and imports only whitelisted fields into the target group", () => {
    const spec = {
      displayName: "Desktop",
      groupName: "old",
      deviceType: "desktop",
      status: "standby",
      featured: false,
      priority: -8,
      url: "/my-pc",
      cover: "https://example.com/pc",
      description: "line 1\nline 2",
      specification: "i9",
      attributes: [
        { label: "disk", value: "A\nB" },
        { label: "disk", value: "C" },
      ],
    };
    const resource = {
      kind: "Equipment",
      metadata: { name: "no-copy" },
      spec: { ...spec, type: "image/png" },
    };
    const expected = { ...spec, groupName: "daily" };
    for (const doc of [resource, [spec], [resource], { items: [resource] }]) {
      expect(parseEquipmentList(JSON.stringify(doc), "daily")).toEqual([expected]);
    }
  });

  it.each([
    { displayName: " " },
    { deviceType: "bad" },
    { status: "bad" },
    { featured: "false" },
    { priority: 1.5 },
    { priority: 2147483648 },
    { attributes: [{ label: "CPU", value: " " }] },
    { attributes: {} },
    { cover: "//external.example" },
    { description: 123 },
  ])("rejects a malformed entry at its index before importing %o", (fields) => {
    expect(() =>
      parseEquipmentList(
        JSON.stringify([{ displayName: "ok" }, { displayName: "bad", ...fields }]),
        "daily",
      ),
    ).toThrow("第 2 件");
  });

  it.each(["[]", "{", "null", '{"kind":"EquipmentGroup","spec":{"displayName":"Wrong"}}'])(
    "rejects %s",
    (text) => {
      expect(() => parseEquipmentList(text, "daily")).toThrow();
    },
  );

  it.each([
    "javascript:alert(1)",
    "//evil",
    "/%2fevil",
    "/%5Cevil",
    "https://",
    "/bad url",
    "/back\\slash",
    "/bad%",
  ])("rejects unsafe links %s", (link) => {
    expect(validLink(link)).toBe(false);
  });

  it("tracks the console locale in labels, options and presets", () => {
    expect(deviceTypeLabel()).toBe("其他装备");
    expect(deviceTypeOptions.value[0].label).toBe("台式电脑");
    setComponentsLocale("en");
    expect(deviceTypeLabel("desktop")).toBe("Desktop");
    expect(deviceTypeOptions.value[0].label).toBe("Desktop");
    expect(statusOptions.value[0].label).toBe("In use");
    expect(missingPresetAttributes("phone", [])[0].label).toBe("Model");
  });
});
