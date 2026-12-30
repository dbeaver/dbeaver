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
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.dbeaver.ext.mysql.internal.MySQLModelMessages;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourceInfo;
import org.jkiss.dbeaver.model.DBPDataSourcePermission;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCRemoteInstance;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.struct.DBSObjectState;
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.mockito.Mockito;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;

/** Account loading, locking, quoting and grant visibility for MySQL and MariaDB. */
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
        Mockito.when(container.isForceUseSingleConnection()).thenReturn(true);
        Assertions.assertFalse(user.canChangeLockState(false));
        Mockito.when(container.isForceUseSingleConnection()).thenReturn(false);
        Mockito.when(dataSource.supportsAccountLock()).thenReturn(false);
        Assertions.assertFalse(user.canChangeLockState(false));
    }

    @Test
    public void refreshKeepsLastKnownLockStateWhenMetadataIsUnavailable() throws DBException {
        MySQLUser user = Mockito.spy(user("app", "%"));
        Mockito.doThrow(new DBCException("Access denied")).when(user).refreshObjectState(monitor);

        user.setLocked(true);
        user.refreshObject(monitor);
        Assertions.assertTrue(user.isLocked());
        user.setLocked(false);
        user.refreshObject(monitor);
        Assertions.assertFalse(user.isLocked());
    }

    @Test
    public void lockChangeReadsBackOnTheDdlSession() throws SQLException {
        MySQLDataSource source = mockDataSource();
        MySQLUser user = new MySQLUser(source, Mockito.mock(ResultSet.class));
        user.setUserName("app");
        user.setHost("%");
        JDBCSession ddl = Mockito.mock(JDBCSession.class);
        JDBCPreparedStatement query = Mockito.mock(JDBCPreparedStatement.class);
        JDBCResultSet result = Mockito.mock(JDBCResultSet.class);
        Mockito.when(ddl.prepareStatement(MySQLConstants.QUERY_MYSQL_ACCOUNT_LOCKED)).thenReturn(query);
        Mockito.when(query.executeQuery()).thenReturn(result);
        Mockito.when(result.next()).thenReturn(true);
        Mockito.when(result.getString(1)).thenReturn("Y");

        user.refreshLockState(ddl, false);

        Assertions.assertTrue(user.isLocked());
        Mockito.verify(query).setString(1, "app");
        Mockito.verify(query).setString(2, "%");
        Mockito.verify(query).close();
        Mockito.verify(result).close();
        Mockito.verify(ddl, Mockito.never()).close();
    }

    @Test
    public void lockChangeKeepsSuccessfulResultWhenReadBackIsDenied() throws SQLException {
        MySQLDataSource source = mockDataSource();
        Mockito.when(source.isMariaDB()).thenReturn(true);
        MySQLUser user = new MySQLUser(source, Mockito.mock(ResultSet.class));
        JDBCSession ddl = Mockito.mock(JDBCSession.class);
        Mockito.when(ddl.prepareStatement(MySQLConstants.QUERY_MARIADB_ACCOUNT_LOCKED))
            .thenThrow(new SQLException("SELECT denied", "42000", MySQLConstants.ER_TABLEACCESS_DENIED_ERROR));

        user.refreshLockState(ddl, true);
        Assertions.assertTrue(user.isLocked());
        user.refreshLockState(ddl, false);
        Assertions.assertFalse(user.isLocked());
        Mockito.verify(ddl, Mockito.never()).close();
    }

    @Test
    public void lockChangeKeepsSuccessfulResultWhenAccountIsMissing() throws SQLException {
        MySQLUser user = new MySQLUser(mockDataSource(), Mockito.mock(ResultSet.class));
        JDBCSession ddl = Mockito.mock(JDBCSession.class);
        JDBCPreparedStatement query = Mockito.mock(JDBCPreparedStatement.class);
        Mockito.when(ddl.prepareStatement(MySQLConstants.QUERY_MYSQL_ACCOUNT_LOCKED)).thenReturn(query);
        Mockito.when(query.executeQuery()).thenReturn(Mockito.mock(JDBCResultSet.class));

        user.refreshLockState(ddl, true);
        Assertions.assertTrue(user.isLocked());
        user.refreshLockState(ddl, false);
        Assertions.assertFalse(user.isLocked());
        Mockito.verify(ddl, Mockito.never()).close();
    }

    @Test
    public void accountLockStatement() {
        Assertions.assertEquals("ALTER USER `app`@`%` ACCOUNT LOCK", user("app", "%").getAccountLockStatement(true));
        Assertions.assertEquals("ALTER USER `app`@`localhost` ACCOUNT UNLOCK", user("app", "localhost").getAccountLockStatement(false));
        Assertions.assertEquals("ALTER USER `o'brien`@`a``b` ACCOUNT LOCK", user("o'brien", "a`b").getAccountLockStatement(true));
        Assertions.assertEquals("ALTER USER `a\\b`@`c``d` ACCOUNT UNLOCK", user("a\\b", "c`d").getAccountLockStatement(false));
    }

    @Test
    public void plainAccountIsQuoted() {
        Assertions.assertEquals("`app`@`%`", user("app", "%").getFullName());
    }

    @Test
    public void singleQuoteNeedsNoEscaping() {
        Assertions.assertEquals("`o'brien`@`ho'st`", user("o'brien", "ho'st").getFullName());
    }

    @Test
    public void backtickIsDoubledInBothParts() {
        Assertions.assertEquals("`a``b`@`c``d`", user("a`b", "c`d").getFullName());
    }

    @Test
    public void backslashIsKeptLiterally() {
        // No backslash escaping inside back-ticks, so the result doesn't depend on NO_BACKSLASH_ESCAPES
        Assertions.assertEquals("`a\\b`@`%`", user("a\\b", "%").getFullName());
        Assertions.assertEquals("`x\\`@`%`", user("x\\", "%").getFullName());
    }

    @Test
    public void anonymousAccountIsQuoted() {
        Assertions.assertEquals("``@`localhost`", user("", "localhost").getFullName());
    }

    @Test
    public void granteeOfPlainAccount() {
        Assertions.assertEquals("app@%", MySQLDataSource.granteeToKey("'app'@'%'"));
        Assertions.assertEquals("@localhost", MySQLDataSource.granteeToKey("''@'localhost'"));
        Assertions.assertNull(MySQLDataSource.granteeToKey("app"));
    }

    @Test
    public void granteeEscapesAreDecoded() {
        // INFORMATION_SCHEMA quotes GRANTEE parts as string literals: the key must be the raw user@host
        Assertions.assertEquals("o'brien@%", MySQLDataSource.granteeToKey("'o\\'brien'@'%'"));
        Assertions.assertEquals("o'brien@%", MySQLDataSource.granteeToKey("'o''brien'@'%'"));
        Assertions.assertEquals("a\\b@%", MySQLDataSource.granteeToKey("'a\\\\b'@'%'"));
        Assertions.assertEquals("app@10.0.%", MySQLDataSource.granteeToKey("'app'@'10.0.%'"));
    }

    @NotNull
    private static MySQLDataSource mockDataSource() {
        // In OSGi a generated subclass in a different class loader cannot override package-private grant readers.
        return Mockito.mock(MySQLDataSource.class, Mockito.withSettings().mockMaker(MockMakers.INLINE));
    }

    @Test
    public void mariaDBLoadsUsersAndLockStatesInOneQuery() throws Exception {
        JDBCSession session = mariaDBSession(true, false);
        Mockito.when(session.getAutoCommit()).thenReturn(true);
        JDBCResultSet rows = mockUsers(session, MySQLConstants.QUERY_MARIADB_USERS);
        Mockito.when(rows.next()).thenReturn(true, true, false);
        Mockito.when(rows.getString("host")).thenReturn("localhost", "%");
        Mockito.when(rows.getString(MySQLConstants.COL_ACCOUNT_LOCKED)).thenReturn("1", null);
        Mockito.when(rows.getInt("max_questions")).thenReturn(37);

        List<MySQLUser> users = loadUsers(session, true, true);

        Assertions.assertEquals(2, users.size());
        Assertions.assertEquals("app@localhost", users.getFirst().getName());
        Assertions.assertTrue(users.getFirst().isLocked());
        Assertions.assertEquals(37, users.getFirst().getMaxQuestions());
        Assertions.assertEquals("app@%", users.getLast().getName());
        Assertions.assertFalse(users.getLast().isLocked());
        Mockito.verify(session).prepareStatement(Mockito.anyString());
    }

    @Test
    public void mariaDBRolesAreExcludedFromLockAndUnlockTargets() throws Exception {
        JDBCSession session = mariaDBSession(false, false);
        MySQLDataSource source = (MySQLDataSource) session.getDataSource();
        Mockito.when(source.getInfo()).thenReturn(Mockito.mock(DBPDataSourceInfo.class));
        Mockito.when(source.getContainer().hasModifyPermission(DBPDataSourcePermission.PERMISSION_EDIT_METADATA)).thenReturn(true);
        JDBCResultSet rows = mockUsers(session, MySQLConstants.QUERY_MARIADB_USERS);
        Mockito.when(rows.next()).thenReturn(true, true, false);
        Mockito.when(rows.getString("user")).thenReturn("analyst", "app");
        Mockito.when(rows.getString("host")).thenReturn("", "%");
        Mockito.when(rows.getString("is_role")).thenReturn("Y", "N");

        List<MySQLUser> users = loadUsers(session, true, true);

        Assertions.assertEquals(2, users.size());
        MySQLUser role = users.getFirst();
        Assertions.assertFalse(role.canChangeLockState(true));
        role.setLocked(true);
        Assertions.assertFalse(role.canChangeLockState(false));
        role.refreshObjectState(monitor);
        Assertions.assertTrue(users.getLast().canChangeLockState(true));
        Mockito.verify(session).prepareStatement(Mockito.anyString());
    }

    @Test
    public void mariaDBFallsBackToUserViewWhenGlobalPrivIsDenied() throws Exception {
        JDBCSession session = mariaDBSession(false, false);
        JDBCPreparedStatement joined = Mockito.mock(JDBCPreparedStatement.class);
        Mockito.when(session.prepareStatement(MySQLConstants.QUERY_MARIADB_USERS)).thenReturn(joined);
        Mockito.when(joined.executeQuery()).thenThrow(
            new SQLException("SELECT denied", "42000", MySQLConstants.ER_TABLEACCESS_DENIED_ERROR));
        JDBCResultSet rows = mockUsers(session, MySQLConstants.QUERY_MARIADB_USERS_WITHOUT_LOCK_STATE);

        List<MySQLUser> users = loadUsers(session, true, true);

        Mockito.verify(rows).getString("is_role");
        Assertions.assertEquals(1, users.size());
        Assertions.assertEquals("app@localhost", users.getFirst().getName());
        Assertions.assertFalse(users.getFirst().isLocked());
        Mockito.verify(joined).close();
        Mockito.verify(session, Mockito.times(2)).prepareStatement(Mockito.anyString());
    }

    @Test
    public void mariaDBDoesNotRetryUnrelatedErrors() throws SQLException {
        JDBCSession session = mariaDBSession(false, false);
        SQLException failure = new SQLException("Syntax error", "42000", 1064);
        Mockito.when(session.prepareStatement(MySQLConstants.QUERY_MARIADB_USERS)).thenThrow(failure);

        DBException error = Assertions.assertThrows(DBException.class, () -> loadUsers(session, true, true));

        Assertions.assertSame(failure, error.getCause());
        Mockito.verify(session).prepareStatement(Mockito.anyString());
    }

    @NotNull
    private JDBCSession mariaDBSession(boolean rollbackOnError, boolean singleConnection) {
        JDBCSession session = Mockito.mock(JDBCSession.class);
        MySQLDataSource source = mockDataSource();
        DBPDataSourceContainer container = Mockito.mock(DBPDataSourceContainer.class);
        DBPPreferenceStore preferences = Mockito.mock(DBPPreferenceStore.class);
        Mockito.when(session.getDataSource()).thenReturn(source);
        Mockito.when(session.getProgressMonitor()).thenReturn(monitor);
        Mockito.when(session.getTaskTitle()).thenReturn(MySQLModelMessages.task_load_users);
        Mockito.when(source.getContainer()).thenReturn(container);
        Mockito.when(container.getPreferenceStore()).thenReturn(preferences);
        Mockito.when(container.isForceUseSingleConnection()).thenReturn(singleConnection);
        Mockito.when(preferences.getBoolean(ModelPreferences.QUERY_ROLLBACK_ON_ERROR)).thenReturn(rollbackOnError);
        return session;
    }

    @NotNull
    private JDBCSession isolatedSession(@NotNull JDBCSession main, @NotNull DBCExecutionContext context) throws DBException {
        JDBCRemoteInstance instance = Mockito.mock(JDBCRemoteInstance.class);
        JDBCSession isolated = Mockito.mock(JDBCSession.class);
        Mockito.when(main.getDataSource().getDefaultInstance()).thenReturn(instance);
        String task = main.getTaskTitle();
        Mockito.when(instance.openIsolatedContext(monitor, task, null)).thenReturn(context);
        Mockito.when(context.openSession(monitor, DBCExecutionPurpose.META, task)).thenReturn(isolated);
        return isolated;
    }

    @Test
    public void mariaDBIsolatesDeniedJoinFromManualTransaction() throws Exception {
        JDBCSession main = mariaDBSession(true, false);
        DBCExecutionContext context = Mockito.mock(DBCExecutionContext.class);
        JDBCSession isolated = isolatedSession(main, context);
        JDBCPreparedStatement joined = Mockito.mock(JDBCPreparedStatement.class);
        Mockito.when(isolated.prepareStatement(MySQLConstants.QUERY_MARIADB_USERS)).thenReturn(joined);
        Mockito.when(joined.executeQuery()).thenThrow(
            new SQLException("SELECT denied", "42000", MySQLConstants.ER_TABLEACCESS_DENIED_ERROR));
        mockUsers(isolated, MySQLConstants.QUERY_MARIADB_USERS_WITHOUT_LOCK_STATE);

        Assertions.assertEquals("app@localhost", loadUsers(main, true, true).getFirst().getName());

        Mockito.verify(main, Mockito.never()).prepareStatement(Mockito.anyString());
        Mockito.verify(joined).close();
        Mockito.verify(isolated).close();
        Mockito.verify(context).close();
    }

    @Test
    public void mariaDBClosesIsolatedContextIfBothTablesAreDenied() throws Exception {
        JDBCSession main = mariaDBSession(true, false);
        DBCExecutionContext context = Mockito.mock(DBCExecutionContext.class);
        JDBCSession isolated = isolatedSession(main, context);
        SQLException denied = new SQLException("SELECT denied", "42000", MySQLConstants.ER_TABLEACCESS_DENIED_ERROR);
        Mockito.when(isolated.prepareStatement(Mockito.anyString())).thenThrow(denied);

        DBException error = Assertions.assertThrows(DBException.class, () -> loadUsers(main, true, true));

        Assertions.assertSame(denied, error.getCause());
        Mockito.verify(isolated).prepareStatement(MySQLConstants.QUERY_MARIADB_USERS_WITHOUT_LOCK_STATE);
        Mockito.verify(main, Mockito.never()).prepareStatement(Mockito.anyString());
        Mockito.verify(isolated).close();
        Mockito.verify(context).close();
    }

    @Test
    public void mariaDBSkipsUnsafeProbeWhenOnlyOneConnectionIsAllowed() throws Exception {
        JDBCSession main = mariaDBSession(true, true);
        mockUsers(main, MySQLConstants.QUERY_MARIADB_USERS_WITHOUT_LOCK_STATE);

        Assertions.assertEquals("app@localhost", loadUsers(main, true, true).getFirst().getName());
        Mockito.verify(main).prepareStatement(Mockito.anyString());
        Mockito.verify(main.getDataSource(), Mockito.never()).getDefaultInstance();
    }

    @Test
    public void mariaDBRefreshReadsLockStateOutsideManualTransaction() throws Exception {
        JDBCSession main = mariaDBSession(true, false);
        Mockito.when(main.getTaskTitle()).thenReturn(MySQLModelMessages.task_read_account_lock_state);
        MySQLDataSource source = (MySQLDataSource) main.getDataSource();
        Mockito.when(source.isMariaDB()).thenReturn(true);
        Mockito.when(source.supportsAccountLock()).thenReturn(true);
        MySQLUser user = new MySQLUser(source, Mockito.mock(ResultSet.class));
        DBCExecutionContext context = Mockito.mock(DBCExecutionContext.class);
        JDBCSession isolated = isolatedSession(main, context);
        mockQuery(isolated, MySQLConstants.QUERY_MARIADB_ACCOUNT_LOCKED, "1");

        try (var scope = Mockito.mockStatic(DBUtils.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            scope.when(() -> DBUtils.openMetaSession(monitor, user, MySQLModelMessages.task_read_account_lock_state)).thenReturn(main);
            user.refreshObjectState(monitor);
        }

        Assertions.assertTrue(user.isLocked());
        Mockito.verify(main, Mockito.never()).prepareStatement(Mockito.anyString());
        Mockito.verify(isolated).close();
        Mockito.verify(context).close();
    }

    @Test
    public void mariaDBRefreshKeepsLockStateWhenIsolationIsUnavailable() throws Exception {
        JDBCSession main = mariaDBSession(true, true);
        MySQLDataSource source = (MySQLDataSource) main.getDataSource();
        Mockito.when(source.isMariaDB()).thenReturn(true);
        Mockito.when(source.supportsAccountLock()).thenReturn(true);
        MySQLUser user = new MySQLUser(source, Mockito.mock(ResultSet.class));
        user.setLocked(true);

        try (var scope = Mockito.mockStatic(DBUtils.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            scope.when(() -> DBUtils.openMetaSession(monitor, user, MySQLModelMessages.task_read_account_lock_state)).thenReturn(main);
            user.refreshObjectState(monitor);
        }

        Assertions.assertTrue(user.isLocked());
        Mockito.verify(main, Mockito.never()).prepareStatement(Mockito.anyString());
        Mockito.verify(source, Mockito.never()).getDefaultInstance();
    }

    @Test
    public void mysqlReadsLockFlagFromUserTable() throws Exception {
        JDBCSession session = Mockito.mock(JDBCSession.class);
        JDBCResultSet rows = mockUsers(session, "SELECT * FROM mysql.user ORDER BY user");
        Mockito.when(rows.getString(MySQLConstants.COL_ACCOUNT_LOCKED)).thenReturn("Y");

        Assertions.assertTrue(loadUsers(session, false, true).getFirst().isLocked());
        Mockito.verify(rows, Mockito.never()).getString("is_role");
        Mockito.verify(session).prepareStatement(Mockito.anyString());
    }

    @Test
    public void olderMariaDBDoesNotReadLockMetadata() throws Exception {
        JDBCSession session = Mockito.mock(JDBCSession.class);
        JDBCResultSet rows = mockUsers(session, "SELECT * FROM mysql.user ORDER BY user");

        Assertions.assertFalse(loadUsers(session, true, false).getFirst().isLocked());
        Mockito.verify(session).prepareStatement(Mockito.anyString());
        Mockito.verify(rows, Mockito.never()).getString(MySQLConstants.COL_ACCOUNT_LOCKED);
    }

    @NotNull
    private List<MySQLUser> loadUsers(@NotNull JDBCSession session, boolean mariaDB, boolean supportsLock) throws DBException {
        MySQLDataSource source = session.getDataSource() instanceof MySQLDataSource mysql ? mysql : mockDataSource();
        Mockito.when(source.isMariaDB()).thenReturn(mariaDB);
        Mockito.when(source.supportsAccountLock()).thenReturn(supportsLock);
        Mockito.when(source.getUsers(monitor)).thenCallRealMethod();
        try (var scope = Mockito.mockStatic(DBUtils.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            scope.when(() -> DBUtils.openMetaSession(Mockito.eq(monitor), Mockito.eq(source), Mockito.anyString()))
                .thenReturn(session);
            return source.getUsers(monitor);
        }
    }

    @NotNull
    private static JDBCResultSet mockUsers(@NotNull JDBCSession session, @NotNull String query) throws SQLException {
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        JDBCResultSet rows = Mockito.mock(JDBCResultSet.class);
        Mockito.when(session.prepareStatement(query)).thenReturn(statement);
        Mockito.when(statement.executeQuery()).thenReturn(rows);
        Mockito.when(rows.next()).thenReturn(true, false);
        Mockito.when(rows.getString("user")).thenReturn("app");
        Mockito.when(rows.getString("host")).thenReturn("localhost");
        return rows;
    }

    @Test
    public void restrictedAccountReadsOnlyItsOwnGrants() throws Exception {
        MySQLDataSource source = mockDataSource();
        MySQLCatalog catalog = Mockito.mock(MySQLCatalog.class);
        JDBCSession session = Mockito.mock(JDBCSession.class);
        mockQuery(session, "SELECT CURRENT_USER()", "service@app@10.%");
        mockQuery(session, "SHOW GRANTS", "GRANT SELECT ON `db`.`t` TO `service@app`@`10.%`");
        MySQLPrivilege select = new MySQLPrivilege(source, "Select", "Tables", "", MySQLPrivilege.Kind.OBJECTS);
        Mockito.when(source.getPrivilege(monitor, "SELECT")).thenReturn(select);
        Mockito.when(source.getObjectGrants(monitor, catalog)).thenCallRealMethod();
        SQLException denied = new SQLException("SELECT denied", "42000", MySQLConstants.ER_TABLEACCESS_DENIED_ERROR);
        Mockito.when(source.getUsers(monitor)).thenThrow(new DBException("Failed to load accounts", denied));
        Mockito.when(source.readCurrentUser(monitor)).thenAnswer(invocation -> MySQLUser.readCurrentUser(monitor, source, session));

        MySQLDataSource.ObjectGrants result = source.getObjectGrants(monitor, catalog);

        Assertions.assertTrue(result.currentUserOnly());
        MySQLUser current = result.accounts().getFirst();
        Assertions.assertEquals("service@app", current.getUserName());
        Assertions.assertEquals("10.%", current.getHost());
        Assertions.assertTrue(current.isPersisted());
        Assertions.assertEquals("t", result.grants().get(current).getFirst().getTable());
        Mockito.verify(source, Mockito.never()).getObjectGrantees(monitor, catalog);
        Mockito.verify(source, Mockito.never()).resetUsers();
        Mockito.verify(session).prepareStatement("SHOW GRANTS");
    }

    @Test
    public void unrelatedSqlErrorsAreNotTreatedAsMissingPrivileges() throws DBException {
        MySQLDataSource source = mockDataSource();
        MySQLCatalog catalog = Mockito.mock(MySQLCatalog.class);
        DBException failure = new DBException("Failed to load accounts", new SQLException("Syntax error", "42000", 1064));
        Mockito.when(source.getObjectGrants(monitor, catalog)).thenCallRealMethod();
        Mockito.when(source.getUsers(monitor)).thenThrow(failure);

        Assertions.assertSame(failure, Assertions.assertThrows(DBException.class, () -> source.getObjectGrants(monitor, catalog)));
        Mockito.verify(source, Mockito.never()).readCurrentUser(monitor);
    }

    @Test
    public void restrictedRoutineGrantsFallBackEvenWhenAccountsAreReadable() throws Exception {
        MySQLDataSource source = mockDataSource();
        MySQLCatalog catalog = Mockito.mock(MySQLCatalog.class);
        Mockito.when(catalog.getName()).thenReturn("tenant1");
        JDBCSession session = Mockito.mock(JDBCSession.class);
        String routines = "SELECT DISTINCT User, Host FROM mysql.procs_priv WHERE Db = ?";
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        Mockito.when(session.prepareStatement(routines)).thenReturn(statement);
        Mockito.when(statement.executeQuery()).thenThrow(
            new SQLException("SELECT denied", "42000", MySQLConstants.ER_TABLEACCESS_DENIED_ERROR));
        mockQuery(session, "SELECT CURRENT_USER()", "partial@localhost");
        mockQuery(session, "SHOW GRANTS", "GRANT EXECUTE ON PROCEDURE `tenant1`.`p` TO `partial`@`localhost`");
        MySQLPrivilege execute = new MySQLPrivilege(source, "Execute", "Procedures", "", MySQLPrivilege.Kind.MISC);
        Mockito.when(source.getPrivilege(monitor, "EXECUTE")).thenReturn(execute);
        Mockito.when(source.getUsers(monitor)).thenReturn(List.of(user("other", "%")));
        Mockito.when(source.getObjectGrants(monitor, catalog)).thenCallRealMethod();
        Mockito.when(source.getObjectGrantees(monitor, catalog)).thenCallRealMethod();
        Mockito.when(source.readCurrentUser(monitor)).thenCallRealMethod();
        try (var scope = Mockito.mockStatic(DBUtils.class, Mockito.withSettings().mockMaker(MockMakers.INLINE))) {
            scope.when(() -> DBUtils.openMetaSession(Mockito.eq(monitor), Mockito.eq(source), Mockito.anyString()))
                .thenReturn(session);
            MySQLDataSource.ObjectGrants result = source.getObjectGrants(monitor, catalog);
            Assertions.assertTrue(result.currentUserOnly());
            Assertions.assertEquals(1, result.accounts().size());
            MySQLUser current = result.accounts().getFirst();
            Assertions.assertEquals("partial@localhost", current.getName());
            MySQLGrant grant = result.grants().get(current).getFirst();
            Assertions.assertEquals(MySQLGrant.ObjectType.PROCEDURE, grant.getObjectType());
            Assertions.assertEquals("p", grant.getTable());
            Assertions.assertArrayEquals(new MySQLPrivilege[] {execute}, grant.getPrivileges());
            Mockito.verify(source, Mockito.never()).resetUsers();
        }
    }

    @Test
    public void onlyGranteesAreLoadedAndNewAccountsAreDiscovered() throws DBException {
        MySQLDataSource source = mockDataSource();
        MySQLCatalog catalog = Mockito.mock(MySQLCatalog.class);
        MySQLUser old = Mockito.mock(MySQLUser.class);
        MySQLUser added = Mockito.mock(MySQLUser.class);
        Mockito.when(old.getName()).thenReturn("app@localhost");
        Mockito.when(added.getName()).thenReturn("app@%");
        Mockito.when(source.getObjectGrants(monitor, catalog)).thenCallRealMethod();
        Mockito.when(source.getObjectGrantees(monitor, catalog)).thenReturn(Set.of("app@%"));
        Mockito.when(source.getUsers(monitor)).thenReturn(List.of(old)).thenReturn(List.of(old, added));

        MySQLDataSource.ObjectGrants result = source.getObjectGrants(monitor, catalog);

        Assertions.assertFalse(result.currentUserOnly());
        Assertions.assertEquals(List.of(old, added), result.accounts());
        Assertions.assertEquals(Set.of(added), result.grants().keySet());
        Mockito.verify(source).resetUsers();
        Mockito.verify(old, Mockito.never()).getGrants(monitor);
        Mockito.verify(added).clearGrantsCache();
        Mockito.verify(added).getGrants(monitor);
    }

    private static void mockQuery(@NotNull JDBCSession session, @NotNull String sql, @NotNull String row) throws SQLException {
        JDBCPreparedStatement statement = Mockito.mock(JDBCPreparedStatement.class);
        JDBCResultSet result = Mockito.mock(JDBCResultSet.class);
        Mockito.when(session.prepareStatement(sql)).thenReturn(statement);
        Mockito.when(statement.executeQuery()).thenReturn(result);
        Mockito.when(result.next()).thenReturn(true).thenReturn(false);
        Mockito.when(result.getString(1)).thenReturn(row);
    }
}
