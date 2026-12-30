package io.github.hanserwei.equipment.service.impl;

import io.github.hanserwei.equipment.Equipment;
import io.github.hanserwei.equipment.EquipmentQuery;
import io.github.hanserwei.equipment.service.EquipmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.ReactiveExtensionClient;

@Service
@RequiredArgsConstructor
public class EquipmentServiceImpl implements EquipmentService {
    private final ReactiveExtensionClient client;

    @Override
    public Mono<ListResult<Equipment>> listEquipment(EquipmentQuery query) {
        return client.listBy(Equipment.class, query.toListOptions(), query.toPageRequest());
    }
}
