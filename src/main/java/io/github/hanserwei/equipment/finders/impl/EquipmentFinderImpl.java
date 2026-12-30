package io.github.hanserwei.equipment.finders.impl;

import static io.github.hanserwei.equipment.EquipmentListQuery.ORDER;
import static io.github.hanserwei.equipment.EquipmentQuery.inGroup;

import io.github.hanserwei.equipment.finders.EquipmentFinder;
import io.github.hanserwei.equipment.finders.EquipmentPublicQueryService;
import io.github.hanserwei.equipment.vo.EquipmentGroupVo;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.PageRequestImpl;
import run.halo.app.theme.finders.Finder;

@Finder("hanEquipmentFinder")
@RequiredArgsConstructor
public class EquipmentFinderImpl implements EquipmentFinder {
    private final EquipmentPublicQueryService service;

    @Override
    public Flux<EquipmentVo> listAll() {
        return service.listAllEquipments(new ListOptions());
    }

    @Override
    public Mono<ListResult<EquipmentVo>> list(Integer page, Integer size) {
        return list(page, size, null);
    }

    @Override
    public Mono<ListResult<EquipmentVo>> list(Integer page, Integer size, String group) {
        var options = StringUtils.hasText(group) ? inGroup(group) : new ListOptions();
        return service.listEquipments(options, PageRequestImpl.of(
            page == null ? 1 : page, size == null ? 20 : size, ORDER));
    }

    @Override
    public Flux<EquipmentVo> listBy(String group) {
        return StringUtils.hasText(group)
            ? service.listAllEquipments(inGroup(group)) : Flux.empty();
    }

    @Override
    public Flux<EquipmentGroupVo> groupBy() {
        return service.groupsWithEquipments();
    }
}
