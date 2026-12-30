package io.github.hanserwei.equipment.vo;

import io.github.hanserwei.equipment.EquipmentGroup;
import java.util.List;
import lombok.Builder;
import lombok.Value;
import run.halo.app.extension.MetadataOperator;
import run.halo.app.theme.finders.vo.ExtensionVoOperator;

@Value
@Builder
public class EquipmentGroupVo implements ExtensionVoOperator {
    MetadataOperator metadata;
    EquipmentGroup.EquipmentGroupSpec spec;
    EquipmentGroup.EquipmentGroupStatus status;
    List<EquipmentVo> equipments;

    public static EquipmentGroupVo from(EquipmentGroup group) {
        var status = group.getStatus();
        var count = status == null ? null : status.getEquipmentCount();
        return from(group, count == null ? 0 : count, null);
    }

    public static EquipmentGroupVo from(EquipmentGroup group, int count, List<EquipmentVo> items) {
        return EquipmentGroupVo.builder()
            .metadata(group.getMetadata())
            .spec(group.getSpec())
            .status(new EquipmentGroup.EquipmentGroupStatus(count))
            .equipments(items)
            .build();
    }
}
