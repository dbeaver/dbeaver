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
package org.jkiss.dbeaver.model.datadam.mcp;

import com.dbeaver.datadam.dam.remote.api.rpc.DDRemoteDamGsonRpcCodec;
import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionCall;
import com.dbeaver.messaging.rpc.MessagingRpcCodec;
import com.google.gson.JsonParseException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.lang.reflect.Type;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

final class DDMcpDesktopFunctionCodec implements MessagingRpcCodec<Object> {
    private final DDRemoteDamGsonRpcCodec delegate;

    DDMcpDesktopFunctionCodec(@NotNull DDRemoteDamGsonRpcCodec delegate) {
        this.delegate = delegate;
    }

    @Override
    @Nullable
    public Object encode(@Nullable Object value, @NotNull Type type) {
        return delegate.encode(value, type);
    }

    @Override
    @Nullable
    public Object decode(@Nullable Object payload, @NotNull Type type) {
        if (type == DDMcpDatabaseAuthentication.Request.class) {
            return readDatabaseAuthentication(payload);
        }
        Object decoded = delegate.decode(payload, type);
        if (decoded instanceof DDMcpFunctionCall call && payload instanceof Map<?, ?> fields) {
            Object binding = fields.get(DDMcpDatabaseAuthentication.CLIENT_BINDING_FIELD);
            if (binding != null) {
                if (!(binding instanceof String text) || text.isBlank() || call.arguments() == null) {
                    throw new JsonParseException("Invalid MCP client binding");
                }
                Object required = fields.get(DDMcpDatabaseAuthentication.REQUIRED_SESSION_FIELD);
                UUID requiredSession = null;
                if (required != null) {
                    if (!(required instanceof String id)) {
                        throw new JsonParseException("Invalid database session ID");
                    }
                    try {
                        requiredSession = UUID.fromString(id);
                    } catch (IllegalArgumentException ignored) {
                        throw new JsonParseException("Invalid database session ID");
                    }
                }
                return new DDMcpFunctionCall(call.functionId(), new BoundArguments(call.arguments(), text, requiredSession), call.requestContext());
            }
        }
        return decoded;
    }

    @NotNull
    private static DDMcpDatabaseAuthentication.Request readDatabaseAuthentication(@Nullable Object payload) {
        if (!(payload instanceof Map<?, ?> fields) || !(fields.get("authModel") instanceof String authModel)
            || !(fields.get("functionId") instanceof String functionId) || !(fields.get("requestId") instanceof String requestId)
            || !(fields.get("credentials") instanceof Map<?, ?> properties)) {
            throw new JsonParseException("Invalid database authentication request");
        }
        UUID id;
        try {
            id = UUID.fromString(requestId);
        } catch (IllegalArgumentException ignored) {
            throw new JsonParseException("Invalid database authentication request ID");
        }
        if (!id.toString().equalsIgnoreCase(requestId)) {
            throw new JsonParseException("Invalid database authentication request ID");
        }
        // Gson may coerce booleans and numbers to strings and echo record arguments on a constructor error.
        var credentials = new LinkedHashMap<String, String>();
        for (var entry : properties.entrySet()) {
            if (!(entry.getKey() instanceof String name) || !(entry.getValue() instanceof String value)) {
                throw new JsonParseException("Invalid database authentication credentials");
            }
            credentials.put(name, value);
        }
        return new DDMcpDatabaseAuthentication.Request(authModel, functionId, id, credentials);
    }

    @Nullable
    static String clientBinding(@NotNull DDMcpFunctionCall call) {
        return call.arguments() instanceof BoundArguments bound ? bound.binding : null;
    }

    @Nullable
    static UUID requiredDatabaseSession(@NotNull DDMcpFunctionCall call) {
        return call.arguments() instanceof BoundArguments bound ? bound.requiredSession : null;
    }

    // The binding belongs to the RPC call and is never exposed as a tool argument.
    private static final class BoundArguments extends LinkedHashMap<String, Object> {
        private final String binding;
        @Nullable
        private final UUID requiredSession;

        private BoundArguments(@NotNull Map<String, Object> arguments, @NotNull String binding, @Nullable UUID requiredSession) {
            super(arguments);
            this.binding = binding;
            this.requiredSession = requiredSession;
        }
    }
}
