package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentFixtures.equipment;
import static io.github.hanserwei.equipment.EquipmentFixtures.exchange;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static run.halo.app.extension.index.query.Queries.equal;
import static run.halo.app.extension.index.query.Queries.empty;

import io.github.hanserwei.equipment.service.impl.EquipmentServiceImpl;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.PageRequest;
import run.halo.app.extension.ReactiveExtensionClient;

class EquipmentServiceImplTest {
    private final ReactiveExtensionClient client = mock(ReactiveExtensionClient.class);
    private final EquipmentServiceImpl service = new EquipmentServiceImpl(client);

    @Test
    void filtersAndSortsBeforePaginationWhileRetainingHaloSelectors() {
        var query = new EquipmentQuery(exchange("page=3&size=5&keyword=pc&group=daily"
            + "&deviceType=desktop&status=in-use&featured=false&labelSelector=brand=halo"
            + "&fieldSelector=metadata.name!=test"));
        var result = new ListResult<>(3, 5, 11, List.of(equipment("pc", "daily")));
        when(client.listBy(eq(Equipment.class), any(), any())).thenReturn(Mono.just(result));
        StepVerifier.create(service.listEquipment(query)).expectNext(result).verifyComplete();

        var options = ArgumentCaptor.forClass(ListOptions.class);
        var page = ArgumentCaptor.forClass(PageRequest.class);
        verify(client).listBy(eq(Equipment.class), options.capture(), page.capture());
        verifyNoMoreInteractions(client);
        assertThat(options.getValue().toString())
            .contains("spec.displayName", "pc", "spec.groupName", "daily", "brand", "halo", "test",
                "spec.deviceType", "desktop", "spec.status", "in-use", "spec.featured", "false")
            .doesNotContain("metadata.deletionTimestamp");
        assertThat(page.getValue().getPageNumber()).isEqualTo(3);
        assertThat(page.getValue().getPageSize()).isEqualTo(5);
        assertThat(page.getValue().getSort()).isEqualTo(EquipmentListQuery.ORDER);
    }

    @Test
    void queriesTheBooleanIndexWithABoolean() {
        var query = new EquipmentQuery(exchange("featured=false"));
        assertThat(query.toListOptions().toCondition()).isEqualTo(empty().and(equal("spec.featured", false)));
    }
}
