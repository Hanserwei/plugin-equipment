package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentFixtures.equipment;
import static io.github.hanserwei.equipment.EquipmentFixtures.group;
import static io.github.hanserwei.equipment.EquipmentGroupReconciler.FINALIZER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.web.reactive.function.server.RouterFunctions.route;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.fge.jsonpatch.JsonPatch;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;
import run.halo.app.extension.Extension;
import run.halo.app.extension.GroupVersionKind;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Unstructured;

class EquipmentWriteFilterTest {
    private static final String BASE = "/apis/equipment.hanserwei.github.io/v1alpha1/";
    private static final String GROUPS = BASE + "equipmentgroups";
    private static final String ITEMS = BASE + "equipments";
    private static final MediaType JSON_PATCH = MediaType.valueOf("application/json-patch+json");
    private static final GroupVersionKind GROUP = GroupVersionKind.fromExtension(EquipmentGroup.class);
    private static final GroupVersionKind EQUIPMENT = GroupVersionKind.fromExtension(Equipment.class);
    private final ReactiveExtensionClient client = mock(ReactiveExtensionClient.class);
    private final GroupWriteGuard writes = new GroupWriteGuard(client);
    private final AtomicInteger forwarded = new AtomicInteger();
    private final WebTestClient http = WebTestClient.bindToRouterFunction(
        route().POST("/**", this::echo).PUT("/**", this::echo).PATCH("/**", this::echo)
            .DELETE("/**", request -> {
                forwarded.incrementAndGet();
                return ServerResponse.ok().build();
            }).build())
        .webFilter(new EquipmentWriteFilter(client, writes)).build();

    private Mono<ServerResponse> echo(ServerRequest request) {
        forwarded.incrementAndGet();
        return request.bodyToMono(byte[].class).flatMap(bytes -> {
            assertThat(request.headers().contentLength()).hasValue(bytes.length);
            return ServerResponse.ok().contentType(MediaType.APPLICATION_JSON).bodyValue(bytes);
        });
    }

    @Test
    void groupPostProtectsImmediatelyAndIgnoresForgedStatus() {
        var body = """
            {"apiVersion":"equipment.hanserwei.github.io/v1alpha1","kind":"EquipmentGroup",
             "metadata":{"generateName":"group-","finalizers":["other"]},
             "spec":{"displayName":"  日常设备  "},"status":{"equipmentCount":999}}
            """;
        http.post().uri(GROUPS).contentType(MediaType.APPLICATION_JSON).bodyValue(body)
            .exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.spec.displayName").isEqualTo("日常设备")
            .jsonPath("$.metadata.generateName").isEqualTo("group-")
            .jsonPath("$.metadata.finalizers[0]").isEqualTo("other")
            .jsonPath("$.metadata.finalizers[1]").isEqualTo(FINALIZER)
            .jsonPath("$.status.equipmentCount").isEqualTo(0);
        verifyNoInteractions(client);
    }

    @Test
    void groupPutCannotEraseFinalizersOrOverwriteCounts() {
        var daily = group("daily");
        daily.getMetadata().setFinalizers(Set.of("another"));
        daily.setStatus(new EquipmentGroup.EquipmentGroupStatus(7));
        when(client.fetch(GROUP, "daily")).thenReturn(Mono.just(raw(daily)));
        var body = """
            {"apiVersion":"equipment.hanserwei.github.io/v1alpha1","kind":"EquipmentGroup",
             "metadata":{"name":"daily","version":10,"finalizers":[]},
             "spec":{"displayName":"Desk"},"status":{"equipmentCount":100}}
            """;
        http.put().uri(GROUPS + "/daily").contentType(MediaType.APPLICATION_JSON).bodyValue(body)
            .exchange().expectStatus().isOk().expectBody()
            .jsonPath("$.metadata.finalizers[0]").isEqualTo("another")
            .jsonPath("$.metadata.finalizers[1]").isEqualTo(FINALIZER)
            .jsonPath("$.status.equipmentCount").isEqualTo(7);
        http.put().uri(GROUPS + "/daily").contentType(MediaType.APPLICATION_JSON)
            .bodyValue(body.replace("Desk", "   ")).exchange().expectStatus().isBadRequest();
        http.put().uri(GROUPS + "/daily").contentType(MediaType.APPLICATION_JSON)
            .bodyValue(body.replace("10,", "9,")).exchange().expectStatus().isEqualTo(409);
        assertThat(forwarded).hasValue(1);
    }

    @Test
    void standardDeleteProtectsLegacyGroupBeforeForwardingAndSkipsAlreadyProtectedGroups() {
        var daily = group("daily");
        when(client.get(EquipmentGroup.class, "daily")).thenReturn(Mono.just(daily));
        when(client.update(daily)).thenAnswer(call -> {
            assertThat(forwarded).hasValue(0);
            assertThat(daily.getMetadata().getFinalizers()).contains(FINALIZER);
            return Mono.just(daily);
        });
        http.delete().uri(GROUPS + "/daily").exchange().expectStatus().isOk();
        http.delete().uri(GROUPS + "/daily").exchange().expectStatus().isOk();
        verify(client).update(daily);
        assertThat(forwarded).hasValue(2);
    }

    @Test
    void standardDeleteDoesNotProceedIfProtectionCannotBePersisted() {
        var daily = group("daily");
        when(client.get(EquipmentGroup.class, "daily")).thenReturn(Mono.just(daily));
        when(client.update(daily)).thenReturn(Mono.error(
            new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT)));
        http.delete().uri(GROUPS + "/daily").exchange().expectStatus().isEqualTo(409);
        assertThat(forwarded).hasValue(0);
    }

    @Test
    void cleansBlankAttributesPreservingOrderDuplicatesAndMultilineText() {
        when(client.fetch(EquipmentGroup.class, "daily")).thenReturn(Mono.just(group("daily")));
        post("""
            {"displayName":"  主机  ","deviceType":"desktop","status":"in-use","featured":false,
             "groupName":"daily","priority":-3,"cover":"/pc.png","url":"https://example.org",
             "attributes":[{},null,{"label":" ","value":" "},{"label":" Memory ","value":" 16 GB "},
               {"label":"Memory","value":" 8 GB\\nDDR5 "}]}
            """).expectStatus().isOk().expectBody()
            .jsonPath("$.spec.displayName").isEqualTo("主机")
            .jsonPath("$.spec.priority").isEqualTo(-3)
            .jsonPath("$.spec.attributes.length()").isEqualTo(2)
            .jsonPath("$.spec.attributes[0].label").isEqualTo("Memory")
            .jsonPath("$.spec.attributes[0].value").isEqualTo("16 GB")
            .jsonPath("$.spec.attributes[1].label").isEqualTo("Memory")
            .jsonPath("$.spec.attributes[1].value").isEqualTo("8 GB\nDDR5");
        assertThat(writes.hasWriters("daily")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "null", "{}", "{\"displayName\":\" \",\"groupName\":\"daily\"}",
        "{\"displayName\":\"pc\"}", "{\"displayName\":\"pc\",\"groupName\":\"a b\"}",
        "{\"displayName\":\"pc\",\"groupName\":\"daily\",\"deviceType\":\"unknown\"}",
        "{\"displayName\":\"pc\",\"groupName\":\"daily\",\"status\":\"bad\"}",
        "{\"displayName\":\"pc\",\"groupName\":\"daily\",\"featured\":\"true\"}",
        "{\"displayName\":\"pc\",\"groupName\":\"daily\",\"priority\":1.5}",
        "{\"displayName\":\"pc\",\"groupName\":\"daily\",\"priority\":2147483648}",
        "{\"displayName\":\"pc\",\"groupName\":\"daily\",\"attributes\":[{\"value\":\"incomplete\"}]}",
        "{\"displayName\":\"pc\",\"groupName\":\"daily\",\"attributes\":[42]}",
        "{\"displayName\":\"pc\",\"groupName\":\"daily\",\"url\":\"javascript:alert(1)\"}",
        "{\"displayName\":\"pc\",\"groupName\":\"daily\",\"cover\":\"//example.org/pic\"}"
    })
    void invalidFieldsAreRejectedBeforeForwarding(String spec) {
        post(spec).expectStatus().isBadRequest();
        assertThat(forwarded).hasValue(0);
        verifyNoInteractions(client);
    }

    @Test
    void validatesParentOnCreateAndUpdateAndReleasesFailedWriters() {
        when(client.fetch(EquipmentGroup.class, "missing")).thenReturn(Mono.empty());
        post("{\"displayName\":\"pc\",\"groupName\":\"missing\"}").expectStatus().isBadRequest();
        var parent = group("daily");
        parent.getMetadata().setDeletionTimestamp(Instant.now());
        when(client.fetch(EquipmentGroup.class, "daily")).thenReturn(Mono.just(parent));
        var pc = equipment("pc", "daily");
        when(client.fetch(EQUIPMENT, "pc")).thenReturn(Mono.just(raw(pc)));
        http.put().uri(ITEMS + "/pc").contentType(MediaType.APPLICATION_JSON)
            .bodyValue(pc).exchange().expectStatus().isEqualTo(409);
        assertThat(writes.hasWriters("missing")).isFalse();
        assertThat(writes.hasWriters("daily")).isFalse();
        assertThat(forwarded).hasValue(0);
    }

    @Test
    void patchChecksMergedDocumentAndPreservesVersionForHaloOptimisticLocking() throws Exception {
        var old = raw(equipment("pc", "daily"));
        when(client.fetch(EQUIPMENT, "pc")).thenReturn(Mono.just(old));
        when(client.fetch(EquipmentGroup.class, "work")).thenReturn(Mono.just(group("work")));
        var bytes = patch("""
            [{"op":"replace","path":"/spec/groupName","value":"work"},
             {"op":"add","path":"/spec/attributes","value":[{"label":"  ","value":""}]}]
            """).expectStatus().isOk().expectBody().returnResult().getResponseBody();
        var mapper = Unstructured.OBJECT_MAPPER;
        JsonNode merged = JsonPatch.fromJson(mapper.readTree(bytes)).apply(mapper.valueToTree(old));
        assertThat(merged.at("/spec/attributes").size()).isZero();
        assertThat(merged.at("/spec/groupName").textValue()).isEqualTo("work");
        assertThat(merged.at("/spec/displayName").textValue()).isEqualTo("pc");
        assertThat(merged.at("/metadata/version").longValue()).isEqualTo(10L);
        verify(client).fetch(EquipmentGroup.class, "work");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "[] garbage",
        "[{\"op\":\"remove\",\"path\":\"/spec/displayName\"}]",
        "[{\"op\":\"replace\",\"path\":\"/metadata/name\",\"value\":\"other\"}]",
        "[{\"op\":\"replace\",\"path\":\"/kind\",\"value\":\"EquipmentGroup\"}]",
        "[{\"op\":\"add\",\"path\":\"/spec/cover\",\"value\":\"data:text/html,hello\"}]",
        "[{\"op\":\"replace\",\"path\":\"/spec/groupName\",\"value\":\"absent\"}]"
    })
    void rejectsInvalidPatchResults(String operations) {
        when(client.fetch(EQUIPMENT, "pc")).thenReturn(Mono.just(raw(equipment("pc", "daily"))));
        when(client.fetch(EquipmentGroup.class, "absent")).thenReturn(Mono.empty());
        patch(operations).expectStatus().isBadRequest();
        assertThat(forwarded).hasValue(0);
    }

    @Test
    void groupPatchPreservesStatusAndProtectionAndRejectsBlankNames() throws Exception {
        var daily = group("daily");
        daily.getMetadata().setFinalizers(Set.of(FINALIZER));
        daily.setStatus(new EquipmentGroup.EquipmentGroupStatus(5));
        var old = raw(daily);
        when(client.fetch(GROUP, "daily")).thenReturn(Mono.just(old));
        var bytes = http.patch().uri(GROUPS + "/daily").contentType(JSON_PATCH).bodyValue("""
            [{"op":"remove","path":"/metadata/finalizers"},
             {"op":"replace","path":"/status/equipmentCount","value":200},
             {"op":"replace","path":"/spec/displayName","value":"  Desk  "}]
            """).exchange().expectStatus().isOk().expectBody().returnResult().getResponseBody();
        var mapper = Unstructured.OBJECT_MAPPER;
        JsonNode merged = JsonPatch.fromJson(mapper.readTree(bytes)).apply(mapper.valueToTree(old));
        assertThat(merged.at("/metadata/finalizers/0").textValue()).isEqualTo(FINALIZER);
        assertThat(merged.at("/status/equipmentCount").intValue()).isEqualTo(5);
        assertThat(merged.at("/spec/displayName").textValue()).isEqualTo("Desk");
        http.patch().uri(GROUPS + "/daily").contentType(JSON_PATCH).bodyValue("""
            [{"op":"replace","path":"/spec/displayName","value":"   "}]
            """).exchange().expectStatus().isBadRequest();
        assertThat(forwarded).hasValue(1);
    }

    @Test
    void validatesContentTypeAndDoesNotInterceptOtherResourcesOrEquipmentDeletes() {
        http.post().uri(ITEMS).contentType(MediaType.TEXT_PLAIN).bodyValue("bad")
            .exchange().expectStatus().isEqualTo(415);
        http.delete().uri(ITEMS + "/pc").exchange().expectStatus().isOk();
        http.delete().uri("/apis/other/v1alpha1/equipmentgroups/daily").exchange().expectStatus().isOk();
        assertThat(forwarded).hasValue(2);
        verifyNoInteractions(client);
    }

    private WebTestClient.ResponseSpec post(String spec) {
        var body = """
            {"apiVersion":"equipment.hanserwei.github.io/v1alpha1","kind":"Equipment",
             "metadata":{"name":"pc"},"spec":%s}
            """.formatted(spec);
        return http.post().uri(ITEMS).contentType(MediaType.APPLICATION_JSON).bodyValue(body).exchange();
    }

    private WebTestClient.ResponseSpec patch(String operations) {
        return http.patch().uri(ITEMS + "/pc").contentType(JSON_PATCH).bodyValue(operations).exchange();
    }

    private static Unstructured raw(Extension resource) {
        return Unstructured.OBJECT_MAPPER.convertValue(resource, Unstructured.class);
    }
}
