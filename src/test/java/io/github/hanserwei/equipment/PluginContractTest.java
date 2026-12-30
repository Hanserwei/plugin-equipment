package io.github.hanserwei.equipment;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.hanserwei.equipment.finders.EquipmentFinder;
import io.github.hanserwei.equipment.finders.impl.EquipmentFinderImpl;
import io.github.hanserwei.equipment.vo.EquipmentGroupVo;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.GroupVersion;
import run.halo.app.extension.GroupVersionKind;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.Scheme;
import run.halo.app.theme.finders.Finder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class PluginContractTest {
    private static final JsonMapper JSON = JsonMapper.shared();
    private static final String GROUP = "equipment.hanserwei.github.io";
    private static final String RBAC = "rbac.authorization.halo.run/";

    @Test
    void preservesResourceIdentitiesAndBothApiGroups() {
        var equipment = Scheme.buildFromType(Equipment.class);
        var group = Scheme.buildFromType(EquipmentGroup.class);
        assertThat(equipment.groupVersionKind()).isEqualTo(new GroupVersionKind(GROUP, "v1alpha1", "Equipment"));
        assertThat(equipment.plural()).isEqualTo("equipments");
        assertThat(equipment.singular()).isEqualTo("equipment");
        assertThat(group.groupVersionKind()).isEqualTo(new GroupVersionKind(GROUP, "v1alpha1", "EquipmentGroup"));
        assertThat(group.plural()).isEqualTo("equipmentgroups");
        assertThat(group.singular()).isEqualTo("equipmentgroup");
        assertThat(new EquipmentConsoleEndpoint(null).groupVersion())
            .isEqualTo(new GroupVersion("console.api." + GROUP, "v1alpha1"));
        assertThat(new EquipmentPublicEndpoint(null).groupVersion())
            .isEqualTo(new GroupVersion("api." + GROUP, "v1alpha1"));
    }

    @Test
    void roundTripsEveryExistingFieldAndPreservesRepeatedOrderedAttributes() {
        var source = JSON.readTree("""
            {
              "apiVersion": "equipment.hanserwei.github.io/v1alpha1", "kind": "Equipment",
              "metadata": {"name": "pc", "version": 12, "annotations": {"extra": "keep"}},
              "spec": {
                "displayName": "主机", "specification": "PC", "description": "两块硬盘",
                "cover": "/images/pc.png", "deviceType": "desktop", "status": "in-use",
                "featured": false, "attributes": [
                  {"label": "磁盘", "value": "1 TB"}, {"label": "磁盘", "value": "2 TB\\nNVMe"}
                ],
                "url": "/archives/pc", "priority": -3, "groupName": "daily"
              }
            }
            """);
        var result = JSON.valueToTree(JSON.treeToValue(source, Equipment.class));
        assertThat(result.get("spec")).isEqualTo(source.get("spec"));
        assertThat(result.get("apiVersion")).isEqualTo(source.get("apiVersion"));
        assertThat(result.get("kind")).isEqualTo(source.get("kind"));
        assertThat(result.at("/metadata/version").asLong()).isEqualTo(12);
        assertThat(result.at("/metadata/annotations/extra").stringValue()).isEqualTo("keep");
        assertThat(result.has("deleted")).isFalse();

        var original = JSON.readTree("""
            {"metadata":{"name":"daily"},"spec":{"displayName":"日常","description":"常用","priority":0},
             "status":{"equipmentCount":2}}
            """);
        var restored = JSON.valueToTree(JSON.treeToValue(original, EquipmentGroup.class));
        assertThat(restored.get("spec")).isEqualTo(original.get("spec"));
        assertThat(restored.get("status")).isEqualTo(original.get("status"));
        assertThat(restored.has("statusOrDefault")).isFalse();
    }

    @Test
    void readsSparseLegacyDataWithoutInventingOptionalValues() {
        var equipment = JSON.readValue("""
            {"metadata":{"name":"old"},"spec":{"displayName":"旧设备","groupName":"daily"}}
            """, Equipment.class);
        assertThat(equipment.getSpec().getFeatured()).isNull();
        assertThat(equipment.getSpec().getPriority()).isNull();
        assertThat(equipment.getSpec().getAttributes()).isNull();
        var vo = EquipmentVo.from(equipment);
        assertThat(vo.getDeviceTypeLabel()).isEqualTo("其他装备");
        assertThat(vo.getStatusLabel()).isEmpty();
        assertThat(vo.getLink()).isNull();
    }

    @Test
    void publishesFinderWithExactTemplateSignatures() throws ReflectiveOperationException {
        assertThat(EquipmentFinderImpl.class.getAnnotation(Finder.class).value()).isEqualTo("hanEquipmentFinder");
        assertThat(EquipmentFinder.class.isAssignableFrom(EquipmentFinderImpl.class)).isTrue();
        var items = Flux.class.getName() + "<" + EquipmentVo.class.getName() + ">";
        var groups = Flux.class.getName() + "<" + EquipmentGroupVo.class.getName() + ">";
        var page = Mono.class.getName() + "<" + ListResult.class.getName() + "<" + EquipmentVo.class.getName() + ">>";
        assertThat(returnType("listAll")).isEqualTo(items);
        assertThat(returnType("listBy", String.class)).isEqualTo(items);
        assertThat(returnType("groupBy")).isEqualTo(groups);
        assertThat(returnType("list", Integer.class, Integer.class)).isEqualTo(page);
        assertThat(returnType("list", Integer.class, Integer.class, String.class)).isEqualTo(page);
    }

    private static String returnType(String name, Class<?>... args) throws NoSuchMethodException {
        return EquipmentFinder.class.getMethod(name, args).getGenericReturnType().getTypeName();
    }

    @Test
    void settingsMatchRouterFallbacksAndKeepTheOriginalConfigMap() throws IOException {
        var plugin = yaml("plugin.yaml");
        assertThat(plugin.at("/metadata/name").stringValue()).isEqualTo("han-equipment");
        assertThat(plugin.at("/spec/requires").stringValue()).isEqualTo(">=2.28.0");
        assertThat(plugin.at("/spec/settingName").stringValue()).isEqualTo("han-equipment-settings");
        assertThat(plugin.at("/spec/configMapName").stringValue()).isEqualTo("han-equipment-configmap");
        var settings = yaml("extensions/settings.yaml");
        assertThat(settings.at("/metadata/name")).isEqualTo(plugin.at("/spec/settingName"));
        var form = settings.at("/spec/forms/0");
        assertThat(form.path("group").stringValue()).isEqualTo("base");
        var defaults = EquipmentRouter.BaseSettings.DEFAULT;
        assertThat(form.at("/formSchema/0/name").stringValue()).isEqualTo("title");
        assertThat(form.at("/formSchema/0/value").stringValue()).isEqualTo(defaults.title());
        assertThat(form.at("/formSchema/1/name").stringValue()).isEqualTo("pageSize");
        assertThat(form.at("/formSchema/1/value").asInt()).isEqualTo(defaults.pageSize());
        assertThat(form.at("/formSchema/1/validation").stringValue()).isEqualTo("required|number");
    }

    @Test
    void declaresThreeDocumentedRolesWithReadOnlyPublicAndViewerRules() throws IOException {
        var permissions = Map.of(
            "han-equipment-public-apis", List.of("api." + GROUP),
            "role-template-han-equipment-view", List.of(GROUP, "console.api." + GROUP),
            "role-template-han-equipment-manage", List.of(GROUP, "console.api." + GROUP)
        );
        var names = new ArrayList<String>();
        try (var stream = resource("extensions/roleTemplate.yaml")) {
            for (Object value : new Yaml().loadAll(stream)) {
                var role = JSON.valueToTree(value);
                var metadata = role.path("metadata");
                var name = metadata.path("name").stringValue();
                names.add(name);
                var annotations = metadata.path("annotations");
                assertThat(annotations.path(RBAC + "description").stringValue()).isNotBlank();
                assertThat(metadata.at("/labels/halo.run~1role-template").stringValue()).isEqualTo("true");
                var anonymous = metadata.path("labels").path(RBAC + "aggregate-to-anonymous").asBoolean(false);
                assertThat(anonymous).isEqualTo(name.equals("han-equipment-public-apis"));
                var manager = name.equals("role-template-han-equipment-manage");
                if (!anonymous) {
                    assertThat(annotations.path(RBAC + "ui-permissions").stringValue())
                        .isEqualTo(manager ? "[\"plugin:han-equipment:manage\"]" : "[\"plugin:han-equipment:view\"]");
                }
                if (manager) {
                    assertThat(annotations.path(RBAC + "dependencies").stringValue())
                        .isEqualTo("[\"role-template-han-equipment-view\"]");
                }
                assertThat(role.path("rules").size()).isOne();
                var rule = role.at("/rules/0");
                assertThat(strings(rule.path("apiGroups"))).containsExactlyInAnyOrderElementsOf(permissions.get(name));
                assertThat(strings(rule.path("resources"))).containsExactlyInAnyOrder("equipments", "equipmentgroups");
                assertThat(strings(rule.path("verbs"))).containsExactlyInAnyOrderElementsOf(manager
                    ? List.of("create", "patch", "update", "delete", "deletecollection") : List.of("get", "list"));
            }
        }
        assertThat(names).containsExactlyInAnyOrderElementsOf(permissions.keySet());
    }

    @Test
    void keepsThemeAssetsAndFragmentNames() throws IOException {
        var proxy = yaml("extensions/reverseProxy.yaml");
        assertThat(proxy.at("/metadata/name").stringValue()).isEqualTo("han-equipment-static-assets");
        assertThat(proxy.at("/rules/0/path").stringValue()).isEqualTo("/static/**");
        assertThat(proxy.at("/rules/0/file/directory").stringValue()).isEqualTo("static");
        assertThat(text("templates/equipments.html")).contains("plugin:han-equipment:modules/style",
            "plugin:han-equipment:modules/equipment :: list(");
        assertThat(text("templates/modules/style.html")).contains("/plugins/han-equipment/assets/static/equipment.css");
        assertThat(text("templates/modules/equipment.html")).contains("th:fragment=\"list(groups)\"",
            "plugin:han-equipment:modules/card :: card(");
        assertThat(text("templates/modules/card.html")).contains("th:fragment=\"card(equipment)\"",
            "plugin:han-equipment:modules/icon :: icon(");
        assertThat(text("templates/modules/icon.html")).contains("th:fragment=\"icon(type)\"");
    }

    private static List<String> strings(JsonNode node) {
        return StreamSupport.stream(node.spliterator(), false).map(JsonNode::stringValue).toList();
    }

    private static JsonNode yaml(String path) throws IOException {
        Object tree = new Yaml().load(text(path));
        return JSON.valueToTree(tree);
    }

    private static String text(String path) throws IOException {
        try (var stream = resource(path)) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static InputStream resource(String path) {
        var stream = PluginContractTest.class.getClassLoader().getResourceAsStream(path);
        assertThat(stream).as(path).isNotNull();
        return stream;
    }
}
