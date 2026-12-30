package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentQuery.countForGroup;
import static org.springdoc.core.fn.builders.apiresponse.Builder.responseBuilder;
import static org.springdoc.core.fn.builders.parameter.Builder.parameterBuilder;
import static org.springdoc.webflux.core.fn.SpringdocRouteBuilder.route;

import io.swagger.v3.oas.annotations.enums.ParameterIn;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.core.extension.endpoint.CustomEndpoint;
import run.halo.app.extension.GroupVersion;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.router.SortableRequest;

@Component
@RequiredArgsConstructor
public class EquipmentConsoleEndpoint implements CustomEndpoint {
    private static final String API = "console.api.equipment.hanserwei.github.io/v1alpha1";
    private final ReactiveExtensionClient client;

    @Override
    public GroupVersion groupVersion() {
        return GroupVersion.parseAPIVersion(API);
    }

    @Override
    public RouterFunction<ServerResponse> endpoint() {
        return route()
            .GET("equipments", this::listEquipment, op -> {
                op.operationId("ListEquipments").tag(API + "/Equipment")
                    .response(responseBuilder().implementation(ListResult.generateGenericClass(Equipment.class)));
                EquipmentQuery.buildParameters(op);
            })
            .GET("equipmentgroups", this::listGroups, op -> {
                op.operationId("ListEquipmentGroups").tag(API + "/EquipmentGroup")
                    .response(responseBuilder().implementation(ListResult.generateGenericClass(EquipmentGroup.class)));
                SortableRequest.buildParameters(op);
            })
            .DELETE("equipmentgroups/{name}", this::deleteGroup, op ->
                op.operationId("DeleteEquipmentGroup").tag(API + "/EquipmentGroup")
                    .parameter(parameterBuilder().name("name").in(ParameterIn.PATH)
                        .implementation(String.class).required(true))
                    .response(responseBuilder().implementation(EquipmentGroup.class)))
            .build();
    }

    private Mono<ServerResponse> listEquipment(ServerRequest request) {
        var query = new EquipmentQuery(request.exchange());
        return client.listBy(Equipment.class, query.toListOptions(), query.toPageRequest())
            .flatMap(items -> ServerResponse.ok().bodyValue(items));
    }

    private Mono<ServerResponse> listGroups(ServerRequest request) {
        var query = new SortableRequest(request.exchange());
        return client.listBy(EquipmentGroup.class, query.toListOptions(), query.toPageRequest())
            .flatMap(page -> Flux.fromIterable(page.getItems())
                .concatMap(group -> countForGroup(client, group).map(count -> {
                    group.setStatus(new EquipmentGroup.EquipmentGroupStatus(count));
                    return group;
                }))
                .collectList()
                .map(groups -> new ListResult<>(page.getPage(), page.getSize(), page.getTotal(), groups)))
            .flatMap(groups -> ServerResponse.ok().bodyValue(groups));
    }

    // Retain the existing explicit Console delete operation until the finalizer takes ownership.
    private Mono<ServerResponse> deleteGroup(ServerRequest request) {
        var name = request.pathVariable("name");
        var members = EquipmentQuery.visible(EquipmentQuery.inGroup(name));
        return client.get(EquipmentGroup.class, name)
            .flatMap(client::delete)
            .flatMap(group -> client.listAll(Equipment.class, members, Sort.unsorted())
                .concatMap(client::delete)
                .then(Mono.just(group)))
            .flatMap(group -> ServerResponse.ok().bodyValue(group));
    }
}
