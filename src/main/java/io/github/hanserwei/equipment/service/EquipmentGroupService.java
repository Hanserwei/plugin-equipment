package io.github.hanserwei.equipment.service;

import io.github.hanserwei.equipment.EquipmentGroup;
import io.github.hanserwei.equipment.EquipmentGroupQuery;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListResult;

public interface EquipmentGroupService {
    Mono<ListResult<EquipmentGroup>> listEquipmentGroup(EquipmentGroupQuery query);

    Mono<EquipmentGroup> deleteEquipmentGroup(String name);
}
