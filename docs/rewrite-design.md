# han-equipment 重写设计

**目标运行环境为 Halo 2.28.1。** Phase 1 建立可编译、可打包、可以旧数据样例回归的基线。构建版本暂定 `2.1.0-alpha.1`，用于区分线上 `2.0.0`。本文标为“拟议”的行为等 Phase 2 确认后再实现。

| 范围 | Phase 1 已落地 | 拟议变更 |
| --- | --- | --- |
| 存储 | 相同的插件 ID、GVK、字段、Setting 和 ConfigMap，启动只注册 Scheme 和既有索引 | 按查询需要扩展索引，保留原数据 |
| 删除 | 保留控制台已有的显式级联删除入口 | 由分组 Reconciler 统一处理控制台、资源 API 和批量删除 |
| 排序 | 保持旧主题分组降序、装备升序。控制台向服务端请求升序后分页 | 分组和装备统一升序，提前给出展示变化提示 |
| 校验 | 保留原有资源 Schema，修正设置缺省值和表单验证，保留模板转义和链接检查 | 在写入前校验字段、组引用和并发状态 |
| Console | Halo 2.28 语义色、查看与管理权限分离、中文文案集中管理 | 完整多语言文案与实际站点验收 |

本阶段没有启动或连接生产 Halo，没有批量更新优先级、回填字段、给分组加 finalizer 或自动删除孤儿装备。预览包用于隔离环境。**控制台中的删除按钮仍会实际删除数据。**

## 1. 不变的契约

Halo 2.28.1 的 `ExtensionStoreUtil.buildStoreName` 按组、复数资源名和 `metadata.name` 生成存储键。迁移 Java 包到 `io.github.hanserwei.equipment` 保持以下两个键空间和资源类型不变。

| GVK 的公共部分 | Kind | 复数 / 单数 | 现有键前缀 |
| --- | --- | --- | --- |
| `equipment.hanserwei.github.io/v1alpha1` | `Equipment` | `equipments` / `equipment` | `/registry/equipment.hanserwei.github.io/equipments/` |
| `equipment.hanserwei.github.io/v1alpha1` | `EquipmentGroup` | `equipmentgroups` / `equipmentgroup` | `/registry/equipment.hanserwei.github.io/equipmentgroups/` |

- 装备的 `spec` 保留 `displayName`、`specification`、`description`、`cover`、`deviceType`、`status`、`featured`、`attributes`、`url`、`priority` 和 `groupName`。参数为有序的 `{label, value}[]`，重复名称和多行值都有效。
- 分组的 `spec` 保留 `displayName`、`description` 和 `priority`。保留 `status.equipmentCount`，读取时按当前有效成员计算。关联键始终是 `Equipment.spec.groupName == EquipmentGroup.metadata.name`，修改显示名不影响关联。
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

`/equipments` 和 `/equipments/page/{page}` 支持 `?group=资源名`。页码从 1 开始，翻页链接保留分组。优先使用主题的 `equipments.html`，否则使用插件模板。视图模型保留 `title`、`_templateId`、`groups` 和 `equipments`。分组列表 `groups` 包含全量 `group.equipments`，`equipments` 是带上下页 URL 的分页结果。内置片段消费完整分组，分页大小作用于分页结果。

| 可复用资源 | 用途 |
| --- | --- |
| `plugin:han-equipment:modules/equipment :: list(groups)` | 分组列表和空状态 |
| `plugin:han-equipment:modules/card :: card(equipment)` | 装备卡片，保留 `deviceTypeLabel`、`statusLabel`、`link` |
| `plugin:han-equipment:modules/icon :: icon(type)` | 无封面时的设备图标 |
| `plugin:han-equipment:modules/style` | 通过反向代理加载 `/plugins/han-equipment/assets/static/equipment.css` |

## 2. 删除和级联策略（拟议）

**风险来源。** 旧控制台先删分组，再删其成员。只走资源 API 时会绕过级联，进程中断或部分写入失败也可能留下孤儿。当前阶段保留已有控制台行为，避免把未经确认的级联范围应用于生产数据。

**下一阶段使用单一删除流程。** 参考 `plugin-moments` 的 `Reconciler<Request>` 和 Halo 的 `GcReconciler`。Halo 删除先设置 `metadata.deletionTimestamp`，随后 GC 在 finalizer 为空时清理存储。分组控制器拟使用独立标记 `equipment.hanserwei.github.io/group-cleanup`。控制台删除端点届时只请求删除父组，继续返回被标记的分组。前端提示异步完成并保留二次确认。

| 控制器读取的状态 | 处理与结束条件 |
| --- | --- |
| 分组不存在 | 结束。禁止只凭旧队列里的名称删除任何装备，防止误删同名新组成员 |
| 分组正常 | 新建时确保标记随资源写入。控制器启动同步存量组，使用 `ExtensionUtil.addFinalizers` 补漏，只在标记变化时用当前版本更新 |
| 分组删除中且有本插件标记 | 按 `spec.groupName` 等值和 `metadata.deletionTimestamp IS NULL` 取首批有效成员，例如每批 100 条，按资源名升序。逐条重读成员，确认仍属该组、未被标记删除，再按当前版本请求删除 |
| 有成员已在删除中 | 不重复请求删除。通过只含组名的 `countBy` 确认全部成员已经由 GC 清理。非零则延迟重排队，不向后翻页跳过成员 |
| 成员已清空 | 重读父组并核对原创建时间、删除状态和版本，再次确认计数为零。仅移除本插件的标记，保留其他 finalizer，交由 Halo GC 完成删除 |
| 已在删除且缺少本插件标记 | 不追补删除标记，不追溯删除旧成员。记录需核查的组名与剩余关联数量，留待人工决定恢复、迁组或删除 |

- 切换时先验证存量分组标记覆盖率，再让控制台交出级联职责。新组写入与首次协调之间存在时间窗，必须验证通用 API 的创建、删除及批量删除路径。不能只依赖异步监听补标记。
- 同时拒绝向删除中的组新增或移入装备。跨资源读写存在竞争窗口，保留成员重读、版本冲突重试和最后的计数检查。发现孤儿时只报告，不自动清理。组内设备删除不影响附件库文件。
- 已不存在的成员视作成功。冲突或暂时失败时保留标记，重新读取后按有上限的退避时间重试。长期失败记录分组、成员、重试与错误类别，避免忙等或强制移除标记。重启依靠控制器启动同步续做。插件停用不会清空数据。引入标记后，降级前需先清空待处理删除并核查本插件标记，防止旧版本无法完成删除。
- WebFlux 端点使用反应式客户端。Halo 的同步协调工作线程按官方控制器模式使用 `ExtensionClient` 的索引接口，避免在请求线程阻塞。授权由 Halo 的角色与资源路由负责。

## 3. 排序方向与升级提示（拟议）

旧控制台拖拽按从 0 开始的数组下标写入 `spec.priority`。旧主题中装备按升序排列，分组比较器采用降序。优先级 0、1、2 的三个分组，在控制台显示 A、B、C，在主题显示 C、B、A。Phase 1 用索引保留这个主题方向，并让控制台把排序交给服务端后再分页。

**拟统一为小值靠前。** 默认排序按 `spec.priority ASC`、`metadata.creationTimestamp DESC`、`metadata.name ASC`。优先级未填时索引取 0，保留历史负数和相同优先级。名称作为最后一项保证跨页结果稳定。Finder、主题、公开 API 和控制台共用默认规则，显式指定的有效 API 排序优先并补齐稳定的次序。拖拽只有在具备管理权限、未搜索且当前数据完整时开放。分页局部数组不能直接从零覆盖整组优先级。

**提供迁移提示，不自动改数据。** 在切换版本的发行说明和首次管理页提示中说明旧主题顺序可能反转，装备次序保持升序。建议管理员先导出分组的名称、版本和优先级，预览新次序。接受控制台次序时无需操作。要保留旧主题观感时，按旧主题的完整排序结果在控制台重新排列并确认保存。禁止启动时批量取反或重排，避免反复升级再次反转、破坏同值顺序或覆盖并发变更。回退时若已手动重排，按备份和最新资源版本恢复优先级。

## 4. 查询和索引

`EquipmentPlugin.start()` 注册两个 Scheme，`stop()` 仅注销。Halo 已提供 `metadata.name`、`metadata.creationTimestamp`、`metadata.deletionTimestamp` 索引。以下业务索引均为非唯一的单值索引。新增项随相应筛选功能一起实现。

| 类型 | 索引 | 类型与缺省 | 用途 | 阶段 |
| --- | --- | --- | --- | --- |
| Equipment | `spec.groupName` | String，缺失为 null | 分组筛选、成员计数、级联 | 既有 |
| Equipment | `spec.displayName` | String，缺失为 null | 关键词包含查询 | 既有 |
| 两种资源 | `spec.priority` | Integer，缺失为 0 | 服务端排序与分页 | 既有 |
| EquipmentGroup | `spec.displayName` | String，缺失为 null | 分组关键词查询 | 拟新增 |
| Equipment | `spec.deviceType` | String，缺失为 null | 按设备分类筛选，展示回退不写回 | 拟新增 |
| Equipment | `spec.status` | String，缺失为 null | 使用状态等值筛选 | 拟新增 |
| Equipment | `spec.featured` | Boolean，缺失为 false | 重点展示筛选 | 拟新增 |

不索引长文、封面、链接、参数数组或动态计数。索引函数容忍空 `spec`。以后改变同名索引的取值语义时递增 `IndexSpecBuilder.version`，让 Halo 使旧快照失效。新增索引不要求修改 JSON 记录。

- 公开 API 和 Finder 使用 `ReactivePresentationExtensionClient`。控制台和删除操作使用 `ReactiveExtensionClient`。保留 Halo 的标签与字段选择器，用 `ListOptions.builder(...).andQuery(...)` 叠加过滤条件。
- 列表用 `listBy` 完成分页，公开读取排除正在删除的记录。分组分页仅为当前页调用带组名和未删除条件的 `countBy`。分组公开 API 返回计数，不内嵌整组装备。
- Finder 全量方法使用 `listAll(Class, ListOptions, Sort)`。Halo 的 `PageRequestImpl` 最多返回 1,000 条，不能用超大页替代全量查询。`groupBy()` 以两次有序索引读取组装完整分组，按组名归集装备并保留组内顺序，空组计数为 0。内存用量与完整页面的数据量成正比。大列表主题优先使用分页方法。

## 5. 服务端校验（拟议）

在写入前校验新建、更新以及应用补丁后的完整资源，包含 JSON Patch 的跨组移动。对历史数据先做只读盘点。旧记录缺可选字段可读、可保存。不要在启动、读取、删除或仅更新 finalizer 时强制改写旧字段。

| 字段或行为 | 规则 |
| --- | --- |
| 两种资源的 `spec.displayName` | 新建或修改时必填，去除首尾空白后非空，允许重名。资源名、版本与 GVK 由 Halo 约束 |
| `groupName` | 必填且不含空白，按分组资源名精确查找，目标必须存在且未删除。新增和移动时重查目标，禁止按显示名猜测 |
| `deviceType` / `status` | 可缺省。前者允许 `desktop`、`laptop`、`phone`、`tablet`、`peripheral`、`system`、`other`。后者允许 `in-use`、`standby`、`retired` |
| `featured` / `priority` | 可缺省。分别接受布尔值和 32 位整数。保留明确的 false、0、负数和并列值 |
| `attributes` | 缺省或空数组有效。每项是对象，`label` 和 `value` 均为非空白字符串。保留重复项、顺序和内部换行。前端可移除全空行，服务端拒绝残缺项并返回对应下标 |
| `specification` / `description` | 可选纯文本，保留内部换行，主题用 `th:text` 转义。禁止把内容解释为 HTML |
| `url` / `cover` | 允许空值、含有效主机的 HTTP(S) 地址和单斜杠开头的站内路径。拒绝协议相对地址、控制字符、反斜杠、非法 URI 和其他协议。只校验格式，不请求外部地址。读取历史无效链接时不输出跳转 |
| `status.equipmentCount` | 由服务端计算，忽略客户端提供的统计值。控制台更新避免把过期计数当作事实 |
| `base` | 保存时标题非空，页大小为 1 至 1,000 的整数。读取时沿用上文的缺省策略 |

静态约束通过 Halo 的 Scheme 与 OpenAPI Schema 表达。跨资源约束需在可写入口验证，不能只依靠前端表单或写入后的 Reconciler。Halo 2.28.1 的 `ExtensionValidator` 位于核心 `application` 模块，插件不依赖该内部实现。拟对插件写服务复用同一校验器，并在隔离环境验证 Halo 公开的 `AfterSecurityWebFilter` 是否覆盖原生资源写入路径、补丁合并及批量入口。保持 Halo 的原始请求体、鉴权、乐观锁及响应语义。若不能完整覆盖，明确区分资源 Schema 能保证的规则和受控写入口的额外检查，不能宣称任意内部客户端写入都已拦截。

字段错误拟返回 400 并标明字段路径，引用不存在的组给出明确的引用错误，正在删除的组和版本冲突返回 409。认证和权限错误由 Halo 处理。批量操作反馈失败项，禁止在未知结果下自动覆盖新版本。

## 6. 权限、构建与验收

- 匿名角色只对公开分组授予 `get/list`。查看角色授予 `plugin:han-equipment:view`，管理角色依赖查看角色并授予 `plugin:han-equipment:manage`。三个 Role 都有说明。Console 通过 `utils.permission.has` 控制编辑弹窗、附件新增、勾选、移动、删除和两类拖拽。权限决定由 Halo 执行。
- `ui/` 使用 Halo 2.28.0 套件、Vue 3 和 Rsbuild，ESM 清单位于 JAR 的 `ui/ui-plugin.json`。UnoCSS 挂载语义色映射，关闭全局预设样式，组件 CSS 引用 `--ui-color-*`，随宿主色彩方案变化。中文文案位于 `ui/src/locales/zh-CN.ts`。公开主题 CSS 独立于 Console 运行。
- 构建和发布检查见 [README](../README.md)。单测覆盖旧 JSON 回读、GVK、主题片段、分页、1,001 条成员、角色边界、表单与归档。示例记录见 [desktop.json](examples/desktop.json)。
- 后续隔离验收使用脱敏备份，比较升级前后两类资源的数量、名称、关联和参数顺序。分开验证匿名、查看、管理角色，主题覆盖与回退、亮暗切换、删除中断重试、并发移组、同名重建、插件重启和回滚。生产发布前保留原 JAR、两类资源和配置的可恢复备份，避免以卸载重装执行升级。
