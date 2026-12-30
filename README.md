# han-equipment

Halo 2.28.1 装备管理与主题展示插件。最低 Halo 版本为 2.28.0。当前为 Phase 1 兼容性预览，版本 `2.1.0-alpha.1`。此版本没有自动数据迁移任务。

[重写设计与升级注意事项](docs/rewrite-design.md) · [装备资源示例](docs/examples/desktop.json) · [GPL-3.0](LICENSE)

## 本地验证

需要 JDK 21、Node.js 24.15 或更高版本、pnpm 11.25.0 和 Python 3.9 或更高版本。使用仓库内的 Gradle 9.7.1 Wrapper。后端使用 Halo 2.28.0 BOM 和 DevTools 0.9.0，开发目标为 Halo 2.28.1。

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

直接访问静态样式可使用 `/plugins/han-equipment/assets/static/equipment.css`。分组删除仍有级联效果，预览验证请使用隔离站点和脱敏数据。Phase 2 的协调器、额外索引和校验策略目前仅在设计文档中说明。
