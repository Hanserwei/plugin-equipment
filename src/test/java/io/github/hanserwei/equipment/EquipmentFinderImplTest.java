package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentFixtures.equipment;
import static io.github.hanserwei.equipment.EquipmentFixtures.group;
import static io.github.hanserwei.equipment.EquipmentListQuery.ORDER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static run.halo.app.extension.index.query.Queries.equal;
import static run.halo.app.extension.index.query.Queries.isNull;

import io.github.hanserwei.equipment.finders.impl.EquipmentFinderImpl;
import io.github.hanserwei.equipment.finders.impl.EquipmentPublicQueryServiceImpl;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.PageRequest;
import run.halo.app.extension.ReactivePresentationExtensionClient;

class EquipmentFinderImplTest {
    private final ReactivePresentationExtensionClient client = mock(ReactivePresentationExtensionClient.class);
    private final EquipmentFinderImpl finder = new EquipmentFinderImpl(new EquipmentPublicQueryServiceImpl(client));

    @Test
    void allAndGroupStreamsUseThePresentationClientWithoutPaging() {
        var desktop = equipment("desktop", "daily");
        when(client.listAll(eq(Equipment.class), any(), eq(ORDER))).thenReturn(Flux.just(desktop));
        StepVerifier.create(finder.listAll()).expectNext(EquipmentVo.from(desktop)).verifyComplete();
        StepVerifier.create(finder.listBy("daily")).expectNext(EquipmentVo.from(desktop)).verifyComplete();
        StepVerifier.create(finder.listBy(" ")).verifyComplete();
        var filters = ArgumentCaptor.forClass(ListOptions.class);
        verify(client, times(2)).listAll(eq(Equipment.class), filters.capture(), eq(ORDER));
        assertThat(filters.getAllValues().getFirst().toCondition()).isEqualTo(isNull("metadata.deletionTimestamp"));
        assertThat(filters.getValue().toCondition()).isEqualTo(
            equal("spec.groupName", "daily").and(isNull("metadata.deletionTimestamp")));
    }

    @Test
    void bothPageOverloadsApplyTheSharedSortAndOptionalGroup() {
        var desktop = equipment("desktop", "daily");
        when(client.listBy(eq(Equipment.class), any(), any()))
            .thenReturn(Mono.just(new ListResult<>(2, 3, 4, List.of(desktop))));
        StepVerifier.create(finder.list(2, 3)).assertNext(page -> {
            assertThat(page.getTotal()).isEqualTo(4);
            assertThat(page.getItems()).containsExactly(EquipmentVo.from(desktop));
        }).verifyComplete();
        StepVerifier.create(finder.list(2, 3, "daily")).expectNextCount(1).verifyComplete();
        var filters = ArgumentCaptor.forClass(ListOptions.class);
        var paging = ArgumentCaptor.forClass(PageRequest.class);
        verify(client, times(2)).listBy(eq(Equipment.class), filters.capture(), paging.capture());
        assertThat(filters.getAllValues().getFirst().toCondition()).isEqualTo(isNull("metadata.deletionTimestamp"));
        assertThat(filters.getValue().toCondition()).isEqualTo(
            equal("spec.groupName", "daily").and(isNull("metadata.deletionTimestamp")));
        assertThat(paging.getAllValues()).allSatisfy(page -> {
            assertThat(page.getPageNumber()).isEqualTo(2);
            assertThat(page.getPageSize()).isEqualTo(3);
            assertThat(page.getSort()).isEqualTo(ORDER);
        });
    }

    @Test
    void groupByPreservesGroupAndMemberOrderingIncludingEmptyGroups() {
        when(client.listAll(eq(EquipmentGroup.class), any(), eq(ORDER)))
            .thenReturn(Flux.just(group("z"), group("a")));
        when(client.listAll(eq(Equipment.class), any(), eq(ORDER)))
            .thenReturn(Flux.just(equipment("y", "z"), equipment("b", "z")));
        StepVerifier.create(finder.groupBy())
            .assertNext(vo -> {
                assertThat(vo.getMetadata().getName()).isEqualTo("z");
                assertThat(vo.getEquipments()).extracting(item -> item.getMetadata().getName())
                    .containsExactly("y", "b");
            })
            .assertNext(vo -> assertThat(vo.getEquipments()).isEmpty())
            .verifyComplete();
        verify(client).listAll(eq(EquipmentGroup.class), any(), eq(ORDER));
        verify(client).listAll(eq(Equipment.class), any(), eq(ORDER));
        verifyNoMoreInteractions(client);
    }
}
