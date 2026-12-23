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
package org.jkiss.dbeaver.ui.datadam;

import com.dbeaver.datadam.dam.remote.api.service.web.DDAccountService;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannelStatus;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamSubscription;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** UI-thread account state shared by DataDam menus and preferences for one channel handshake. */
public final class DDAccountStatus {
    private static final Log log = Log.getLog(DDAccountStatus.class);
    private static final DDAccountStatus INSTANCE = new DDAccountStatus();

    private final List<Runnable> listeners = new ArrayList<>();
    @Nullable
    private DDRemoteDamSubscription observation;
    @Nullable
    private DDRemoteDamChannelStatus connection;
    @Nullable
    private CompletableFuture<List<String>> permissions;

    private DDAccountStatus() {
    }

    @NotNull
    public static DDAccountStatus getInstance() {
        return INSTANCE;
    }

    public void addListener(@NotNull Runnable listener) {
        listeners.add(listener);
        loadPermissions();
    }

    public void removeListener(@NotNull Runnable listener) {
        listeners.remove(listener);
        stopObservingIfIdle();
    }

    private void stopObservingIfIdle() {
        if (listeners.isEmpty() && permissions == null && observation != null) {
            observation.close();
            observation = null;
        }
    }

    public boolean isLoadingPermissions() {
        return permissions != null && !permissions.isDone();
    }

    public boolean arePermissionsLoaded() {
        return permissions != null && permissions.isDone() && !permissions.isCompletedExceptionally();
    }

    public boolean hasPermission(@NotNull String permission) {
        return arePermissionsLoaded() && permissions.resultNow().contains(permission);
    }

    @NotNull
    public CompletionStage<List<String>> loadPermissions() {
        DBDamSessionService session;
        try {
            session = DBDamSessionService.getInstance();
            if (observation == null) {
                observation = DDUIUtils.observeConnectionStatus(status -> {
                    if (status != DDUIUtils.ConnectionStatus.CONNECTED) {
                        clear();
                    } else if (!listeners.isEmpty()) {
                        loadPermissions();
                    }
                });
            }
        } catch (DBException e) {
            clear();
            log.debug("Cannot observe DataDam connection", e);
            return CompletableFuture.failedStage(e);
        }
        var status = session.getChannel().getStatus();
        if (!DDProductConfig.isIntegrationEnabled() || !status.isReady()) {
            clear();
            return CompletableFuture.completedStage(List.of());
        }
        // A reconnect publishes a new status even if the same account signs back in.
        if (connection == status && permissions != null && !permissions.isCompletedExceptionally()) {
            return permissions.minimalCompletionStage();
        }
        connection = status;
        var request = new CompletableFuture<List<String>>();
        permissions = request;
        var job = DDUIUtils.createRpcJob("Read DataDam account permissions",
            DDAccountService.SERVICE_ID, DDAccountService.class, DDAccountService::getPermissions,
            result -> {
                if (session.getChannel().getStatus() != status || !request.equals(permissions)) {
                    request.cancel(false);
                } else {
                    request.complete(List.copyOf(result));
                    notifyListeners();
                }
            },
            error -> {
                request.completeExceptionally(error);
                if (request.equals(permissions)) {
                    log.debug("Cannot read DataDam account permissions", error);
                    notifyListeners();
                }
            });
        job.setSystem(true);
        job.schedule();
        notifyListeners();
        return request.minimalCompletionStage();
    }

    private void clear() {
        if (permissions != null) {
            permissions.cancel(false);
            permissions = null;
            connection = null;
            notifyListeners();
        }
        stopObservingIfIdle();
    }

    private void notifyListeners() {
        List.copyOf(listeners).forEach(Runnable::run);
    }
}
