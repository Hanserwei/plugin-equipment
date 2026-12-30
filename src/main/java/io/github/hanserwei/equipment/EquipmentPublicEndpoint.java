package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentQuery.PUBLIC_GROUP_ORDER;
import static io.github.hanserwei.equipment.EquipmentQuery.countForGroup;
import static io.github.hanserwei.equipment.EquipmentQuery.visible;
import static org.springdoc.core.fn.builders.apiresponse.Builder.responseBuilder;
import static org.springdoc.webflux.core.fn.SpringdocRouteBuilder.route;

import io.github.hanserwei.equipment.vo.EquipmentGroupVo;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.core.extension.endpoint.CustomEndpoint;
import run.halo.app.extension.GroupVersion;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.ReactivePresentationExtensionClient;
import run.halo.app.extension.router.SortableRequest;

@Component
@RequiredArgsConstructor
public class EquipmentPublicEndpoint implements CustomEndpoint {
    private static final String API = "api.equipment.hanserwei.github.io/v1alpha1";
    private final ReactivePresentationExtensionClient client;

    @Override
    public GroupVersion groupVersion() {
        return GroupVersion.parseAPIVersion(API);
    }

    @Override
    public RouterFunction<ServerResponse> endpoint() {
        return route()
            .GET("equipments", this::listEquipment, op -> {
                op.operationId("queryEquipments").tag(API + "/Equipment")
                    .response(responseBuilder().implementation(ListResult.generateGenericClass(EquipmentVo.class)));
                EquipmentQuery.buildParameters(op);
            })
            .GET("equipmentgroups", this::listGroups, op -> {
                op.operationId("queryEquipmentGroups").tag(API + "/EquipmentGroup")
                    .response(responseBuilder().implementation(ListResult.generateGenericClass(EquipmentGroupVo.class)));
                SortableRequest.buildParameters(op);
            })
            .build();
    }

    private Mono<ServerResponse> listEquipment(ServerRequest request) {
        var query = new EquipmentQuery(request.exchange());
        return client.listBy(Equipment.class, visible(query.toListOptions()), query.toPageRequest())
            .map(EquipmentVo::fromPage)
            .flatMap(items -> ServerResponse.ok().bodyValue(items));
    }

    private Mono<ServerResponse> listGroups(ServerRequest request) {
        var query = new SortableRequest(request.exchange());
        var paging = query.toPageRequest().withSort(PUBLIC_GROUP_ORDER);
        return client.listBy(EquipmentGroup.class, visible(query.toListOptions()), paging)
            .flatMap(page -> Flux.fromIterable(page.getItems())
                .concatMap(group -> countForGroup(client, group)
                    .map(count -> EquipmentGroupVo.from(group, count, null)))
                .collectList()
                .map(groups -> new ListResult<>(page.getPage(), page.getSize(), page.getTotal(), groups)))
            .flatMap(groups -> ServerResponse.ok().bodyValue(groups));
    }
}
