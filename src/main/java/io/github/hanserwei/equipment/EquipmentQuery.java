package io.github.hanserwei.equipment;

import static org.springdoc.core.fn.builders.parameter.Builder.parameterBuilder;
import static org.springdoc.core.fn.builders.schema.Builder.schemaBuilder;
import static run.halo.app.extension.index.query.Queries.equal;

import io.swagger.v3.oas.annotations.enums.ParameterIn;
import java.util.List;
import java.util.Set;
import org.springdoc.core.fn.builders.operation.Builder;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;
import run.halo.app.extension.ListOptions;

public final class EquipmentQuery extends EquipmentListQuery {
    public EquipmentQuery(ServerWebExchange exchange) {
        super(exchange);
    }

    @Override
    protected boolean sortable(String field) {
        return super.sortable(field)
            || Set.of("spec.groupName", "spec.deviceType", "spec.status", "spec.featured").contains(field);
    }

    @Override
    public ListOptions toListOptions() {
        var options = ListOptions.builder(super.toListOptions());
        var group = queryParams.getFirst("group");
        if (StringUtils.hasText(group)) {
            options.andQuery(equal("spec.groupName", group));
        }
        filter(options, "deviceType", Equipment.DEVICE_TYPES);
        filter(options, "status", Equipment.STATUSES);
        var featured = queryParams.getFirst("featured");
        if (featured != null) {
            if (!"true".equalsIgnoreCase(featured) && !"false".equalsIgnoreCase(featured)) {
                throw new ServerWebInputException("featured must be true or false");
            }
            options.andQuery(equal("spec.featured", Boolean.valueOf(featured)));
        }
        return options.build();
    }

    private void filter(ListOptions.ListOptionsBuilder options, String field, List<String> allowed) {
        var value = queryParams.getFirst(field);
        if (value != null) {
            if (!allowed.contains(value)) {
                throw new ServerWebInputException(field + " must be one of " + allowed);
            }
            options.andQuery(equal("spec." + field, value));
        }
    }

    public static ListOptions inGroup(String name) {
        return ListOptions.builder().andQuery(equal("spec.groupName", name)).build();
    }

    public static void buildParameters(Builder builder) {
        EquipmentListQuery.buildParameters(builder);
        builder.parameter(parameterBuilder().in(ParameterIn.QUERY).name("group")
                .description("Group resource name").implementation(String.class))
            .parameter(parameterBuilder().in(ParameterIn.QUERY).name("deviceType")
                .description("Device category").schema(schemaBuilder().type("string")
                    .allowableValues(Equipment.DEVICE_TYPES.toArray(String[]::new))))
            .parameter(parameterBuilder().in(ParameterIn.QUERY).name("status")
                .description("Usage status").schema(schemaBuilder().type("string")
                    .allowableValues(Equipment.STATUSES.toArray(String[]::new))))
            .parameter(parameterBuilder().in(ParameterIn.QUERY).name("featured")
                .description("Filter by featured flag. Missing flags are false.")
                .implementation(Boolean.class));
    }
}
