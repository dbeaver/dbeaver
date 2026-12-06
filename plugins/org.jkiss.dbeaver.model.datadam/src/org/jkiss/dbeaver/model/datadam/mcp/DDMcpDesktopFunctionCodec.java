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
        Object decoded = delegate.decode(payload, type);
        if (decoded instanceof DDMcpFunctionCall call && payload instanceof Map<?, ?> fields) {
            Object binding = fields.get(DDMcpDatabaseAuthentication.CLIENT_BINDING_FIELD);
            if (binding != null) {
                if (!(binding instanceof String text) || text.isBlank() || call.arguments() == null) {
                    throw new JsonParseException("Invalid MCP client binding");
                }
                return new DDMcpFunctionCall(call.functionId(), new BoundArguments(call.arguments(), text));
            }
        }
        return decoded;
    }

    @Nullable
    static String clientBinding(@NotNull DDMcpFunctionCall call) {
        return call.arguments() instanceof BoundArguments bound ? bound.binding : null;
    }

    // The binding belongs to the RPC call and is never exposed as a tool argument.
    private static final class BoundArguments extends LinkedHashMap<String, Object> {
        private final String binding;

        private BoundArguments(@NotNull Map<String, Object> arguments, @NotNull String binding) {
            super(arguments);
            this.binding = binding;
        }
    }
}
