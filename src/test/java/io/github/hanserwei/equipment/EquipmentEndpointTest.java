package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentFixtures.equipment;
import static io.github.hanserwei.equipment.EquipmentFixtures.group;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springdoc.core.utils.Constants.OPERATION_ATTRIBUTE;

import io.github.hanserwei.equipment.finders.impl.EquipmentPublicQueryServiceImpl;
import io.github.hanserwei.equipment.service.impl.EquipmentGroupServiceImpl;
import io.github.hanserwei.equipment.service.impl.EquipmentServiceImpl;
import io.github.hanserwei.equipment.vo.EquipmentGroupVo;
import io.github.hanserwei.equipment.vo.EquipmentVo;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import java.lang.reflect.ParameterizedType;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springdoc.core.fn.builders.operation.Builder;
import org.springdoc.webflux.core.visitor.RouterFunctionVisitor;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.PageRequest;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.ReactiveExtensionReadClient;
import run.halo.app.extension.ReactivePresentationExtensionClient;

class EquipmentEndpointTest {
    private final ReactiveExtensionClient source = mock(ReactiveExtensionClient.class);
    private final ReactivePresentationExtensionClient presentation = mock(ReactivePresentationExtensionClient.class);
    private final EquipmentPublicQueryServiceImpl reads = new EquipmentPublicQueryServiceImpl(presentation);
    private final EquipmentConsoleEndpoint equipment = new EquipmentConsoleEndpoint(new EquipmentServiceImpl(source));
    private final EquipmentGroupEndpoint groups = new EquipmentGroupEndpoint(new EquipmentGroupServiceImpl(source));
    private final EquipmentPublicEndpoint publicEquipment = new EquipmentPublicEndpoint(reads);
    private final EquipmentGroupQueryEndpoint publicGroups = new EquipmentGroupQueryEndpoint(reads);

    private WebTestClient http(boolean console) {
        var router = console ? equipment.endpoint().and(groups.endpoint())
            : publicEquipment.endpoint().and(publicGroups.endpoint());
        return WebTestClient.bindToRouterFunction(router).build();
    }

    @Test
    void openApiHasFiveUniqueOperationsAndCorrectTagsParametersAndResponseTypes() {
        var operations = new HashMap<String, Operation>();
        for (var endpoint : List.of(equipment, groups, publicEquipment, publicGroups)) {
            var visitor = new RouterFunctionVisitor();
            endpoint.endpoint().accept(visitor);
            for (var route : visitor.getRouterFunctionDatas()) {
                var builder = (Builder) route.getAttributes().get(OPERATION_ATTRIBUTE);
                var op = builder.build().getOperation();
                assertThat(operations.put(op.operationId(), op)).isNull();
                boolean group = route.getPath().contains("equipmentgroups");
                assertThat(op.tags()).containsExactly(endpoint.groupVersion()
                    + (group ? "/EquipmentGroup" : "/Equipment"));
                if (route.getPath().endsWith("/{name}")) {
                    assertThat(op.operationId()).isEqualTo("DeleteEquipmentGroup");
                    assertThat(op.parameters()).singleElement().satisfies(param -> {
                        assertThat(param.in()).isEqualTo(ParameterIn.PATH);
                        assertThat(param.name()).isEqualTo("name");
                        assertThat(param.required()).isTrue();
                    });
                    assertThat(response(op)).isEqualTo(EquipmentGroup.class);
                    continue;
                }
                assertThat(op.parameters()).allMatch(param -> param.in() == ParameterIn.QUERY);
                var names = Arrays.stream(op.parameters()).map(Parameter::name).toList();
                if (group) {
                    assertThat(names).containsExactlyInAnyOrder("page", "size", "sort",
                        "fieldSelector", "labelSelector", "keyword");
                } else {
                    assertThat(names).containsExactlyInAnyOrder("page", "size", "sort",
                        "fieldSelector", "labelSelector", "keyword", "group", "featured", "deviceType", "status");
                    assertThat(parameter(op, "featured").schema().implementation()).isEqualTo(Boolean.class);
                    assertThat(parameter(op, "status").schema().allowableValues())
                        .containsExactlyElementsOf(Equipment.STATUSES);
                    assertThat(parameter(op, "deviceType").schema().allowableValues())
                        .containsExactlyElementsOf(Equipment.DEVICE_TYPES);
                }
            }
        }
        assertThat(operations).containsOnlyKeys("ListEquipments", "ListEquipmentGroups",
            "DeleteEquipmentGroup", "queryEquipments", "queryEquipmentGroups");
        assertListResponse(operations.get("ListEquipments"), Equipment.class);
        assertListResponse(operations.get("ListEquipmentGroups"), EquipmentGroup.class);
        assertListResponse(operations.get("queryEquipments"), EquipmentVo.class);
        assertListResponse(operations.get("queryEquipmentGroups"), EquipmentGroupVo.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void groupsAcceptBlankAndNonBlankKeywordWithoutMemberLookups(boolean console) {
        ReactiveExtensionReadClient client = console ? source : presentation;
        var daily = group("daily");
        daily.setStatus(new EquipmentGroup.EquipmentGroupStatus(7));
        when(client.listBy(eq(EquipmentGroup.class), any(), any()))
            .thenReturn(Mono.just(new ListResult<>(1, 5, 1, List.of(daily))));
        var http = http(console);
        for (var value : List.of("", "day")) {
            http.get().uri("/equipmentgroups?page=1&size=5&keyword=" + value)
                .exchange().expectStatus().isOk().expectBody()
                .jsonPath("$.items[0].metadata.name").isEqualTo("daily")
                .jsonPath("$.items[0].status.equipmentCount").isEqualTo(7)
                .jsonPath("$.items[0].equipments").doesNotExist();
        }
        var filters = ArgumentCaptor.forClass(ListOptions.class);
        var paging = ArgumentCaptor.forClass(PageRequest.class);
        verify(client, org.mockito.Mockito.times(2))
            .listBy(eq(EquipmentGroup.class), filters.capture(), paging.capture());
        assertThat(filters.getAllValues().getFirst().toString()).doesNotContain("spec.displayName");
        assertThat(filters.getValue().toString()).contains("spec.displayName", "day");
        assertThat(paging.getValue().getSort()).isEqualTo(EquipmentListQuery.ORDER);
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void equipmentAcceptsCombinedServerSideFilters(boolean console) {
        ReactiveExtensionReadClient client = console ? source : presentation;
        when(client.listBy(eq(Equipment.class), any(), any())).thenReturn(Mono.just(
            new ListResult<>(2, 10, 11, List.of(equipment("pc", "daily")))));
        http(console).get().uri("/equipments?page=2&size=10&group=daily&keyword=pc"
                + "&deviceType=desktop&status=standby&featured=true&sort=spec.priority,asc")
            .exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.items[0].spec.groupName").isEqualTo("daily")
            .jsonPath("$.total").isEqualTo(11);
        var filters = ArgumentCaptor.forClass(ListOptions.class);
        var paging = ArgumentCaptor.forClass(PageRequest.class);
        verify(client).listBy(eq(Equipment.class), filters.capture(), paging.capture());
        assertThat(filters.getValue().toString()).contains("daily", "pc", "desktop", "standby", "true");
        assertThat(filters.getValue().toString().contains("metadata.deletionTimestamp")).isEqualTo(!console);
        assertThat(paging.getValue().getSort()).isEqualTo(EquipmentListQuery.ORDER);
    }

    @ParameterizedTest
    @ValueSource(strings = {"equipments?deviceType=camera", "equipments?status=online",
        "equipments?featured=1", "equipments?size=-1", "equipmentgroups?page=NaN",
        "equipmentgroups?size=9999999999999", "equipmentgroups?sort=spec.groupName,desc"})
    void rejectsInvalidParametersBeforeQuerying(String path) {
        for (boolean console : List.of(true, false)) {
            http(console).get().uri("/" + path).exchange().expectStatus().isBadRequest();
        }
        verifyNoInteractions(source, presentation);
    }

    @Test
    void consoleDeleteUsesTheVersionedParentAndPublicApiIsReadOnly() {
        var daily = group("daily");
        when(source.get(EquipmentGroup.class, "daily")).thenReturn(Mono.just(daily));
        when(source.delete(daily)).thenReturn(Mono.just(daily));
        http(true).delete().uri("/equipmentgroups/daily").exchange()
            .expectStatus().isOk().expectBody().jsonPath("$.metadata.finalizers[0]")
            .isEqualTo(EquipmentGroupReconciler.FINALIZER);
        http(false).delete().uri("/equipmentgroups/daily").exchange().expectStatus().isNotFound();
        verifyNoInteractions(presentation);
        verify(source).delete(daily);
    }

    private static void assertListResponse(Operation operation, Class<?> type) {
        var result = (ParameterizedType) response(operation).getGenericSuperclass();
        assertThat(result.getRawType()).isEqualTo(ListResult.class);
        assertThat(result.getActualTypeArguments()).containsExactly(type);
    }

    private static Class<?> response(Operation op) {
        return op.responses()[0].content()[0].schema().implementation();
    }

    private static Parameter parameter(Operation op, String name) {
        return Arrays.stream(op.parameters()).filter(p -> p.name().equals(name)).findFirst().orElseThrow();
    }
}
