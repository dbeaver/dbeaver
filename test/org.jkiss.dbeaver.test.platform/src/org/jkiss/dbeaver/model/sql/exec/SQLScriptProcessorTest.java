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
import org.jkiss.dbeaver.model.data.DBDDataReceiver;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.DBCSession;
import org.jkiss.dbeaver.model.exec.DBCTransactionManager;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLControlCommand;
import org.jkiss.dbeaver.model.sql.SQLControlResult;
import org.jkiss.dbeaver.model.sql.SQLScriptCommitType;
import org.jkiss.dbeaver.model.sql.SQLScriptContext;
import org.jkiss.dbeaver.model.sql.SQLScriptElement;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Iterator;

class SQLScriptProcessorTest extends DBeaverUnitTest {
    @Test
    void lateReadFailureLeavesExistingTransactionOpen() throws Exception {
        this.assertLateReadFailure(false);
    }

    @Test
    void lateReadFailureRollsBackBeforeRestoringAutoCommit() throws Exception {
        this.assertLateReadFailure(true);
    }

    private void assertLateReadFailure(boolean autoCommit) throws Exception {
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

        var error = Assertions.assertThrows(DBCException.class, () -> processor.runScript(monitor));
        Assertions.assertSame(readFailure, error.getCause());
        Mockito.verify(scriptContext).executeControlCommand(monitor, command);
        Mockito.verify(transactionManager, Mockito.never()).commit(session);
        if (autoCommit) {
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
