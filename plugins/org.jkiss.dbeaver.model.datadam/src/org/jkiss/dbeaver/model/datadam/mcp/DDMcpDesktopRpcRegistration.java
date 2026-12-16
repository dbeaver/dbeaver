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

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamSettingKeys;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSettings;
import com.dbeaver.datadam.dam.remote.api.rpc.DDRemoteDamGsonRpcCodec;
import com.dbeaver.datadam.mcp.api.exception.DDMcpFunctionException;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionCall;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionDescriptor;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionErrorCode;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionResult;
import com.dbeaver.datadam.mcp.api.service.desktop.DDMcpFunctionService;
import com.dbeaver.messaging.requestreply.MessagingSubscription;
import com.dbeaver.messaging.rpc.MessagingRpcEndpoint;
import com.dbeaver.messaging.rpc.MessagingRpcException;
import com.google.gson.GsonBuilder;
import com.google.gson.ToNumberPolicy;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.ai.AIBaseFeatures;
import org.jkiss.dbeaver.model.datadam.mcp.function.DDMcpAiFunctionCatalog;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamRpcRegistration;

import java.util.List;
import java.util.Map;

public class DDMcpDesktopRpcRegistration implements DBDamRpcRegistration {
    private static final Log log = Log.getLog(DDMcpDesktopRpcRegistration.class);
    // Registrations outlive individual endpoints and MCP sessions.
    private final DDMcpConnectionLimiter limiter = new DDMcpConnectionLimiter(System::nanoTime);
    private final Object subscriptionLock = new Object();

    @Nullable
    private MessagingRpcEndpoint endpoint;
    @Nullable
    private MessagingSubscription subscription;
    private boolean executionEnabled;

    @NotNull
    @Override
    public String getId() {
        return DDMcpFunctionService.SERVICE_ID;
    }

    @Override
    public synchronized void register(@NotNull MessagingRpcEndpoint endpoint, @NotNull DDRemoteDamSettings settings) {
        boolean enableExecution = settings.isEnabled(DDRemoteDamSettingKeys.MCP_ENABLED, true, false);
        synchronized (subscriptionLock) {
            if (endpoint.isClosed()) {
                throw new MessagingRpcException(MessagingRpcException.Reason.CLOSED);
            }
            if (this.endpoint != endpoint) {
                unregister();
                this.endpoint = endpoint;
            }
            if (subscription != null) {
                if (executionEnabled == enableExecution) {
                    return;
                }
                unregister();
            }
        }
        // endpoint closure must not wait for a pending service registration
        registerService(endpoint, enableExecution);
    }

    private void registerService(@NotNull MessagingRpcEndpoint endpoint, boolean enableExecution) {
        var codec = new DDRemoteDamGsonRpcCodec(new GsonBuilder()
            .serializeNulls()
            .setObjectToNumberStrategy(ToNumberPolicy.BIG_DECIMAL)
            .create());
        DDMcpFunctionService service = enableExecution
            ? new DDMcpTrackingFunctionService(new DDMcpDesktopFunctionService(limiter))
            : new CatalogOnly();
        var registered = endpoint.register(
            DDMcpFunctionService.SERVICE_ID, DDMcpFunctionService.class, DDMcpFunctionService.forRpc(service), codec);
        synchronized (subscriptionLock) {
            if (this.endpoint != endpoint || endpoint.isClosed()) {
                registered.close();
                return;
            }
            subscription = registered;
            executionEnabled = enableExecution;
            if (enableExecution) {
                AIBaseFeatures.MCP_SERVER.use(Map.of("accessPath", "datadam", "action", "start"));
            }
        }
    }

    @Override
    public void unregister(@NotNull MessagingRpcEndpoint endpoint) {
        synchronized (subscriptionLock) {
            if (this.endpoint == endpoint) {
                unregister();
                this.endpoint = null;
            }
        }
    }

    private void unregister() {
        if (subscription != null) {
            subscription.close();
            subscription = null;
            if (executionEnabled) {
                executionEnabled = false;
                AIBaseFeatures.MCP_SERVER.use(Map.of("accessPath", "datadam", "action", "stop"));
                log.debug("Unregistered desktop MCP execution for Dam");
            }
        }
    }

    private static final class CatalogOnly implements DDMcpFunctionService {
        @Override
        @NotNull
        public List<DDMcpFunctionDescriptor> getFunctions() throws DDMcpFunctionException {
            return DDMcpAiFunctionCatalog.getInstance().getFunctions();
        }

        @Override
        @NotNull
        public DDMcpFunctionResult callFunction(@NotNull DDMcpFunctionCall call) throws DDMcpFunctionException {
            throw new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED, "MCP is disabled");
        }
    }
}
