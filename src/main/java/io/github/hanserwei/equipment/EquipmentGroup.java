package io.github.hanserwei.equipment;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import run.halo.app.extension.AbstractExtension;
import run.halo.app.extension.GVK;

@Data
@EqualsAndHashCode(callSuper = true)
@GVK(group = "equipment.hanserwei.github.io", version = "v1alpha1", kind = "EquipmentGroup",
    plural = "equipmentgroups", singular = "equipmentgroup")
public class EquipmentGroup extends AbstractExtension {

    @Schema(requiredMode = REQUIRED)
    private EquipmentGroupSpec spec;

    private EquipmentGroupStatus status;

    @Data
    public static class EquipmentGroupSpec {
        @Schema(requiredMode = REQUIRED)
        private String displayName;

        private String description;

        private Integer priority;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EquipmentGroupStatus {
        private Integer equipmentCount;
    }
}
