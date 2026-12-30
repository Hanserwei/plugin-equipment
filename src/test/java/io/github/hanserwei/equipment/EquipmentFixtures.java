package io.github.hanserwei.equipment;

import java.time.Instant;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import run.halo.app.extension.Metadata;

final class EquipmentFixtures {
    private EquipmentFixtures() {}

    static MockServerWebExchange exchange(String query) {
        return MockServerWebExchange.from(MockServerHttpRequest.get("/?" + query));
    }

    static Equipment equipment(String name, String group) {
        var item = new Equipment();
        item.setMetadata(metadata(name));
        item.setSpec(new Equipment.EquipmentSpec());
        item.getSpec().setDisplayName(name);
        item.getSpec().setGroupName(group);
        return item;
    }

    static EquipmentGroup group(String name) {
        var group = new EquipmentGroup();
        group.setMetadata(metadata(name));
        group.setSpec(new EquipmentGroup.EquipmentGroupSpec());
        group.getSpec().setDisplayName(name);
        return group;
    }

    private static Metadata metadata(String name) {
        var metadata = new Metadata();
        metadata.setName(name);
        metadata.setCreationTimestamp(Instant.parse("2025-06-27T09:30:00Z"));
        metadata.setVersion(10L);
        return metadata;
    }
}
