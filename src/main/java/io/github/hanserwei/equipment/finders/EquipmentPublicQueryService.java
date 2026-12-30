package io.github.hanserwei.equipment.finders;

import io.github.hanserwei.equipment.vo.EquipmentGroupVo;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.PageRequest;

public interface EquipmentPublicQueryService {
    Mono<ListResult<EquipmentVo>> listEquipments(ListOptions options, PageRequest page);

    Mono<ListResult<EquipmentGroupVo>> listGroups(ListOptions options, PageRequest page);

    Flux<EquipmentVo> listAllEquipments(ListOptions options);

    Flux<EquipmentGroupVo> groupsWithEquipments();
}
