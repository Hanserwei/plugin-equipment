package io.github.hanserwei.equipment;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebInputException;
import reactor.core.publisher.Mono;
import run.halo.app.extension.ExtensionUtil;
import run.halo.app.extension.ReactiveExtensionClient;

/** Keep the group finalizer while a previously admitted membership write is still in flight. */
@Component
@RequiredArgsConstructor
class GroupWriteGuard {
    private final ReactiveExtensionClient client;
    private final ConcurrentHashMap<String, Integer> writers = new ConcurrentHashMap<>();

    boolean hasWriters(String group) {
        return writers.containsKey(group);
    }

    Mono<Void> withActiveGroup(String group, Supplier<Mono<Void>> write) {
        // Register before checking the parent. A writer that starts after deletion cannot pass.
        return Mono.using(
            () -> writers.merge(group, 1, Integer::sum),
            ignored -> client.fetch(EquipmentGroup.class, group)
                .switchIfEmpty(Mono.error(new ServerWebInputException("spec.groupName does not exist")))
                .flatMap(parent -> ExtensionUtil.isDeleted(parent)
                    ? Mono.error(new ResponseStatusException(HttpStatus.CONFLICT,
                        "spec.groupName refers to a deleting group"))
                    : write.get()),
            ignored -> writers.compute(group, (key, count) -> count == 1 ? null : count - 1));
    }
}
