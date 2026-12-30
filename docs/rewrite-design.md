# han-equipment 重写设计

**目标运行环境为 Halo 2.28.1。** Phase 2 在 Phase 1 的资源契约上增加分组协调器、写入校验、索引和按需加载。Phase 3 重写控制台列表和主题样式，沿用 Phase 2 的查询和资源写入端点。Phase 4 用真实的 Halo 实例验证从 2.0.0 升级到 `2.1.0`。启用插件将回填分组计数和 Finalizer，删除分组会异步删除其中的装备。升级前请备份两类资源和配置。

## 1. 不变的契约

Halo 2.28.1 的 `ExtensionStoreUtil.buildStoreName` 按组、复数资源名和 `metadata.name` 生成存储键。迁移 Java 包到 `io.github.hanserwei.equipment` 保持以下两个键空间和资源类型不变。

| GVK 的公共部分 | Kind | 复数 / 单数 | 现有键前缀 |
| --- | --- | --- | --- |
| `equipment.hanserwei.github.io/v1alpha1` | `Equipment` | `equipments` / `equipment` | `/registry/equipment.hanserwei.github.io/equipments/` |
| `equipment.hanserwei.github.io/v1alpha1` | `EquipmentGroup` | `equipmentgroups` / `equipmentgroup` | `/registry/equipment.hanserwei.github.io/equipmentgroups/` |

- 装备的 `spec` 保留 `displayName`、`specification`、`description`、`cover`、`deviceType`、`status`、`featured`、`attributes`、`url`、`priority` 和 `groupName`。参数为有序的 `{label, value}[]`，重复名称和多行值都有效。
- 分组的 `spec` 保留 `displayName`、`description` 和 `priority`。`status.equipmentCount` 由协调器统计未删除成员并持久化。关联键始终是 `Equipment.spec.groupName == EquipmentGroup.metadata.name`，修改显示名不影响关联。
- 保留 `metadata.name`、版本、标签、注解及其他组件的 finalizer。读取旧记录时不把缺省的可选字段持久化，不把显示用 VO 传给写客户端。
- 插件 ID 为 `han-equipment`。设置和配置分别为 `han-equipment-settings`、`han-equipment-configmap`。保持 `base.title` 和 `base.pageSize`。表单与路由缺省值均为“装备”和 20。旧版明确保存的 10 仍生效，只有缺失或无效配置采用兜底。兼容整数和整数字符串，非正数、小数、空值回退至 20，大于 Halo 分页上限时按 1,000 读取。表单使用 `required|number`。
- 资源 API 为 `/apis/equipment.hanserwei.github.io/v1alpha1`。控制台前缀为 `/apis/console.api.equipment.hanserwei.github.io/v1alpha1`，公开前缀为 `/apis/api.equipment.hanserwei.github.io/v1alpha1`。两者保留 `GET /equipments`、`GET /equipmentgroups` 和 `ListResult` 分页结构。控制台还保留 `DELETE /equipmentgroups/{name}`。OpenAPI 聚合三个前缀，分组列表和装备列表使用不同的操作 ID。

### 主题

`@Finder("hanEquipmentFinder")` 保留如下签名，参数类型包含装箱的 `Integer`。

```java
Flux<EquipmentVo> listAll();
Mono<ListResult<EquipmentVo>> list(Integer page, Integer size);
Mono<ListResult<EquipmentVo>> list(Integer page, Integer size, String group);
Flux<EquipmentVo> listBy(String group);
Flux<EquipmentGroupVo> groupBy();
```

`/equipments` 和 `/equipments/page/{page}` 支持 `?group=资源名`。页码从 1 开始，翻页链接保留分组。优先使用主题的 `equipments.html`，否则使用插件模板。视图模型保留 `title`、`_templateId`、`groups` 和 `equipments`。分组列表 `groups` 包含全量 `group.equipments`，`equipments` 是带上下页 URL 的分页结果。两个变量分别通过 Thymeleaf `LazyContextVariable` 在首次读取时加载，保留请求的 Reactor 上下文并缓存到本次渲染结束。内置片段只访问完整分组，分页主题可以只访问分页结果。

| 可复用资源 | 用途 |
| --- | --- |
| `plugin:han-equipment:modules/equipment :: list(groups)` | 分组列表和空状态 |
| `plugin:han-equipment:modules/card :: card(equipment)` | 装备卡片，保留 `deviceTypeLabel`、`statusLabel`、`link` |
| `plugin:han-equipment:modules/icon :: icon(type)` | 无封面时的设备图标 |
| `plugin:han-equipment:modules/style` | 通过反向代理加载 `/plugins/han-equipment/assets/static/equipment.css` |

## 2. 计数与级联删除

`EquipmentGroupWatcher` 先订阅变更，再从索引读取存量分组名称。分组和装备事件共用 Halo 的去重队列。装备新增、删除时协调所属组，移组时协调新旧两组。协调器按组名和未删除条件执行 `countBy`，仅当计数或 Finalizer 变化时才更新分组。计数异步收敛，写入后立即读取可能短暂看到上一次的值。

新分组在标准 API 写入时携带 `equipment.hanserwei.github.io/group-cleanup`。若旧分组在启动回填前被删除，Console 在删除请求中附上标记，标准资源 API 在交给 Halo 删除前补写标记。两条路径都返回已标记删除的父组，后续由同一个 `EquipmentGroupReconciler` 清理。Halo 的 GC 在所有 Finalizer 移除后回收资源。

| 控制器读取的状态 | 处理与结束条件 |
| --- | --- |
| 分组不存在 | 结束。旧队列中的名称不能触发删除装备 |
| 分组正常 | 必要时一次补齐标记和有效成员数量，保留业务字段及其他组件的标记 |
| 分组删除中且有本插件标记 | 按组名和未删除条件，始终取资源名升序的第一页，最多 100 条。逐条重读，确认仍属该组且未删除后，用当前版本请求删除 |
| 有成员仍在删除中 | 用只含组名的 `countBy` 等待全部关联记录由 GC 回收。更新有效成员数量，延迟重新排队 |
| 成员已清空 | 重读并核对分组的创建时间、删除时间和版本，再次确认计数为零。只移除本插件的 Finalizer |
| 升级前已在删除且缺少本插件标记 | 不追补删除标记，发现关联成员时记录组名和数量供人工核查，避免追溯删除 |

- `GroupWriteGuard` 在校验分组前登记正在写入的装备。删除中的分组不接受新增或移入。协调器在仍有已登记写入时保留标记。此机制作用于单个 Halo 进程内的 HTTP 请求。
- 版本冲突和暂时失败交由 Halo 控制器退避重试。重启后根据存量分组继续清理。不会自动删除历史孤儿装备或附件库文件。
- 插件停用不会清空数据。降级前需等待删除完成，并核查已绑定的标记。旧版插件无法完成本版本的 Finalizer 清理。

## 3. 排序方向与升级提示

旧控制台拖拽按从 0 开始的数组下标写入 `spec.priority`。旧主题中装备按升序排列，分组比较器采用降序。优先级 0、1、2 的三个分组，在控制台显示 A、B、C，在主题显示 C、B、A。Phase 1 用索引保留这个主题方向，并让控制台把排序交给服务端后再分页。

**优先级小的排在前面。** 默认排序按 `spec.priority ASC`、`metadata.creationTimestamp DESC`、`metadata.name ASC`。优先级未填时索引取 0，保留历史负数和相同优先级。名称作为最后一项保证跨页结果稳定。Finder、主题、公开 API 和控制台共用默认规则，显式指定的有效 API 排序优先并补齐稳定的次序。控制台仅允许管理角色在无搜索和筛选条件、未勾选且列表可用时拖拽。分页拖拽先分批读取完整分组，核对总数、资源名、当前页位置和版本，再从 `(page - 1) * size` 处替换当前页。按全组位置从零连续编号，只更新优先级发生变化的资源，避免旧值并列或跳号导致页间碰撞。发现删除中记录、分页重复或当前页变化时放弃本次重排并刷新。分组排序同样基于完整列表。单条写入使用资源版本，多个请求之间不保证事务原子性。

**升级时保留原始优先级。** 旧主题分组顺序可能反转，装备次序保持升序。建议管理员先导出分组的名称、版本和优先级，预览新次序。接受控制台次序时无需操作。要保留旧主题观感时，按旧主题的完整排序结果在控制台重新排列并确认保存。禁止启动时批量取反或重排，避免反复升级再次反转、破坏同值顺序或覆盖并发变更。回退时若已手动重排，按备份和最新资源版本恢复优先级。

## 4. 查询和索引

`EquipmentPlugin.start()` 注册两个 Scheme，`stop()` 仅注销。Halo 已提供 `metadata.name`、`metadata.creationTimestamp`、`metadata.deletionTimestamp` 索引。以下业务索引均为非唯一的单值索引。

| 类型 | 索引 | 类型与缺省 | 用途 | 阶段 |
| --- | --- | --- | --- | --- |
| Equipment | `spec.groupName` | String，缺失为 null | 分组筛选、成员计数、级联 | Phase 1 |
| Equipment | `spec.displayName` | String，缺失为 null | 关键词包含查询 | Phase 1 |
| 两种资源 | `spec.priority` | Integer，缺失为 0 | 服务端排序与分页 | Phase 1 |
| EquipmentGroup | `spec.displayName` | String，缺失为 null | 分组关键词查询 | Phase 2 |
| Equipment | `spec.deviceType` | String，缺失为 null | 按设备分类筛选，展示回退不写回 | Phase 2 |
| Equipment | `spec.status` | String，缺失为 null | 使用状态等值筛选 | Phase 2 |
| Equipment | `spec.featured` | Boolean，缺失为 false | 重点展示筛选 | Phase 2 |

不索引长文、封面、链接、参数数组或动态计数。索引函数容忍空 `spec`。以后改变同名索引的取值语义时递增 `IndexSpecBuilder.version`，让 Halo 使旧快照失效。新增索引不要求修改 JSON 记录。

- 公开 API 和 Finder 使用 `ReactivePresentationExtensionClient`。控制台和删除操作使用 `ReactiveExtensionClient`。保留 Halo 的标签与字段选择器，用 `ListOptions.builder(...).andQuery(...)` 叠加过滤条件。
- 列表用 `listBy` 完成分页，公开读取排除正在删除的记录。Console 和公开分组列表直接使用持久化计数，每页一次索引查询。分组公开 API 不内嵌装备。Console 保留删除中的记录供状态展示。
- 两种资源均支持 `keyword` 搜索显示名，空白关键词忽略。装备还支持 `group`、`deviceType`、`status`、`featured` 组合筛选。布尔参数接受 `true` 或 `false`。非法枚举、布尔值、分页值或不支持的排序字段返回 400。
- Finder 全量方法使用 `listAll(Class, ListOptions, Sort)`。Halo 的 `PageRequestImpl` 最多返回 1,000 条，不能用超大页替代全量查询。`groupBy()` 先读取有效分组，再按这些组名一次取回装备，按组名归集并保留组内顺序。计数使用本次实际归集的成员数，空组为 0。没有分组时跳过成员查询。内存用量与完整页面的数据量成正比。大列表主题优先使用分页方法。

## 5. 服务端校验

在写入前校验新建、更新以及应用补丁后的完整资源，包含 JSON Patch 的跨组移动。对历史数据先做只读盘点。旧记录缺可选字段可读、可保存。不要在启动、读取、删除或仅更新 finalizer 时强制改写旧字段。

| 字段或行为 | 规则 |
| --- | --- |
| 两种资源的 `spec.displayName` | 新建或修改时必填，去除首尾空白后非空，允许重名。资源名、版本与 GVK 由 Halo 约束 |
| `groupName` | 必填且不含空白，按分组资源名精确查找，目标必须存在且未删除。新增和移动时重查目标，禁止按显示名猜测 |
| `deviceType` / `status` | 可缺省。前者允许 `desktop`、`laptop`、`phone`、`tablet`、`peripheral`、`system`、`other`。后者允许 `in-use`、`standby`、`retired` |
| `featured` / `priority` | 可缺省。分别接受布尔值和 32 位整数。保留明确的 false、0、负数和并列值 |
| `attributes` | 缺省或空数组有效。每项是对象，`label` 和 `value` 均为非空白字符串。保留重复项、顺序和内部换行。服务端移除空行及 null 项，拒绝残缺项并标明下标 |
| `specification` / `description` | 可选纯文本，保留内部换行，主题用 `th:text` 转义。禁止把内容解释为 HTML |
| `url` / `cover` | 允许空值、含有效主机的 HTTP(S) 地址和单斜杠开头的站内路径。拒绝协议相对地址、控制字符、反斜杠、非法 URI 和其他协议。只校验格式，不请求外部地址。公开 API 和主题展示时同时过滤历史无效链接及封面 |
| `status.equipmentCount` | 由服务端计算，忽略客户端提供的统计值。控制台更新避免把过期计数当作事实 |
| `base` | 路由在读取时沿用上文的标题及页大小缺省策略 |

`EquipmentWriteFilter` 实现 Halo 的 `AfterSecurityWebFilter`，仅处理这两类资源的标准写入路径。Console 表单、批量新增和移动都使用这些路径。POST 和 PUT 会转发清理后的文档。JSON Patch 先合并到当前文档并校验，再将带原版本的完整结果交给 Halo 补丁处理器。资源身份、权限、持久化和乐观锁仍由 Halo 处理。

字段或引用错误返回 400，目标正在删除或版本冲突返回 409。直接调用 Halo 内部客户端的写入不会经过 HTTP 过滤器。协调器负责回填和级联，不会在启动时批量改写历史装备的字段。

## 6. 权限、构建与验收

- 匿名角色只对公开分组授予 `get/list`。查看角色授予 `plugin:han-equipment:view`，管理角色依赖查看角色并授予 `plugin:han-equipment:manage`。三个 Role 都有说明。Console 通过 `utils.permission.has` 控制编辑弹窗、附件新增、勾选、移动、删除和两类拖拽。权限决定由 Halo 执行。
- `ui/` 使用 Halo 2.28.0 套件、Vue 3 和 Rsbuild，JAR 中的 `ui/ui-plugin.json` 和兼容路径 `console/ui-plugin.json` 及其入口、样式、分块均来自同一份构建产物，归档检查逐个比对。UnoCSS 挂载语义色映射，关闭全局预设样式，组件 CSS 引用 `--ui-color-*`，随宿主色彩方案变化。中英文文案位于 `ui/src/locales/`，跟随 Halo 组件库语言。公开主题 CSS 独立于 Console 运行，颜色、间距和圆角可用 `--han-eq-*` 覆盖。`static/equipment-icons.svg` 是两端共用的设备图标集。
- `ui/src/api/equipment.ts` 管理类型化查询、资源写入、分页读取和重排。`api/queries.ts` 统一管理 Vue Query 键、删除轮询和缓存失效。编辑装备仅更新装备查询，新建、移组与批量删除同时使分组计数失效。关闭弹窗不会再次刷新。清单格式和导入行为见 [README](../README.md#控制台)。
- 构建和发布检查见 [README](../README.md)。测试覆盖旧 JSON 回读、GVK、索引注册、计数和级联、写入与补丁校验、OpenAPI 参数、主题片段、按需分页、1,001 条成员、角色边界、表单与归档。示例记录见 [desktop.json](examples/desktop.json)。
- [迁移回归](../ui/e2e/migration.mjs)在独立 Halo 2.28.1 实例安装 2.0.0，写入五组历史数据并升级。用标准资源 API 对比完整装备、分组字段和元数据，检查计数回填与重新启用。在空组中新增装备后，对照 Console、公开 API 和匿名页面，验证暗色模式与链接过滤。通过标准 API 删除含两件装备的分组，等待父组与成员回收并逐条核对其他资源。
- 站点验收可用脱敏备份进一步验证自定义主题、角色配置、并发移组和回滚。生产发布前保留原 JAR、两类资源和配置的可恢复备份，避免以卸载重装执行升级。
