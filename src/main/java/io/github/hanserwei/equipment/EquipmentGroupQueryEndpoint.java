package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentPublicEndpoint.API;
import static org.springdoc.core.fn.builders.apiresponse.Builder.responseBuilder;
import static org.springdoc.webflux.core.fn.SpringdocRouteBuilder.route;

import io.github.hanserwei.equipment.finders.EquipmentPublicQueryService;
import io.github.hanserwei.equipment.vo.EquipmentGroupVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;
import run.halo.app.core.extension.endpoint.CustomEndpoint;
import run.halo.app.extension.GroupVersion;
import run.halo.app.extension.ListResult;

@Component
@RequiredArgsConstructor
public class EquipmentGroupQueryEndpoint implements CustomEndpoint {
    private final EquipmentPublicQueryService service;

    @Override
    public GroupVersion groupVersion() {
        return GroupVersion.parseAPIVersion(API);
    }

    @Override
    public RouterFunction<ServerResponse> endpoint() {
        return route().GET("equipmentgroups", this::list, op -> {
            op.operationId("queryEquipmentGroups").tag(API + "/EquipmentGroup")
                .description("List equipment groups with member counts, without inline equipment.")
                .response(responseBuilder()
                    .implementation(ListResult.generateGenericClass(EquipmentGroupVo.class)));
            EquipmentGroupQuery.buildParameters(op);
        }).build();
    }

    private Mono<ServerResponse> list(ServerRequest request) {
        var query = new EquipmentGroupQuery(request.exchange());
        return service.listGroups(query.toListOptions(), query.toPageRequest())
            .flatMap(groups -> ServerResponse.ok().bodyValue(groups));
    }
}
