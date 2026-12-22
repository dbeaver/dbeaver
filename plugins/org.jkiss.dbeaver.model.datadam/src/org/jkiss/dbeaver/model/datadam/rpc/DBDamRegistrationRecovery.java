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

import com.dbeaver.datadam.api.base.DDProtocolVersion;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamHandshakeRequest;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.datadam.DDEndpoints;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamTokenManager;
import org.jkiss.utils.HttpConstants;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;
import java.util.function.BooleanSupplier;

final class DBDamRegistrationRecovery {
    private static final String LOOKUP = """
        query($id: String!) {
            connectedRemoteDamByClientId(clientDamId: $id) {
                damId clientDamId workspaceId appDeploymentId appInstanceId online
            }
        }
        """;
    private static final String DELETE = "mutation($id: ID!) { deleteConnectedRemoteDam(damId: $id) }";

    @FunctionalInterface
    interface Account {
        @NotNull
        JsonObject execute(@NotNull String query, @NotNull String id) throws DBException, InterruptedException;
    }

    static boolean removeOfflineRegistration(
        @NotNull Account account, @NotNull DDRemoteDamHandshakeRequest hello, @NotNull BooleanSupplier stillRejected
    ) throws DBException, InterruptedException {
        var result = account.execute(LOOKUP, hello.clientDamId()).get("connectedRemoteDamByClientId");
        if (result == null || !result.isJsonObject()) {
            return false;
        }
        var dam = result.getAsJsonObject();
        if (!new JsonPrimitive(false).equals(dam.get("online"))
            || !new JsonPrimitive(hello.clientDamId()).equals(dam.get("clientDamId"))
            || !new JsonPrimitive(hello.workspaceId()).equals(dam.get("workspaceId"))
            || !new JsonPrimitive(hello.appDeploymentId()).equals(dam.get("appDeploymentId"))
            || hello.appInstanceId().equals(dam.get("appInstanceId").getAsString())
            || !stillRejected.getAsBoolean()) {
            return false;
        }
        String id = UUID.fromString(dam.get("damId").getAsString()).toString();
        return new JsonPrimitive(true).equals(account.execute(DELETE, id).get("deleteConnectedRemoteDam"));
    }

    boolean recover(
        @NotNull DBDamTokenManager tokens, @NotNull DDRemoteDamHandshakeRequest hello, @NotNull BooleanSupplier stillRejected
    ) throws DBException, InterruptedException {
        URI endpoint = URI.create(DDEndpoints.getAccountBaseUrl()).resolve("/graphql");
        DDEndpoints.requireSecureTransport(endpoint);
        String token = tokens.getAccessTokenForResource(endpoint);
        try (var http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            return removeOfflineRegistration((query, id) -> {
                var variables = new JsonObject();
                variables.addProperty("id", id);
                var body = new JsonObject();
                body.addProperty("query", query);
                body.add("variables", variables);
                var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(10))
                    .header(HttpConstants.HEADER_AUTHORIZATION, HttpConstants.BEARER_PREFIX + token)
                    .header(DDProtocolVersion.HTTP_HEADER, DDProductConfig.getProtocolVersion())
                    .header("Content-Type", "application/json")
                    .header("X-Requested-With", "XMLHttpRequest")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
                try {
                    var response = http.send(request, HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() == 200) {
                        JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
                        if (!json.has("errors") && json.has("data")) {
                            return json.getAsJsonObject("data");
                        }
                    }
                } catch (IOException e) {
                    throw new DBException("DataDam account unavailable", e);
                }
                throw new DBException("DataDam account rejected registration recovery");
            }, hello, stillRejected);
        } catch (RuntimeException e) {
            throw new DBException("Invalid DataDam registration response");
        }
    }
}
