package io.github.hanserwei.equipment.finders;

import io.github.hanserwei.equipment.vo.EquipmentGroupVo;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListResult;

/** Public template contract for hanEquipmentFinder. */
public interface EquipmentFinder {
    Flux<EquipmentVo> listAll();

    Mono<ListResult<EquipmentVo>> list(Integer page, Integer size);

    Mono<ListResult<EquipmentVo>> list(Integer page, Integer size, String group);

    Flux<EquipmentVo> listBy(String group);

    Flux<EquipmentGroupVo> groupBy();
}
