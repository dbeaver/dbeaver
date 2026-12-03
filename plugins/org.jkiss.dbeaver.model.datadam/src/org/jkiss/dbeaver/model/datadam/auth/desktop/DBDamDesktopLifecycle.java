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
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.jobs.Job;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;

import java.net.URI;
import java.util.UUID;
import java.util.function.Consumer;

public final class DBDamDesktopLifecycle implements AutoCloseable {
    private static final Log log = Log.getLog(DBDamDesktopLifecycle.class);
    private static final long TOKEN_LOAD_RETRY_DELAY = 30_000;
    private static final long ACCOUNT_LOAD_RETRY_DELAY = 30_000;
    @FunctionalInterface
    public interface SessionFactory {
        @NotNull
        DBDamSessionService create() throws DBException;
    }

    private final DBDamTokenManager tokens;
    private final DBDamKeyBundleService keys;
    private final DBDamAccountIdHolder accountHolder;
    private final Consumer<UUID> accountListener;
    private final SessionFactory sessions;
    private final URI storageUrl;
    private final Job tokenLoadRetry;
    private final Job keyBundleLoadRetry;
    private final Job accountLoadRetry;
    private final long keyBundleLoadRetryDelay;
    @Nullable
    private DBDamSessionService session;
    @Nullable
    private DDRemoteDamSubscription observation;
    private boolean started;
    private volatile boolean closed;

    public DBDamDesktopLifecycle(
        @NotNull DBDamTokenManager tokens,
        @NotNull DBDamKeyBundleService keys,
        @NotNull SessionFactory sessions,
        @NotNull URI storageUrl
    ) {
        this(tokens, keys, sessions, storageUrl, TOKEN_LOAD_RETRY_DELAY, DBDamAccountIdHolder.getInstance());
    }

    public DBDamDesktopLifecycle(
        @NotNull DBDamTokenManager tokens,
        @NotNull DBDamKeyBundleService keys,
        @NotNull SessionFactory sessions,
        @NotNull URI storageUrl,
        @NotNull DBDamAccountIdHolder accountHolder
    ) {
        this(tokens, keys, sessions, storageUrl, TOKEN_LOAD_RETRY_DELAY, accountHolder);
    }

    DBDamDesktopLifecycle(
        @NotNull DBDamTokenManager tokens,
        @NotNull DBDamKeyBundleService keys,
        @NotNull SessionFactory sessions,
        @NotNull URI storageUrl,
        long keyBundleLoadRetryDelay,
        @NotNull DBDamAccountIdHolder accountHolder
    ) {
        this.tokens = tokens;
        this.keys = keys;
        this.accountListener = keys::setAccountId;
        this.accountHolder = accountHolder;
        this.sessions = sessions;
        this.storageUrl = storageUrl;
        this.keyBundleLoadRetryDelay = keyBundleLoadRetryDelay;
        tokenLoadRetry = Job.createSystem("Retry DataDam desktop token loading", this::retryTokenLoad);
        keyBundleLoadRetry = Job.createSystem("Retry DataDam local key loading", this::retryKeyBundleLoad);
        accountLoadRetry = Job.createSystem("Retry DataDam account loading", this::retryAccountLoad);
    }

    private void retryTokenLoad(@NotNull IProgressMonitor monitor) {
        if (monitor.isCanceled() || closed) {
            return;
        }
        try {
            tokens.load(storageUrl);
        } catch (DBException e) {
            log.debug("DataDam desktop token loading will be retried", e);
            synchronized (this) {
                if (!closed && !monitor.isCanceled()) {
                    tokenLoadRetry.schedule(TOKEN_LOAD_RETRY_DELAY);
                }
            }
        }
    }

    private void retryKeyBundleLoad(@NotNull IProgressMonitor monitor) {
        if (monitor.isCanceled() || closed || keys.getStatus() != DBDamKeyBundleService.Status.UNLOADED) {
            return;
        }
        try {
            keys.load();
        } catch (DBException e) {
            log.debug("DataDam local key loading will be retried", e);
            synchronized (this) {
                if (!closed && !monitor.isCanceled() && keys.getStatus() == DBDamKeyBundleService.Status.UNLOADED) {
                    keyBundleLoadRetry.schedule(keyBundleLoadRetryDelay);
                }
            }
        }
    }

    private void retryAccountLoad(@NotNull IProgressMonitor monitor) {
        if (monitor.isCanceled() || closed || accountHolder.isLoaded()) {
            return;
        }
        try {
            accountHolder.load();
        } catch (DBException e) {
            log.debug("DataDam account loading will be retried", e);
            synchronized (this) {
                if (!closed && !monitor.isCanceled() && !accountHolder.isLoaded()) {
                    accountLoadRetry.schedule(ACCOUNT_LOAD_RETRY_DELAY);
                }
            }
        }
    }

    public synchronized void start() throws DBException {
        if (started || closed) {
            return;
        }
        session = sessions.create();
        try {
            accountHolder.load();
        } catch (DBException e) {
            log.warn("Cannot load the last DataDam account", e);
            accountLoadRetry.schedule(ACCOUNT_LOAD_RETRY_DELAY);
        }
        tokens.addAccessListener(accountHolder);
        accountHolder.addListener(accountListener);
        keys.setAccountId(accountHolder.getLastConfirmedAccountId());
        observation = session.getChannel().observeState(this::updateKeys);
        try {
            keys.load();
        } catch (DBException e) {
            log.warn("Cannot load DataDam local keys", e);
            keyBundleLoadRetry.schedule(keyBundleLoadRetryDelay);
        }
        try {
            tokens.load(storageUrl);
        } catch (DBException e) {
            log.warn("Cannot load DataDam desktop token", e);
            tokenLoadRetry.schedule(TOKEN_LOAD_RETRY_DELAY);
        }
        started = true;
        session.start();
    }

    private void updateKeys(@NotNull DDRemoteDamChannelStatus status) {
        if (!closed && session != null) {
            DDRemoteDamSessionInfo sessionFromStatus = status.session();
            if (session.getChannel().getStatus().session() == sessionFromStatus) {
                if (status.isReady()) {
                    try {
                        accountHolder.accountChanged(sessionFromStatus.accountId());
                    } catch (DBException e) {
                        log.warn("Cannot save the last DataDam account", e);
                    }
                }
            }
        }
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        accountHolder.removeListener(accountListener);
        tokens.removeAccessListener(accountHolder);
        tokenLoadRetry.cancel();
        keyBundleLoadRetry.cancel();
        accountLoadRetry.cancel();
        if (observation != null) {
            observation.close();
            observation = null;
        }
        if (session != null) {
            session.close();
            session = null;
        }
    }
}
