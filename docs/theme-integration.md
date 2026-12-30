# han-equipment 主题适配指南

适用于 **han-equipment 2.1.0**，需要 **Halo 2.28.0+**。访问 `/equipments` 或 `/equipments/page/{page}` 时，Halo 优先使用当前主题的 `equipments.html`，未提供时回退到插件内置模板。插件不会修改主题文件。

## 从 2.0.0 升级时请核对一次分组顺序

**2.1.0 修复了前台分组排序与 Console 相反的 Bug。** 2.0.0 的控制台拖动排序从 0 开始写入优先级，主题却按降序读取分组。现在控制台、Finder、公开 API 和内置页面共用以下默认顺序。

1. `spec.priority` 升序，缺省按 0，负数仍保留。
2. 同优先级按 `metadata.creationTimestamp` 降序，新建的分组在前。
3. 创建时间也相同时按 `metadata.name` 升序，跨页顺序稳定。

例如分组 A、B、C 的优先级分别为 0、1、2。原来前台显示 C、B、A，升级后显示 A、B、C。**升级不会重写优先级**，组内装备仍按升序展示。内置模板仅展示包含未删除装备的分组，空组仍可在 Console 维护。

请打开 Console 的「Han 装备」和访客页面 `/equipments` 对照一次。如果主题曾使用 `reverse()`、降序比较器或 CSS 反向布局来抵消旧行为，请移除这些处理，按 `groups` 原序遍历。希望保留旧页面顺序时，在 Console 拖动分组并刷新前台确认即可。无需重新导入数据或批量取反优先级。

## 复用卡片与样式

主题可以保留自己的导航、横幅和页脚。以 Hanlo 为例，在 `src/equipments.html` 修改源模板，然后通过主题的 `pnpm build` 生成 `templates/equipments.html`。如果主题曾使用独立的 `equipment` 插件，请同步检查可用性判断、片段、静态资源路径和 Finder。两个插件共用页面路由，数据空间独立。

### 在 head 中加载样式

```html
<th:block th:if="${pluginFinder.available('han-equipment', '>=2.1.0')}">
  <th:block th:replace="~{plugin:han-equipment:modules/style}"></th:block>
</th:block>
```

也可直接引用 `/plugins/han-equipment/assets/static/equipment.css?v=2.1.0`，升级时同步更新缓存版本。设备图标来自 `/plugins/han-equipment/assets/static/equipment-icons.svg`，请确保主题代理或缓存规则允许读取这两个文件。

### 在正文中渲染分组

```html
<th:block th:if="${pluginFinder.available('han-equipment', '>=2.1.0')}">
  <th:block th:replace="~{plugin:han-equipment:modules/equipment :: list(groups=${groups})}"></th:block>
</th:block>
```

将 `th:replace` 放在可用性判断里面，防止插件停用时仍解析片段。已接入 2.0.0 的主题可继续使用原片段路径。只使用两个版本均支持的功能时，可沿用 `>=2.0.0` 的判断。

### 亮暗模式

没有主题标记时，样式跟随系统的 `prefers-color-scheme`。在根节点或展示区域的祖先上设置 `data-theme="dark"`、`data-color-scheme="dark"`、`.dark` 或 `.color-scheme-dark` 可固定暗色，换成对应的 `light` 标记可固定亮色。主题可提供 Halo 的 `--ui-color-*` 或 Hanlo 的 `--heo-card-bg`、`--heo-fontcolor` 等变量，也可直接覆盖卡片变量。

```css
.equipment-showcase {
    --han-eq-bg: light-dark(#fff, #1b2129);
    --han-eq-text: light-dark(#182432, #edf2f7);
    --han-eq-accent: light-dark(#126969, #78d8cd);
    --han-eq-radius: 12px;
}
```

## 模板数据

路由保留 `title`、`_templateId` 和两个按需加载的变量。模板使用分组卡片时直接读取 `groups`，无需额外发起请求。

| 变量 | 用法 |
| --- | --- |
| `groups` | 全量分组，每个 `group.equipments` 包含该组可见装备，`group.status.equipmentCount` 为本次归集数量 |
| `equipments` | 当前页装备和上下页链接。`?group=资源名` 只筛选这份分页数据，翻页链接会保留筛选 |

在其他页面可调用 `${hanEquipmentFinder.groupBy()}`，也可使用 `listAll()`、`listBy(group)`、`list(page, size)` 或 `list(page, size, group)`。分组参数使用 `metadata.name`。Console 与公开分组接口返回的计数由 Reconciler 异步维护，写入后可能短暂滞后。

单件装备的业务字段位于 `equipment.spec`。

| 字段 | 类型 / 可选值 | 用途 |
| --- | --- | --- |
| `displayName` | 字符串 | 装备名称 |
| `deviceType` | `desktop`、`laptop`、`phone`、`tablet`、`peripheral`、`system`、`other` | 设备类型与默认图标 |
| `status` | `in-use`、`standby`、`retired` | 使用中、备用、已退役 |
| `featured` | 布尔值 | 重点展示的宽卡片 |
| `specification` | 字符串 | 简短概述，如“开发与日常游戏” |
| `description` | 字符串 | 使用感受，保留换行 |
| `attributes` | `{ label: string, value: string }[]` | 参数按数组顺序展示，内容允许换行、名称允许重复 |
| `cover` | 可选图片地址 | 不填时展示设备类型图标 |
| `url` | 可选链接 | 产品详情、介绍文章等 |
| `groupName` | 分组资源名称 | 所属分组 |
| `priority` | 整数，可缺省 | 组内展示顺序 |

Finder 和路由还提供 `equipment.deviceTypeLabel`、`equipment.statusLabel`、`equipment.link` 和 `equipment.cover`。链接和封面仅允许有效的 HTTP(S) 地址或以单个 `/` 开头的站内路径。历史无效值在公开视图中返回 `null`，原始记录保留。自定义模板请按空值隐藏链接或改用图标，使用 `th:text` 转义文本，外链添加 `rel="noopener noreferrer"`。

### 可复用的片段

```html
<!-- 完整分组列表，含空状态 -->
<th:block th:replace="~{plugin:han-equipment:modules/equipment :: list(groups=${groups})}"></th:block>

<!-- 单张卡片，复用上方引入的样式 -->
<th:block th:replace="~{plugin:han-equipment:modules/card :: card(equipment=${equipment})}"></th:block>

<!-- 单个类型图标 -->
<th:block th:replace="~{plugin:han-equipment:modules/icon :: icon(type=${equipment.spec.deviceType})}"></th:block>
```

## 由主题自行设计卡片

可以继续使用 `groups → group.equipments` 循环，读取以上字段。下面的参数表保留原始数组顺序。

```html
<dl th:if="${not #lists.isEmpty(equipment.spec.attributes)}">
    <div th:each="attribute : ${equipment.spec.attributes}">
        <dt th:text="${attribute.label}"></dt>
        <dd th:text="${attribute.value}"></dd>
    </div>
</dl>
```

使用 `th:text` 转义内容，不使用 `th:utext`。参数内容设置 `white-space: pre-line; overflow-wrap: anywhere`，卡片取消原有的固定描述高度、单行截断和绝对定位底栏。通过 `equipment.spec.featured == true` 决定是否跨列。以上处理已包含在推荐的插件卡片中。

## 验收

安装主题包后，用访客窗口核对分组顺序、重复参数、换行、链接和无封面图标。分别切换系统和主题的亮暗模式，确认卡片文字与背景都可读。开发时可查看[装备样本](examples/desktop.json)和构建生成的 `build/reports/equipment-preview.html`。真实升级回归的运行方法见 [README](../README.md#真实升级回归)。
