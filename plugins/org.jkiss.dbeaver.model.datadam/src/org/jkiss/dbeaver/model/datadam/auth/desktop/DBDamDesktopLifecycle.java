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
package org.jkiss.dbeaver.model.datadam.auth.desktop;

import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSessionInfo;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannelStatus;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamSubscription;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;

import java.net.URI;

public final class DBDamDesktopLifecycle implements AutoCloseable {
    private static final Log log = Log.getLog(DBDamDesktopLifecycle.class);
    @FunctionalInterface
    public interface SessionFactory {
        @NotNull
        DBDamSessionService create() throws DBException;
    }

    private final DBDamTokenManager tokens;
    private final DBDamKeyBundleService keys;
    private final SessionFactory sessions;
    private final URI storageUrl;
    @Nullable
    private DBDamSessionService session;
    @Nullable
    private DDRemoteDamSubscription observation;
    private boolean started;
    private boolean closed;

    public DBDamDesktopLifecycle(
        @NotNull DBDamTokenManager tokens,
        @NotNull DBDamKeyBundleService keys,
        @NotNull SessionFactory sessions,
        @NotNull URI storageUrl
    ) {
        this.tokens = tokens;
        this.keys = keys;
        this.sessions = sessions;
        this.storageUrl = storageUrl;
    }

    public synchronized void start() throws DBException {
        if (started || closed) {
            return;
        }
        session = sessions.create();
        observation = session.getChannel().observeState(this::updateKeys);
        try {
            keys.load();
        } catch (DBException e) {
            log.warn("Cannot load DataDam local keys", e);
        }
        tokens.load(storageUrl);
        started = true;
        session.start();
    }

    private void updateKeys(@NotNull DDRemoteDamChannelStatus status) {
        if (!closed && session != null) {
            DDRemoteDamSessionInfo sessionFromStatus = status.session();
            if (session.getChannel().getStatus().session() == sessionFromStatus) {
                keys.setSessionAccountId(status.isReady() && sessionFromStatus != null ? sessionFromStatus.accountId() :null);
            }
        }
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (observation != null) {
            observation.close();
            observation = null;
        }
        keys.setSessionAccountId(null);
        if (session != null) {
            session.close();
            session = null;
        }
    }
}
