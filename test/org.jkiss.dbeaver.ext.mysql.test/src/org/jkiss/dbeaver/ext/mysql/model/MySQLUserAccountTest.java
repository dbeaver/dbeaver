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
package org.jkiss.dbeaver.ext.mysql.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourceInfo;
import org.jkiss.dbeaver.model.DBPDataSourcePermission;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.struct.DBSObjectState;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.sql.ResultSet;

public class MySQLUserAccountTest extends DBeaverUnitTest {

    @NotNull
    private static MySQLUser user(@NotNull String userName, @NotNull String host) {
        MySQLUser user = new MySQLUser(null, null);
        user.setUserName(userName);
        user.setHost(host);
        return user;
    }

    @Test
    public void lockFlagOfMySQLAndMariaDB() {
        // MySQL: mysql.user.account_locked; MariaDB: JSON_VALUE(global_priv.Priv, '$.account_locked')
        Assertions.assertTrue(MySQLUser.isLockedFlag("Y"));
        Assertions.assertTrue(MySQLUser.isLockedFlag("true"));
        Assertions.assertTrue(MySQLUser.isLockedFlag("1"));
        Assertions.assertFalse(MySQLUser.isLockedFlag("N"));
        Assertions.assertFalse(MySQLUser.isLockedFlag("false"));
        Assertions.assertFalse(MySQLUser.isLockedFlag("0"));
        Assertions.assertFalse(MySQLUser.isLockedFlag(""));
        Assertions.assertFalse(MySQLUser.isLockedFlag(null));
    }

    @Test
    public void lockedUserHasLockOverlay() {
        MySQLUser user = user("app", "%");
        Assertions.assertEquals(DBSObjectState.NORMAL, user.getObjectState());
        user.setLocked(true);
        Assertions.assertEquals(DBIcon.OVER_LOCK, user.getObjectState().getOverlayImage());
    }

    @Test
    public void onlyEditableAccountsOnSupportedServersCanChangeLockState() {
        MySQLDataSource dataSource = Mockito.mock(MySQLDataSource.class);
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        DBPDataSourceInfo info = Mockito.mock(DBPDataSourceInfo.class);
        Mockito.when(dataSource.getContainer()).thenReturn(container);
        Mockito.when(dataSource.getInfo()).thenReturn(info);
        MySQLUser user = new MySQLUser(dataSource, Mockito.mock(ResultSet.class));

        Mockito.when(dataSource.supportsAccountLock()).thenReturn(true);
        Assertions.assertFalse(user.canChangeLockState(true));
        Mockito.when(container.hasModifyPermission(DBPDataSourcePermission.PERMISSION_EDIT_METADATA)).thenReturn(true);
        Assertions.assertTrue(user.canChangeLockState(true));
        Assertions.assertFalse(user.canChangeLockState(false));
        user.setLocked(true);
        Assertions.assertFalse(user.canChangeLockState(true));
        Assertions.assertTrue(user.canChangeLockState(false));
        Assertions.assertFalse(new MySQLUser(dataSource, null).canChangeLockState(true));

        Mockito.when(info.isReadOnlyMetaData()).thenReturn(true);
        Assertions.assertFalse(user.canChangeLockState(false));
        Mockito.when(info.isReadOnlyMetaData()).thenReturn(false);
        Mockito.when(dataSource.supportsAccountLock()).thenReturn(false);
        Assertions.assertFalse(user.canChangeLockState(false));
    }

    @Test
    public void successfulLockChangeSurvivesUnavailableMetadata() throws DBCException {
        MySQLUser user = Mockito.spy(user("app", "%"));
        Mockito.doThrow(new DBCException("Access denied")).when(user).refreshObjectState(monitor);

        user.refreshLockState(monitor, true);
        Assertions.assertTrue(user.isLocked());
        user.refreshLockState(monitor, false);
        Assertions.assertFalse(user.isLocked());
    }

    @Test
    public void accountLockStatement() {
        Assertions.assertEquals("ALTER USER `app`@`%` ACCOUNT LOCK", user("app", "%").getAccountLockStatement(true));
        Assertions.assertEquals("ALTER USER `app`@`localhost` ACCOUNT UNLOCK", user("app", "localhost").getAccountLockStatement(false));
        Assertions.assertEquals("ALTER USER `o'brien`@`a``b` ACCOUNT LOCK", user("o'brien", "a`b").getAccountLockStatement(true));
    }
}
