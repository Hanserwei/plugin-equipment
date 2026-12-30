# han-equipment

在 Halo Console 管理电脑、手机、外设和操作系统，访客可在 `/equipments` 浏览分组、图片、使用记录与配置参数。**2.1.0 需要 Halo 2.28.0 或更高版本**，升级回归测试使用 Halo 2.28.1。

[下载 2.1.0](https://github.com/Hanserwei/plugin-equipment/releases/tag/v2.1.0) · [发布说明](docs/releases/2.1.0.md) · [主题适配](docs/theme-integration.md) · [设计与兼容性](docs/rewrite-design.md) · [反馈问题](https://github.com/Hanserwei/plugin-equipment/issues)

## 安装与升级

1. 下载 `han-equipment-2.1.0.jar` 和同名 `.sha256` 文件，放在同一目录，执行 `sha256sum -c han-equipment-2.1.0.jar.sha256`。
2. 新用户在 Console 的「插件」中本地安装 JAR 并启用。已有 **han-equipment 2.0.0** 的站点，请先备份站点、两类资源、插件配置与旧 JAR，再通过原插件的升级入口上传新包。请勿先卸载或重复导入。
3. 进入「Han 装备」，查看分组数量和装备参数，再以访客身份打开 `/equipments`。首次使用时，先新建分组，再添加装备。

**分组排序 Bug 已修复。请老用户升级后核对一次分组顺序。** 2.0.0 的控制台按优先级升序排列，前台却按降序展示分组。例如优先级为 0、1、2 的 A、B、C 组，前台会从 C、B、A 改为 A、B、C。现在控制台、公开 API、Finder 和内置页面统一按 `spec.priority` 从小到大排列，缺省按 0 处理。优先级相同时，新建的排在前面，创建时间也相同则按 `metadata.name` 升序。升级保留原值。如需调整，在控制台拖拽分组，然后刷新前台。自定义主题请移除旧的反转逻辑。内置页面仍隐藏空组。

- **历史数据**　沿用 `Equipment`、`EquipmentGroup` 和原有配置。启用后 Reconciler 自动为正常分组补齐清理标记和 `status.equipmentCount`，只统计未删除的装备。分组资源版本会更新，装备参数、关联和优先级保持原样。计数异步更新，刚写入时可能需要稍后刷新。
- **删除行为**　从 Console 或标准 Extension API 删除分组，都会异步删除组内装备。若要保留装备，请先移组。附件库中的文件会保留。降级前请等待删除完成并检查 Finalizer，2.0.0 无法完成新版的清理流程。
- **插件标识**　以上升级方式仅适用于 `han-equipment`。原 `equipment` 插件使用独立的资源空间，两者共用 `/equipments`，切换前请停用原插件并单独迁移数据。

## 控制台

查看角色可按分组浏览，按装备名称搜索，并组合筛选设备类型、使用状态和精选标记。切换分组、筛选条件或每页条数时回到第一页。控制台文案跟随 Halo 的语言设置，支持简体中文和英语。

管理角色可在分组标题旁新增装备，或通过更多操作从附件库、JSON 批量新增。编辑时可按类型补齐常用参数，已有值会保留。用手柄或上下箭头调整参数顺序。

- **导出本组 JSON** 包含当前分组所有未删除装备的 `EquipmentSpec` 数组，忽略搜索、筛选和翻页。文件不包含附件本体、资源名、版本、标签和注解。
- **导入 JSON** 支持上述数组、[单条装备资源](docs/examples/desktop.json)、资源数组和带 `items` 的列表。先检查整份文件，再确认新增数量。所有记录都写入当前分组并生成新资源名，重复导入会创建副本。导入失败时请先检查成功的记录，避免重复新增。
- **拖拽排序** 在清空筛选和勾选后可用。跨页排序时按全组位置连续编号，已有重复、负数或跳号可能一起被修正。保存仅更新优先级变化的记录。批量写入由多个资源请求组成，发生冲突时请核对刷新后的顺序。

公开接口和控制台列表都支持 `keyword`。装备列表可组合 `group`、`deviceType`、`status` 和 `featured`，例如 `/apis/api.equipment.hanserwei.github.io/v1alpha1/equipments?group=daily-devices&deviceType=desktop&status=in-use&featured=true`。

## 本地验证

使用 JDK 21、Node.js 24.15+、pnpm 11.25.0 和 Python 3.9+。Gradle Wrapper 会按锁文件安装前端依赖。

```bash
./gradlew clean check verifyPluginArchive verifyReleaseScripts
RELEASE_TAG=v2.1.0 python3 -B scripts/check-release.py
(cd build/libs && sha256sum --check han-equipment-2.1.0.jar.sha256)
```

`check` 包含 Java 与 Thymeleaf 测试、Console 类型检查、测试、lint 和发布脚本验证。归档检查覆盖 JAR 名称、`plugin.yaml`、组件索引、`console/ui-plugin.json`、`ui/ui-plugin.json` 及各自的入口、样式和分块。通过后在 `build/libs` 生成校验文件。模板预览位于 `build/reports/equipment-preview.html`。

### 真实升级回归

在包含历史提交的 Linux 工作副本中完成上面的构建后运行以下命令。需要 Bash、Git、curl、tar 和 Chromium 运行库。

```bash
pnpm --dir ui exec playwright install --only-shell chromium
./scripts/test-migration.sh
```

脚本从提交 `9dd81c0` 构建 2.0.0，下载并校验 Halo 2.28.1，在临时目录和本机随机端口启动独立的 H2 站点。测试通过旧插件写入[历史样本](ui/e2e/legacy.json)，原地升级后检查回填、重启、前后台顺序、链接、亮暗切换和标准 API 级联删除。退出时清理临时站点。已有本地文件可分别设置 `LEGACY_JAR` 和 `HALO_JAR`。CI 独立运行这项测试，GitHub Release 附件由 [CD 流程](docs/releasing.md) 上传。

## 主题接入

插件保留 `/equipments`、`/equipments/page/{page}`、`hanEquipmentFinder` 和原有模块路径。主题可在页面头部和主体分别使用以下片段。主题覆盖模板时仍能直接读取路由的 `groups`。

```html
<th:block th:replace="~{plugin:han-equipment:modules/style}"></th:block>
<th:block th:replace="~{plugin:han-equipment:modules/equipment :: list(groups=${groups})}"></th:block>
```

直接访问静态样式可使用 `/plugins/han-equipment/assets/static/equipment.css`。`groups` 和 `equipments` 各自在模板首次使用时加载。内置模板只读取 `groups`，分页主题可单独读取 `equipments`。

设备图标由控制台和主题共用 `/plugins/han-equipment/assets/static/equipment-icons.svg`。样式默认尝试 Halo、常见主题与旧版 `--heo-*` 变量。未指定亮暗模式时跟随系统。可在主题样式中直接覆盖 `--han-eq-*`，例如只修改装备清单的强调色与卡片圆角。

```css
.equipment-showcase {
    --han-eq-accent: light-dark(#126969, #78d8cd);
    --han-eq-radius: 12px;
}
```

自定义卡片优先使用 `equipment.link` 和 `equipment.cover`，历史无效地址会被过滤。完整用法见[主题适配指南](docs/theme-integration.md)。

## 来源与许可

项目由 [Hanserwei](https://github.com/Hanserwei) 独立维护，基于困困鱼的 [plugin-equipment](https://github.com/chengzhongxue/plugin-equipment) 继续开发，遵循 [GPL-3.0](LICENSE)。可查阅 [2.0.0 架构图](docs/diagrams/equipment.svg) 和[新版设计](docs/rewrite-design.md)。
