package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentFixtures.equipment;
import static io.github.hanserwei.equipment.EquipmentFixtures.group;
import static io.github.hanserwei.equipment.EquipmentListQuery.ORDER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static run.halo.app.extension.index.query.Queries.equal;
import static run.halo.app.extension.index.query.Queries.isNull;

import io.github.hanserwei.equipment.finders.impl.EquipmentPublicQueryServiceImpl;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.PageRequest;
import run.halo.app.extension.PageRequestImpl;
import run.halo.app.extension.ReactivePresentationExtensionClient;

class EquipmentPublicQueryServiceImplTest {
    private final ReactivePresentationExtensionClient client = mock(ReactivePresentationExtensionClient.class);
    private final EquipmentPublicQueryServiceImpl service = new EquipmentPublicQueryServiceImpl(client);

    @Test
    void groupPageUsesPersistedCountsAndNeverLoadsMembers() {
        var daily = group("daily");
        daily.setStatus(new EquipmentGroup.EquipmentGroupStatus(37));
        when(client.listBy(eq(EquipmentGroup.class), any(), any()))
            .thenReturn(Mono.just(new ListResult<>(2, 2, 4, List.of(daily, group("legacy")))));
        StepVerifier.create(service.listGroups(new ListOptions(), PageRequestImpl.of(2, 2)))
            .assertNext(page -> {
                assertThat(page.getTotal()).isEqualTo(4);
                assertThat(page.getPage()).isEqualTo(2);
                assertThat(page.getItems()).extracting(vo -> vo.getStatus().getEquipmentCount())
                    .containsExactly(37, 0);
                assertThat(page.getItems()).allMatch(vo -> vo.getEquipments() == null);
            }).verifyComplete();
        var paging = ArgumentCaptor.forClass(PageRequest.class);
        var options = ArgumentCaptor.forClass(ListOptions.class);
        verify(client).listBy(eq(EquipmentGroup.class), options.capture(), paging.capture());
        assertThat(options.getValue().toCondition()).isEqualTo(isNull("metadata.deletionTimestamp"));
        assertThat(paging.getValue().getSort()).isEqualTo(ORDER);
        verifyNoMoreInteractions(client);
    }

    @Test
    void keepsPagingAndFiltersAndSuppressesBothUnsafeLegacyFieldsWithoutWritingBack() {
        var pc = equipment("pc", "daily");
        pc.getSpec().setUrl("javascript:alert(1)");
        pc.getSpec().setCover("//third.party/image.png");
        when(client.listBy(eq(Equipment.class), any(), any()))
            .thenReturn(Mono.just(new ListResult<>(2, 5, 6, List.of(pc))));
        StepVerifier.create(service.listEquipments(EquipmentQuery.inGroup("daily"), PageRequestImpl.of(2, 5)))
            .assertNext(page -> {
                assertThat(page.getTotal()).isEqualTo(6);
                assertThat(page.getSize()).isEqualTo(5);
                assertThat(page.getPage()).isEqualTo(2);
                var vo = page.getItems().getFirst();
                assertThat(vo.getSpec().getUrl()).isNull();
                assertThat(vo.getSpec().getCover()).isNull();
            }).verifyComplete();
        assertThat(pc.getSpec().getUrl()).isEqualTo("javascript:alert(1)");
        assertThat(pc.getSpec().getCover()).isEqualTo("//third.party/image.png");
        var options = ArgumentCaptor.forClass(ListOptions.class);
        verify(client).listBy(eq(Equipment.class), options.capture(), any());
        assertThat(options.getValue().toCondition()).isEqualTo(
            equal("spec.groupName", "daily").and(isNull("metadata.deletionTimestamp")));
    }

    @Test
    void groupsOverOneThousandMembersWithTwoOrderedIndexQueries() {
        var daily = group("daily");
        when(client.listAll(eq(EquipmentGroup.class), any(), eq(ORDER)))
            .thenReturn(Flux.just(daily, group("empty"), group("work")));
        when(client.listAll(eq(Equipment.class), any(), eq(ORDER)))
            .thenReturn(Flux.range(0, 1001).map(i -> equipment("pc-" + i, "daily"))
                .concatWithValues(equipment("orphan", "missing"), equipment("workstation", "work"),
                    new Equipment()));
        StepVerifier.create(service.groupsWithEquipments())
            .assertNext(vo -> {
                assertThat(vo.getStatus().getEquipmentCount()).isEqualTo(1001);
                assertThat(vo.getEquipments().getFirst().getMetadata().getName()).isEqualTo("pc-0");
                assertThat(vo.getEquipments().getLast().getMetadata().getName()).isEqualTo("pc-1000");
            })
            .assertNext(vo -> {
                assertThat(vo.getStatus().getEquipmentCount()).isZero();
                assertThat(vo.getEquipments()).isEmpty();
            })
            .assertNext(vo -> assertThat(vo.getEquipments()).singleElement()
                .satisfies(item -> assertThat(item.getMetadata().getName()).isEqualTo("workstation")))
            .verifyComplete();
        assertThat(daily.getStatus()).isNull();
        var options = ArgumentCaptor.forClass(ListOptions.class);
        verify(client).listAll(eq(EquipmentGroup.class), options.capture(), eq(ORDER));
        assertThat(options.getValue().toCondition()).isEqualTo(isNull("metadata.deletionTimestamp"));
        verify(client).listAll(eq(Equipment.class), options.capture(), eq(ORDER));
        assertThat(options.getValue().toString())
            .contains("spec.groupName", "daily", "empty", "work", "metadata.deletionTimestamp");
        verifyNoMoreInteractions(client);
    }

    @Test
    void skipsMemberLookupWhenNoGroupsAreVisible() {
        when(client.listAll(eq(EquipmentGroup.class), any(), eq(ORDER))).thenReturn(Flux.empty());
        StepVerifier.create(service.groupsWithEquipments()).verifyComplete();
        verify(client).listAll(eq(EquipmentGroup.class), any(), eq(ORDER));
        verifyNoMoreInteractions(client);
    }
}
