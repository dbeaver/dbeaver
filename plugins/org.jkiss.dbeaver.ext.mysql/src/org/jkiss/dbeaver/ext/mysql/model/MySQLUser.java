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
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.access.DBARole;
import org.jkiss.dbeaver.model.access.DBAUser;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.utils.CommonUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * MySQLUser
 */
public class MySQLUser implements DBAUser, DBARole, DBPRefreshableObject, DBPSaveableObject, DBPQualifiedObject
{
    private static final Log log = Log.getLog(MySQLUser.class);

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

    private List<MySQLGrant> grants;
    private List<MySQLRoleGrant> roleGrants;
    private List<MySQLUser> members;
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
    static String quoteAccountPart(@NotNull String part) {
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

    /**
     * Roles granted to this account, with their admin and default flags.
     * Read from the grant tables: mysql.role_edges and mysql.default_roles (MySQL) or
     * mysql.roles_mapping and mysql.user.default_role (MariaDB).
     */
    @NotNull
    public List<MySQLRoleGrant> getRoleGrants(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (roleGrants != null) {
            return roleGrants;
        }
        List<MySQLRoleGrant> result = new ArrayList<>();
        if (isPersisted() && dataSource.supportsRoles()) {
            try (JDBCSession session = DBUtils.openMetaSession(monitor, this, "Read granted roles")) {
                if (dataSource.isMariaDB()) {
                    readMariaDBRoleGrants(monitor, session, result);
                } else {
                    readMySQLRoleGrants(monitor, session, result);
                }
            } catch (SQLException e) {
                throw new DBDatabaseException(e, getDataSource());
            }
        }
        roleGrants = result;
        return roleGrants;
    }

    private void readMySQLRoleGrants(
        @NotNull DBRProgressMonitor monitor,
        @NotNull JDBCSession session,
        @NotNull List<MySQLRoleGrant> result
    ) throws SQLException, DBException {
        Set<String> defaultRoles = new HashSet<>();
        try (JDBCPreparedStatement dbStat = session.prepareStatement(
            "SELECT DEFAULT_ROLE_USER, DEFAULT_ROLE_HOST FROM mysql.default_roles WHERE USER=? AND HOST=?")) {
            dbStat.setString(1, userName);
            dbStat.setString(2, host);
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                while (dbResult.next()) {
                    defaultRoles.add(dbResult.getString(1) + "@" + dbResult.getString(2));
                }
            }
        }
        try (JDBCPreparedStatement dbStat = session.prepareStatement(
            "SELECT FROM_USER, FROM_HOST, WITH_ADMIN_OPTION FROM mysql.role_edges WHERE TO_USER=? AND TO_HOST=? ORDER BY FROM_USER, FROM_HOST")) {
            dbStat.setString(1, userName);
            dbStat.setString(2, host);
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                while (dbResult.next()) {
                    String roleUser = dbResult.getString(1);
                    String roleHost = dbResult.getString(2);
                    MySQLRole role = dataSource.findRole(monitor, roleUser, roleHost);
                    if (role != null) {
                        result.add(new MySQLRoleGrant(
                            role,
                            MySQLConstants.FLAG_YES.equalsIgnoreCase(dbResult.getString(3)),
                            defaultRoles.contains(roleUser + "@" + roleHost)));
                    }
                }
            }
        }
    }

    private void readMariaDBRoleGrants(
        @NotNull DBRProgressMonitor monitor,
        @NotNull JDBCSession session,
        @NotNull List<MySQLRoleGrant> result
    ) throws SQLException, DBException {
        String defaultRole = null;
        try (JDBCPreparedStatement dbStat = session.prepareStatement(
            "SELECT default_role FROM mysql.user WHERE User=? AND Host=?")) {
            dbStat.setString(1, userName);
            dbStat.setString(2, host);
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                if (dbResult.next()) {
                    defaultRole = dbResult.getString(1);
                }
            }
        }
        try (JDBCPreparedStatement dbStat = session.prepareStatement(
            "SELECT Role, Admin_option FROM mysql.roles_mapping WHERE User=? AND Host=? ORDER BY Role")) {
            dbStat.setString(1, userName);
            dbStat.setString(2, host);
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                while (dbResult.next()) {
                    String roleName = dbResult.getString(1);
                    // MariaDB roles have no host
                    MySQLRole role = dataSource.findRole(monitor, roleName, "");
                    if (role != null) {
                        result.add(new MySQLRoleGrant(
                            role,
                            MySQLConstants.FLAG_YES.equalsIgnoreCase(dbResult.getString(2)),
                            roleName.equals(defaultRole)));
                    }
                }
            }
        }
    }

    /**
     * Roles granted to this account (the navigator shows them as a nested tree)
     */
    @NotNull
    public List<MySQLRole> getGrantedRoles(@NotNull DBRProgressMonitor monitor) throws DBException {
        List<MySQLRole> roles = new ArrayList<>();
        for (MySQLRoleGrant roleGrant : getRoleGrants(monitor)) {
            roles.add(roleGrant.getRole());
        }
        return roles;
    }

    public void clearRoleGrantsCache() {
        this.roleGrants = null;
    }

    /**
     * Roles are accounts granted to other accounts. Plain users are never granted, so they have no members.
     */
    public boolean isRole() {
        return false;
    }

    /**
     * Accounts (users and roles) this account is granted to as a role.
     * Read from mysql.role_edges (MySQL) or mysql.roles_mapping (MariaDB).
     */
    @NotNull
    public List<MySQLUser> getMembers(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (members != null) {
            return members;
        }
        List<MySQLUser> result = new ArrayList<>();
        if (isPersisted() && dataSource.supportsRoles()) {
            boolean mariaDB = dataSource.isMariaDB();
            String sql = mariaDB
                ? "SELECT User, Host FROM mysql.roles_mapping WHERE Role=? ORDER BY User, Host"
                : "SELECT TO_USER, TO_HOST FROM mysql.role_edges WHERE FROM_USER=? AND FROM_HOST=? ORDER BY TO_USER, TO_HOST";
            try (JDBCSession session = DBUtils.openMetaSession(monitor, this, "Read role members")) {
                try (JDBCPreparedStatement dbStat = session.prepareStatement(sql)) {
                    dbStat.setString(1, userName);
                    if (!mariaDB) {
                        dbStat.setString(2, host);
                    }
                    try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                        while (dbResult.next()) {
                            MySQLUser member = dataSource.findAccount(monitor, dbResult.getString(1), dbResult.getString(2));
                            if (member != null) {
                                result.add(member);
                            }
                        }
                    }
                }
            } catch (SQLException e) {
                throw new DBDatabaseException(e, getDataSource());
            }
        }
        members = result;
        return members;
    }

    public void clearMembersCache() {
        this.members = null;
    }

    public List<MySQLGrant> getGrants(DBRProgressMonitor monitor)
        throws DBException
    {
        if (this.grants != null) {
            return this.grants;
        }
        if (!isPersisted()) {
            this.grants = new ArrayList<>();
            return this.grants;
        }

        try (JDBCSession session = DBUtils.openMetaSession(monitor, this, "Read catalog privileges")) {
            try (JDBCPreparedStatement dbStat = session.prepareStatement("SHOW GRANTS FOR " + getFullName())) {
                try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                    List<MySQLGrant> grants = new ArrayList<>();
                    while (dbResult.next()) {
                        String grantString = CommonUtils.notEmpty(JDBCUtils.safeGetString(dbResult, 1));
                        MySQLGrant grant = MySQLGrant.parseGrant(
                            this, grantString, privName -> getDataSource().getPrivilege(monitor, privName));
                        if (grant != null) {
                            grants.add(grant);
                        }
                    }
                    this.grants = grants;
                    return this.grants;
                }
            }
        } catch (SQLException e) {
            throw new DBDatabaseException(e, getDataSource());
        }
    }

    /**
     * Reads the raw grant statements for this user (SHOW GRANTS) as returned by the server.
     *
     * <p>Unlike {@link #getGrants(DBRProgressMonitor)}, statements are returned verbatim,
     * suitable for displaying as a script.
     */
    @NotNull
    public List<String> getGrantScript(@NotNull DBRProgressMonitor monitor) throws DBException {
        List<String> script = new ArrayList<>();
        try (JDBCSession session = DBUtils.openMetaSession(monitor, this, "Read user grants")) {
            try (JDBCPreparedStatement dbStat = session.prepareStatement("SHOW GRANTS FOR " + getFullName())) {
                try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                    while (dbResult.next()) {
                        String grant = JDBCUtils.safeGetString(dbResult, 1);
                        if (!CommonUtils.isEmpty(grant)) {
                            script.add(grant);
                        }
                    }
                }
            }
        } catch (SQLException e) {
            throw new DBDatabaseException(e, getDataSource());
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

    @Override
    public DBSObject refreshObject(@NotNull DBRProgressMonitor monitor) throws DBException
    {
        grants = null;
        roleGrants = null;
        members = null;
        return this;
    }

    @NotNull
    @Override
    public String getFullyQualifiedName(@NotNull DBPEvaluationContext context) {
        return DBUtils.getQuotedIdentifier(dataSource, userName, false, true) + "@"
            + DBUtils.getQuotedIdentifier(dataSource, host, false, true);
    }
}
