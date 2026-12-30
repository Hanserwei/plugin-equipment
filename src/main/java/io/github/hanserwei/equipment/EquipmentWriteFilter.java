package io.github.hanserwei.equipment;

import static org.springframework.http.HttpMethod.DELETE;
import static org.springframework.http.HttpMethod.PATCH;
import static org.springframework.http.HttpMethod.POST;
import static org.springframework.http.HttpMethod.PUT;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.fge.jsonpatch.JsonPatch;
import com.github.fge.jsonpatch.JsonPatchException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;
import org.springframework.web.server.UnsupportedMediaTypeStatusException;
import org.springframework.web.server.WebFilterChain;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import run.halo.app.extension.GroupVersionKind;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Unstructured;
import run.halo.app.security.AfterSecurityWebFilter;

/** Validate standard Extension API writes after authorization, leaving persistence to Halo. */
@Component
@RequiredArgsConstructor
public class EquipmentWriteFilter implements AfterSecurityWebFilter {
    private static final String BASE =
        "/apis/equipment.hanserwei.github.io/v1alpha1/{resource:equipments|equipmentgroups}";
    private static final PathPattern COLLECTION = PathPatternParser.defaultInstance.parse(BASE);
    private static final PathPattern ITEM = PathPatternParser.defaultInstance.parse(BASE + "/{name}");
    private static final MediaType JSON_PATCH = MediaType.valueOf("application/json-patch+json");
    private static final GroupVersionKind GROUP = GroupVersionKind.fromExtension(EquipmentGroup.class);
    private static final GroupVersionKind EQUIPMENT = GroupVersionKind.fromExtension(Equipment.class);

    private final ReactiveExtensionClient client;
    private final GroupWriteGuard writes;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        var request = exchange.getRequest();
        var method = request.getMethod();
        if (method != POST && method != PUT && method != PATCH && method != DELETE) {
            return chain.filter(exchange);
        }
        var pattern = method == POST ? COLLECTION : ITEM;
        var match = pattern.matchAndExtract(request.getPath().pathWithinApplication());
        if (match == null) {
            return chain.filter(exchange);
        }
        var name = match.getUriVariables().get("name");
        boolean group = "equipmentgroups".equals(match.getUriVariables().get("resource"));
        if (method == DELETE) {
            if (!group) {
                return chain.filter(exchange);
            }
            // A legacy group's first request can be DELETE, before startup reconciliation.
            return client.get(EquipmentGroup.class, name)
                .filter(EquipmentGroupReconciler::protect)
                .flatMap(client::update)
                .then(Mono.defer(() -> chain.filter(exchange)));
        }

        var type = request.getHeaders().getContentType();
        var required = method == PATCH ? JSON_PATCH : MediaType.APPLICATION_JSON;
        if (type == null || !required.isCompatibleWith(type)) {
            return Mono.error(new UnsupportedMediaTypeStatusException(type, List.of(required)));
        }

        var gvk = group ? GROUP : EQUIPMENT;
        // ServerCodecConfigurer lives in the host web context, outside the shared plugin beans.
        var context = exchange.getApplicationContext();
        var codecs = context == null ? ServerCodecConfigurer.create()
            : context.getBean(ServerCodecConfigurer.class);
        return ServerRequest.create(exchange, codecs.getReaders()).bodyToMono(byte[].class)
            .switchIfEmpty(Mono.error(new ServerWebInputException("Request body required")))
            .flatMap(bytes -> {
                if (method == POST) {
                    return Mono.just(prepare(bytes, null, false, gvk, null));
                }
                return client.fetch(gvk, name)
                    .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND)))
                    .map(current -> prepare(bytes, current, method == PATCH, gvk, name));
            })
            .flatMap(document -> {
                var forwarded = replay(exchange, document, method == PATCH);
                if (group) {
                    return chain.filter(forwarded);
                }
                var parent = document.at("/spec/groupName").textValue();
                return writes.withActiveGroup(parent, () -> chain.filter(forwarded));
            });
    }

    // Use the same Jackson 2 JSON Patch implementation and extension mapper as Halo's PATCH handler.
    private static ObjectNode prepare(byte[] bytes, Unstructured current, boolean patch,
        GroupVersionKind gvk, String name) {
        var mapper = Unstructured.OBJECT_MAPPER;
        JsonNode previous = mapper.valueToTree(current);
        JsonNode body;
        try {
            body = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .readTree(bytes);
            if (patch) {
                body = JsonPatch.fromJson(body).apply(previous);
            }
        } catch (IOException | JsonPatchException | IllegalArgumentException error) {
            throw new ServerWebInputException("Invalid JSON document or patch", null, error);
        }
        if (!(body instanceof ObjectNode document)
            || !(document.get("metadata") instanceof ObjectNode metadata)
            || !gvk.kind().equals(document.path("kind").textValue())
            || !gvk.groupVersion().toString().equals(document.path("apiVersion").textValue())
            || (name != null && !name.equals(metadata.path("name").textValue()))) {
            throw new ServerWebInputException("Invalid resource identity");
        }
        if (metadata.hasNonNull("deletionTimestamp")
            || previous.at("/metadata").hasNonNull("deletionTimestamp")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot edit a deleting resource");
        }
        if (current != null) {
            var version = metadata.path("version");
            if (!version.isIntegralNumber() || !version.canConvertToLong()
                || !Objects.equals(current.getMetadata().getVersion(), version.longValue())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Stale metadata.version");
            }
        }
        EquipmentWriteValidator.validate(document, GROUP.equals(gvk));
        if (GROUP.equals(gvk)) {
            protectGroup(document, metadata, previous);
        }
        return document;
    }

    private static void protectGroup(ObjectNode document, ObjectNode metadata, JsonNode previous) {
        var finalizers = new LinkedHashSet<String>();
        previous.at("/metadata/finalizers").forEach(value -> finalizers.add(value.textValue()));
        if (metadata.hasNonNull("finalizers")) {
            if (!metadata.get("finalizers").isArray()) {
                throw new ServerWebInputException("metadata.finalizers must be an array");
            }
            for (var value : metadata.get("finalizers")) {
                if (!value.isTextual() || value.textValue().isBlank()) {
                    throw new ServerWebInputException("Invalid metadata.finalizers entry");
                }
                finalizers.add(value.textValue());
            }
        }
        finalizers.add(EquipmentGroupReconciler.FINALIZER);
        finalizers.forEach(metadata.putArray("finalizers")::add);
        document.putObject("status").put("equipmentCount", previous.at("/status/equipmentCount").asInt(0));
    }

    private static ServerWebExchange replay(ServerWebExchange exchange, ObjectNode document,
        boolean patch) {
        JsonNode body = document;
        if (patch) {
            // Replace the exact version we validated, so a concurrent update cannot change
            // the meaning of a relative JSON Patch path between validation and persistence.
            var operations = document.arrayNode();
            operations.addObject().put("op", "replace").put("path", "").set("value", document);
            body = operations;
        }
        var bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        var request = exchange.getRequest().mutate().headers(headers -> {
            headers.remove(HttpHeaders.TRANSFER_ENCODING);
            headers.setContentLength(bytes.length);
            headers.setContentType(patch ? JSON_PATCH : MediaType.APPLICATION_JSON);
        }).build();
        var decorated = new ServerHttpRequestDecorator(request) {
            @Override
            public Flux<DataBuffer> getBody() {
                return Flux.defer(() -> Flux.just(exchange.getResponse().bufferFactory().wrap(bytes)));
            }
        };
        return exchange.mutate().request(decorated).build();
    }
}
