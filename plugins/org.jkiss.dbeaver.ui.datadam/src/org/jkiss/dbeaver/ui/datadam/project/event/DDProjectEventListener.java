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

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamSettingKeys;
import com.dbeaver.datadam.dam.remote.api.model.DDSharedProjectEvent;
import com.dbeaver.datadam.share.api.model.DDSharedProject;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSettingsStore;
import org.jkiss.dbeaver.model.datadam.rpc.DDSharedProjectEventSource;
import org.jkiss.dbeaver.model.datadam.sync.project.DDProjectManager;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectMissingRemoteResolver;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectRenameService;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager;
import org.jkiss.dbeaver.ui.datadam.project.handler.DDProjectImportHandler;
import org.jkiss.dbeaver.ui.datadam.project.handler.DDProjectStartupSyncHandler;
import org.jkiss.dbeaver.ui.datadam.project.handler.DDProjectUpdateHandler;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** Routes server notifications through the project handlers once a workbench window is available. */
public final class DDProjectEventListener implements DDSharedProjectEventSource.Subscriber {
    private static final Log log = Log.getLog(DDProjectEventListener.class);

    private final DDProjectUIManager uiManager;
    private final List<DDSharedProjectEvent> pendingEvents = new ArrayList<>();
    private final DDProjectImportHandler importHandler;
    private final DDProjectRenameService renameService;
    private final DDProjectUpdateHandler updateHandler;
    private final DDProjectStartupSyncHandler startupSyncHandler;
    private final DDProjectMissingRemoteResolver missingRemoteResolver;
    private State state = State.STOPPED;
    private volatile boolean fileSyncEnabled;
    @Nullable
    private CompletableFuture<Shell> waitingForShell;
    @Nullable
    private Shell shell;

    private enum State {
        STOPPED, WAITING_FOR_SHELL, LISTENING
    }

    public DDProjectEventListener(@NotNull DDProjectUIManager uiManager) {
        this.uiManager = uiManager;
        // The listener is constructed before DDProjectUIManager.getInstance() can return this manager.
        importHandler = new DDProjectImportHandler(uiManager);
        renameService = new DDProjectRenameService();
        updateHandler = new DDProjectUpdateHandler(uiManager);
        startupSyncHandler = new DDProjectStartupSyncHandler(uiManager, updateHandler);
        missingRemoteResolver = new DDProjectMissingRemoteResolver();
        DBDamSettingsStore.getInstance().addListener(settings -> updateFileSyncEnabled(settings != null
            && settings.isDamEnabled(DDRemoteDamSettingKeys.PROJECTS_STREAM_SYNC, false)));
    }

    private synchronized void updateFileSyncEnabled(boolean enabled) {
        boolean wasEnabled = fileSyncEnabled;
        fileSyncEnabled = enabled;
        if (enabled && !wasEnabled && state == State.LISTENING) {
            Shell currentShell = shell;
            if (currentShell == null || currentShell.isDisposed()) {
                state = State.WAITING_FOR_SHELL;
                waitForShell();
            } else {
                startupSyncHandler.synchronize(currentShell);
            }
        }
    }

    @Override
    public synchronized void start() {
        if (state == State.STOPPED) {
            state = State.WAITING_FOR_SHELL;
            waitForShell();
        }
    }

    @Override
    public synchronized void stop() {
        state = State.STOPPED;
        pendingEvents.clear();
        shell = null;
        if (waitingForShell != null) {
            waitingForShell.cancel(false);
            waitingForShell = null;
        }
    }

    @Override
    public synchronized void onEvent(@NotNull DDSharedProjectEvent event) throws DBException {
        if (state == State.STOPPED) {
            return;
        }
        if (state == State.WAITING_FOR_SHELL) {
            pendingEvents.add(event);
            return;
        }
        if (shell == null || shell.isDisposed()) {
            state = State.WAITING_FOR_SHELL;
            pendingEvents.add(event);
            waitForShell();
            return;
        }
        DDSharedProjectEventSource.Subscriber.super.onEvent(event);
    }

    private void waitForShell() {
        CompletableFuture<Shell> ready = new CompletableFuture<>();
        waitingForShell = ready;
        UIUtils.asyncExec(new Runnable() {
            @Override
            public void run() {
                if (ready.isDone()) {
                    return;
                }
                if (PlatformUI.isWorkbenchRunning()) {
                    for (IWorkbenchWindow window : PlatformUI.getWorkbench().getWorkbenchWindows()) {
                        Shell windowShell = window.getShell();
                        if (windowShell != null && !windowShell.isDisposed() && windowShell.isVisible()) {
                            ready.complete(windowShell);
                            return;
                        }
                    }
                }
                Display.getCurrent().timerExec(250, this);
            }
        });
        // Do not fetch remote projects or open dialogs on the UI thread while draining buffered events.
        ready.thenAcceptAsync(windowShell -> {
            synchronized (DDProjectEventListener.this) {
                if (state != State.WAITING_FOR_SHELL || waitingForShell != ready) {
                    return;
                }
                waitingForShell = null;
                shell = windowShell;
                state = State.LISTENING;
                for (DDSharedProjectEvent event : pendingEvents) {
                    try {
                        DDSharedProjectEventSource.Subscriber.super.onEvent(event);
                    } catch (DBException | RuntimeException e) {
                        log.warn("Could not process buffered shared project event", e);
                    }
                }
                pendingEvents.clear();
            }
            startupSyncHandler.synchronize(windowShell);
        });
    }

    @NotNull
    private Shell shell() {
        return Objects.requireNonNull(shell);
    }

    @Override
    public void projectCreated(@NotNull DDSharedProjectEvent event) throws DBException {
        if (!fileSyncEnabled) {
            return;
        }
        DDProjectManager manager = uiManager.getProjectManager();
        if (manager.isCreatingProject(event.projectId()) || uiManager.findLocalProject(event.projectId()) != null) {
            return;
        }
        DDSharedProject remote = manager.getRemoteProject(event.projectId());
        if (remote != null) {
            Shell windowShell = shell();
            UIUtils.asyncExec(() -> importHandler.importRemoteProject(remote, windowShell));
        }
    }

    @Override
    public void projectMetadataUpdated(@NotNull DDSharedProjectEvent event) throws DBException {
        var local = uiManager.findLocalProject(event.projectId());
        if (local != null) {
            UIUtils.asyncExec(() -> renameService.synchronizeNames(local.project()));
        }
    }

    @Override
    public void projectConfigurationUpdated(@NotNull DDSharedProjectEvent event) throws DBException {
        if (!fileSyncEnabled) {
            return;
        }
        var local = uiManager.findLocalProject(event.projectId());
        if (local != null) {
            Shell windowShell = shell();
            UIUtils.asyncExec(() -> updateHandler.handleProject(local.project(), windowShell));
        }
    }

    @Override
    public void projectDeleted(@NotNull DDSharedProjectEvent event) throws DBException {
        if (!fileSyncEnabled) {
            return;
        }
        var local = uiManager.findLocalProject(event.projectId());
        if (local != null) {
            Shell windowShell = shell();
            UIUtils.asyncExec(() -> missingRemoteResolver.resolve(
                local.project(), windowShell, uiManager::refreshProjectVisibility));
        }
    }
}
