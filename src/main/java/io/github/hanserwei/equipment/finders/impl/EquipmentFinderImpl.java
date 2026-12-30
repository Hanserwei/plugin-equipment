package io.github.hanserwei.equipment.finders.impl;

import static io.github.hanserwei.equipment.EquipmentQuery.EQUIPMENT_ORDER;
import static io.github.hanserwei.equipment.EquipmentQuery.PUBLIC_GROUP_ORDER;
import static io.github.hanserwei.equipment.EquipmentQuery.inGroup;
import static io.github.hanserwei.equipment.EquipmentQuery.visible;

import io.github.hanserwei.equipment.Equipment;
import io.github.hanserwei.equipment.EquipmentGroup;
import io.github.hanserwei.equipment.finders.EquipmentFinder;
import io.github.hanserwei.equipment.vo.EquipmentGroupVo;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.PageRequestImpl;
import run.halo.app.extension.ReactivePresentationExtensionClient;
import run.halo.app.theme.finders.Finder;

@Finder("hanEquipmentFinder")
@RequiredArgsConstructor
public class EquipmentFinderImpl implements EquipmentFinder {
    private final ReactivePresentationExtensionClient client;

    @Override
    public Flux<EquipmentVo> listAll() {
        return client.listAll(Equipment.class, visible(new ListOptions()), EQUIPMENT_ORDER)
            .map(EquipmentVo::from);
    }

    @Override
    public Mono<ListResult<EquipmentVo>> list(Integer page, Integer size) {
        return list(page, size, null);
    }

    @Override
    public Mono<ListResult<EquipmentVo>> list(Integer page, Integer size, String group) {
        var options = StringUtils.hasText(group) ? inGroup(group) : new ListOptions();
        return client.listBy(Equipment.class, visible(options),
                PageRequestImpl.of(page, size, EQUIPMENT_ORDER))
            .map(EquipmentVo::fromPage);
    }

    @Override
    public Flux<EquipmentVo> listBy(String group) {
        return client.listAll(Equipment.class, visible(inGroup(group)), EQUIPMENT_ORDER)
            .map(EquipmentVo::from);
    }

    @Override
    public Flux<EquipmentGroupVo> groupBy() {
        // The template embeds every card. Preserve index order without paging or a query per group.
        return listAll()
            .filter(item -> item.getSpec() != null && item.getSpec().getGroupName() != null)
            .collectMultimap(item -> item.getSpec().getGroupName())
            .flatMapMany(byGroup -> client.listAll(EquipmentGroup.class,
                    visible(new ListOptions()), PUBLIC_GROUP_ORDER)
                .map(group -> {
                    var items = List.copyOf(byGroup.getOrDefault(group.getMetadata().getName(), List.of()));
                    return EquipmentGroupVo.from(group, items.size(), items);
                }));
    }
}
