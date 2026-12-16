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
package org.jkiss.dbeaver.model.sql.exec;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.ModelPreferences.SeparateConnectionBehavior;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.data.DBDDataReceiver;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCTransactionManager;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLControlCommand;
import org.jkiss.dbeaver.model.sql.SQLControlResult;
import org.jkiss.dbeaver.model.sql.SQLScriptCommitType;
import org.jkiss.dbeaver.model.sql.SQLScriptContext;
import org.jkiss.dbeaver.model.sql.SQLScriptElement;
import org.jkiss.dbeaver.model.task.DBTTask;
import org.jkiss.dbeaver.tools.sql.SQLScriptExecuteSettings;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;

class SQLScriptProcessorTest extends DBeaverUnitTest {
    @Test
    void lateReadFailureLeavesExistingTransactionOpen() throws Exception {
        this.assertLateReadFailure(false);
    }

    @Test
    void lateReadFailureRollsBackBeforeRestoringAutoCommit() throws Exception {
        this.assertLateReadFailure(true);
    }

    @Test
    void isolatedTaskWithoutCaptureDisablesLoggingAndRollsBackOnReadFailure() throws Exception {
        this.assertLateReadFailure(false, true, false);
    }

    @Test
    void sharedTaskWithoutCaptureDisablesLoggingAndLeavesExistingTransactionOpen() throws Exception {
        this.assertLateReadFailure(false, false, false);
    }

    @Test
    void scriptTaskOptionsPreserveLegacyDefaultsAndRoundTripOverrides() throws Exception {
        var settings = new SQLScriptExecuteSettings();
        Assertions.assertEquals(SeparateConnectionBehavior.DEFAULT, settings.getSeparateConnection());
        Assertions.assertTrue(settings.isCaptureQueries());

        var properties = new LinkedHashMap<String, Object>();
        properties.put(SQLScriptExecuteSettings.PROP_SCRIPT_FILES, List.of("Scripts/test.sql"));
        var task = Mockito.mock(DBTTask.class);
        Mockito.when(task.getProperties()).thenReturn(properties);
        settings.loadConfiguration(task);
        Assertions.assertEquals(SeparateConnectionBehavior.NEVER, settings.getSeparateConnection());
        Assertions.assertTrue(settings.isCaptureQueries());

        settings.setSeparateConnection(SeparateConnectionBehavior.ALWAYS);
        settings.setCaptureQueries(false);
        settings.saveConfiguration(properties);
        var reloaded = new SQLScriptExecuteSettings();
        reloaded.loadConfiguration(task);
        Assertions.assertEquals(SeparateConnectionBehavior.ALWAYS, reloaded.getSeparateConnection());
        Assertions.assertFalse(reloaded.isCaptureQueries());
    }

    @Test
    void defaultResolvesSeparatelyForEachTaskTarget() {
        var first = Mockito.mock(DBPDataSourceContainer.class);
        var second = Mockito.mock(DBPDataSourceContainer.class);
        var firstPreferences = Mockito.mock(DBPPreferenceStore.class);
        var secondPreferences = Mockito.mock(DBPPreferenceStore.class);
        Mockito.when(first.getPreferenceStore()).thenReturn(firstPreferences);
        Mockito.when(second.getPreferenceStore()).thenReturn(secondPreferences);
        Mockito.when(firstPreferences.getString(ModelPreferences.EDITOR_SEPARATE_CONNECTION)).thenReturn("ALWAYS");
        Mockito.when(secondPreferences.getString(ModelPreferences.EDITOR_SEPARATE_CONNECTION)).thenReturn("NEVER");

        var settings = new SQLScriptExecuteSettings();
        Assertions.assertTrue(settings.usesSeparateConnection(first));
        Assertions.assertFalse(settings.usesSeparateConnection(second));
        settings.setSeparateConnection(SeparateConnectionBehavior.ALWAYS);
        Assertions.assertTrue(settings.usesSeparateConnection(second));
    }

    private void assertLateReadFailure(boolean autoCommit) throws Exception {
        this.assertLateReadFailure(autoCommit, false, true);
    }

    private void assertLateReadFailure(boolean autoCommit, boolean isolated, boolean captureQueries) throws Exception {
        var monitor = new VoidProgressMonitor();
        var executionContext = Mockito.mock(
            DBCExecutionContext.class, Mockito.withSettings().extraInterfaces(DBCTransactionManager.class)
        );
        var transactionManager = (DBCTransactionManager) executionContext;
        var session = Mockito.mock(DBCSession.class);
        var scriptContext = Mockito.mock(SQLScriptContext.class);
        var command = Mockito.mock(SQLControlCommand.class);
        Mockito.when(executionContext.isConnected()).thenReturn(true);
        Mockito.when(executionContext.openSession(monitor, DBCExecutionPurpose.USER_SCRIPT, "SQL Query")).thenReturn(session);
        Mockito.when(transactionManager.isAutoCommit()).thenReturn(autoCommit);
        Mockito.when(transactionManager.isSupportsTransactions()).thenReturn(true);
        Mockito.when(session.getProgressMonitor()).thenReturn(monitor);
        Mockito.when(scriptContext.executeControlCommand(monitor, command)).thenReturn(SQLControlResult.success());

        var readFailure = new UncheckedIOException(new IOException("Script read failed"));
        var queries = new Iterator<SQLScriptElement>() {
            private boolean first = true;

            @Override
            public boolean hasNext() {
                if (!this.first) {
                    throw readFailure;
                }
                return true;
            }

            @NotNull
            @Override
            public SQLScriptElement next() {
                this.first = false;
                return command;
            }
        };
        var processor = new SQLScriptProcessor(
            executionContext, queries, scriptContext, Mockito.mock(DBDDataReceiver.class), Log.getLog(SQLScriptProcessorTest.class)
        );
        processor.setCommitType(SQLScriptCommitType.AT_END);

        var error = Assertions.assertThrows(DBCException.class, () -> processor.runScript(monitor, isolated, captureQueries));
        Assertions.assertSame(readFailure, error.getCause());
        Mockito.verify(scriptContext).executeControlCommand(monitor, command);
        Mockito.verify(transactionManager, Mockito.never()).commit(session);
        if (captureQueries) {
            Mockito.verify(session, Mockito.never()).enableLogging(Mockito.anyBoolean());
        } else {
            var order = Mockito.inOrder(session, scriptContext);
            order.verify(session).enableLogging(false);
            order.verify(scriptContext).executeControlCommand(monitor, command);
        }
        if (isolated) {
            var order = Mockito.inOrder(scriptContext, transactionManager);
            order.verify(scriptContext).executeControlCommand(monitor, command);
            order.verify(transactionManager).rollback(session, null);
            Mockito.verify(transactionManager, Mockito.never()).setAutoCommit(Mockito.any(), Mockito.anyBoolean());
        } else if (autoCommit) {
            var order = Mockito.inOrder(transactionManager, scriptContext);
            order.verify(transactionManager).setAutoCommit(monitor, false);
            order.verify(scriptContext).executeControlCommand(monitor, command);
            order.verify(transactionManager).rollback(session, null);
            order.verify(transactionManager).setAutoCommit(monitor, true);
        } else {
            Mockito.verify(transactionManager, Mockito.never()).rollback(session, null);
            Mockito.verify(transactionManager, Mockito.never()).setAutoCommit(Mockito.any(), Mockito.anyBoolean());
        }
    }
}
