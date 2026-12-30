package io.github.hanserwei.equipment;

import static org.springdoc.core.fn.builders.parameter.Builder.parameterBuilder;
import static run.halo.app.extension.index.query.Queries.contains;
import static run.halo.app.extension.index.query.Queries.equal;
import static run.halo.app.extension.index.query.Queries.isNull;

import io.swagger.v3.oas.annotations.enums.ParameterIn;
import org.springdoc.core.fn.builders.operation.Builder;
import org.springframework.data.domain.Sort;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ExtensionUtil;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ReactiveExtensionReadClient;
import run.halo.app.extension.router.SortableRequest;

public class EquipmentQuery extends SortableRequest {
    public static final Sort EQUIPMENT_ORDER = Sort.by("spec.priority").and(ExtensionUtil.defaultSort());
    // Keep the existing theme order until the documented ordering change is approved.
    public static final Sort PUBLIC_GROUP_ORDER =
        Sort.by(Sort.Direction.DESC, "spec.priority").and(ExtensionUtil.defaultSort());

    public EquipmentQuery(ServerWebExchange exchange) {
        super(exchange);
    }

    @Override
    public ListOptions toListOptions() {
        var options = ListOptions.builder(super.toListOptions());
        var keyword = queryParams.getFirst("keyword");
        if (StringUtils.hasText(keyword)) {
            options.andQuery(contains("spec.displayName", keyword));
        }
        var group = queryParams.getFirst("group");
        if (StringUtils.hasText(group)) {
            options.andQuery(equal("spec.groupName", group));
        }
        return options.build();
    }

    public static ListOptions visible(ListOptions options) {
        return ListOptions.builder(options).andQuery(isNull("metadata.deletionTimestamp")).build();
    }

    public static ListOptions inGroup(String name) {
        return ListOptions.builder().andQuery(equal("spec.groupName", name)).build();
    }

    static Mono<Integer> countForGroup(ReactiveExtensionReadClient client, EquipmentGroup group) {
        return client.countBy(Equipment.class, visible(inGroup(group.getMetadata().getName())))
            .map(Math::toIntExact);
    }

    public static void buildParameters(Builder builder) {
        SortableRequest.buildParameters(builder);
        builder.parameter(parameterBuilder().in(ParameterIn.QUERY).name("keyword")
                .description("Equipment display name contains this text").implementation(String.class))
            .parameter(parameterBuilder().in(ParameterIn.QUERY).name("group")
                .description("Group resource name").implementation(String.class));
    }
}
