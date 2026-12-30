package io.github.hanserwei.equipment.service;

import io.github.hanserwei.equipment.Equipment;
import io.github.hanserwei.equipment.EquipmentQuery;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListResult;

public interface EquipmentService {
    Mono<ListResult<Equipment>> listEquipment(EquipmentQuery query);
}
