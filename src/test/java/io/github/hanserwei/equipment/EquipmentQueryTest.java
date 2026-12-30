package io.github.hanserwei.equipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static run.halo.app.extension.index.query.Queries.equal;
import static run.halo.app.extension.index.query.Queries.isNull;

import io.github.hanserwei.equipment.finders.impl.EquipmentFinderImpl;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.Metadata;
import run.halo.app.extension.PageRequest;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.ReactivePresentationExtensionClient;

class EquipmentQueryTest {
    private final ReactivePresentationExtensionClient presentation = mock(ReactivePresentationExtensionClient.class);
    private final EquipmentFinderImpl finder = new EquipmentFinderImpl(presentation);

    @Test
    void groupsWithoutTruncatingAtTheHaloPageLimitOrIssuingQueriesPerGroup() {
        var group = group("daily");
        var empty = group("empty");
        when(presentation.listAll(eq(Equipment.class), any(), eq(EquipmentQuery.EQUIPMENT_ORDER)))
            .thenReturn(Flux.range(0, 1001).map(i -> equipment("pc-" + i, "daily"))
                .concatWithValues(equipment("orphan", "missing")));
        when(presentation.listAll(eq(EquipmentGroup.class), any(), eq(EquipmentQuery.PUBLIC_GROUP_ORDER)))
            .thenReturn(Flux.just(group, empty));

        StepVerifier.create(finder.groupBy())
            .assertNext(vo -> {
                assertThat(vo.getStatus().getEquipmentCount()).isEqualTo(1001);
                assertThat(vo.getEquipments().getLast().getMetadata().getName()).isEqualTo("pc-1000");
            })
            .assertNext(vo -> {
                assertThat(vo.getStatus().getEquipmentCount()).isZero();
                assertThat(vo.getEquipments()).isEmpty();
            })
            .verifyComplete();
        assertThat(group.getStatus()).isNull();
        assertThat(EquipmentQuery.PUBLIC_GROUP_ORDER.getOrderFor("spec.priority").isDescending()).isTrue();
        assertThat(EquipmentQuery.EQUIPMENT_ORDER.getOrderFor("spec.priority").isAscending()).isTrue();
        verify(presentation).listAll(eq(Equipment.class), any(), any(Sort.class));
        verify(presentation).listAll(eq(EquipmentGroup.class), any(), any(Sort.class));
    }

    @Test
    void finderSupportsBothPageOverloadsAndAnIndexedGroupStream() {
        var desktop = equipment("desktop", "daily");
        when(presentation.listAll(eq(Equipment.class), any(), any())).thenReturn(Flux.just(desktop));
        when(presentation.listBy(eq(Equipment.class), any(), any()))
            .thenReturn(Mono.just(new ListResult<>(2, 3, 4, List.of(desktop))));
        StepVerifier.create(finder.listBy("daily")).expectNext(EquipmentVo.from(desktop)).verifyComplete();
        var filter = ArgumentCaptor.forClass(ListOptions.class);
        verify(presentation).listAll(eq(Equipment.class), filter.capture(), eq(EquipmentQuery.EQUIPMENT_ORDER));
        assertThat(filter.getValue().toCondition()).isEqualTo(
            equal("spec.groupName", "daily").and(isNull("metadata.deletionTimestamp")));
        StepVerifier.create(finder.list(2, 3)).assertNext(page -> {
            assertThat(page.getTotal()).isEqualTo(4);
            assertThat(page.getItems()).containsExactly(EquipmentVo.from(desktop));
        }).verifyComplete();
        StepVerifier.create(finder.list(2, 3, "daily"))
            .assertNext(page -> assertThat(page.getPage()).isEqualTo(2)).verifyComplete();
    }

    @Test
    void publicGroupCountsUseTheGroupAndDeletionIndexes() {
        var page = new ListResult<>(1, 5, 1, List.of(group("daily")));
        when(presentation.listBy(eq(EquipmentGroup.class), any(), any())).thenReturn(Mono.just(page));
        when(presentation.countBy(eq(Equipment.class), any())).thenReturn(Mono.just(7L));
        var client = WebTestClient.bindToRouterFunction(new EquipmentPublicEndpoint(presentation).endpoint()).build();
        client.get().uri("/equipmentgroups?page=1&size=5").exchange().expectStatus().isOk()
            .expectBody().jsonPath("$.items[0].metadata.name").isEqualTo("daily")
            .jsonPath("$.items[0].status.equipmentCount").isEqualTo(7)
            .jsonPath("$.items[0].equipments").isEmpty();
        var filter = ArgumentCaptor.forClass(ListOptions.class);
        verify(presentation).countBy(eq(Equipment.class), filter.capture());
        assertThat(filter.getValue().toCondition()).isEqualTo(
            equal("spec.groupName", "daily").and(isNull("metadata.deletionTimestamp")));
    }

    @Test
    void consoleFiltersAndSortAreAppliedBeforePagination() {
        var source = mock(ReactiveExtensionClient.class);
        when(source.listBy(eq(Equipment.class), any(), any()))
            .thenReturn(Mono.just(new ListResult<>(1, 20, 1, List.of(equipment("pc", "daily")))));
        var client = WebTestClient.bindToRouterFunction(new EquipmentConsoleEndpoint(source).endpoint()).build();
        client.get().uri("/equipments?page=1&size=20&group=daily&keyword=pc&sort=spec.priority,asc")
            .exchange().expectStatus().isOk()
            .expectBody().jsonPath("$.items[0].spec.groupName").isEqualTo("daily");
        var filter = ArgumentCaptor.forClass(ListOptions.class);
        var paging = ArgumentCaptor.forClass(PageRequest.class);
        verify(source).listBy(eq(Equipment.class), filter.capture(), paging.capture());
        assertThat(filter.getValue().toString()).contains("spec.groupName", "daily", "spec.displayName", "pc");
        assertThat(paging.getValue().getSort()).isEqualTo(EquipmentQuery.EQUIPMENT_ORDER);
    }

    private static Equipment equipment(String name, String group) {
        var item = new Equipment();
        item.setMetadata(new Metadata());
        item.getMetadata().setName(name);
        item.setSpec(new Equipment.EquipmentSpec());
        item.getSpec().setDisplayName(name);
        item.getSpec().setGroupName(group);
        return item;
    }

    private static EquipmentGroup group(String name) {
        var group = new EquipmentGroup();
        group.setMetadata(new Metadata());
        group.getMetadata().setName(name);
        group.setSpec(new EquipmentGroup.EquipmentGroupSpec());
        group.getSpec().setDisplayName(name);
        return group;
    }
}
