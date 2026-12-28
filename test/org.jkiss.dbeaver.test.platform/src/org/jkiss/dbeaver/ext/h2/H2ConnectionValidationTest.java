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
package org.jkiss.dbeaver.ext.h2;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.h2.model.H2DataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.app.DBPPlatform;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCRemoteInstance;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ServiceRegistry;
import org.jkiss.dbeaver.runtime.ui.UIServiceConnectionInit;
import org.jkiss.junit.StaticFieldOverride;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import org.mockito.Mockito;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;

@Isolated
public class H2ConnectionValidationTest {
    private final DBPPlatform platform = Mockito.mock(DBPPlatform.class, Mockito.RETURNS_DEEP_STUBS);
    private final ServiceRegistry services = Mockito.mock(ServiceRegistry.class);
    private final UIServiceConnectionInit confirmation = Mockito.mock(UIServiceConnectionInit.class);
    private final DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
    private final DBPDriver driver = Mockito.mock(DBPDriver.class);
    private final TestDataSource dataSource = Mockito.mock(TestDataSource.class, Mockito.CALLS_REAL_METHODS);
    private final VoidProgressMonitor monitor = new VoidProgressMonitor();
    private final DBPConnectionConfiguration configuration = new DBPConnectionConfiguration();
    private StaticFieldOverride workbench;
    private StaticFieldOverride registry;

    @BeforeEach
    public void setUp() throws ReflectiveOperationException {
        workbench = new StaticFieldOverride(DBWorkbench.class, "platform", platform);
        registry = new StaticFieldOverride(ServiceRegistry.class, "instance", services);
        Mockito.doReturn(container).when(dataSource).getContainer();
        Mockito.when(container.getDriver()).thenReturn(driver);
        Mockito.when(container.getActualConnectionConfiguration()).thenReturn(configuration);
        Mockito.when(services.getService(UIServiceConnectionInit.class)).thenReturn(confirmation);
    }

    @AfterEach
    public void tearDown() throws IllegalAccessException {
        registry.close();
        workbench.close();
    }

    @Test
    public void connectsWithoutInitWithoutRequestingApproval() throws DBCException {
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test;MODE=PostgreSQL", new Properties());

        Mockito.verifyNoInteractions(services, confirmation);
    }

    @Test
    public void rejectsDatabaseFileWithoutExplicitApproval() {
        String url = "jdbc:h2:file:/project/data;MODE=PostgreSQL";
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, url, new Properties()));
        Mockito.verify(confirmation).confirmDatabaseFile(container, "file:/project/data");

        Mockito.when(services.getService(UIServiceConnectionInit.class)).thenReturn(null);
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, url, new Properties()));
    }

    @Test
    public void createsTemporaryDatabaseInSessionFolder(@NotNull @TempDir Path session) throws IOException, DBCException {
        Path path = Files.createDirectory(session.resolve("scratch")).resolve("changes");
        String url = "jdbc:h2:file:" + path;
        Mockito.when(platform.getTempFolder(monitor, "")).thenReturn(session);
        Mockito.when(container.isTemporary()).thenReturn(true);
        dataSource.validateConnectionParameters(monitor, url, new Properties());
        Files.createFile(Path.of(path + H2DataSource.H2_DB_FILE_EXTENSION));
        JDBCExecutionContext context = addConnectedContext();
        dataSource.validateConnectionParameters(monitor, url, new Properties());
        Mockito.verifyNoInteractions(services, confirmation);

        Mockito.when(context.isConnected()).thenReturn(false);
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, url, new Properties()));
    }

    @Test
    public void temporaryFlagDoesNotApproveOtherFiles(@NotNull @TempDir Path root) throws IOException {
        Path session = Files.createDirectory(root.resolve("session"));
        Mockito.when(platform.getTempFolder(monitor, "")).thenReturn(session);
        Mockito.when(container.isTemporary()).thenReturn(true);
        Files.createFile(session.resolve("legacy.h2.db"));
        for (String path : List.of("other", "session/../other", "session/legacy", "session/data;MODE=PostgreSQL")) {
            Assertions.assertThrows(DBCException.class, () ->
                dataSource.validateConnectionParameters(monitor, "jdbc:h2:file:" + root.resolve(path), new Properties()));
        }
        Mockito.when(container.isTemporary()).thenReturn(false);
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:file:" + session.resolve("data"), new Properties()));
    }

    @Test
    public void temporaryDatabaseStillChecksInitializationSql(@NotNull @TempDir Path session) throws IOException {
        Mockito.when(platform.getTempFolder(monitor, "")).thenReturn(session);
        Mockito.when(container.isTemporary()).thenReturn(true);
        String url = "jdbc:h2:file:" + session.resolve("changes");
        Properties properties = new Properties();
        properties.setProperty("INIT", "CALL 1");
        Assertions.assertThrows(DBCException.class, () -> dataSource.validateConnectionParameters(monitor, url, properties));
        Mockito.verify(confirmation).confirmInitScript(container, url, "CALL 1");
    }

    @Test
    public void headlessScriptApprovalDoesNotAuthorizeDatabaseFiles() {
        Mockito.when(platform.getApplication().isHeadlessMode()).thenReturn(true);
        UIServiceConnectionInit scriptsOnly = (source, url, script) -> true;
        Mockito.when(services.getService(UIServiceConnectionInit.class)).thenReturn(scriptsOnly);

        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:file:/project/data", new Properties()));
    }

    @Test
    public void asksAgainWhenReopeningTheSameDatabase() throws DBCException {
        String url = "jdbc:h2:file:/project/data";
        Mockito.when(confirmation.confirmDatabaseFile(container, "file:/project/data")).thenReturn(true, false);
        dataSource.validateConnectionParameters(monitor, url, new Properties());

        TestDataSource reopened = Mockito.mock(TestDataSource.class, Mockito.CALLS_REAL_METHODS);
        Mockito.doReturn(container).when(reopened).getContainer();
        Assertions.assertThrows(DBCException.class, () ->
            reopened.validateConnectionParameters(monitor, url, new Properties()));
        Mockito.verify(confirmation, Mockito.times(2)).confirmDatabaseFile(container, "file:/project/data");
    }

    @Test
    public void asksAgainAfterAllContextsDisconnectDuringReconnect() throws DBCException {
        String url = "jdbc:h2:file:/project/data";
        Mockito.when(confirmation.confirmDatabaseFile(container, "file:/project/data")).thenReturn(true, false);
        dataSource.validateConnectionParameters(monitor, url, new Properties());
        JDBCExecutionContext context = addConnectedContext();
        dataSource.validateConnectionParameters(monitor, url, new Properties());

        Mockito.when(context.isConnected()).thenReturn(false);
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, url, new Properties()));
        Mockito.verify(confirmation, Mockito.times(2)).confirmDatabaseFile(container, "file:/project/data");
    }

    @NotNull
    private JDBCExecutionContext addConnectedContext() {
        JDBCRemoteInstance instance = Mockito.mock(JDBCRemoteInstance.class);
        JDBCExecutionContext context = Mockito.mock(JDBCExecutionContext.class);
        Mockito.doReturn(true).when(dataSource).hasDefaultInstance();
        Mockito.doReturn(instance).when(dataSource).getDefaultInstance();
        Mockito.when(instance.getAllContexts()).thenReturn(new JDBCExecutionContext[] {context});
        Mockito.when(context.isConnected()).thenReturn(true);
        return context;
    }

    @Test
    public void multiuserEmbeddedDriverUsesServerPermissionsWithoutPrompting() throws DBCException {
        useServerDriver(true);
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:./data", new Properties());
        Mockito.verifyNoInteractions(services, confirmation);
    }

    @Test
    public void enablingServerDriverDoesNotAuthorizeFileAccess() {
        useServerDriver(false);
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:./data", new Properties()));
        Mockito.verifyNoInteractions(services, confirmation);
    }

    @Test
    public void enablingEmbeddedDriverDoesNotAuthorizeInitializationSql() {
        useServerDriver(true);
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:./data;INIT=CALL 1", new Properties()));
        configuration.getBootstrap().getInitQueries().add("CALL 2");
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:./data", new Properties()));
        Mockito.verifyNoInteractions(services, confirmation);
    }

    private void useServerDriver(boolean embedded) {
        Mockito.when(driver.isEmbedded()).thenReturn(embedded);
        Mockito.when(platform.getApplication().isMultiuser()).thenReturn(true);
    }

    @Test
    public void approvesOnlyTheCurrentDatabaseAndStillChecksInit() throws DBCException {
        Mockito.when(confirmation.confirmDatabaseFile(container, "~/data")).thenReturn(true);
        String url = "jdbc:h2:~/data";
        dataSource.validateConnectionParameters(monitor, url, new Properties());
        addConnectedContext();
        dataSource.validateConnectionParameters(monitor, url, new Properties());
        Mockito.verify(confirmation).confirmDatabaseFile(container, "~/data");

        Properties properties = new Properties();
        properties.setProperty("INIT", "CALL 1");
        Assertions.assertThrows(DBCException.class, () -> dataSource.validateConnectionParameters(monitor, url, properties));
        Mockito.verify(confirmation).confirmInitScript(container, url, "CALL 1");

        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:/project/other", new Properties()));
        Mockito.verify(confirmation).confirmDatabaseFile(container, "/project/other");
    }

    @Test
    public void skipsFileConfirmationForRemoteDatabases() throws DBCException {
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:tcp://localhost/test", new Properties());
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:ssl://localhost/test", new Properties());
        Mockito.verifyNoInteractions(services, confirmation);
    }

    @Test
    public void rejectsInitWhenServiceIsUnavailable() {
        Mockito.when(services.getService(UIServiceConnectionInit.class)).thenReturn(null);

        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test;INIT=CALL 1", new Properties()));
    }

    @Test
    public void rejectsInitWhenUserDeclines() {
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test;INIT=CALL 1", new Properties()));

        Mockito.verify(confirmation).confirmInitScript(container, "jdbc:h2:mem:test;INIT=CALL 1", "CALL 1");
    }

    @Test
    public void requiresRemoteURLForServerDriverInMultiuserMode() throws DBCException {
        Mockito.when(platform.getApplication().isMultiuser()).thenReturn(true);
        for (String url : new String[] {null, "", "jdbc:h2:mem:test", "jdbc:h2:file:./test", "jdbc:h2:~/test"}) {
            Assertions.assertThrows(DBCException.class, () ->
                dataSource.validateConnectionParameters(monitor, url, new Properties()), url);
        }
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:tcp://db/test", new Properties());
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:ssl://db/test", new Properties());
        Mockito.verifyNoInteractions(services, confirmation);
    }

    @Test
    public void allowsLocalURLForEmbeddedDriverButStillChecksInitInMultiuserMode() throws DBCException {
        Mockito.when(platform.getApplication().isMultiuser()).thenReturn(true);
        Mockito.when(driver.isEmbedded()).thenReturn(true);

        dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test", new Properties());
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:file:./test", new Properties());
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test;INIT=CALL 1", new Properties()));
        Mockito.verifyNoInteractions(services, confirmation);
    }

    @Test
    public void rejectsInitInMultiuserApplicationEvenWithApprovingService() {
        Mockito.when(platform.getApplication().isMultiuser()).thenReturn(true);
        Mockito.when(confirmation.confirmInitScript(Mockito.any(), Mockito.anyString(), Mockito.anyString())).thenReturn(true);

        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:tcp://db/test;INIT=CALL 1", new Properties()));

        Mockito.verifyNoInteractions(services, confirmation);
    }

    @Test
    public void acceptsInitFromHeadlessServiceAndAsksAgainWhenScriptChanges() throws DBCException {
        Mockito.when(platform.getApplication().isHeadlessMode()).thenReturn(true);
        Mockito.when(confirmation.confirmInitScript(Mockito.any(), Mockito.anyString(), Mockito.anyString())).thenReturn(true);
        Properties properties = new Properties();
        properties.setProperty("INIT", "CALL 1");

        dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test", properties);
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test", properties);
        properties.setProperty("INIT", "CALL 2");
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test", properties);

        Mockito.verify(confirmation).confirmInitScript(container, "jdbc:h2:mem:test", "CALL 1");
        Mockito.verify(confirmation).confirmInitScript(container, "jdbc:h2:mem:test", "CALL 2");
        Mockito.verifyNoMoreInteractions(confirmation);
    }

    @Test
    public void rejectsBootstrapFileWriteWithoutInit() {
        String script = "CALL FILE_WRITE(STRINGTOUTF8('marker'), '${project.path}/marker.txt')";
        configuration.getBootstrap().getInitQueries().add(script);
        Mockito.when(container.getVariablesResolver(true)).thenReturn(name -> "/tmp/h2-bootstrap-test");

        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test", new Properties()));

        Mockito.verify(confirmation).confirmInitScripts(container, "jdbc:h2:mem:test",
            List.of("CALL FILE_WRITE(STRINGTOUTF8('marker'), '/tmp/h2-bootstrap-test/marker.txt')"));
    }

    @Test
    public void rejectsBootstrapWithoutServiceAndInMultiuserMode() {
        configuration.getBootstrap().getInitQueries().add("CALL 1");
        Mockito.when(services.getService(UIServiceConnectionInit.class)).thenReturn(null);
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test", new Properties()));

        Mockito.when(services.getService(UIServiceConnectionInit.class)).thenReturn(confirmation);
        Mockito.when(confirmation.confirmInitScript(Mockito.any(), Mockito.anyString(), Mockito.anyString())).thenReturn(true);
        Mockito.when(platform.getApplication().isMultiuser()).thenReturn(true);
        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:ssl://db/test", new Properties()));
        Mockito.verifyNoInteractions(confirmation);
    }

    @Test
    public void confirmsAllBootstrapQueriesAndRechecksChangedVariables() throws DBCException {
        AtomicReference<String> value = new AtomicReference<>("1");
        configuration.getBootstrap().getInitQueries().add("CALL ${value}");
        configuration.getBootstrap().getInitQueries().add("CALL 2");
        Mockito.when(container.getVariablesResolver(true)).thenReturn(name -> value.get());
        Mockito.when(confirmation.confirmInitScripts(Mockito.any(), Mockito.anyString(), Mockito.anyList())).thenReturn(true);

        dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test", new Properties());
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test", new Properties());
        value.set("3");
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test", new Properties());
        configuration.getBootstrap().getInitQueries().add("CALL 4");
        dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test", new Properties());

        Mockito.verify(confirmation).confirmInitScripts(container, "jdbc:h2:mem:test", List.of("CALL 1", "CALL 2"));
        Mockito.verify(confirmation).confirmInitScripts(container, "jdbc:h2:mem:test", List.of("CALL 3", "CALL 2"));
        Mockito.verify(confirmation).confirmInitScripts(container, "jdbc:h2:mem:test", List.of("CALL 3", "CALL 2", "CALL 4"));
        Mockito.verifyNoMoreInteractions(confirmation);
    }

    @Test
    public void checksInitAndBootstrapBeforeAcceptingConnection() {
        configuration.getBootstrap().getInitQueries().add("CALL 2");
        Mockito.when(confirmation.confirmInitScript(container, "jdbc:h2:mem:test;INIT=CALL 1", "CALL 1")).thenReturn(true);

        Assertions.assertThrows(DBCException.class, () ->
            dataSource.validateConnectionParameters(monitor, "jdbc:h2:mem:test;INIT=CALL 1", new Properties()));

        Mockito.verify(confirmation).confirmInitScript(container, "jdbc:h2:mem:test;INIT=CALL 1", "CALL 1");
        Mockito.verify(confirmation).confirmInitScripts(container, "jdbc:h2:mem:test;INIT=CALL 1", List.of("CALL 2"));
    }

    public abstract static class TestDataSource extends H2DataSource {
        public TestDataSource(@NotNull DBRProgressMonitor monitor, @NotNull DBPDataSourceContainer container) throws DBException {
            super(monitor, container);
        }

        @Override
        public void validateConnectionParameters(
            @NotNull DBRProgressMonitor monitor,
            @Nullable String url,
            @NotNull Properties connectProps
        ) throws DBCException {
            super.validateConnectionParameters(monitor, url, connectProps);
        }
    }
}
