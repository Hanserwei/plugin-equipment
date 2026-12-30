package io.github.hanserwei.equipment.service.impl;

import io.github.hanserwei.equipment.EquipmentGroup;
import io.github.hanserwei.equipment.EquipmentGroupQuery;
import io.github.hanserwei.equipment.EquipmentGroupReconciler;
import io.github.hanserwei.equipment.service.EquipmentGroupService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ExtensionUtil;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.ReactiveExtensionClient;

@Service
@RequiredArgsConstructor
public class EquipmentGroupServiceImpl implements EquipmentGroupService {
    private final ReactiveExtensionClient client;

    @Override
    public Mono<ListResult<EquipmentGroup>> listEquipmentGroup(EquipmentGroupQuery query) {
        return client.listBy(EquipmentGroup.class, query.toListOptions(), query.toPageRequest());
    }

    @Override
    public Mono<EquipmentGroup> deleteEquipmentGroup(String name) {
        return client.get(EquipmentGroup.class, name).flatMap(group -> {
            if (ExtensionUtil.isDeleted(group)) {
                return Mono.just(group);
            }
            // Halo persists the metadata and deletion timestamp in the same versioned write.
            EquipmentGroupReconciler.protect(group);
            return client.delete(group);
        });
    }
}
