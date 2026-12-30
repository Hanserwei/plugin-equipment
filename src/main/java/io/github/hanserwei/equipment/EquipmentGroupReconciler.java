package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentListQuery.visible;
import static io.github.hanserwei.equipment.EquipmentQuery.inGroup;
import static run.halo.app.extension.ExtensionUtil.isDeleted;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import run.halo.app.extension.ExtensionClient;
import run.halo.app.extension.ExtensionUtil;
import run.halo.app.extension.PageRequestImpl;
import run.halo.app.extension.controller.Controller;
import run.halo.app.extension.controller.ControllerBuilder;
import run.halo.app.extension.controller.DefaultController;
import run.halo.app.extension.controller.DefaultQueue;
import run.halo.app.extension.controller.Reconciler;

@Slf4j
@Component
@RequiredArgsConstructor
public class EquipmentGroupReconciler implements Reconciler<Reconciler.Request> {
    static final String FINALIZER = "equipment.hanserwei.github.io/group-cleanup";
    private static final Duration WAIT_FOR_GC = Duration.ofSeconds(1);
    private static final PageRequestImpl BATCH = PageRequestImpl.of(1, 100, Sort.by("metadata.name"));

    private final ExtensionClient client;
    private final GroupWriteGuard writes;

    @Override
    public Controller setupWith(ControllerBuilder builder) {
        // Both kinds must feed the same deduplicating queue, keyed by the parent name.
        var queue = new DefaultQueue<Request>(Instant::now);
        var watcher = new EquipmentGroupWatcher(client, queue);
        return new DefaultController<>(getClass().getName(), this, queue, watcher,
            Duration.ofMillis(100), Duration.ofSeconds(30));
    }

    public static boolean protect(EquipmentGroup group) {
        return !isDeleted(group) && ExtensionUtil.addFinalizers(group.getMetadata(), Set.of(FINALIZER));
    }

    @Override
    public Result reconcile(Request request) {
        var group = client.fetch(EquipmentGroup.class, request.name()).orElse(null);
        if (group == null) {
            return Result.doNotRetry();
        }
        if (isDeleted(group)) {
            return cleanup(group);
        }
        boolean added = protect(group);
        boolean countChanged = refreshCount(group);
        if (added || countChanged) {
            client.update(group);
        }
        return Result.doNotRetry();
    }

    private boolean refreshCount(EquipmentGroup group) {
        var options = visible(inGroup(group.getMetadata().getName()));
        var count = Math.toIntExact(client.countBy(Equipment.class, options));
        if (group.getStatus() != null && Objects.equals(group.getStatus().getEquipmentCount(), count)) {
            return false;
        }
        group.setStatus(new EquipmentGroup.EquipmentGroupStatus(count));
        return true;
    }

    private Result cleanup(EquipmentGroup group) {
        var metadata = group.getMetadata();
        var name = metadata.getName();
        var members = inGroup(name);
        if (metadata.getFinalizers() == null || !metadata.getFinalizers().contains(FINALIZER)) {
            // Never retroactively claim a deletion already in progress before the upgrade.
            long remaining = client.countBy(Equipment.class, members);
            if (remaining > 0) {
                log.warn("Deleting group {} has no cleanup finalizer. Review {} remaining members",
                    name, remaining);
            }
            return Result.doNotRetry();
        }

        // Always take the first page. Successfully marked members leave this query immediately.
        var batch = client.listBy(Equipment.class, visible(members), BATCH);
        for (var item : batch.getItems()) {
            client.fetch(Equipment.class, item.getMetadata().getName())
                .filter(current -> !isDeleted(current) && current.getSpec() != null
                    && name.equals(current.getSpec().getGroupName()))
                .ifPresent(client::delete);
        }

        // Include terminating children here. Their own finalizers can delay physical removal.
        if (writes.hasWriters(name) || client.countBy(Equipment.class, members) != 0) {
            if (refreshCount(group)) {
                client.update(group);
            }
            return Result.requeue(WAIT_FOR_GC);
        }
        var latest = client.fetch(EquipmentGroup.class, name).orElse(null);
        if (latest == null || !isDeleted(latest)) {
            return Result.doNotRetry();
        }
        var current = latest.getMetadata();
        if (!Objects.equals(metadata.getCreationTimestamp(), current.getCreationTimestamp())
            || !Objects.equals(metadata.getVersion(), current.getVersion())
            || !Objects.equals(metadata.getDeletionTimestamp(), current.getDeletionTimestamp())
            || client.countBy(Equipment.class, members) != 0) {
            return Result.requeue(WAIT_FOR_GC);
        }
        if (ExtensionUtil.removeFinalizers(current, Set.of(FINALIZER))) {
            latest.setStatus(new EquipmentGroup.EquipmentGroupStatus(0));
            client.update(latest);
        }
        return Result.doNotRetry();
    }
}
