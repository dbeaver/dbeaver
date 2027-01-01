/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2027 DBeaver Corp and others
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
package org.jkiss.dbeaver.model.net.ssh;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.DBCInvalidatePhase;
import org.jkiss.dbeaver.model.net.DBWHandlerConfiguration;
import org.jkiss.dbeaver.model.net.DBWHandlerDescriptor;
import org.jkiss.dbeaver.model.net.ssh.config.SSHAuthConfiguration;
import org.jkiss.dbeaver.model.net.ssh.config.SSHHostConfiguration;
import org.jkiss.dbeaver.model.net.ssh.config.SSHPortForwardConfiguration;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class SSHSessionRecoveryTest extends DBeaverUnitTest {
    private static final SSHHostConfiguration HOST = new SSHHostConfiguration(
        "user", "ssh.example.test", 22, new SSHAuthConfiguration.Password(null, false)
    );
    private static final SSHPortForwardConfiguration FORWARD = new SSHPortForwardConfiguration(
        "127.0.0.1", 12345, "db.example.test", 1521
    );

    private final DBWHandlerConfiguration configuration = new DBWHandlerConfiguration(
        mock(DBWHandlerDescriptor.class), mock(DBPDataSourceContainer.class)
    );
    private final SSHJSession transport = mock(SSHJSession.class);
    private final SSHJSessionController controller = new SSHJSessionController() {
        @NotNull
        @Override
        protected SSHJSession createSession() {
            return transport;
        }
    };

    @Test
    public void firstInvalidationAfterNetworkRecoveryRestoresOriginalForward() throws DBException {
        when(transport.setupPortForward(FORWARD)).thenReturn(FORWARD);
        doNothing().doThrow(new DBException("VPN disconnected")).doNothing()
            .when(transport).connect(monitor, HOST, configuration);
        SSHSession session = controller.acquireSession(monitor, configuration, HOST, null, FORWARD);
        controller.invalidate(monitor, session, DBCInvalidatePhase.BEFORE_INVALIDATE, configuration, 0);
        assertThrows(DBException.class, () ->
            controller.invalidate(monitor, session, DBCInvalidatePhase.INVALIDATE, configuration, 0));
        // SSHTunnelImpl closes the failed tunnel before the next invalidation.
        controller.release(monitor, session, configuration, 0);

        for (DBCInvalidatePhase phase : DBCInvalidatePhase.values()) {
            controller.invalidate(monitor, session, phase, configuration, 0);
        }

        verify(transport, times(3)).connect(monitor, HOST, configuration);
        verify(transport, times(2)).setupPortForward(FORWARD);
        verify(transport).removePortForward(FORWARD);
        controller.release(monitor, session, configuration, 0);
        verify(transport, times(2)).disconnect(monitor, configuration, 0);
    }

    @Test
    public void repeatedReleaseCannotConsumeAnotherAcquisition() throws DBException {
        when(transport.setupPortForward(FORWARD)).thenReturn(FORWARD);
        SSHSession first = controller.acquireSession(monitor, configuration, HOST, null, FORWARD);
        SSHSession second = controller.acquireSession(monitor, configuration, HOST, null, FORWARD);

        controller.release(monitor, first, configuration, 0);
        controller.release(monitor, first, configuration, 0);

        verify(transport, never()).removePortForward(FORWARD);
        verify(transport, never()).disconnect(monitor, configuration, 0);
        controller.release(monitor, second, configuration, 0);
        verify(transport).removePortForward(FORWARD);
        verify(transport).disconnect(monitor, configuration, 0);
    }
}
