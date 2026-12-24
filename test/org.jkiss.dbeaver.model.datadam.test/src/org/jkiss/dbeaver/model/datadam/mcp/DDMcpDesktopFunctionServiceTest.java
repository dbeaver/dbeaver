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
import com.dbeaver.datadam.mcp.api.exception.DDMcpFunctionException;
import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication;
import com.dbeaver.datadam.mcp.api.model.DDMcpDatabaseAuthentication.Request;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionCall;
import com.dbeaver.datadam.mcp.api.model.DDMcpRequestContext;
import com.dbeaver.datadam.mcp.api.model.DDMcpFunctionErrorCode;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import org.eclipse.equinox.security.storage.StorageException;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourceProvider;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.ai.AIContextSettingsDataSource;
import org.jkiss.dbeaver.model.ai.AIDatabaseScope;
import org.jkiss.dbeaver.model.ai.AIFunction;
import org.jkiss.dbeaver.model.ai.AIFunctionContext;
import org.jkiss.dbeaver.model.ai.AIFunctionDescriptor;
import org.jkiss.dbeaver.model.ai.AIFunctionPurpose;
import org.jkiss.dbeaver.model.ai.AIFunctionResult;
import org.jkiss.dbeaver.model.ai.AIFunctionType;
import org.jkiss.dbeaver.model.ai.engine.AIDatabaseContext;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.connection.DBPAuthModelDescriptor;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.connection.DBPDriverLoader;
import org.jkiss.dbeaver.model.datadam.mcp.function.DDMcpAiFunctionCatalog;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.model.logical.DBSLogicalDataSource;
import org.jkiss.dbeaver.model.net.DBWHandlerConfiguration;
import org.jkiss.dbeaver.model.net.DBWHandlerDescriptor;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;

import java.net.UnknownHostException;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

class DDMcpDesktopFunctionServiceTest {
    @Test
    void validatesCredentialFramesWithoutIncludingTheirValuesInErrors() {
        var codec = new DDRemoteDamGsonRpcCodec(new Gson());
        var type = DDMcpDatabaseAuthentication.Request.class;
        var id = UUID.randomUUID();
        var credentials = Map.of("userName", "user", "userPassword", "fixture-password");
        Assertions.assertEquals(new Request("native", "query", id, credentials),
            codec.decode(Map.of("authModel", "native", "functionId", "query", "requestId", id.toString(), "credentials", credentials),
                type));
        Assertions.assertEquals(new Request("native", "query", id, Map.of()),
            codec.decode(Map.of("authModel", "native", "functionId", "query", "requestId", id.toString(), "credentials", Map.of()), type));
        Assertions.assertThrows(JsonParseException.class, () -> codec.decode(null, type));
        for (var payload : List.of(
            Map.of("authModel", "native", "functionId", true, "requestId", id.toString(), "credentials", credentials),
            Map.of("authModel", "native", "functionId", "query", "requestId", "1-1-1-1-1", "credentials", credentials),
            Map.of("authModel", "native", "functionId", "query", "requestId", id.toString(), "credentials", "fixture-password"),
            Map.of("authModel", "native", "functionId", "query", "requestId", id.toString(),
                "credentials", Map.of("userName", 123, "userPassword", "fixture-password")),
            Map.of("authModel", "native", "functionId", "query", "requestId", id.toString(),
                "credentials", Map.of("userName", "user", "userPassword", false)))) {
            var error = Assertions.assertThrows(JsonParseException.class, () -> codec.decode(payload, type));
            Assertions.assertFalse(error.toString().contains("fixture-password"));
        }
        var incomplete = Map.of("authModel", "native", "functionId", "query", "requestId", id.toString(),
            "credentials", Map.of("userPassword", "fixture-password"));
        var error = Assertions.assertThrows(IllegalArgumentException.class, () -> codec.decode(incomplete, type));
        Assertions.assertFalse(error.toString().contains("fixture-password"));
    }

    @Test
    void callsDamFunctionsWithoutAConnectionAndPreservesMcpErrors() throws Exception {
        var descriptor = Mockito.mock(AIFunctionDescriptor.class);
        Mockito.when(descriptor.getPurpose()).thenReturn(AIFunctionPurpose.DAM);
        var function = Mockito.mock(AIFunction.class);
        Mockito.when(descriptor.getInstance()).thenReturn(function);
        Mockito.when(function.callFunction(Mockito.any(), Mockito.anyMap()))
            .thenAnswer(invocation -> {
                AIFunctionContext context = invocation.getArgument(0);
                Thread.currentThread().interrupt();
                try {
                    Assertions.assertTrue(context.getMonitor().isCanceled());
                    Assertions.assertTrue(context.getMonitor().getNestedMonitor().isCanceled());
                } finally {
                    Thread.interrupted();
                }
                return new AIFunctionResult(AIFunctionType.INFORMATION, "projects");
            })
            .thenThrow(new DBException("Invalid projectId",
                new DDMcpFunctionException(DDMcpFunctionErrorCode.INVALID_ARGUMENTS, "Invalid projectId")));
        try (var connections = Mockito.mockStatic(DDMcpConnectionCatalog.class);
             var functions = Mockito.mockStatic(DDMcpAiFunctionCatalog.class)) {
            var catalog = Mockito.mock(DDMcpAiFunctionCatalog.class);
            functions.when(DDMcpAiFunctionCatalog::getInstance).thenReturn(catalog);
            Mockito.when(catalog.getFunction("listProjects")).thenReturn(descriptor);
            var service = new DDMcpDesktopFunctionService();
            var call = new DDMcpFunctionCall("listProjects", Map.of());

            Assertions.assertEquals("projects", service.callFunction(call).value());
            var error = Assertions.assertThrows(DDMcpFunctionException.class, () -> service.callFunction(call));
            Assertions.assertEquals(DDMcpFunctionErrorCode.INVALID_ARGUMENTS, error.getCode());
            Assertions.assertEquals("Invalid projectId", error.getMessage());
        }
    }

    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "true,true"})
    void checksDriverAndCredentialsBeforeOpeningAnIsolatedConnection(boolean installed, boolean storageLocked) throws Exception {
        var connections = Mockito.mock(DDMcpConnectionCatalog.class);
        var source = Mockito.mock(DBPDataSourceContainer.class);
        var registry = Mockito.mock(DBPDataSourceRegistry.class);
        var driver = Mockito.mock(DBPDriver.class);
        var provider = Mockito.mock(DBPDataSourceProvider.class);
        var auth = Mockito.mock(DBPAuthModelDescriptor.class);
        var descriptor = Mockito.mock(DBWHandlerDescriptor.class);
        Mockito.when(descriptor.getId()).thenReturn("ssh");
        var handler = new DBWHandlerConfiguration(descriptor, source);
        var configuration = new DBPConnectionConfiguration();
        configuration.updateHandler(handler);
        configuration.setUserName("saved-user");
        Mockito.when(driver.getDefaultUser()).thenReturn("driver-user");
        Mockito.when(source.getConnectionConfiguration()).thenReturn(configuration);
        Mockito.when(source.getId()).thenReturn("connection");
        Mockito.when(source.getRegistry()).thenReturn(registry);
        Mockito.when(source.getDriver()).thenReturn(driver);
        var loader = Mockito.mock(DBPDriverLoader.class);
        Mockito.when(driver.getDriverLoader(source)).thenReturn(loader);
        Mockito.when(driver.getName()).thenReturn("PostgreSQL");
        Mockito.when(loader.isDriverInstalled()).thenReturn(installed);
        Mockito.when(driver.getDataSourceProvider()).thenReturn(provider);
        Mockito.when(auth.getId()).thenReturn(AuthModelDatabaseNative.ID);
        Mockito.when(provider.detectConnectionAuthModel(driver, configuration)).thenReturn(auth);
        Mockito.when(source.isCredentialsSaved()).thenAnswer(call -> {
            if (storageLocked) {
                throw new DBException("Cannot load credentials", new StorageException(StorageException.NO_PASSWORD, "Locked"));
            }
            handler.setPassword("saved-network-password");
            return false;
        });
        Mockito.when(connections.getAllowedConnection("project", "connection")).thenReturn(
            new DDMcpConnectionCatalog.AvailableConnection(Mockito.mock(DBPProject.class), source, true));
        var isolated = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(isolated.isTemporary()).thenReturn(true);
        Mockito.when(isolated.getId()).thenReturn("connection");
        Mockito.when(source.createIsolatedCopy()).thenAnswer(call -> {
            var clonedHandler = new DBPConnectionConfiguration(configuration).getHandler("ssh");
            Assertions.assertNotNull(clonedHandler);
            Assertions.assertEquals("saved-network-password", clonedHandler.getPassword());
            return isolated;
        });
        Mockito.when(isolated.connectWithCredentials(Mockito.any(), Mockito.any())).thenReturn(true);
        var function = Mockito.mock(AIFunctionDescriptor.class);
        try (var catalogs = Mockito.mockStatic(DDMcpConnectionCatalog.class);
             var functions = Mockito.mockStatic(DDMcpAiFunctionCatalog.class)) {
            var catalog = Mockito.mock(DDMcpAiFunctionCatalog.class);
            functions.when(DDMcpAiFunctionCatalog::getInstance).thenReturn(catalog);
            Mockito.when(catalog.getFunction("db_executeDQL")).thenReturn(function);
            Mockito.when(function.getPurpose()).thenReturn(AIFunctionPurpose.ALL);
            catalogs.when(DDMcpConnectionCatalog::getInstance).thenReturn(connections);
            var browserSignIns = new DDMcpDatabaseSessions.BrowserSignIns();
            try (var service = new DDMcpDesktopFunctionService(browserSignIns)) {
                var codec = new DDRemoteDamGsonRpcCodec(new Gson());
                var arguments = Map.of("projectId", "project", "datasourceId", "connection");
                var caller = new DDMcpRequestContext("client", UUID.randomUUID(), null);
                var call = (DDMcpFunctionCall) codec.decode(Map.of("functionId", "db_executeDQL", "arguments", arguments,
                    "requestContext", caller, DDMcpDatabaseAuthentication.CLIENT_BINDING_FIELD, "client"), DDMcpFunctionCall.class);
                Assertions.assertEquals(caller, call.requestContext());
                Assertions.assertEquals(arguments, call.arguments());
                Assertions.assertEquals("client", call.clientBinding());
                if (!installed) {
                    var result = service.callFunction(call);
                    Assertions.assertTrue(result.error());
                    Assertions.assertTrue(result.value().toString().contains("PostgreSQL driver is not installed"));
                    Assertions.assertNull(DDMcpDatabaseAuthentication.readChallenge(result));
                    Mockito.verify(source, Mockito.never()).isCredentialsSaved();
                    Mockito.verify(source, Mockito.never()).connect(Mockito.any(), Mockito.anyBoolean(), Mockito.anyBoolean());
                    Mockito.verify(source, Mockito.never()).createIsolatedCopy();
                    return;
                }
                if (storageLocked) {
                    var error = Assertions.assertThrows(DDMcpFunctionException.class, () -> service.callFunction(call));
                    Assertions.assertEquals(DDMcpFunctionErrorCode.INTERNAL_ERROR, error.getCode());
                    Assertions.assertEquals("Unlock the master password in DBeaver and retry the MCP request", error.getMessage());
                    Mockito.verify(source, Mockito.never()).createIsolatedCopy();
                    return;
                }
                var challenge = DDMcpDatabaseAuthentication.readChallenge(service.callFunction(call));
                Assertions.assertNotNull(challenge);
                Assertions.assertEquals(Boolean.TRUE, challenge.authenticatedResume());
                var requestId = challenge.databaseAuthenticationRequestId();
                var lookup = new Request("native", "db_executeDQL", requestId, Map.of());
                var pending = service.authenticateDatabase(lookup);
                Assertions.assertEquals(DDMcpDatabaseAuthentication.Authentication.nativeForm("saved-user"), pending.authentication());
                Mockito.verify(source, Mockito.never()).createIsolatedCopy();
                var request = new Request("native", "db_executeDQL", requestId,
                    Map.of("userName", "db-user", "userPassword", "db-password"));
                Assertions.assertEquals(DDMcpDatabaseAuthentication.Status.CONNECTED, service.authenticateDatabase(request).status());
                Assertions.assertNull(configuration.getUserPassword());

                var unbound = new DDMcpFunctionCall("db_executeDQL", Map.copyOf(arguments));
                Mockito.when(source.isConnected()).thenReturn(true);
                Mockito.clearInvocations(source);
                var routeLost = Assertions.assertThrows(DDMcpFunctionException.class, () -> service.callFunction(unbound));
                Assertions.assertEquals(DDMcpFunctionErrorCode.ACCESS_DENIED, routeLost.getCode());
                var resumed = (DDMcpFunctionCall) codec.decode(Map.of("functionId", "db_executeDQL", "arguments", arguments,
                    DDMcpDatabaseAuthentication.CLIENT_BINDING_FIELD, "client",
                    DDMcpDatabaseAuthentication.REQUIRED_SESSION_FIELD, requestId.toString()), DDMcpFunctionCall.class);
                var wrongRoute = Assertions.assertThrows(DDMcpFunctionException.class, () -> service.callFunction(resumed));
                Assertions.assertEquals(DDMcpFunctionErrorCode.ACCESS_DENIED, wrongRoute.getCode());
                var revoked = new DDMcpFunctionException(DDMcpFunctionErrorCode.ACCESS_DENIED, "Access revoked");
                Mockito.when(connections.getAllowedConnection("project", "connection")).thenThrow(revoked).thenReturn(
                    new DDMcpConnectionCatalog.AvailableConnection(Mockito.mock(DBPProject.class), source, true));
                Assertions.assertSame(revoked,
                    Assertions.assertThrows(DDMcpFunctionException.class, () -> service.callAuthenticatedFunction(resumed)));
                Mockito.verify(isolated, Mockito.never()).getDataSource();
                Mockito.verify(function, Mockito.never()).getInstance();
                var unavailable = Assertions.assertThrows(DDMcpFunctionException.class, () -> service.callAuthenticatedFunction(resumed));
                Assertions.assertEquals(DDMcpFunctionErrorCode.ACCESS_DENIED, unavailable.getCode());

                var nextChallenge = DDMcpDatabaseAuthentication.readChallenge(service.callFunction(call));
                Assertions.assertNotNull(nextChallenge);
                Assertions.assertNotEquals(requestId, nextChallenge.databaseAuthenticationRequestId());

                service.close();
                try (var reconnected = new DDMcpDesktopFunctionService(browserSignIns)) {
                    var afterReconnect = Assertions.assertThrows(DDMcpFunctionException.class, () -> reconnected.callFunction(unbound));
                    Assertions.assertEquals(DDMcpFunctionErrorCode.ACCESS_DENIED, afterReconnect.getCode());
                    var reconnectedChallenge = DDMcpDatabaseAuthentication.readChallenge(reconnected.callFunction(call));
                    Assertions.assertNotNull(reconnectedChallenge);
                    Assertions.assertNotEquals(
                        nextChallenge.databaseAuthenticationRequestId(), reconnectedChallenge.databaseAuthenticationRequestId()
                    );
                }
                Mockito.verify(source, Mockito.never()).getDataSource();
            }
        }
    }

    @Test
    void appliesOriginalCustomScopeOnIsolatedConnection() throws DBException {
        var target = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(target.getId()).thenReturn("source");
        Mockito.when(target.getExtension(AIContextSettingsDataSource.AI_DS_EXTENSION))
            .thenReturn("{\"scope\":\"CUSTOM\",\"objects\":[\"source/allowed\"]}");
        var allowed = Mockito.mock(DBSObject.class);
        var denied = Mockito.mock(DBSObject.class);
        var context = new AIDatabaseContext.Builder(new DBSLogicalDataSource(target))
            .setExecutionContext(Mockito.mock(DBCExecutionContext.class))
            .setScope(AIDatabaseScope.CUSTOM)
            .setCustomEntities(List.of(allowed))
            .build();
        try (var objects = Mockito.mockStatic(DBUtils.class)) {
            objects.when(() -> DBUtils.getObjectFullId(allowed)).thenReturn("source/allowed");
            objects.when(() -> DBUtils.getObjectFullId(denied)).thenReturn("source/denied");
            Assertions.assertTrue(context.isObjectAllowed(allowed));
            Assertions.assertFalse(context.isObjectAllowed(denied));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void skipsMissingObjectsUnlessTheIsolatedLookupWasCanceled(boolean canceled) throws DBException {
        var settings = Mockito.mock(AIContextSettingsDataSource.class);
        Mockito.when(settings.getCustomObjectIds()).thenReturn(new String[] {"isolated/removed", "isolated/available"});
        var monitor = Mockito.mock(DBRProgressMonitor.class);
        Mockito.when(monitor.isCanceled()).thenReturn(false, canceled);
        var connection = Mockito.mock(DBPDataSourceContainer.class);
        var available = Mockito.mock(DBSObject.class);
        try (var objects = Mockito.mockStatic(DBUtils.class)) {
            objects.when(() -> DBUtils.findObjectById(monitor, connection, "isolated/removed")).thenThrow(new DBException("Removed"));
            objects.when(() -> DBUtils.findObjectById(monitor, connection, "isolated/available")).thenReturn(available);
            Assertions.assertEquals(
                canceled ? List.of() : List.of(available), DDMcpScopeUtils.loadIsolatedCustomEntities(settings, monitor, connection));
            objects.verify(() -> DBUtils.findObjectById(monitor, connection, "isolated/available"), Mockito.times(canceled ? 0 : 1));
        }
    }

    @Test
    void reportsFunctionErrorsWithAllCauseMessagesButNoStackTrace() throws Exception {
        var function = Mockito.mock(AIFunction.class);
        var failure = new DBException("Function failed", new SQLException("SQL failed", new IllegalStateException("Permission denied")));
        Mockito.when(function.callFunction(Mockito.any(), Mockito.anyMap())).thenThrow(failure);
        var descriptor = Mockito.mock(AIFunctionDescriptor.class);
        Mockito.when(descriptor.getPurpose()).thenReturn(AIFunctionPurpose.DAM);
        Mockito.when(descriptor.getInstance()).thenReturn(function);
        try (var connections = Mockito.mockStatic(DDMcpConnectionCatalog.class);
             var functions = Mockito.mockStatic(DDMcpAiFunctionCatalog.class)) {
            var catalog = Mockito.mock(DDMcpAiFunctionCatalog.class);
            functions.when(DDMcpAiFunctionCatalog::getInstance).thenReturn(catalog);
            Mockito.when(catalog.getFunction("listProjects")).thenReturn(descriptor);
            var service = new DDMcpDesktopFunctionService();

            var error = Assertions.assertThrows(DDMcpFunctionException.class, () -> service.callFunction(
                new DDMcpFunctionCall("listProjects", Map.of())));

            Assertions.assertEquals(DDMcpFunctionErrorCode.FUNCTION_ERROR, error.getCode());
            Assertions.assertEquals("Function failed:\nSQL failed:\nPermission denied", error.getMessage());
        }
    }

    @Test
    void reportsConnectionFailureBeforeCallingDatabaseFunction() throws Exception {
        var connections = Mockito.mock(DDMcpConnectionCatalog.class);
        var connection = Mockito.mock(DBPDataSourceContainer.class);
        Mockito.when(connections.getAllowedConnection("project", "connection")).thenReturn(
            new DDMcpConnectionCatalog.AvailableConnection(Mockito.mock(DBPProject.class), connection, true));
        var driver = Mockito.mock(DBPDriver.class);
        var loader = Mockito.mock(DBPDriverLoader.class);
        Mockito.when(connection.getDriver()).thenReturn(driver);
        Mockito.when(driver.getDriverLoader(connection)).thenReturn(loader);
        Mockito.when(loader.isDriverInstalled()).thenReturn(true);
        Mockito.when(connection.connect(Mockito.any(), Mockito.eq(true), Mockito.eq(false)))
            .thenThrow(new DBException("Error initializing tunnel",
                new DBException("Failed to open SSH tunnel", new UnknownHostException("db.example.invalid"))));
        var descriptor = Mockito.mock(AIFunctionDescriptor.class);
        Mockito.when(descriptor.getPurpose()).thenReturn(AIFunctionPurpose.ALL);
        try (var catalogs = Mockito.mockStatic(DDMcpConnectionCatalog.class);
             var functions = Mockito.mockStatic(DDMcpAiFunctionCatalog.class)) {
            var catalog = Mockito.mock(DDMcpAiFunctionCatalog.class);
            functions.when(DDMcpAiFunctionCatalog::getInstance).thenReturn(catalog);
            Mockito.when(catalog.getFunction("db_listTableNames")).thenReturn(descriptor);
            catalogs.when(DDMcpConnectionCatalog::getInstance).thenReturn(connections);
            var service = new DDMcpDesktopFunctionService();

            var error = Assertions.assertThrows(DDMcpFunctionException.class, () -> service.callFunction(
                new DDMcpFunctionCall("db_listTableNames", Map.of("projectId", "project", "datasourceId", "connection"))));

            Assertions.assertEquals(DDMcpFunctionErrorCode.FUNCTION_ERROR, error.getCode());
            Assertions.assertEquals("Error initializing tunnel:\nFailed to open SSH tunnel:\ndb.example.invalid", error.getMessage());
            Mockito.verify(descriptor, Mockito.never()).getInstance();
        }
    }
}
