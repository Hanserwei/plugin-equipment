package io.github.hanserwei.equipment.finders.impl;

import static io.github.hanserwei.equipment.EquipmentListQuery.ORDER;
import static io.github.hanserwei.equipment.EquipmentListQuery.visible;
import static run.halo.app.extension.index.query.Queries.in;

import io.github.hanserwei.equipment.Equipment;
import io.github.hanserwei.equipment.EquipmentGroup;
import io.github.hanserwei.equipment.finders.EquipmentPublicQueryService;
import io.github.hanserwei.equipment.vo.EquipmentGroupVo;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.PageRequest;
import run.halo.app.extension.ReactivePresentationExtensionClient;

@Service
@RequiredArgsConstructor
public class EquipmentPublicQueryServiceImpl implements EquipmentPublicQueryService {
    private final ReactivePresentationExtensionClient client;

    @Override
    public Mono<ListResult<EquipmentVo>> listEquipments(ListOptions options, PageRequest page) {
        return client.listBy(Equipment.class, visible(options), sorted(page))
            .map(EquipmentVo::fromPage);
    }

    @Override
    public Mono<ListResult<EquipmentGroupVo>> listGroups(ListOptions options, PageRequest page) {
        return client.listBy(EquipmentGroup.class, visible(options), sorted(page))
            .map(result -> new ListResult<>(result.getPage(), result.getSize(), result.getTotal(),
                result.getItems().stream().map(EquipmentGroupVo::from).toList()));
    }

    private static PageRequest sorted(PageRequest page) {
        return page.getSort().isSorted() ? page : page.withSort(ORDER);
    }

    @Override
    public Flux<EquipmentVo> listAllEquipments(ListOptions options) {
        return client.listAll(Equipment.class, visible(options), ORDER).map(EquipmentVo::from);
    }

    @Override
    public Flux<EquipmentGroupVo> groupsWithEquipments() {
        return client.listAll(EquipmentGroup.class, visible(new ListOptions()), ORDER)
            .collectList()
            .filter(groups -> !groups.isEmpty())
            .flatMapMany(groups -> {
                var names = groups.stream().map(group -> group.getMetadata().getName()).toList();
                var options = ListOptions.builder().andQuery(in("spec.groupName", names)).build();
                return listAllEquipments(options)
                    .filter(item -> item.getSpec().getGroupName() != null)
                    .collectMultimap(item -> item.getSpec().getGroupName())
                    .flatMapMany(byGroup -> Flux.fromIterable(groups).map(group -> {
                        var name = group.getMetadata().getName();
                        var items = List.copyOf(byGroup.getOrDefault(name, List.of()));
                        return EquipmentGroupVo.from(group, items.size(), items);
                    }));
            });
    }
}
