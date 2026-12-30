package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentFixtures.exchange;
import static io.github.hanserwei.equipment.EquipmentFixtures.group;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import io.github.hanserwei.equipment.service.impl.EquipmentGroupServiceImpl;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.PageRequest;
import run.halo.app.extension.ReactiveExtensionClient;

class EquipmentGroupServiceImplTest {
    private final ReactiveExtensionClient client = mock(ReactiveExtensionClient.class);
    private final EquipmentGroupServiceImpl service = new EquipmentGroupServiceImpl(client);

    @Test
    void listsStoredStatusInOneQueryIncludingTerminatingGroups() {
        var daily = group("daily");
        daily.setStatus(new EquipmentGroup.EquipmentGroupStatus(8));
        var result = new ListResult<>(1, 10, 2, List.of(daily, group("legacy")));
        when(client.listBy(eq(EquipmentGroup.class), any(), any())).thenReturn(Mono.just(result));
        var query = new EquipmentGroupQuery(exchange("keyword=da&size=10"));
        StepVerifier.create(service.listEquipmentGroup(query)).expectNext(result).verifyComplete();
        var options = ArgumentCaptor.forClass(ListOptions.class);
        var page = ArgumentCaptor.forClass(PageRequest.class);
        verify(client).listBy(eq(EquipmentGroup.class), options.capture(), page.capture());
        verifyNoMoreInteractions(client);
        assertThat(options.getValue().toString()).contains("spec.displayName", "da")
            .doesNotContain("metadata.deletionTimestamp");
        assertThat(page.getValue().getSort()).isEqualTo(EquipmentListQuery.ORDER);
    }

    @Test
    void marksOnlyTheParentAndProtectsGroupsEvenBeforeBackfill() {
        var parent = group("daily");
        parent.getMetadata().setFinalizers(Set.of("other"));
        when(client.get(EquipmentGroup.class, "daily")).thenReturn(Mono.just(parent));
        when(client.delete(parent)).thenReturn(Mono.just(parent));
        StepVerifier.create(service.deleteEquipmentGroup("daily")).expectNext(parent).verifyComplete();
        assertThat(parent.getMetadata().getFinalizers())
            .containsExactlyInAnyOrder("other", EquipmentGroupReconciler.FINALIZER);
        verify(client).get(EquipmentGroup.class, "daily");
        verify(client).delete(parent);
        verifyNoMoreInteractions(client);
    }

    @Test
    void repeatedDeletionNeverReaddsReleasedFinalizers() {
        var parent = group("daily");
        parent.getMetadata().setDeletionTimestamp(Instant.now());
        when(client.get(EquipmentGroup.class, "daily")).thenReturn(Mono.just(parent));
        StepVerifier.create(service.deleteEquipmentGroup("daily")).expectNext(parent).verifyComplete();
        assertThat(parent.getMetadata().getFinalizers()).isNull();
        verify(client).get(EquipmentGroup.class, "daily");
        verifyNoMoreInteractions(client);
    }
}
