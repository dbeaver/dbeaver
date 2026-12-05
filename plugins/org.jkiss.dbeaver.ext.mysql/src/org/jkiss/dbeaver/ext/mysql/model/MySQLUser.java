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
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * MySQLUser
 */
public class MySQLUser implements DBAUser, DBARole, DBPRefreshableObject, DBPSaveableObject, DBPQualifiedObject,
    DBPScriptObject, DBPScriptObjectExt2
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
        return this;
    }

    @Override
    public boolean supportsObjectDefinitionOption(@NotNull String option) {
        return OPTION_INCLUDE_PERMISSIONS.equals(option);
    }

    /**
     * User DDL is the server's own SHOW CREATE USER output (MySQL 5.7.6+, MariaDB 10.2+),
     * followed by the SHOW GRANTS statements when permissions are requested.
     */
    @NotNull
    @Override
    public String getObjectDefinitionText(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> options)
        throws DBException {
        StringBuilder ddl = new StringBuilder();
        try (JDBCSession session = DBUtils.openMetaSession(monitor, this, "Read user DDL")) {
            try (JDBCPreparedStatement dbStat = session.prepareStatement("SHOW CREATE USER " + getFullName())) {
                try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                    if (dbResult.next()) {
                        appendStatement(ddl, JDBCUtils.safeGetString(dbResult, 1));
                    }
                }
            }
        } catch (SQLException e) {
            throw new DBDatabaseException(e, getDataSource());
        }

        if (CommonUtils.getOption(options, OPTION_INCLUDE_PERMISSIONS)) {
            List<String> grantScript = getGrantScript(monitor);
            if (!grantScript.isEmpty() && !ddl.isEmpty()) {
                ddl.append(GeneralUtils.getDefaultLineSeparator());
            }
            for (String grant : grantScript) {
                appendStatement(ddl, grant);
            }
        }
        return ddl.toString();
    }

    private static void appendStatement(@NotNull StringBuilder ddl, @Nullable String statement) {
        if (CommonUtils.isEmpty(statement)) {
            return;
        }
        ddl.append(statement);
        if (!statement.endsWith(";")) {
            ddl.append(';');
        }
        ddl.append(GeneralUtils.getDefaultLineSeparator());
    }

    @NotNull
    @Override
    public String getFullyQualifiedName(@NotNull DBPEvaluationContext context) {
        return DBUtils.getQuotedIdentifier(dataSource, userName, false, true) + "@"
            + DBUtils.getQuotedIdentifier(dataSource, host, false, true);
    }
}
