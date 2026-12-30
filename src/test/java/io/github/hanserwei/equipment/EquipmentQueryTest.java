package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentFixtures.exchange;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.data.domain.Sort.Order.asc;
import static org.springframework.data.domain.Sort.Order.desc;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.Sort;
import org.springframework.web.server.ServerWebInputException;
import run.halo.app.extension.PageRequestImpl;

class EquipmentQueryTest {
    @ParameterizedTest
    @ValueSource(strings = {"", "sort=spec.priority,asc", "keyword=", "keyword=  "})
    void bothResourcesShareTheSameStableDefault(String params) {
        var expected = Sort.by(asc("spec.priority"), desc("metadata.creationTimestamp"), asc("metadata.name"));
        for (var query : List.of(new EquipmentQuery(exchange(params)), new EquipmentGroupQuery(exchange(params)))) {
            var page = query.toPageRequest();
            assertThat(page.getSort()).isEqualTo(expected);
            assertThat(page.getPageNumber()).isOne();
            assertThat(page.getPageSize()).isEqualTo(PageRequestImpl.MAX_SIZE);
            assertThat(query.toListOptions().toString()).doesNotContain("spec.displayName");
        }
    }

    @Test
    void allowsExplicitIndexedSortAndAddsStableTieBreakersOnce() {
        var query = new EquipmentGroupQuery(exchange("sort=spec.displayName,desc&sort=spec.priority,asc"));
        assertThat(query.getSort()).isEqualTo(Sort.by(desc("spec.displayName"),
            asc("spec.priority"), desc("metadata.creationTimestamp"), asc("metadata.name")));
    }

    @Test
    void groupQueriesNeverReferenceEquipmentOnlyIndexes() {
        var query = new EquipmentGroupQuery(exchange("keyword=work&group=g&status=standby&featured=true"));
        assertThat(query.toListOptions().toString()).contains("spec.displayName", "work")
            .doesNotContain("spec.groupName", "spec.featured", "spec.status");
        assertThatThrownBy(() -> new EquipmentGroupQuery(exchange("sort=spec.status,asc")).getSort())
            .isInstanceOf(ServerWebInputException.class);
    }
}
