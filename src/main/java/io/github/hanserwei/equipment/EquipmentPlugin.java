package io.github.hanserwei.equipment;

import java.util.Optional;
import org.springframework.stereotype.Component;
import run.halo.app.extension.Scheme;
import run.halo.app.extension.SchemeManager;
import run.halo.app.extension.index.IndexSpecs;
import run.halo.app.plugin.BasePlugin;
import run.halo.app.plugin.PluginContext;

@Component
public class EquipmentPlugin extends BasePlugin {
    private final SchemeManager schemeManager;

    public EquipmentPlugin(PluginContext context, SchemeManager schemeManager) {
        super(context);
        this.schemeManager = schemeManager;
    }

    @Override
    public void start() {
        schemeManager.register(Equipment.class, indexes -> {
            indexes.add(IndexSpecs.<Equipment, String>single("spec.groupName", String.class)
                .indexFunc(item -> Optional.ofNullable(item.getSpec())
                    .map(Equipment.EquipmentSpec::getGroupName).orElse(null)));
            indexes.add(IndexSpecs.<Equipment, String>single("spec.displayName", String.class)
                .indexFunc(item -> Optional.ofNullable(item.getSpec())
                    .map(Equipment.EquipmentSpec::getDisplayName).orElse(null)));
            indexes.add(IndexSpecs.<Equipment, String>single("spec.deviceType", String.class)
                .indexFunc(item -> Optional.ofNullable(item.getSpec())
                    .map(Equipment.EquipmentSpec::getDeviceType).orElse(null)));
            indexes.add(IndexSpecs.<Equipment, String>single("spec.status", String.class)
                .indexFunc(item -> Optional.ofNullable(item.getSpec())
                    .map(Equipment.EquipmentSpec::getStatus).orElse(null)));
            indexes.add(IndexSpecs.<Equipment, Boolean>single("spec.featured", Boolean.class)
                .indexFunc(item -> Optional.ofNullable(item.getSpec())
                    .map(Equipment.EquipmentSpec::getFeatured).orElse(false)));
            indexes.add(IndexSpecs.<Equipment, Integer>single("spec.priority", Integer.class)
                .indexFunc(item -> Optional.ofNullable(item.getSpec())
                    .map(Equipment.EquipmentSpec::getPriority).orElse(0)));
        });
        schemeManager.register(EquipmentGroup.class, indexes -> {
            indexes.add(IndexSpecs.<EquipmentGroup, String>single("spec.displayName", String.class)
                .indexFunc(group -> Optional.ofNullable(group.getSpec())
                    .map(EquipmentGroup.EquipmentGroupSpec::getDisplayName).orElse(null)));
            indexes.add(IndexSpecs.<EquipmentGroup, Integer>single("spec.priority", Integer.class)
                .indexFunc(group -> Optional.ofNullable(group.getSpec())
                    .map(EquipmentGroup.EquipmentGroupSpec::getPriority).orElse(0)));
        });
    }

    @Override
    public void stop() {
        schemeManager.unregister(Scheme.buildFromType(Equipment.class));
        schemeManager.unregister(Scheme.buildFromType(EquipmentGroup.class));
    }
}
