package io.github.hanserwei.equipment;

import static org.springdoc.core.fn.builders.apiresponse.Builder.responseBuilder;
import static org.springdoc.webflux.core.fn.SpringdocRouteBuilder.route;

import io.github.hanserwei.equipment.finders.EquipmentPublicQueryService;
import io.github.hanserwei.equipment.vo.EquipmentVo;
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
public class EquipmentPublicEndpoint implements CustomEndpoint {
    static final String API = "api.equipment.hanserwei.github.io/v1alpha1";
    private final EquipmentPublicQueryService service;

    @Override
    public GroupVersion groupVersion() {
        return GroupVersion.parseAPIVersion(API);
    }

    @Override
    public RouterFunction<ServerResponse> endpoint() {
        return route().GET("equipments", this::list, op -> {
            op.operationId("queryEquipments").tag(API + "/Equipment")
                .response(responseBuilder()
                    .implementation(ListResult.generateGenericClass(EquipmentVo.class)));
            EquipmentQuery.buildParameters(op);
        }).build();
    }

    private Mono<ServerResponse> list(ServerRequest request) {
        var query = new EquipmentQuery(request.exchange());
        return service.listEquipments(query.toListOptions(), query.toPageRequest())
            .flatMap(items -> ServerResponse.ok().bodyValue(items));
    }
}
