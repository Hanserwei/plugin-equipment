# han-equipment

Halo 2.28.1 装备管理与主题展示插件。最低 Halo 版本为 2.28.0。当前为 Phase 2 后端预览，版本 `2.1.0-alpha.1`。

[重写设计与升级注意事项](docs/rewrite-design.md) · [装备资源示例](docs/examples/desktop.json) · [GPL-3.0](LICENSE)

## 升级注意事项

- 启用后，协调器给已有正常分组补齐 Finalizer 和 `status.equipmentCount`。这些写入会更新资源版本，保留原有优先级和业务字段。
- **从控制台或标准资源 API 删除分组都会异步级联删除组内装备。** 附件库文件不受影响。请先备份数据，并在隔离站点验证。降级前请核查待删除资源和 Finalizer。
- 控制台、公开 API 与主题默认按优先级升序、创建时间降序、名称升序排列。原来按降序展示分组的主题会改变顺序。
- 两种列表都支持 `keyword`。装备列表还可组合 `group`、`deviceType`、`status` 和 `featured`，例如 `/apis/api.equipment.hanserwei.github.io/v1alpha1/equipments?group=daily-devices&deviceType=desktop&status=in-use&featured=true`。

## 本地验证

需要 JDK 21、Node.js 24.15 或更高版本、pnpm 11.25.0 和 Python 3.9 或更高版本。使用仓库内的 Gradle 9.7.1 Wrapper。后端使用 Halo 2.28.0 BOM 和 DevTools 0.9.0，开发目标为 Halo 2.28.1。测试使用 JUnit 5.14.5。

```bash
cd ui
pnpm install --frozen-lockfile
pnpm type-check && pnpm test:unit && pnpm build
cd ..
./gradlew test
./gradlew clean check
```

`check` 同时验证 Java 和 Thymeleaf、Console 编译与测试、前端 lint、发布脚本、插件清单、组件索引和 ESM 资源。检查实际 JAR 后生成 SHA-256 文件。前端依赖使用冻结的锁文件。测试会把示例模板预览写入 `build/reports/equipment-preview.html`。

```bash
RELEASE_TAG=v2.1.0-alpha.1 python3 -B scripts/check-release.py
(cd build/libs && sha256sum --check han-equipment-2.1.0-alpha.1.jar.sha256)
```

发布标签允许可选的 `v` 前缀，版本须与 `gradle.properties` 和 `src/main/resources/plugin.yaml` 一致。CI 执行完整构建，CD 仅在发布 GitHub Release 或手动触发时运行。上述本地检查不会发布、上传或安装插件。

## 主题接入

插件保留 `/equipments`、`/equipments/page/{page}`、`hanEquipmentFinder` 和原有模块路径。主题可在页面头部和主体分别使用以下片段。主题覆盖模板时仍能直接读取路由的 `groups`。

```html
<th:block th:replace="~{plugin:han-equipment:modules/style}"></th:block>
<th:block th:replace="~{plugin:han-equipment:modules/equipment :: list(groups=${groups})}"></th:block>
```

直接访问静态样式可使用 `/plugins/han-equipment/assets/static/equipment.css`。`groups` 和 `equipments` 各自在模板首次使用时加载。内置模板只读取 `groups`，分页主题可单独读取 `equipments`。
