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

import com.dbeaver.datadam.sso.api.DDSsoConstants;
import com.dbeaver.datadam.sso.api.DDSsoScopes;
import com.google.gson.JsonObject;
import org.eclipse.core.runtime.jobs.Job;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.datadam.DDEndpoints;
import org.jkiss.dbeaver.model.datadam.auth.DBDamSsoClient;
import org.jkiss.dbeaver.model.datadam.auth.DBDamSsoLogin;
import org.jkiss.dbeaver.model.datadam.transport.DBDamChannel;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.security.DBKeychainException;
import org.jkiss.utils.CommonUtils;

import java.net.URI;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Internal owner of desktop tokens. Valid-token reads are not synchronized; expired-token refreshes are.
 * Reading status never starts a browser flow.
 */
public class DBDamTokenManager implements DBDamChannel.TokenProvider {
    public enum Status { UNLOADED, SIGNED_OUT, SIGNED_IN, INVALID_TOKEN }

    private static final Log log = Log.getLog(DBDamTokenManager.class);
    private static final DBDamTokenManager INSTANCE = new DBDamTokenManager(
        DBDamTokenStore.INSTANCE, new DBDamTokenValidator(), new DBDamSsoLogin());

    private final DBDamTokenStore store;
    private final DBDamTokenValidator validator;
    private final DBDamSsoLogin login;
    private final CopyOnWriteArrayList<DBDamAccessListener> listeners = new CopyOnWriteArrayList<>();
    private volatile Status status = Status.UNLOADED;
    @Nullable
    private volatile DBDamUserToken token;

    DBDamTokenManager(
        @NotNull DBDamTokenStore store, @NotNull DBDamTokenValidator validator,
        @NotNull DBDamSsoLogin login
    ) {
        this.store = store;
        this.validator = validator;
        this.login = login;
    }

    @NotNull
    public static DBDamTokenManager getInstance() {
        return INSTANCE;
    }

    public void addAccessListener(@NotNull DBDamAccessListener listener) {
        listeners.add(listener);
    }

    public void removeAccessListener(@NotNull DBDamAccessListener listener) {
        listeners.remove(listener);
    }

    @NotNull
    public Status getStatus() {
        var current = token;
        if (current == null) {
            return status;
        }
        return validator.isExpired(current) && current.refreshToken() == null ? Status.INVALID_TOKEN : Status.SIGNED_IN;
    }

    @Nullable
    public Instant getExpiresAt() {
        DBDamUserToken current = token;
        return current == null ? null : validator.expiresAt(current);
    }

    /** Returns readable claims even for an expired token; these are not verified credentials. */
    @Nullable
    public JsonObject getUnverifiedTokenClaims() {
        var current = token;
        return current == null ? null : JSONUtils.parseJwtClaims(current.accessToken());
    }

    public synchronized void load(@NotNull URI resource) throws DBException {
        if (status != Status.UNLOADED) {
            return;
        }
        notifyListeners(DBDamAccessListener::accessChanging);
        boolean savedTokenLoaded = false;
        try {
            // The token is shared by workspaces; checking its key does not decrypt its value.
            status = store.hasSavedToken() ? Status.INVALID_TOKEN : Status.SIGNED_OUT;
            if (status == Status.SIGNED_OUT) {
                return;
            }
            log.debug("Loading DataDam desktop token");
            DBDamUserToken saved = store.load();
            if (saved != null && (!validator.matchesResource(saved, resource) || !validator.matchesIssuer(saved))) {
                log.debug("Saved DataDam desktop token does not match the configured endpoints");
                saved = null;
            }
            if (saved == null) {
                signOut();
                return;
            }
            token = saved;
            savedTokenLoaded = true;
            log.debug("Loaded DataDam desktop token");
            refreshIfExpired();
        } catch (DBException e) {
            if (token == null && !savedTokenLoaded) {
                status = Status.UNLOADED;
            }
            throw e;
        } finally {
            notifyAccessChanged();
        }
    }

    public void load() throws DBException {
        load(URI.create(DDEndpoints.getStorageBaseUrl()));
    }

    @Override
    @Nullable
    public String getAccessToken(@NotNull URI resource) throws DBException {
        return getStatus() == Status.SIGNED_IN ? getAccessTokenForResource(resource) : null;
    }

    @NotNull
    public String getAccessTokenForResource(@NotNull URI resource) throws DBException {
        return getAccessTokenForResource(resource, null);
    }

    @NotNull
    private String getAccessTokenForResource(@NotNull URI resource, @Nullable String rejectedToken) throws DBException {
        Status previous = getStatus();
        try {
            DBDamUserToken current = requireSignedInToken();
            if (!validator.matchesResource(current, resource)) {
                throw new DBException("DataDam token is not valid for this endpoint. Relogin to DataDam");
            }
            if (current.accessToken().equals(rejectedToken)) {
                current = refresh(current);
            } else if (validator.isExpired(current)) {
                current = refreshIfExpired();
            }
            return current.accessToken();
        } finally {
            Status current = getStatus();
            if (previous != current) {
                notifyAccessChanged();
            }
        }
    }

    @Override
    @Nullable
    public synchronized String refreshRejectedToken(@NotNull URI resource, @NotNull String rejectedToken) throws DBException {
        if (token == null || (token.refreshToken() == null && token.accessToken().equals(rejectedToken))) {
            return null;
        }
        return getAccessTokenForResource(resource, rejectedToken);
    }

    @NotNull
    private synchronized DBDamUserToken refreshIfExpired() throws DBException {
        DBDamUserToken current = requireSignedInToken();
        return validator.isExpired(current) ? refresh(current) : current;
    }

    @NotNull
    private DBDamUserToken requireSignedInToken() throws DBException {
        DBDamUserToken current = token;
        if (current == null) {
            throw new DBException(status == Status.INVALID_TOKEN
                ? "DataDam authorization is invalid. Sign in again" : "Sign in to DataDam first");
        }
        return current;
    }

    @NotNull
    private DBDamUserToken refresh(@NotNull DBDamUserToken current) throws DBException {
        String refreshToken = current.refreshToken();
        if (refreshToken == null) {
            log.debug("Cannot refresh DataDam desktop access: no refresh token is stored; no SSO request was sent");
            throw new DBException("DataDam authorization cannot be refreshed: no refresh token is stored. Sign in again");
        }
        log.debug("Refreshing DataDam desktop token");
        try (DBDamSsoClient client = new DBDamSsoClient(URI.create(DDEndpoints.getSsoBaseUrl()))) {
            var response = client.refresh(refreshToken, DDSsoScopes.format(current.scopes()));
            DBDamUserToken rotated = new DBDamUserToken(
                response.accessToken(), validator.getIssuer(response.accessToken()), current.endpoints(), current.scopes(), response.refreshToken());
            if (!validator.matchesIssuer(rotated)) {
                throw new DBException("Refreshed DataDam token has an unexpected issuer");
            }
            if (validator.isExpired(rotated)) {
                throw new DBException("Refreshed DataDam token has expired");
            }
            saveToken(rotated);
            notifyListeners(DBDamAccessListener::accessTokenRefreshed);
            return rotated;
        } catch (DBDamSsoClient.InvalidGrantException e) {
            token = null;
            status = Status.INVALID_TOKEN;
            store.clear();
            throw new DBException("DataDam token refresh failed. Sign in again", e);
        } catch (Exception e) {
            log.debug("DataDam desktop token refresh failed", e);
            // Only an explicit invalid_grant response invalidates the refresh token.
            throw new DBException("DataDam token refresh failed. Try again later", e);
        }
    }

    public void signIn(@NotNull URI accountUrl, @NotNull URI storageUrl, @NotNull DBRProgressMonitor monitor)
    throws DBException, InterruptedException {
        signIn(accountUrl, storageUrl, monitor, null);
    }

    @FunctionalInterface
    public interface KeyringRecovery {
        boolean retry(@NotNull DBKeychainException failure) throws DBException;
    }

    private void signIn(
        @NotNull URI accountUrl, @NotNull URI storageUrl, @NotNull DBRProgressMonitor monitor, @Nullable KeyringRecovery recovery
    ) throws DBException, InterruptedException {
        notifyListeners(DBDamAccessListener::accessChanging);
        boolean signedIn = false;
        try {
            DBDamUserToken saved = requestToken(accountUrl, storageUrl, monitor);
            // Retry only persistence. Never hold the token manager lock while prompting the user.
            while (true) {
                try {
                    saveToken(saved);
                    signedIn = true;
                    return;
                } catch (DBException e) {
                    var failure = CommonUtils.getCauseOfType(e, DBKeychainException.class);
                    if (failure == null || recovery == null) {
                        throw e;
                    }
                    if (monitor.isCanceled() || !recovery.retry(failure) || monitor.isCanceled()) {
                        return;
                    }
                    if (validator.isExpired(saved)) {
                        throw new DBException("DataDam desktop token has expired");
                    }
                }
            }
        } finally {
            if (signedIn && getStatus() == Status.SIGNED_IN) {
                notifyListeners(DBDamAccessListener::signedIn);
            } else {
                notifyAccessChanged();
            }
        }
    }

    public void signIn(@NotNull DBRProgressMonitor monitor) throws DBException, InterruptedException {
        signIn(monitor, null);
    }

    public void signIn(@NotNull DBRProgressMonitor monitor, @Nullable KeyringRecovery recovery) throws DBException, InterruptedException {
        signIn(URI.create(DDEndpoints.getAccountBaseUrl()), URI.create(DDEndpoints.getStorageBaseUrl()), monitor, recovery);
    }

    @NotNull
    private DBDamUserToken requestToken(
        @NotNull URI accountUrl, @NotNull URI storageUrl, @NotNull DBRProgressMonitor monitor
    ) throws DBException, InterruptedException {
        log.debug("Signing in to DataDam desktop access");
        var result = login.login(URI.create(DDEndpoints.getSsoBaseUrl()), null,
            Set.of(DDSsoConstants.SCOPE_ACCOUNT_FULL_ACCESS, DDSsoConstants.SCOPE_DBEAVER_STORAGE_FULL_ACCESS,
                DDSsoConstants.SCOPE_MCP_CONNECT), monitor, DBDamSsoLogin::openBrowser);
        DBDamUserToken saved = new DBDamUserToken(
            result.accessToken(), validator.getIssuer(result.accessToken()), Set.of(accountUrl.toString(), storageUrl.toString()),
            DDSsoScopes.parse(result.scope()), result.refreshToken()
        );
        if (!validator.matchesIssuer(saved)) {
            throw new DBException("DataDam desktop token has an unexpected issuer");
        }
        if (validator.isExpired(saved)) {
            throw new DBException("DataDam desktop token has expired");
        }
        if (saved.refreshToken() == null) {
            log.debug("DataDam desktop sign-in returned no refresh token; access cannot be refreshed after expiry");
        }
        return saved;
    }

    private synchronized void saveToken(@NotNull DBDamUserToken saved) throws DBException {
        store.save(saved);
        token = saved;
        status = Status.SIGNED_IN;
        log.debug("Stored DataDam desktop token");
    }

    public synchronized void signOut() throws DBException {
        clearCredentials(true);
    }

    /** Check the originating connection under the same lock that protects credential replacement. */
    @Override
    public synchronized boolean signOutDeletedUser(@NotNull BooleanSupplier isCurrent) throws DBException {
        if (token == null || !isCurrent.getAsBoolean()) {
            return false;
        }
        clearCredentials(false);
        return true;
    }

    private void clearCredentials(boolean revokeToken) throws DBException {
        log.debug("Signing out of DataDam desktop access");
        final DBDamUserToken previous = token;
        // Closing RPC wakes all pending project requests. They must already see the signed-out state.
        status = Status.SIGNED_OUT;
        token = null;
        notifyListeners(DBDamAccessListener::accessChanging);
        try {
            store.clear();
            log.debug("Cleared DataDam desktop token");
        } finally {
            notifyAccessChanged();
            if (revokeToken) {
                revoke(previous);
            }
        }
    }

    private void notifyAccessChanged() {
        Status current = getStatus();
        notifyListeners(listener -> listener.accessChanged(current));
    }

    private void notifyListeners(@NotNull Consumer<DBDamAccessListener> event) {
        for (DBDamAccessListener listener : listeners) {
            try {
                event.accept(listener);
            } catch (Exception e) {
                log.warn("DataDam token listener failed", e);
            }
        }
    }

    private void revoke(@Nullable DBDamUserToken previous) {
        try {
            if (previous == null) {
                return;
            }
            String refreshToken = previous.refreshToken();
            if (refreshToken == null) {
                return;
            }
            if (!DDEndpoints.getSsoBaseUrl().equals(previous.issuer())) {
                return;
            }
            Job.createSystem(
                "Revoke DataDam desktop token", monitor -> {
                    try (DBDamSsoClient client = new DBDamSsoClient(URI.create(DDEndpoints.getSsoBaseUrl()))) {
                        client.revoke(refreshToken);
                    } catch (Exception e) {
                        log.warn("DataDam credentials cleared locally, but server revocation could not be confirmed", e);
                    }
                }
            ).schedule();
        } catch (Exception e) {
            log.warn("Could not revoke DataDam desktop token", e);
        }
    }
}
