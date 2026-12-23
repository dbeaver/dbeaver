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
package org.jkiss.dbeaver.model.exec;

import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPErrorAssistant;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DBExecUtilsWriteDenialTest {
    @Test
    void classifiesWriteDenialBeforeConsultingDriver() {
        var source = mock(DBPDataSource.class);
        var denied = new DBCFileWriteDeniedException(new SQLException("protocol", "08006"));
        assertEquals(DBPErrorAssistant.ErrorType.PERMISSION_DENIED, DBExecUtils.discoverErrorType(null, denied));
        assertEquals(DBPErrorAssistant.ErrorType.PERMISSION_DENIED,
            DBExecUtils.discoverErrorType(source, new DBCException("wrapped", denied)));
        verifyNoInteractions(source);
    }

    @Test
    void writeDenialDoesNotProbeReconnectOrReplaySql() {
        var context = mock(DBCExecutionContext.class);
        var source = mock(DBPDataSource.class, Mockito.RETURNS_DEEP_STUBS);
        var monitor = mock(DBRProgressMonitor.class);
        var preferences = source.getContainer().getPreferenceStore();
        when(preferences.getBoolean(ModelPreferences.EXECUTE_RECOVER_ENABLED)).thenReturn(true);
        when(preferences.getInt(ModelPreferences.EXECUTE_RECOVER_RETRY_COUNT)).thenReturn(2);
        var failure = new DBCException("denied", new DBCFileWriteDeniedException(new SQLException("protocol", "08006")), context);
        clearInvocations(context);
        var calls = new AtomicInteger();
        assertSame(failure, assertThrows(DBCException.class, () ->
            DBExecUtils.tryExecuteRecover(monitor, source, progress -> {
                calls.incrementAndGet();
                throw failure;
            })));
        assertEquals(1, calls.get());
        verifyNoInteractions(context);
    }
}
