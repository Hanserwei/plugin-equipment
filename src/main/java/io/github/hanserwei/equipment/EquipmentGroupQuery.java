package io.github.hanserwei.equipment;

import org.springframework.web.server.ServerWebExchange;

/** Group queries only expose the common selectors, keyword, pagination and sort. */
public final class EquipmentGroupQuery extends EquipmentListQuery {
    public EquipmentGroupQuery(ServerWebExchange exchange) {
        super(exchange);
    }
}
