/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2026 DBeaver Corp and others
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.jkiss.dbeaver.ui.datadam.project.event;

import com.dbeaver.datadam.share.api.model.DDSharedProject;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.sync.project.ConflictResolution;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager.SyncResult;
import org.jkiss.dbeaver.model.datadam.sync.project.ProjectStatus;
import org.jkiss.dbeaver.model.datadam.sync.project.sync.DDProjectSyncLocalBinding.ProjectNames;
import org.jkiss.dbeaver.ui.datadam.project.keys.DDProjectKeyUIManager;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

/** Processes project events on one background thread; callbacks run on that thread, not on the UI thread. */
public final class DDProjectEventService {
    private static final Log log = Log.getLog(DDProjectEventService.class);
    private static final DDProjectEventService INSTANCE = new DDProjectEventService();

    private final BlockingQueue<QueuedEntry> queue = new LinkedBlockingQueue<>();
    private final DDProjectManager projectManager = DDProjectManager.getInstance();

    private DDProjectEventService() {
        Thread.ofVirtual().name("DataDam project events").start(this::consume);
    }

    @NotNull
    public static DDProjectEventService getInstance() {
        return INSTANCE;
    }

    public <R> void submit(@NotNull DDProjectEvent<R> event, @Nullable Consumer<DDProjectEventResult<R>> onComplete) {
        queue.add(new QueuedEvent<>(event, onComplete));
    }

    /** A batch occupies one queue entry; no other submission runs between its events. */
    public void submit(
        @NotNull List<? extends DDProjectEvent<?>> events, @Nullable Consumer<DDProjectEventBatchResult> onComplete
    ) {
        queue.add(new QueuedBatch(List.copyOf(events), onComplete));
    }

    private void consume() {
        try {
            while (true) {
                switch (queue.take()) {
                    case QueuedEvent<?> single -> process(single);
                    case QueuedBatch batch -> processBatch(batch);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean ensureReady() throws DBException {
        return DDProductConfig.isIntegrationEnabled() && DDProjectKeyUIManager.getInstance().ensureKeysReady(
            RuntimeUtils.makeMonitor(new NullProgressMonitor()));
    }

    private <R> void process(@NotNull QueuedEvent<R> queued) {
        DDProjectEventResult<R> result;
        try {
            result = ensureReady() ? execute(queued.event())
                : new DDProjectEventResult<>(queued.event(), DDProjectEventResult.Status.CANCELED, null, null);
        } catch (DBException | RuntimeException e) {
            result = new DDProjectEventResult<>(queued.event(), DDProjectEventResult.Status.FAILED, null, e);
        }
        notifyCompletion(queued.onComplete(), result);
    }

    private void processBatch(@NotNull QueuedBatch batch) {
        List<DDProjectEventResult<?>> results = new ArrayList<>(batch.events().size());
        if (!batch.events().isEmpty()) {
            try {
                boolean ready = ensureReady();
                for (DDProjectEvent<?> event : batch.events()) {
                    results.add(ready ? execute(event)
                        : new DDProjectEventResult<>(event, DDProjectEventResult.Status.CANCELED, null, null));
                }
            } catch (DBException | RuntimeException e) {
                for (DDProjectEvent<?> event : batch.events()) {
                    results.add(new DDProjectEventResult<>(event, DDProjectEventResult.Status.FAILED, null, e));
                }
            }
        }
        notifyCompletion(batch.onComplete(), new DDProjectEventBatchResult(results));
    }

    private <T> void notifyCompletion(@Nullable Consumer<T> onComplete, @NotNull T result) {
        if (onComplete == null) {
            return;
        }
        try {
            onComplete.accept(result);
        } catch (RuntimeException e) {
            log.warn("Project event completion callback failed", e);
        }
    }

    @NotNull
    private <R> DDProjectEventResult<R> execute(@NotNull DDProjectEvent<R> event) {
        try {
            @SuppressWarnings("unchecked")
            R value = (R) switch (event) {
                case DDProjectEvent.Synchronize request -> synchronize(request.project());
                case DDProjectEvent.SynchronizeNames request -> synchronizeNames(request.project());
                case DDProjectEvent.ResolveConflict request -> resolveConflict(request.project(), request.choice());
                case DDProjectEvent.Unbind request -> unbind(request.project());
                case DDProjectEvent.DeleteLocal request -> deleteLocal(request.project());
                case DDProjectEvent.Import request -> importProject(request.project());
                case DDProjectEvent.Share request -> shareProject(request.project(), request.name(), request.description());
                case DDProjectEvent.UpdateMetadata request -> updateMetadata(
                    request.project(), request.name(), request.description());
            };
            return new DDProjectEventResult<>(event, DDProjectEventResult.Status.SUCCESS, value, null);
        } catch (Exception e) {
            return new DDProjectEventResult<>(event, DDProjectEventResult.Status.FAILED, null, e);
        }
    }

    @NotNull
    private SyncResult synchronize(@NotNull DBPProject project) throws DBException {
        return projectManager.synchronizeProject(project);
    }

    @Nullable
    private ProjectNames synchronizeNames(@NotNull DBPProject project) throws DBException {
        return projectManager.syncNames(project);
    }

    @NotNull
    private ProjectStatus resolveConflict(@NotNull DBPProject project, @NotNull ConflictResolution choice) throws DBException {
        return projectManager.resolveConflict(project, choice);
    }

    @NotNull
    private ProjectStatus unbind(@NotNull DBPProject project) throws DBException {
        projectManager.unbindProject(project);
        return ProjectStatus.NOT_SYNC;
    }

    @NotNull
    private DBPProject deleteLocal(@NotNull DBPProject project) throws DBException {
        if (project.getWorkspace().getActiveProject() == project) {
            throw new DBException("Cannot delete the active project: " + project.getName());
        }
        project.getWorkspace().deleteProject(project);
        return project;
    }

    @NotNull
    private DBPProject importProject(@NotNull DDSharedProject project) throws DBException {
        return projectManager.importProject(project);
    }

    @NotNull
    private DDSharedProject shareProject(
        @NotNull DBPProject project, @NotNull String name, @Nullable String description
    ) throws DBException {
        return projectManager.shareProject(project, name, description);
    }

    @NotNull
    private DDSharedProject updateMetadata(
        @NotNull DDSharedProject project, @NotNull String name, @Nullable String description
    ) throws DBException {
        return projectManager.updateProject(project, name, description);
    }

    private sealed interface QueuedEntry permits QueuedEvent, QueuedBatch {
    }

    private record QueuedEvent<R>(
        @NotNull DDProjectEvent<R> event, @Nullable Consumer<DDProjectEventResult<R>> onComplete
    ) implements QueuedEntry {
    }

    private record QueuedBatch(
        @NotNull List<? extends DDProjectEvent<?>> events, @Nullable Consumer<DDProjectEventBatchResult> onComplete
    ) implements QueuedEntry {
    }
}
