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

import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSettings;
import com.dbeaver.datadam.dam.remote.api.rpc.DDRemoteDamGsonRpcCodec;
import com.dbeaver.datadam.dam.remote.api.rpc.DDRemoteDamRpcTransport;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannel;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamStreams;
import com.dbeaver.messaging.requestreply.MessagingRequestReplyException;
import com.dbeaver.messaging.requestreply.MessagingRequestReplyMessage;
import com.dbeaver.messaging.requestreply.MessagingRequestReplyTransport;
import com.dbeaver.messaging.requestreply.MessagingSubscription;
import com.dbeaver.messaging.rpc.MessagingRpcEndpoint;
import com.dbeaver.messaging.rpc.MessagingRpcMessage;
import com.google.gson.Gson;
import org.eclipse.core.runtime.jobs.Job;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;

import java.time.Duration;
import java.util.concurrent.CompletionStage;

final class DBDamRpcService implements AutoCloseable {
    private static final Log log = Log.getLog(DBDamRpcService.class);

    private final Object lock = new Object();
    private final Object initializationLock = new Object();
    private final DDRemoteDamChannel channel;
    private final DDRemoteDamStreams streams;
    private final DBDamRpcRegistrationRegistry registrations;
    @Nullable
    private MessagingRpcEndpoint endpoint;
    private boolean invalidated;
    private boolean accessObserved;
    private boolean active;
    private boolean closed;

    DBDamRpcService(
        @NotNull DDRemoteDamChannel channel,
        @NotNull DDRemoteDamStreams streams,
        @NotNull DBDamRpcRegistrationRegistry registrations
    ) {
        this.channel = channel;
        this.streams = streams;
        this.registrations = registrations;
    }

    boolean resume(boolean initial) {
        synchronized (lock) {
            if (closed || initial && accessObserved) {
                return false;
            }
            accessObserved |= !initial;
            if (!active && log.isDebugEnabled()) {
                log.debug("DataDam RPC access resumed");
            }
            active = true;
            return true;
        }
    }

    boolean suspend(boolean initial) {
        MessagingRpcEndpoint stopped;
        synchronized (lock) {
            if (closed || initial && accessObserved) {
                return false;
            }
            accessObserved |= !initial;
            if (active && log.isDebugEnabled()) {
                log.debug("DataDam RPC access suspended");
            }
            active = false;
            invalidated = true;
            stopped = endpoint;
        }
        closeEndpoint(stopped);
        return true;
    }

    @NotNull
    MessagingRpcEndpoint getRpc() throws DBException {
        synchronized (lock) {
            requireActive();
        }
        synchronized (initializationLock) {
            MessagingRpcEndpoint opened;
            DDRemoteDamSettings settings;
            synchronized (lock) {
                requireActive();
                if (endpoint != null && endpoint.isCloseComplete()) {
                    endpoint = null;
                }
                if (endpoint != null) {
                    if (invalidated || endpoint.isClosed()) {
                        throw new DBException("DataDam RPC endpoint is still closing");
                    }
                    return endpoint;
                }
                var status = channel.getStatus();
                if (!status.isReady()) {
                    throw new DBException("DataDam RPC requires a ready message channel");
                }
                opened = MessagingRpcEndpoint.open(
                    this::tracedTransport,
                    new DDRemoteDamGsonRpcCodec(new Gson(), streams));
                log.debug("Opening DataDam RPC endpoint");
                endpoint = opened;
                invalidated = false;
                settings = status.session().settings();
            }
            try {
                // registration may call the channel; keep authorization changes and shutdown unblocked
                registrations.registerEndpoint(opened, settings);
                synchronized (lock) {
                    requireActive();
                    if (invalidated || opened.isClosed()) {
                        throw new DBException("DataDam RPC endpoint closed during initialization");
                    }
                    log.debug("DataDam RPC endpoint ready");
                    return opened;
                }
            } catch (DBException | RuntimeException e) {
                closeEndpoint(opened);
                throw new DBException("Cannot open DataDam RPC endpoint", e);
            }
        }
    }

    @NotNull
    private MessagingRequestReplyTransport<MessagingRpcMessage<Object>> tracedTransport(@NotNull String topic) {
        var delegate = DDRemoteDamRpcTransport.forChannel(channel, topic, DBDamRpcService::executeRequest);
        return new MessagingRequestReplyTransport<>() {
            @Override
            @NotNull
            public MessagingSubscription subscribe(@NotNull Listener<MessagingRpcMessage<Object>> listener)
                throws MessagingRequestReplyException {
                return delegate.subscribe(listener);
            }

            @Override
            @NotNull
            public CompletionStage<Void> send(@NotNull MessagingRequestReplyMessage<MessagingRpcMessage<Object>> message) {
                return delegate.send(message);
            }

            @Override
            @NotNull
            public CompletionStage<Void> sendRequest(
                @NotNull MessagingRequestReplyMessage<MessagingRpcMessage<Object>> request, @NotNull Duration timeout
            ) {
                var payload = request.payload();
                if (payload != null && payload.type() == MessagingRpcMessage.Type.REQUEST) {
                    log.debug("Dam RPC call service=" + topic + " operation=" + payload.operation());
                }
                return delegate.sendRequest(request, timeout);
            }

            @Override
            public void executeRequest(@NotNull Runnable request) {
                delegate.executeRequest(request);
            }
        };
    }

    private static void executeRequest(@NotNull Runnable request) {
        Job.createSystem("Handle DataDam RPC request", monitor -> {
            request.run();
        }).schedule();
    }

    private void requireActive() throws DBException {
        if (closed) {
            throw new DBException("Desktop DataDam session service is closed");
        }
        if (!active) {
            throw new DBException("Desktop DataDam authorization is unavailable");
        }
    }

    private void closeEndpoint(@Nullable MessagingRpcEndpoint endpoint) {
        if (endpoint != null) {
            try {
                log.debug("Closing DataDam RPC endpoint");
                endpoint.close();
            } catch (RuntimeException e) {
                log.warn("Cannot close DataDam RPC endpoint", e);
            } finally {
                registrations.unregisterEndpoint(endpoint);
            }
        }
    }

    @Override
    public void close() {
        MessagingRpcEndpoint stopped;
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            active = false;
            invalidated = true;
            stopped = endpoint;
        }
        closeEndpoint(stopped);
    }
}
