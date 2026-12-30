package io.github.hanserwei.equipment;

import static io.github.hanserwei.equipment.EquipmentFixtures.equipment;
import static io.github.hanserwei.equipment.EquipmentFixtures.group;
import static io.github.hanserwei.equipment.EquipmentGroupReconciler.FINALIZER;
import static io.github.hanserwei.equipment.EquipmentQuery.inGroup;
import static io.github.hanserwei.equipment.EquipmentQuery.visible;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Sort;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import run.halo.app.extension.ExtensionClient;
import run.halo.app.extension.ListOptions;
import run.halo.app.extension.ListResult;
import run.halo.app.extension.PageRequest;
import run.halo.app.extension.ReactiveExtensionClient;
import run.halo.app.extension.Watcher;
import run.halo.app.extension.controller.ControllerBuilder;
import run.halo.app.extension.controller.DefaultQueue;
import run.halo.app.extension.controller.Reconciler.Request;
import run.halo.app.extension.controller.Reconciler.Result;

class EquipmentGroupReconcilerTest {
    private static final Request DAILY = new Request("daily");
    private static final ListOptions ALL = inGroup("daily");
    private static final ListOptions ACTIVE = visible(ALL);

    private final ExtensionClient client = mock(ExtensionClient.class);
    private final ReactiveExtensionClient reactive = mock(ReactiveExtensionClient.class);
    private final GroupWriteGuard guard = new GroupWriteGuard(reactive);
    private final EquipmentGroupReconciler reconciler = new EquipmentGroupReconciler(client, guard);

    @Test
    void backfillsLegacyMetadataAndCountInOneVersionedWriteAndThenConverges() {
        var daily = group("daily");
        daily.getMetadata().setAnnotations(Map.of("x", "keep"));
        daily.getMetadata().setFinalizers(Set.of("other"));
        when(client.fetch(EquipmentGroup.class, "daily")).thenReturn(Optional.of(daily));
        when(client.countBy(Equipment.class, ACTIVE)).thenReturn(3L, 3L, 0L);

        assertThat(reconciler.reconcile(DAILY)).isEqualTo(Result.doNotRetry());
        assertThat(daily.getStatus().getEquipmentCount()).isEqualTo(3);
        assertThat(daily.getMetadata().getFinalizers()).containsExactlyInAnyOrder("other", FINALIZER);
        assertThat(daily.getMetadata().getAnnotations()).containsEntry("x", "keep");
        assertThat(daily.getMetadata().getVersion()).isEqualTo(10L);
        assertThat(daily.getSpec().getPriority()).isNull();
        reconciler.reconcile(DAILY);
        verify(client).update(daily);
        reconciler.reconcile(DAILY);
        verify(client, times(2)).update(daily);
        assertThat(daily.getStatus().getEquipmentCount()).isZero();
    }

    @Test
    void haloControllerRetriesConflictsTracksMovesAndDisposesTheWatcher() throws Exception {
        var events = new Watcher.WatcherComposite();
        doAnswer(call -> {
            events.addWatcher(call.getArgument(0));
            return null;
        }).when(client).watch(any());
        when(client.listAllNames(eq(EquipmentGroup.class), any(), any())).thenReturn(List.of("daily"));
        when(client.fetch(EquipmentGroup.class, "daily"))
            .thenAnswer(call -> Optional.of(group("daily")));
        when(client.fetch(EquipmentGroup.class, "work"))
            .thenAnswer(call -> Optional.of(group("work")));
        var moved = new AtomicBoolean();
        when(client.countBy(Equipment.class, ACTIVE)).thenAnswer(call -> moved.get() ? 0L : 1L);
        when(client.countBy(Equipment.class, visible(inGroup("work")))).thenReturn(1L);
        var changes = new LinkedBlockingQueue<String>();
        doThrow(new OptimisticLockingFailureException("concurrent update"))
            .doAnswer(call -> {
                EquipmentGroup parent = call.getArgument(0);
                changes.add(parent.getMetadata().getName() + "=" + parent.getStatus().getEquipmentCount());
                return null;
            }).when(client).update(any(EquipmentGroup.class));

        var controller = reconciler.setupWith(new ControllerBuilder(reconciler, client));
        try {
            controller.start();
            assertThat(changes.poll(5, TimeUnit.SECONDS)).isEqualTo("daily=1");
            moved.set(true);
            events.onUpdate(equipment("pc", "daily"), equipment("pc", "work"));
            assertThat(List.of(changes.poll(5, TimeUnit.SECONDS), changes.poll(5, TimeUnit.SECONDS)))
                .containsExactlyInAnyOrder("daily=0", "work=1");
        } finally {
            controller.dispose();
        }
        var watcher = ArgumentCaptor.forClass(Watcher.class);
        verify(client).watch(watcher.capture());
        assertThat(watcher.getValue().isDisposed()).isTrue();
    }

    @Test
    void watcherSubscribesBeforeBackfillAndQueuesBothSidesOfMovesAndDeletes() throws Exception {
        var queue = new DefaultQueue<Request>(Instant::now);
        var watcher = new EquipmentGroupWatcher(client, queue);
        when(client.listAllNames(eq(EquipmentGroup.class), any(), any())).thenReturn(List.of("old"));
        watcher.start();
        var calls = inOrder(client);
        calls.verify(client).watch(watcher);
        calls.verify(client).listAllNames(eq(EquipmentGroup.class), any(), eq(Sort.by("metadata.name")));
        assertThat(queue.size()).isOne();
        assertThat(queue.take().getEntry()).isEqualTo(new Request("old"));

        var before = equipment("pc", "daily");
        var after = equipment("pc", "work");
        watcher.onAdd(before);
        watcher.onUpdate(before, after);
        watcher.onDelete(after);
        watcher.onAdd(group("new"));
        watcher.onUpdate(group("edit"), group("edit"));
        watcher.onDelete(group("deleted"));
        watcher.onAdd(new Equipment());
        watcher.onAdd(equipment("broken", " "));
        assertThat(queue.size()).isEqualTo(5);
        var names = new java.util.HashSet<String>();
        for (int i = 0; i < 5; i++) {
            var request = queue.take().getEntry();
            names.add(request.name());
            queue.done(request);
        }
        assertThat(names).containsExactlyInAnyOrder("daily", "work", "new", "edit", "deleted");
        watcher.onUpdate(before, after);
        assertThat(queue.size()).isEqualTo(2);
        watcher.dispose();
        watcher.onAdd(group("ignored"));
        assertThat(queue.size()).isEqualTo(2);
    }

    @Test
    void sameGroupUpdatesOnlyNeedARecountWhenDeletionStateChanges() {
        var queue = new DefaultQueue<Request>(Instant::now);
        var watcher = new EquipmentGroupWatcher(client, queue);
        var before = equipment("pc", "daily");
        var after = equipment("pc", "daily");
        after.getSpec().setDisplayName("renamed");
        watcher.onUpdate(before, after);
        assertThat(queue.size()).isZero();
        after.getMetadata().setDeletionTimestamp(Instant.now());
        watcher.onUpdate(before, after);
        assertThat(queue.peek().getEntry()).isEqualTo(DAILY);
    }

    @Test
    void staleRequestCannotDeleteMembersOfAMissingGroup() {
        assertThat(reconciler.reconcile(DAILY)).isEqualTo(Result.doNotRetry());
        verify(client).fetch(EquipmentGroup.class, "daily");
        verifyNoMoreInteractions(client);
    }

    @Test
    void doesNotClaimAnUnprotectedPreUpgradeDeletion() {
        var daily = group("daily");
        daily.getMetadata().setDeletionTimestamp(Instant.now());
        when(client.fetch(EquipmentGroup.class, "daily")).thenReturn(Optional.of(daily));
        when(client.countBy(Equipment.class, ALL)).thenReturn(2L);
        assertThat(reconciler.reconcile(DAILY)).isEqualTo(Result.doNotRetry());
        verify(client).fetch(EquipmentGroup.class, "daily");
        verify(client).countBy(Equipment.class, ALL);
        verifyNoMoreInteractions(client);
    }

    @Test
    void deletesOnlyStillActiveMembersFromTheFirstBatchAndWaitsForGc() {
        var daily = deletingGroup();
        var current = equipment("current", "daily");
        var moved = equipment("moved", "work");
        var pending = equipment("pending", "daily");
        pending.getMetadata().setDeletionTimestamp(Instant.now());
        var batch = List.of(current, equipment("moved", "daily"),
            equipment("pending", "daily"), equipment("gone", "daily"));
        when(client.listBy(eq(Equipment.class), eq(ACTIVE), any()))
            .thenReturn(new ListResult<>(1, 100, 104, batch));
        when(client.fetch(Equipment.class, "current")).thenReturn(Optional.of(current));
        when(client.fetch(Equipment.class, "moved")).thenReturn(Optional.of(moved));
        when(client.fetch(Equipment.class, "pending")).thenReturn(Optional.of(pending));
        when(client.countBy(Equipment.class, ALL)).thenReturn(102L);
        when(client.countBy(Equipment.class, ACTIVE)).thenReturn(100L);

        var result = reconciler.reconcile(DAILY);
        assertThat(result.reEnqueue()).isTrue();
        assertThat(result.retryAfter()).isPositive();
        var page = ArgumentCaptor.forClass(PageRequest.class);
        verify(client).listBy(eq(Equipment.class), eq(ACTIVE), page.capture());
        assertThat(page.getValue().getPageNumber()).isOne();
        assertThat(page.getValue().getPageSize()).isEqualTo(100);
        assertThat(page.getValue().getSort()).isEqualTo(Sort.by("metadata.name"));
        verify(client).delete(current);
        verify(client).delete(any(Equipment.class));
        verify(client).update(daily);
        assertThat(daily.getMetadata().getFinalizers()).contains(FINALIZER);
        assertThat(daily.getStatus().getEquipmentCount()).isEqualTo(100);
    }

    @Test
    void keepsFinalizerForTerminatingChildrenAndReleasesOnlyItsOwnAfterGc() {
        var daily = deletingGroup();
        when(client.countBy(Equipment.class, ALL)).thenReturn(1L, 0L, 0L);
        assertThat(reconciler.reconcile(DAILY).reEnqueue()).isTrue();
        assertThat(daily.getMetadata().getFinalizers()).contains(FINALIZER);
        assertThat(reconciler.reconcile(DAILY)).isEqualTo(Result.doNotRetry());
        verify(client, times(3)).countBy(Equipment.class, ALL);
        verify(client, times(3)).fetch(EquipmentGroup.class, "daily");
        verify(client, never()).delete(any());
        assertThat(daily.getMetadata().getFinalizers()).containsExactly("other");
        assertThat(daily.getStatus().getEquipmentCount()).isZero();
    }

    @Test
    void keepsFinalizerWhenAMemberAppearsDuringTheFinalCheck() {
        var daily = deletingGroup();
        when(client.countBy(Equipment.class, ALL)).thenReturn(0L, 1L);
        assertThat(reconciler.reconcile(DAILY).reEnqueue()).isTrue();
        assertThat(daily.getMetadata().getFinalizers()).contains(FINALIZER);
        verify(client, never()).update(any());
    }

    @Test
    void neverReleasesTheFinalizerOfARecreatedGroup() {
        var old = deletingGroup();
        var replacement = group("daily");
        replacement.getMetadata().setFinalizers(Set.of(FINALIZER));
        replacement.getMetadata().setDeletionTimestamp(old.getMetadata().getDeletionTimestamp());
        replacement.getMetadata().setCreationTimestamp(Instant.now());
        when(client.fetch(EquipmentGroup.class, "daily"))
            .thenReturn(Optional.of(old)).thenReturn(Optional.of(replacement));
        assertThat(reconciler.reconcile(DAILY).reEnqueue()).isTrue();
        assertThat(replacement.getMetadata().getFinalizers()).contains(FINALIZER);
        verify(client, never()).update(any());
    }

    @Test
    void conflictsPropagateToHalosBackoffWithoutDroppingProtection() {
        var daily = deletingGroup();
        var pc = equipment("pc", "daily");
        when(client.listBy(eq(Equipment.class), eq(ACTIVE), any())).thenReturn(new ListResult<>(List.of(pc)));
        when(client.fetch(Equipment.class, "pc")).thenReturn(Optional.of(pc));
        doThrow(new OptimisticLockingFailureException("moved")).when(client).delete(pc);
        assertThatThrownBy(() -> reconciler.reconcile(DAILY)).isInstanceOf(OptimisticLockingFailureException.class);
        assertThat(daily.getMetadata().getFinalizers()).contains(FINALIZER);
        verify(client, never()).update(any());
    }

    @Test
    void holdsParentUntilAnAdmittedWriteCompletesOrIsCancelled() {
        var daily = deletingGroup();
        when(reactive.fetch(EquipmentGroup.class, "daily")).thenReturn(Mono.just(group("daily")));
        StepVerifier.create(guard.withActiveGroup("daily", Mono::never))
            .then(() -> {
                assertThat(reconciler.reconcile(DAILY).reEnqueue()).isTrue();
                assertThat(daily.getMetadata().getFinalizers()).contains(FINALIZER);
            })
            .thenCancel().verify();
        assertThat(guard.hasWriters("daily")).isFalse();
        assertThat(reconciler.reconcile(DAILY)).isEqualTo(Result.doNotRetry());
        assertThat(daily.getMetadata().getFinalizers()).containsExactly("other");
    }

    private EquipmentGroup deletingGroup() {
        var daily = group("daily");
        daily.getMetadata().setDeletionTimestamp(Instant.now());
        daily.getMetadata().setFinalizers(Set.of("other", FINALIZER));
        when(client.fetch(EquipmentGroup.class, "daily")).thenReturn(Optional.of(daily));
        when(client.listBy(eq(Equipment.class), eq(ACTIVE), any())).thenReturn(ListResult.emptyResult());
        return daily;
    }
}
