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
package org.jkiss.dbeaver.model.datadam.auth;

import com.dbeaver.datadam.api.base.DDProtocolVersion;
import com.dbeaver.datadam.sso.api.DDSsoConstants;
import com.dbeaver.datadam.sso.api.DDSsoScopes;
import com.dbeaver.datadam.sso.api.model.DDSsoTokenResponse;
import com.dbeaver.rest.client.AbstractRestClient;
import com.dbeaver.rest.client.MediaType;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.DDEndpoints;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.HttpConstants;
import org.jkiss.utils.oauth.OAuthConstants;

import java.net.URI;
import java.net.http.HttpClient;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** HTTP operations for a public desktop client. Credentials are never attached to a browser URL. */
public class DBDamSsoClient extends AbstractRestClient implements AutoCloseable {
    private static final Log log = Log.getLog(DBDamSsoClient.class);

    public DBDamSsoClient(@NotNull URI issuer) throws DBException {
        super(
            CommonUtils.removeTrailingSlash(issuer.toString()),
            DEFAULT_CONNECT_TIMEOUT,
            10_000,
            List.of(chain ->
                chain.proceed(chain.request().withHeader(DDProtocolVersion.HTTP_HEADER, DDProductConfig.getProtocolVersion()))),
            HttpClient.Redirect.NEVER
        );
        requireSecureServer(issuer);
    }

    @NotNull
    @Override
    protected String getUserAgent() {
        return GeneralUtils.getProductUserAgent();
    }

    @Override
    protected void logDebug(@NotNull String message) {
        log.debug(message);
    }

    @NotNull
    URI authorizationUrl(
        @NotNull String redirectUri, @NotNull String state, @NotNull String challenge, @Nullable String resource, @NotNull String scope
    ) throws DBException {
        Map<String, String> parameters = new HashMap<>(Map.of(
            DDSsoConstants.PARAM_RESPONSE_TYPE, DDSsoConstants.RESPONSE_TYPE_CODE,
            DDSsoConstants.PARAM_SCOPE, scope,
            OAuthConstants.AUTH_PROP_CLIENT_ID, DDSsoConstants.DESKTOP_CLIENT_ID,
            OAuthConstants.PARAM_REDIRECT_URI, redirectUri,
            OAuthConstants.PARAM_STATE, state,
            OAuthConstants.PARAM_CODE_CHALLENGE, challenge,
            OAuthConstants.PARAM_CODE_CHALLENGE_METHOD, DDSsoConstants.PKCE_METHOD_S256));
        if (resource != null) {
            parameters.put(DDSsoConstants.PARAM_RESOURCE, resource);
        }
        return buildUri(CommonUtils.removeLeadingSlash(DDSsoConstants.AUTHORIZE_PATH), parameters);
    }

    @NotNull
    DDSsoTokenResponse exchange(
        @NotNull String code, @NotNull String verifier, @NotNull String redirectUri, @Nullable String resource, @NotNull String scope
    ) throws DBException {
        Map<String, String> parameters = new HashMap<>(Map.of(
            OAuthConstants.PARAM_GRANT_TYPE, OAuthConstants.GRANT_TYPE_AUTH_CODE,
            OAuthConstants.PARAM_CODE, code,
            OAuthConstants.PARAM_CODE_VERIFIER, verifier,
            OAuthConstants.AUTH_PROP_CLIENT_ID, DDSsoConstants.DESKTOP_CLIENT_ID,
            OAuthConstants.PARAM_REDIRECT_URI, redirectUri));
        if (resource != null) {
            parameters.put(DDSsoConstants.PARAM_RESOURCE, resource);
        }
        DDSsoTokenResponse tokens = executePostRequest(
            CommonUtils.removeLeadingSlash(DDSsoConstants.TOKEN_PATH), Map.of(), parameters,
            MediaType.FORM_URLENCODED, DDSsoTokenResponse.class
        );
        return validateTokens(tokens, scope);
    }

    @NotNull
    public DDSsoTokenResponse refresh(@NotNull String refreshToken, @NotNull String scope) throws DBException {
        DDSsoTokenResponse tokens = executePostRequest(CommonUtils.removeLeadingSlash(DDSsoConstants.TOKEN_PATH), Map.of(), Map.of(
            OAuthConstants.PARAM_GRANT_TYPE, OAuthConstants.GRANT_TYPE_REFRESH_TOKEN,
            OAuthConstants.AUTH_PROP_CLIENT_ID, DDSsoConstants.DESKTOP_CLIENT_ID,
            OAuthConstants.RESPONSE_PARAM_REFRESH_TOKEN, refreshToken), MediaType.FORM_URLENCODED, DDSsoTokenResponse.class);
        validateTokens(tokens, scope);
        if (tokens.refreshToken() == null) {
            throw new DBException("Missing rotated DataDam refresh token. Sign in again");
        }
        return tokens;
    }

    public void revoke(@NotNull String refreshToken) throws DBException {
        executePostRequest(CommonUtils.removeLeadingSlash(DDSsoConstants.REVOKE_PATH), Map.of(), Map.of(
            OAuthConstants.AUTH_PROP_CLIENT_ID, DDSsoConstants.DESKTOP_CLIENT_ID,
            DDSsoConstants.PARAM_TOKEN, refreshToken), MediaType.FORM_URLENCODED, byte[].class);
    }

    @NotNull
    private static DDSsoTokenResponse validateTokens(@Nullable DDSsoTokenResponse tokens, @NotNull String scope) throws DBException {
        if (tokens == null || !DDSsoConstants.TOKEN_TYPE_BEARER.equals(tokens.tokenType()) || tokens.accessToken() == null
            || tokens.accessToken().isBlank() || tokens.expiresIn() <= 0) {
            throw new DBException("Invalid desktop SSO token response");
        }
        if (tokens.refreshToken() != null && !DDSsoConstants.BASE64URL_256_PATTERN.matcher(tokens.refreshToken()).matches()) {
            throw new DBException("Invalid desktop SSO refresh token response");
        }
        if (!DDSsoScopes.parse(tokens.scope()).equals(DDSsoScopes.parse(scope))) {
            throw new DBException("Response tokens scope doesn't match required scope '" + scope + "'");
        }
        return tokens;
    }

    @NotNull
    @Override
    protected DBException mapErrorResponse(int code, @NotNull String message, @NotNull URI uri) {
        if (code == HttpConstants.CODE_BAD_REQUEST) {
            try {
                var response = JsonParser.parseString(message);
                var error = response.isJsonObject() ? response.getAsJsonObject().get(OAuthConstants.PARAM_ERROR) : null;
                if (error != null && error.isJsonPrimitive() && DDSsoConstants.ERROR_INVALID_GRANT.equals(error.getAsString())) {
                    return new InvalidGrantException();
                }
            } catch (JsonParseException e) {
                // An unrecognized error response does not invalidate saved credentials.
            }
        }
        return new DBException("Desktop SSO request failed (HTTP " + code + ")");
    }

    @Override
    protected void handleRequestException(@NotNull String message, @NotNull Throwable e) throws DBException {
        if (e instanceof InvalidGrantException exception) {
            throw exception;
        }
        if (e instanceof JsonParseException) {
            throw new DBException("Invalid desktop SSO response", e);
        }
        // Transport errors can include response data; expose only a generic message.
        throw new DBException("Desktop SSO request failed", e);
    }

    public static class InvalidGrantException extends DBException {
        public InvalidGrantException() {
            super("DataDam authorization grant has expired or is no longer valid. Sign in again");
        }
    }

    private void requireSecureServer(@NotNull URI url) throws DBException {
        DDEndpoints.requireSecureTransport(url);
        if (url.getRawQuery() != null || url.getRawFragment() != null) {
            throw new DBException("Expected a DataDam URL without query or fragment");
        }
    }

    @Override
    public void close() {
        getHttpClient().shutdownNow();
    }
}
