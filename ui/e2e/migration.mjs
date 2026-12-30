import assert from "node:assert/strict";
import { randomBytes } from "node:crypto";
import { createReadStream } from "node:fs";
import { setTimeout as delay } from "node:timers/promises";
import { chromium } from "playwright";
import legacy from "./legacy.json" with { type: "json" };

const [, , port, oldJar, candidate, version] = process.argv;
assert.match(port, /^\d+$/);
const baseURL = "http://127.0.0.1:" + port;
const plugins = "/apis/api.console.halo.run/v1alpha1/plugins";
const apiVersion = "equipment.hanserwei.github.io/v1alpha1";
const resources = "/apis/" + apiVersion;
const groups = resources + "/equipmentgroups";
const items = resources + "/equipments";
const cleanup = "equipment.hanserwei.github.io/group-cleanup";

async function request(api, path, options = {}) {
  const response = await api.fetch(path, { ...options, maxRedirects: 0 });
  if (!response.ok()) {
    throw new Error(
      `${options.method ?? "GET"} ${path}: ${response.status()} ${await response.text()}`,
    );
  }
  if (response.status() !== 204) return response.json();
}

// Wait on persisted state, never a fixed delay after an upload, watch event or delete.
async function eventually(check) {
  const deadline = Date.now() + 60_000;
  for (;;) {
    try {
      return await check();
    } catch (error) {
      if (!(error instanceof assert.AssertionError) || Date.now() >= deadline) throw error;
      await delay(250);
    }
  }
}

async function setup(page) {
  const username = "testadmin";
  const password = randomBytes(16).toString("hex") + "Aa1!";
  await request(page.request, "/system/setup", {
    method: "POST",
    form: {
      username,
      password,
      email: "admin@example.com",
      siteTitle: "Migration",
      language: "zh-CN",
      externalUrl: baseURL,
    },
  });
  await page.goto("/login");
  await page.fill("#username", username);
  await page.fill("#plainPassword", password);
  await page.click("#login-form button[type=submit]");
  await page.waitForURL((url) => !url.pathname.startsWith("/login"));
}

async function upload(api, path, jar) {
  return request(api, plugins + path, {
    method: "POST",
    multipart: { file: createReadStream(jar) },
  });
}

async function setEnabled(api, enable) {
  const plugin = await request(api, plugins + "/han-equipment/plugin-state", {
    method: "PUT",
    data: { enable, async: false },
  });
  if (enable) assert.equal(plugin.status.phase, "STARTED");
  return plugin;
}

async function create(api, kind, value) {
  return request(api, kind === "EquipmentGroup" ? groups : items, {
    method: "POST",
    data: { apiVersion, kind, ...value },
  });
}

async function snapshot(api, path) {
  const result = await request(api, path);
  const byName = Object.fromEntries(result.items.map((item) => [item.metadata.name, item]));
  assert.equal(Object.keys(byName).length, result.total);
  return byName;
}

async function upgrade(api) {
  const installed = await upload(api, "/install", oldJar);
  assert.equal(installed.spec.version, "2.0.0");
  const old = await setEnabled(api, true);
  for (const group of legacy.groups) await create(api, "EquipmentGroup", group);
  for (const item of legacy.items) await create(api, "Equipment", item);
  await request(api, plugins + "/han-equipment/json-config", {
    method: "PUT",
    data: { base: { title: "旧版装备", pageSize: "10" } },
  });
  const before = await snapshot(api, groups);
  const original = await snapshot(api, items);
  for (const group of legacy.groups)
    assert.partialDeepStrictEqual(before[group.metadata.name], group);
  for (const item of legacy.items)
    assert.partialDeepStrictEqual(original[item.metadata.name], item);
  assert.equal(before.desk.status, undefined);
  assert.equal(before.audio.status?.equipmentCount, undefined);
  console.log("2.0.0 seeded with sparse resources, legacy fields and settings");

  await upload(api, "/han-equipment/upgrade", candidate);
  await eventually(async () => {
    const plugin = await request(api, "/apis/plugin.halo.run/v1alpha1/plugins/han-equipment");
    assert.equal(plugin.spec.version, version);
    assert.equal(plugin.status.phase, "STARTED");
    assert.notEqual(plugin.status.lastStartTime, old.status.lastStartTime);
  });

  const counts = { daily: 1, desk: 2, audio: 1, travel: 1, empty: 0 };
  const after = await eventually(async () => {
    const result = await snapshot(api, groups);
    for (const [name, count] of Object.entries(counts)) {
      assert.equal(result[name]?.status?.equipmentCount, count, name);
    }
    return result;
  });
  assert.deepEqual(Object.keys(after).sort(), Object.keys(before).sort());
  for (const [name, group] of Object.entries(before)) {
    const { metadata, status, ...rest } = after[name];
    const { version: updated, finalizers, ...identity } = metadata;
    const { version: prior, finalizers: others = [], ...oldIdentity } = group.metadata;
    assert.deepEqual(rest, { apiVersion, kind: "EquipmentGroup", spec: group.spec });
    assert.deepEqual(identity, oldIdentity);
    assert.deepEqual(status, { equipmentCount: counts[name] });
    assert.deepEqual(finalizers.toSorted(), [...others, cleanup].sort());
    assert.ok(updated > prior);
  }
  assert.deepEqual(await snapshot(api, items), original);
  await setEnabled(api, false);
  await setEnabled(api, true);
  assert.deepEqual(await snapshot(api, groups), after);
  assert.deepEqual(await snapshot(api, items), original);
  console.log("Counts, finalizers, business data and idempotent restart verified");
}

async function checkOrder(admin, visitor) {
  // The standalone template intentionally hides empty groups. Give the empty group
  // a member after verifying its zero backfill so all five rows can be compared.
  const api = admin.request;
  await create(api, "Equipment", {
    metadata: { name: "watch" },
    spec: { displayName: "手表", groupName: "empty" },
  });
  await eventually(async () => {
    assert.equal((await request(api, groups + "/empty")).status.equipmentCount, 1);
  });

  // travel is newer than audio. Its missing priority must sort as zero.
  const expected = ["desk", "travel", "audio", "daily", "empty"];
  const endpoint = "/apis/console.api." + apiVersion + "/equipmentgroups";
  const rows = [];
  for (const page of [1, 2, 3]) {
    rows.push(...(await request(api, endpoint + "?page=" + page + "&size=2")).items);
  }
  assert.deepEqual(
    rows.map((group) => group.metadata.name),
    expected,
  );
  const published = await request(visitor.request, "/apis/api." + apiVersion + "/equipmentgroups");
  assert.deepEqual(
    published.items.map((group) => group.metadata.name),
    expected,
  );

  await admin.goto("/console/han-equipments");
  const titles = admin
    .getByRole("table", { name: /^(分组|Groups)$/ })
    .locator(".entity-field-title");
  await titles.first().waitFor();
  const consoleTitles = await titles.allTextContents();
  assert.deepEqual(
    consoleTitles,
    rows.map((group) => group.spec.displayName),
  );

  const response = await visitor.goto("/equipments");
  assert.equal(response.status(), 200);
  assert.deepEqual(
    await visitor.locator(".equipment-group-title").allTextContents(),
    consoleTitles,
  );
  assert.equal(await visitor.locator("h1").textContent(), "旧版装备");
  assert.deepEqual(
    await visitor.locator(".equipment-group-count").allTextContents(),
    rows.map((group) => group.status.equipmentCount + " 件装备"),
  );
  console.log("Console, paged API, public API and /equipments agree:", consoleTitles.join(" → "));
}

async function checkPresentation(page) {
  const cards = page.locator(".equipment-card");
  assert.equal(await cards.count(), 6);
  const pc = cards.first();
  assert.equal(await pc.locator("h3").textContent(), "工作站");
  assert.deepEqual(await pc.locator("dt").allTextContents(), ["磁盘", "磁盘"]);
  assert.deepEqual(await pc.locator("dd").allTextContents(), ["1 TB", "2 TB\nNVMe"]);
  assert.equal(await pc.locator("a").getAttribute("rel"), "noopener noreferrer");
  assert.deepEqual(
    await cards.locator("a").evaluateAll((links) => links.map((a) => a.getAttribute("href"))),
    ["https://example.com/pc", "/archives/trip"],
  );
  assert.equal(await cards.locator("img").count(), 1);
  assert.equal(
    await pc.locator("img").getAttribute("src"),
    "/plugins/han-equipment/assets/logo.svg",
  );
  assert.equal(
    await cards.nth(1).locator(".equipment-card-description").textContent(),
    "<em>原样文本</em>",
  );
  assert.equal(await cards.locator("em").count(), 0);
  await page.waitForFunction(
    () => document.querySelector(".equipment-device-icon").getBBox().width > 0,
  );
  const published = await snapshot(page.request, "/apis/api." + apiVersion + "/equipments");
  for (const name of ["display", "phone"]) {
    const item = published[name];
    assert.equal(item.spec.url ?? item.link ?? null, null);
    assert.equal(item.spec.cover ?? item.cover ?? null, null);
  }
  console.log("Thymeleaf text, ordered attributes, icons and safe links verified");

  const palette = () =>
    pc.evaluate((element) => {
      const style = getComputedStyle(element);
      return [style.colorScheme, style.backgroundColor, style.color];
    });
  const light = await palette();
  assert.equal(light[0], "light");
  await page.emulateMedia({ colorScheme: "dark" });
  const dark = await palette();
  assert.equal(dark[0], "dark");
  assert.notEqual(dark[1], light[1]);
  assert.notEqual(dark[2], light[2]);
  await page.evaluate(() => {
    document.documentElement.dataset.theme = "light";
  });
  assert.deepEqual(await palette(), light);
  await page.emulateMedia({ colorScheme: "light" });
  await page.evaluate(() => {
    document.documentElement.dataset.theme = "dark";
  });
  assert.deepEqual(await palette(), dark);
  console.log("System and explicit dark/light CSS verified", light, dark);
}

async function checkRemoval(api) {
  const remainingItems = await snapshot(api, items);
  const remainingGroups = await snapshot(api, groups);
  delete remainingItems.pc;
  delete remainingItems.display;
  delete remainingGroups.desk;
  // Exercise the standard Extension route, not the plugin's Console DELETE.
  const deleting = await request(api, groups + "/desk", { method: "DELETE" });
  assert.ok(deleting.metadata.deletionTimestamp);
  assert.ok(deleting.metadata.finalizers.includes(cleanup));
  await eventually(async () => {
    for (const path of [groups + "/desk", items + "/pc", items + "/display"]) {
      assert.equal((await api.get(path)).status(), 404, path);
    }
  });
  assert.deepEqual(await snapshot(api, groups), remainingGroups);
  assert.deepEqual(await snapshot(api, items), remainingItems);
  console.log("Standard DELETE removed the group and both members, preserving all other resources");
}

const browser = await chromium.launch();
try {
  const admin = await browser.newPage({ baseURL, locale: "zh-CN" });
  const visitor = await browser.newPage({ baseURL, colorScheme: "light" });
  await setup(admin);
  await upgrade(admin.request);
  await checkOrder(admin, visitor);
  await checkPresentation(visitor);
  await checkRemoval(admin.request);
} finally {
  await browser.close();
}
