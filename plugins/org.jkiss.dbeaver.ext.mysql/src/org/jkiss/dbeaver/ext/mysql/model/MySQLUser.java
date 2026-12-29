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
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBDatabaseException;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.mysql.MySQLConstants;
import org.jkiss.dbeaver.ext.mysql.internal.MySQLModelMessages;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.access.DBARole;
import org.jkiss.dbeaver.model.access.DBAUser;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectState;
import org.jkiss.utils.CommonUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * MySQLUser
 */
public class MySQLUser implements DBAUser, DBARole, DBPRefreshableObject, DBPSaveableObject, DBPQualifiedObject, DBPStatefulObject
{
    private static final Log log = Log.getLog(MySQLUser.class);

    private static final DBSObjectState STATE_LOCKED = new DBSObjectState("Locked", DBIcon.OVER_LOCK); //$NON-NLS-1$

    private final MySQLDataSource dataSource;
    private String userName;
    private String host;
    private String passwordHash;

    private String sslType;
    private byte[] sslCipher;
    private byte[] x509Issuer;
    private byte[] x509Subject;

    private int maxQuestions;
    private int maxUpdates;
    private int maxConnections;
    private int maxUserConnections;

    private boolean role;
    private boolean locked;

    private List<MySQLGrant> grants;
    private boolean persisted;

    public MySQLUser(MySQLDataSource dataSource, ResultSet resultSet) {
        this.dataSource = dataSource;
        if (resultSet != null) {
            this.persisted = true;
            this.userName = JDBCUtils.safeGetString(resultSet, "user");
            this.host = JDBCUtils.safeGetString(resultSet, "host");
            this.passwordHash = JDBCUtils.safeGetString(resultSet, "password");

            this.sslType = JDBCUtils.safeGetString(resultSet, "ssl_type");
            this.sslCipher = JDBCUtils.safeGetBytes(resultSet, "ssl_cipher");
            this.x509Issuer = JDBCUtils.safeGetBytes(resultSet, "x509_issuer");
            this.x509Subject = JDBCUtils.safeGetBytes(resultSet, "x509_subject");

            this.maxQuestions = JDBCUtils.safeGetInt(resultSet, "max_questions");
            this.maxUpdates = JDBCUtils.safeGetInt(resultSet, "max_updates");
            this.maxConnections = JDBCUtils.safeGetInt(resultSet, "max_connections");
            this.maxUserConnections = JDBCUtils.safeGetInt(resultSet, "max_user_connections");

            if (dataSource.supportsAccountLock()) {
                this.role = dataSource.isMariaDB() && JDBCUtils.safeGetBoolean(resultSet, "is_role", "Y");
                this.locked = isLockedFlag(JDBCUtils.safeGetString(resultSet, MySQLConstants.COL_ACCOUNT_LOCKED));
            }
        } else {
            this.persisted = false;
            this.userName = "";
            this.host = "%";
        }
    }

    @NotNull
    @Override
    @Property(viewable = true, order = 1)
    public String getName() {
        return userName + "@" + host;
    }

    public String getUserName() {
        return userName;
    }

    public void setUserName(String userName)
    {
        this.userName = userName;
    }

    /**
     * The account as quoted identifiers ({@code `user`@`host`}) for use in GRANT/REVOKE, SHOW GRANTS
     * and account statements - the form the server itself prints in SHOW GRANTS. Back-tick quoting has
     * no backslash escapes, so it means the same with and without {@code NO_BACKSLASH_ESCAPES} in
     * sql_mode (unlike a string literal); only a back-tick inside a name is doubled.
     */
    @NotNull
    public String getFullName() {
        return quoteAccountPart(userName) + "@" + quoteAccountPart(host);
    }

    @NotNull
    private static String quoteAccountPart(@NotNull String part) {
        return "`" + part.replace("`", "``") + "`";
    }

    @Nullable
    @Override
    public String getDescription() {
        return null;
    }

    @Override
    public DBSObject getParentObject() {
        return dataSource.getContainer();
    }

    @NotNull
    @Override
    public MySQLDataSource getDataSource() {
        return dataSource;
    }

    @Override
    public boolean isPersisted()
    {
        return persisted;
    }

    @Override
    public void setPersisted(boolean persisted)
    {
        this.persisted = persisted;
        DBUtils.fireObjectUpdate(this);
    }

    @Property(viewable = true, order = 2)
    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void clearGrantsCache()
    {
        this.grants = null;
    }

    @NotNull
    public List<MySQLGrant> getGrants(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (grants == null) {
            grants = isPersisted() ? parseGrants(monitor, getGrantScript(monitor)) : new ArrayList<>();
        }
        return grants;
    }

    @NotNull
    private List<MySQLGrant> parseGrants(@NotNull DBRProgressMonitor monitor, @NotNull List<String> script) throws DBException {
        List<MySQLGrant> result = new ArrayList<>();
        for (String statement : script) {
            MySQLGrant grant = MySQLGrant.parseGrant(this, statement, name -> dataSource.getPrivilege(monitor, name));
            if (grant != null) {
                result.add(grant);
            }
        }
        return result;
    }

    @NotNull
    public List<String> getGrantScript(@NotNull DBRProgressMonitor monitor) throws DBException {
        try (JDBCSession session = DBUtils.openMetaSession(monitor, this, "Read user grants")) {
            return readGrantScript(session, "SHOW GRANTS FOR " + getFullName());
        } catch (SQLException e) {
            throw new DBDatabaseException(e, dataSource);
        }
    }

    // Use the authenticated account (including its matched host pattern), not the connection login.
    // Unqualified SHOW GRANTS does not require access to the mysql system tables.
    @NotNull
    static MySQLUser readCurrentUser(
        @NotNull DBRProgressMonitor monitor,
        @NotNull MySQLDataSource dataSource,
        @NotNull JDBCSession session
    ) throws SQLException, DBException {
        String account = JDBCUtils.queryString(session, "SELECT CURRENT_USER()");
        int separator = account == null ? -1 : account.lastIndexOf('@');
        if (separator < 0) {
            throw new DBException("Cannot identify the current MySQL account");
        }
        MySQLUser user = new MySQLUser(dataSource, null);
        user.userName = account.substring(0, separator);
        user.host = account.substring(separator + 1);
        user.persisted = true;
        user.grants = user.parseGrants(monitor, readGrantScript(session, "SHOW GRANTS"));
        return user;
    }

    @NotNull
    private static List<String> readGrantScript(@NotNull JDBCSession session, @NotNull String query) throws SQLException {
        List<String> script = new ArrayList<>();
        try (JDBCPreparedStatement statement = session.prepareStatement(query);
             JDBCResultSet result = statement.executeQuery()) {
            while (result.next()) {
                String grant = result.getString(1);
                if (!CommonUtils.isEmpty(grant)) {
                    script.add(grant);
                }
            }
        }
        return script;
    }

    @Property(viewable = true, order = 20)
    @Nullable
    public String getSslType() {
        return sslType;
    }

    void setSslType(@Nullable String sslType) {
        this.sslType = sslType;
    }

    @Property(viewable = true, order = 21)
    @Nullable
    public byte[] getSslCipher() {
        return sslCipher;
    }

    void setSslCipher(@Nullable byte[] sslCipher) {
        this.sslCipher = sslCipher;
    }

    @Nullable
    public byte[] getX509Issuer() {
        return x509Issuer;
    }

    void setX509Issuer(@Nullable byte[] x509Issuer) {
        this.x509Issuer = x509Issuer;
    }

    @Nullable
    public byte[] getX509Subject() {
        return x509Subject;
    }

    void setX509Subject(@Nullable byte[] x509Subject) {
        this.x509Subject = x509Subject;
    }

    @Property(viewable = true, order = 22)
    public int getMaxQuestions() {
        return maxQuestions;
    }

    public void setMaxQuestions(int maxQuestions) {
        this.maxQuestions = maxQuestions;
    }

    @Property(viewable = true, order = 23)
    public int getMaxUpdates() {
        return maxUpdates;
    }

    public void setMaxUpdates(int maxUpdates) {
        this.maxUpdates = maxUpdates;
    }

    @Property(viewable = true, order = 24)
    public int getMaxConnections() {
        return maxConnections;
    }

    public void setMaxConnections(int maxConnections) {
        this.maxConnections = maxConnections;
    }

    @Property(viewable = true, order = 25)
    public int getMaxUserConnections() {
        return maxUserConnections;
    }

    public void setMaxUserConnections(int maxUserConnections) {
        this.maxUserConnections = maxUserConnections;
    }

    @Property(viewable = true, order = 3)
    public boolean isLocked() {
        return locked;
    }

    public boolean canChangeLockState(boolean lock) {
        return isPersisted() && !role && isLocked() != lock && dataSource.supportsAccountLock()
            && !DBUtils.isReadOnly(this) && !dataSource.getContainer().isForceUseSingleConnection();
    }

    public void setLocked(boolean locked) {
        this.locked = locked;
    }

    /**
     * Statement that locks or unlocks this account (MySQL 5.7.6+, MariaDB 10.4.2+)
     */
    @NotNull
    public String getAccountLockStatement(boolean lock) {
        return "ALTER USER " + getFullName() + (lock ? " ACCOUNT LOCK" : " ACCOUNT UNLOCK");
    }

    @NotNull
    @Override
    public DBSObjectState getObjectState() {
        return locked ? STATE_LOCKED : DBSObjectState.NORMAL;
    }

    @Override
    public void refreshObjectState(@NotNull DBRProgressMonitor monitor) throws DBCException {
        if (!persisted || role || !dataSource.supportsAccountLock()) {
            return;
        }
        String task = MySQLModelMessages.task_read_account_lock_state;
        JDBCSession session = DBUtils.openMetaSession(monitor, this, task);
        try (session) {
            if (!dataSource.isMariaDB() || !MySQLDataSource.requiresGlobalPrivIsolation(session)) {
                readLockState(session);
            } else if (!dataSource.getContainer().isForceUseSingleConnection()) {
                try (DBCExecutionContext context = dataSource.getDefaultInstance().openIsolatedContext(monitor, task, null);
                     JDBCSession isolated = (JDBCSession) context.openSession(monitor, DBCExecutionPurpose.META, task)) {
                    readLockState(isolated);
                }
            }
        } catch (DBException | SQLException e) {
            throw new DBCException(e, session.getExecutionContext());
        }
    }

    // Read through the ALTER USER session. The metadata connection may still see an older transaction snapshot.
    public void refreshLockState(@NotNull JDBCSession session, boolean fallback) {
        locked = fallback;
        try {
            readLockState(session);
        } catch (SQLException e) {
            log.debug("Can't read lock state of user " + getName(), e);
        }
    }

    private void readLockState(@NotNull JDBCSession session) throws SQLException {
        try (JDBCPreparedStatement statement = session.prepareStatement(
            dataSource.isMariaDB() ? MySQLConstants.QUERY_MARIADB_ACCOUNT_LOCKED : MySQLConstants.QUERY_MYSQL_ACCOUNT_LOCKED
        )) {
            statement.setString(1, userName);
            statement.setString(2, host);
            try (JDBCResultSet result = statement.executeQuery()) {
                if (result.next()) {
                    locked = isLockedFlag(result.getString(1));
                }
            }
        }
    }

    /**
     * Interprets the account lock flag: MySQL stores 'Y'/'N' in mysql.user.account_locked,
     * MariaDB stores a JSON boolean in mysql.global_priv, which JSON_VALUE returns as 'true' or '1'.
     */
    public static boolean isLockedFlag(@Nullable String value) {
        return value != null && (value.equalsIgnoreCase("Y") || value.equalsIgnoreCase("true") || value.equals("1"));
    }

    @NotNull
    @Override
    public DBSObject refreshObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        grants = null;
        try {
            refreshObjectState(monitor);
        } catch (DBCException e) {
            log.debug("Can't read lock state of user " + getName(), e);
        }
        return this;
    }

    @NotNull
    @Override
    public String getFullyQualifiedName(@NotNull DBPEvaluationContext context) {
        return DBUtils.getQuotedIdentifier(dataSource, userName, false, true) + "@"
            + DBUtils.getQuotedIdentifier(dataSource, host, false, true);
    }
}
