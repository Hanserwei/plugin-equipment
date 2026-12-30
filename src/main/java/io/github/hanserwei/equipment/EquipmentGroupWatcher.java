package io.github.hanserwei.equipment;

import java.util.Objects;
import org.springframework.data.domain.Sort;
import org.springframework.util.StringUtils;
import run.halo.app.extension.Extension;
import run.halo.app.extension.ExtensionClient;
import run.halo.app.extension.ExtensionUtil;
import run.halo.app.extension.GroupVersionKind;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.WatcherExtensionMatchers;
import run.halo.app.extension.controller.ExtensionWatcher;
import run.halo.app.extension.controller.Reconciler.Request;
import run.halo.app.extension.controller.RequestQueue;
import run.halo.app.extension.controller.Synchronizer;

/** Maps equipment lifecycle events, including both sides of a move, to group requests. */
final class EquipmentGroupWatcher extends ExtensionWatcher implements Synchronizer<Request> {
    private final ExtensionClient client;

    EquipmentGroupWatcher(ExtensionClient client, RequestQueue<Request> queue) {
        super(queue, WatcherExtensionMatchers.builder(client,
            GroupVersionKind.fromExtension(EquipmentGroup.class)).build());
        this.client = client;
    }

    @Override
    public void start() {
        if (isDisposed()) {
            return;
        }
        // Subscribe before taking the indexed snapshot so no changes are lost during backfill.
        client.watch(this);
        client.listAllNames(EquipmentGroup.class, new ListOptions(), Sort.by("metadata.name"))
            .forEach(this::enqueue);
    }

    @Override
    public void onAdd(Extension extension) {
        if (extension instanceof Equipment item) {
            enqueue(groupOf(item));
        } else {
            super.onAdd(extension);
        }
    }

    @Override
    public void onUpdate(Extension oldExtension, Extension newExtension) {
        if (oldExtension instanceof Equipment oldItem && newExtension instanceof Equipment newItem) {
            var before = groupOf(oldItem);
            var after = groupOf(newItem);
            if (!Objects.equals(before, after)) {
                enqueue(before);
                enqueue(after);
            } else if (ExtensionUtil.isDeleted(oldItem) != ExtensionUtil.isDeleted(newItem)) {
                enqueue(after);
            }
        } else {
            super.onUpdate(oldExtension, newExtension);
        }
    }

    @Override
    public void onDelete(Extension extension) {
        if (extension instanceof Equipment item) {
            enqueue(groupOf(item));
        } else {
            super.onDelete(extension);
        }
    }

    private static String groupOf(Equipment item) {
        return item.getSpec() == null ? null : item.getSpec().getGroupName();
    }

    private void enqueue(String name) {
        if (StringUtils.hasText(name)) {
            onAdd(new Request(name));
        }
    }
}
