package io.github.hanserwei.equipment;

import static org.springdoc.core.fn.builders.parameter.Builder.parameterBuilder;
import static run.halo.app.extension.index.query.Queries.contains;
import static run.halo.app.extension.index.query.Queries.isNull;

import io.swagger.v3.oas.annotations.enums.ParameterIn;
import java.util.LinkedHashMap;
import java.util.Set;
import org.springdoc.core.fn.builders.operation.Builder;
import org.springframework.data.domain.Sort;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;
import run.halo.app.core.extension.endpoint.SortResolver;
import run.halo.app.extension.ExtensionUtil;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.PageRequestImpl;
import run.halo.app.extension.router.SortableRequest;

public abstract class EquipmentListQuery extends SortableRequest {
    public static final Sort ORDER = Sort.by("spec.priority").and(ExtensionUtil.defaultSort());

    protected EquipmentListQuery(ServerWebExchange exchange) {
        super(exchange);
    }

    @Override
    public ListOptions toListOptions() {
        var options = ListOptions.builder(super.toListOptions());
        var keyword = queryParams.getFirst("keyword");
        if (StringUtils.hasText(keyword)) {
            options.andQuery(contains("spec.displayName", keyword.strip()));
        }
        return options.build();
    }

    @Override
    public Sort getSort() {
        var requested = SortResolver.defaultInstance.resolve(exchange);
        if (requested.isUnsorted()) {
            return ORDER;
        }
        var orders = new LinkedHashMap<String, Sort.Order>();
        for (var order : requested) {
            if (!sortable(order.getProperty())) {
                throw new ServerWebInputException("Unsupported sort field: " + order.getProperty());
            }
            orders.putIfAbsent(order.getProperty(), order);
        }
        ORDER.forEach(order -> orders.putIfAbsent(order.getProperty(), order));
        return Sort.by(orders.values().toArray(Sort.Order[]::new));
    }

    protected boolean sortable(String field) {
        return ORDER.getOrderFor(field) != null
            || Set.of("spec.displayName", "metadata.deletionTimestamp").contains(field);
    }

    @Override
    public Integer getPage() {
        return number("page", 1);
    }

    @Override
    public Integer getSize() {
        return number("size", PageRequestImpl.MAX_SIZE);
    }

    private int number(String key, int fallback) {
        var value = queryParams.getFirst(key);
        if (!StringUtils.hasText(value)) {
            return fallback;
        }
        try {
            int number = Integer.parseInt(value);
            if (number >= 0) {
                return number == 0 ? fallback : number;
            }
        } catch (NumberFormatException ignored) {
            // Return the same field-specific error for overflowing and negative numbers.
        }
        throw new ServerWebInputException(key + " must be a non-negative integer");
    }

    public static ListOptions visible(ListOptions options) {
        return ListOptions.builder(options).andQuery(isNull("metadata.deletionTimestamp")).build();
    }

    public static void buildParameters(Builder builder) {
        SortableRequest.buildParameters(builder);
        builder.parameter(parameterBuilder().in(ParameterIn.QUERY).name("keyword")
            .description("Text contained in the display name. Blank values are ignored.")
            .implementation(String.class));
    }
}
