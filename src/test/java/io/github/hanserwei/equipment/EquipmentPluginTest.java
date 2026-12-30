package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentFixtures.equipment;
import static io.github.hanserwei.equipment.EquipmentFixtures.group;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import run.halo.app.extension.Extension;
import run.halo.app.extension.SchemeManager;
import run.halo.app.extension.index.IndexSpecs;
import run.halo.app.extension.index.ValueIndexSpec;
import run.halo.app.plugin.PluginContext;

class EquipmentPluginTest {
    private final SchemeManager schemes = mock(SchemeManager.class);

    @Test
    void registersEveryFilterAndPriorityIndexWithNullSafeLegacyDefaults() {
        new EquipmentPlugin(PluginContext.builder().name("han-equipment").build(), schemes).start();
        var items = indexes(Equipment.class);
        var groups = indexes(EquipmentGroup.class);
        assertThat(items.specs).containsOnlyKeys("spec.groupName", "spec.displayName",
            "spec.deviceType", "spec.status", "spec.featured", "spec.priority");
        assertThat(groups.specs).containsOnlyKeys("spec.displayName", "spec.priority");
        assertThat(items.specs.get("spec.featured").getKeyType()).isEqualTo(Boolean.class);
        assertThat(items.specs.get("spec.priority").getKeyType()).isEqualTo(Integer.class);
        assertThat(groups.specs.get("spec.priority").getKeyType()).isEqualTo(Integer.class);
        assertThat(items.values(new Equipment()))
            .containsEntry("spec.priority", 0).containsEntry("spec.featured", false)
            .containsEntry("spec.deviceType", null).containsEntry("spec.status", null);
        assertThat(groups.values(new EquipmentGroup()))
            .containsEntry("spec.priority", 0).containsEntry("spec.displayName", null);

        var pc = equipment("pc", "daily");
        pc.getSpec().setDeviceType("desktop");
        pc.getSpec().setStatus("in-use");
        pc.getSpec().setPriority(-1);
        pc.getSpec().setFeatured(true);
        assertThat(items.values(pc)).containsExactlyInAnyOrderEntriesOf(Map.of(
            "spec.groupName", "daily", "spec.displayName", "pc", "spec.deviceType", "desktop",
            "spec.status", "in-use", "spec.priority", -1, "spec.featured", true));
        var daily = group("daily");
        daily.getSpec().setPriority(3);
        assertThat(groups.values(daily)).containsExactlyInAnyOrderEntriesOf(
            Map.of("spec.displayName", "daily", "spec.priority", 3));
    }

    private <T extends Extension> CapturedIndexes<T> indexes(Class<T> type) {
        ArgumentCaptor<Consumer<IndexSpecs<T>>> captor = ArgumentCaptor.captor();
        verify(schemes).register(eq(type), captor.capture());
        var indexes = new CapturedIndexes<T>();
        captor.getValue().accept(indexes);
        return indexes;
    }

    private static final class CapturedIndexes<T extends Extension> implements IndexSpecs<T> {
        private final Map<String, ValueIndexSpec<T, ?>> specs = new LinkedHashMap<>();

        @Override
        public <K extends Comparable<K>> void add(ValueIndexSpec<T, K> spec) {
            assertThat(spec.isUnique()).isFalse();
            assertThat(specs.put(spec.getName(), spec)).isNull();
        }

        @Override
        public List<ValueIndexSpec<T, ?>> getIndexSpecs() {
            return List.copyOf(specs.values());
        }

        Map<String, Object> values(T resource) {
            var result = new LinkedHashMap<String, Object>();
            // Halo's SingleValueIndexSpec is package-private.
            specs.forEach((field, spec) -> result.put(field,
                ReflectionTestUtils.invokeMethod(spec, "getValue", resource)));
            return result;
        }
    }
}
