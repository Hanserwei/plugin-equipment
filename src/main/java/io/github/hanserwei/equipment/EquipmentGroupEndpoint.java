package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentConsoleEndpoint.API;
import static org.springdoc.core.fn.builders.apiresponse.Builder.responseBuilder;
import static org.springdoc.core.fn.builders.parameter.Builder.parameterBuilder;
import static org.springdoc.webflux.core.fn.SpringdocRouteBuilder.route;

import io.github.hanserwei.equipment.service.EquipmentGroupService;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.ServerResponse;
import run.halo.app.core.extension.endpoint.CustomEndpoint;
import run.halo.app.extension.GroupVersion;
import run.halo.app.extension.ListResult;

@Component
@RequiredArgsConstructor
public class EquipmentGroupEndpoint implements CustomEndpoint {
    private static final String TAG = API + "/EquipmentGroup";
    private final EquipmentGroupService service;

    @Override
    public GroupVersion groupVersion() {
        return GroupVersion.parseAPIVersion(API);
    }

    @Override
    public RouterFunction<ServerResponse> endpoint() {
        return route()
            .GET("equipmentgroups", request ->
                service.listEquipmentGroup(new EquipmentGroupQuery(request.exchange()))
                    .flatMap(groups -> ServerResponse.ok().bodyValue(groups)), op -> {
                        op.operationId("ListEquipmentGroups").tag(TAG)
                            .response(responseBuilder()
                                .implementation(ListResult.generateGenericClass(EquipmentGroup.class)));
                        EquipmentGroupQuery.buildParameters(op);
                    })
            .DELETE("equipmentgroups/{name}", request ->
                service.deleteEquipmentGroup(request.pathVariable("name"))
                    .flatMap(group -> ServerResponse.ok().bodyValue(group)), op ->
                op.operationId("DeleteEquipmentGroup").tag(TAG)
                    .description("Mark a group for deletion. Its members are removed asynchronously.")
                    .parameter(parameterBuilder().name("name").in(ParameterIn.PATH)
                        .implementation(String.class).required(true))
                    .response(responseBuilder().implementation(EquipmentGroup.class)))
            .build();
    }
}
