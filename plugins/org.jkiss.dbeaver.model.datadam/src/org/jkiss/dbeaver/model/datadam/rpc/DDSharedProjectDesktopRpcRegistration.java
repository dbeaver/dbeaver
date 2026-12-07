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
package org.jkiss.dbeaver.model.datadam.rpc;

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamSettingKeys;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSettings;
import com.dbeaver.datadam.dam.remote.api.service.desktop.DDSharedProjectEventsService;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannel;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannelStatus;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamSubscription;
import com.dbeaver.messaging.requestreply.MessagingSubscription;
import com.dbeaver.messaging.rpc.MessagingRpcEndpoint;
import com.dbeaver.messaging.rpc.MessagingRpcException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamKeyBundleService;

public class DDSharedProjectDesktopRpcRegistration implements DBDamRpcRegistration {
    private static final Log log = Log.getLog(DDSharedProjectDesktopRpcRegistration.class);
    private final DDSharedProjectEventsServiceDesktop service = DDSharedProjectEventsServiceDesktop.getInstance();
    private final DBDamKeyBundleService keys = DBDamKeyBundleService.getInstance();
    @Nullable
    private MessagingRpcEndpoint registeredEndpoint;
    @Nullable
    private MessagingSubscription subscription;
    @Nullable
    private DDRemoteDamChannel channel;
    @Nullable
    private DDRemoteDamSubscription observation;
    private boolean streamSyncEnabled;

    public DDSharedProjectDesktopRpcRegistration() {
        keys.addListener(ignored -> keyBundleChanged());
    }

    private void keyBundleChanged() {
        try {
            updateRegistration();
        } catch (Exception e) {
            log.warn("Cannot update shared project events registration after key change", e);
        }
    }

    @NotNull
    @Override
    public String getId() {
        return DDSharedProjectEventsService.SERVICE_ID;
    }

    @Override
    public synchronized void register(@NotNull MessagingRpcEndpoint endpoint, @NotNull DDRemoteDamSettings settings) throws DBException {
        if (endpoint.isClosed()) {
            throw new MessagingRpcException(MessagingRpcException.Reason.CLOSED);
        }
        streamSyncEnabled = settings.isDamEnabled(DDRemoteDamSettingKeys.PROJECTS_STREAM_SYNC, false);
        if (registeredEndpoint != endpoint) {
            unregister();
            if (observation != null) {
                observation.close();
                observation = null;
            }
            registeredEndpoint = endpoint;
            channel = DBDamSessionService.getInstance().getChannel();
            observation = channel.observeState(this::sessionChanged);
        }
        updateRegistration();
    }

    @Override
    public synchronized void unregister(@NotNull MessagingRpcEndpoint endpoint) {
        if (registeredEndpoint != endpoint) {
            return;
        }
        if (observation != null) {
            observation.close();
            observation = null;
        }
        unregister();
        registeredEndpoint = null;
        channel = null;
    }

    private synchronized void sessionChanged(@NotNull DDRemoteDamChannelStatus status) {
        if (status.isReady()) {
            streamSyncEnabled = status.session().settings().isDamEnabled(DDRemoteDamSettingKeys.PROJECTS_STREAM_SYNC, false);
            updateRegistration();
            if (subscription != null) {
                service.start();
            }
        } else {
            service.stop();
        }
    }

    private synchronized void updateRegistration() {
        MessagingRpcEndpoint endpoint = registeredEndpoint;
        if (endpoint == null || endpoint.isClosed() || !streamSyncEnabled) {
            unregister();
            return;
        }
        if (keys.getStatus() != DBDamKeyBundleService.Status.MATCHES_SESSION) {
            unregister();
        } else if (subscription == null) {
            subscription = endpoint.register(DDSharedProjectEventsService.SERVICE_ID, DDSharedProjectEventsService.class, service);
            if (channel != null && channel.getStatus().isReady()) {
                service.start();
            }
        }
    }

    private void unregister() {
        if (subscription != null) {
            subscription.close();
            subscription = null;
            service.stop();
        }
    }
}
