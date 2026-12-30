package io.github.hanserwei.equipment.vo;

import io.github.hanserwei.equipment.Equipment;
import io.github.hanserwei.equipment.EquipmentLinks;
import lombok.Builder;
import lombok.Value;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.MetadataOperator;
import run.halo.app.theme.finders.vo.ExtensionVoOperator;

@Value
@Builder
public class EquipmentVo implements ExtensionVoOperator {

    MetadataOperator metadata;

    Equipment.EquipmentSpec spec;

    public String getDeviceTypeLabel() {
        return switch (spec.getDeviceType() == null ? "other" : spec.getDeviceType()) {
            case "desktop" -> "台式电脑";
            case "laptop" -> "笔记本电脑";
            case "phone" -> "手机";
            case "tablet" -> "平板电脑";
            case "peripheral" -> "外设";
            case "system" -> "操作系统";
            default -> "其他装备";
        };
    }

    public String getStatusLabel() {
        return switch (spec.getStatus() == null ? "" : spec.getStatus()) {
            case "in-use" -> "使用中";
            case "standby" -> "备用";
            case "retired" -> "已退役";
            default -> "";
        };
    }

    public String getLink() {
        return EquipmentLinks.safe(spec.getUrl());
    }

    public String getCover() {
        return EquipmentLinks.safe(spec.getCover());
    }

    public static ListResult<EquipmentVo> fromPage(ListResult<Equipment> page) {
        return new ListResult<>(page.getPage(), page.getSize(), page.getTotal(),
            page.getItems().stream().map(EquipmentVo::from).toList());
    }

    public static EquipmentVo from(Equipment equipment) {
        var spec = equipment.getSpec();
        if (spec == null) {
            spec = new Equipment.EquipmentSpec();
        } else {
            spec = spec.withUrl(EquipmentLinks.safe(spec.getUrl()))
                .withCover(EquipmentLinks.safe(spec.getCover()));
        }
        return EquipmentVo.builder()
            .metadata(equipment.getMetadata())
            .spec(spec)
            .build();
    }
}
