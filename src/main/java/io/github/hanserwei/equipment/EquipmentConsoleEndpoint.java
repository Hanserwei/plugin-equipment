package io.github.hanserwei.equipment;

import static org.springdoc.core.fn.builders.apiresponse.Builder.responseBuilder;
import static org.springdoc.webflux.core.fn.SpringdocRouteBuilder.route;

import io.github.hanserwei.equipment.service.EquipmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerResponse;
import run.halo.app.core.extension.endpoint.CustomEndpoint;
import run.halo.app.extension.GroupVersion;
import run.halo.app.extension.ListResult;

@Component
@RequiredArgsConstructor
public class EquipmentConsoleEndpoint implements CustomEndpoint {
    static final String API = "console.api.equipment.hanserwei.github.io/v1alpha1";
    private final EquipmentService service;

    @Override
    public GroupVersion groupVersion() {
        return GroupVersion.parseAPIVersion(API);
    }

    @Override
    public RouterFunction<ServerResponse> endpoint() {
        return route().GET("equipments", request ->
            service.listEquipment(new EquipmentQuery(request.exchange()))
                .flatMap(items -> ServerResponse.ok().bodyValue(items)), op -> {
                    op.operationId("ListEquipments").tag(API + "/Equipment")
                        .response(responseBuilder()
                            .implementation(ListResult.generateGenericClass(Equipment.class)));
                    EquipmentQuery.buildParameters(op);
                }).build();
    }
}
