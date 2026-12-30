package io.github.hanserwei.equipment;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.With;
import run.halo.app.extension.AbstractExtension;
import run.halo.app.extension.GVK;

@Data
@EqualsAndHashCode(callSuper = true)
@GVK(group = "equipment.hanserwei.github.io", version = "v1alpha1", kind = "Equipment",
    plural = "equipments", singular = "equipment")
public class Equipment extends AbstractExtension {

    static final List<String> DEVICE_TYPES = List.of(
        "desktop", "laptop", "phone", "tablet", "peripheral", "system", "other");
    static final List<String> STATUSES = List.of("in-use", "standby", "retired");

    @Schema(requiredMode = REQUIRED)
    private EquipmentSpec spec;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EquipmentSpec {
        @Schema(requiredMode = REQUIRED)
        private String displayName;

        private String specification;

        private String description;

        @With
        private String cover;

        @Schema(description = "Device category; optional for existing equipment",
            allowableValues = {"desktop", "laptop", "phone", "tablet", "peripheral", "system", "other"})
        private String deviceType;

        @Schema(allowableValues = {"in-use", "standby", "retired"})
        private String status;

        @Schema(description = "Use a wide card for this equipment")
        private Boolean featured;

        @Schema(description = "Ordered, user-defined configuration entries")
        private List<Attribute> attributes;

        @With
        private String url;

        private Integer priority;

        @Schema(requiredMode = REQUIRED, pattern = "^\\S+$")
        private String groupName;
    }

    @Data
    public static class Attribute {
        @Schema(requiredMode = REQUIRED, minLength = 1)
        private String label;

        @Schema(requiredMode = REQUIRED, minLength = 1)
        private String value;
    }
}
