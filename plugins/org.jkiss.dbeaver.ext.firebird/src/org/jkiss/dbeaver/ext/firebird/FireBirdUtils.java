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

package org.jkiss.dbeaver.ext.firebird;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdColumnDomain;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdProcedureParameter;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTrigger;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTriggerType;
import org.jkiss.dbeaver.ext.generic.model.*;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCPreparedStatement;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCResultSet;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.net.DBWUtils;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureParameterKind;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType;
import org.jkiss.utils.CommonUtils;
import org.osgi.framework.Version;

import java.lang.reflect.InvocationTargetException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Firebird utils
 */
public class FireBirdUtils {

    private static final Log log = Log.getLog(FireBirdUtils.class);
    private static final String EMBEDDED_DRIVER_ID = "jaybird_embedded";
    private static final Pattern REMOTE_URL =
        Pattern.compile("jdbc:firebirdsql://(?<host>\\[[^\\]]+\\]|[^\\s:/?\\[\\]@]+)(?::(?<port>[0-9]+))?/(?<file>[^?]+)(?:\\?.*)?");

    @Nullable
    public static DBWUtils.ConnectivityParameters parseRemoteUrl(@Nullable String url) {
        if (url == null) {
            return null;
        }
        Matcher matcher = REMOTE_URL.matcher(url);
        if (!matcher.matches()) {
            return null;
        }
        // Consume only the URL's separator slash; a second slash is part of an absolute database path.
        return new DBWUtils.ConnectivityParameters(matcher.group("host"), matcher.group("port"), matcher.group("file"), null, null);
    }

    public static boolean isEmbeddedConnection(@NotNull String driverId, @Nullable String jdbcUrl) {
        return EMBEDDED_DRIVER_ID.equals(driverId) ||
            jdbcUrl != null && jdbcUrl.startsWith("jdbc:firebirdsql:embedded:");
    }

    @NotNull
    public static Properties getUrlAuthenticationProperties(@Nullable String jdbcUrl) throws DBException {
        Properties authentication = new Properties();
        int queryStart = jdbcUrl == null ? -1 : jdbcUrl.indexOf('?');
        if (queryStart < 0) {
            return authentication;
        }
        try {
            // Jaybird accepts both ampersands and semicolons as property separators.
            for (String parameter : jdbcUrl.substring(queryStart + 1).split("[&;]")) {
                int equals = parameter.indexOf('=');
                String name = URLDecoder.decode(equals < 0 ? parameter : parameter.substring(0, equals), StandardCharsets.UTF_8);
                if ("user_name".equals(name)) {
                    name = DBConstants.PROP_USER;
                }
                if (DBConstants.PROP_USER.equals(name) || DBConstants.PROP_PASSWORD.equals(name)) {
                    String value = equals < 0 ? "" : URLDecoder.decode(parameter.substring(equals + 1), StandardCharsets.UTF_8);
                    authentication.setProperty(name, value);
                }
            }
        } catch (IllegalArgumentException e) {
            // Do not surface the URL or decoding exception: either can contain credentials.
            throw new DBException("Invalid encoding in Firebird URL authentication properties");
        }
        return authentication;
    }

    public static String getProcedureSource(DBRProgressMonitor monitor, GenericProcedure procedure)
        throws DBException
    {
        try (JDBCSession session = DBUtils.openMetaSession(monitor, procedure, "Load procedure source code")) {
            String source = "";
            Boolean sqlSecurity = null;
            if (procedure.getProcedureType() == DBSProcedureType.PROCEDURE) {
                DatabaseMetaData fbMetaData = session.getOriginal().getMetaData();
                source = (String) fbMetaData.getClass().getMethod("getProcedureSourceCode", String.class).invoke(fbMetaData, procedure.getName());
                if (CommonUtils.isEmpty(source)) {
                    return null;
                }
            } else if (procedure.getDataSource().isServerVersionAtLeast(3, 0)) {
                boolean supportsSqlSecurity = procedure.getDataSource().isServerVersionAtLeast(4, 0);
                String sql = "SELECT RDB$FUNCTION_SOURCE" +
                    (supportsSqlSecurity ? ", RDB$SQL_SECURITY" : "") +
                    " FROM RDB$FUNCTIONS WHERE RDB$FUNCTION_NAME =?";
                try (JDBCPreparedStatement dbStat = session.prepareStatement(sql))
                {
                    dbStat.setString(1, procedure.getName());
                    try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                        if (dbResult.nextRow()) {
                            source = JDBCUtils.safeGetString(dbResult, 1);
                            if (supportsSqlSecurity) {
                                sqlSecurity = JDBCUtils.safeGetBoolean(dbResult, 2);
                                if (dbResult.wasNull()) {
                                    sqlSecurity = null;
                                }
                            }
                        }
                    }
                }
            } else {
                return null;
            }

            if (CommonUtils.isEmpty(source)) {
                return null;
            }

            return getProcedureSourceWithHeader(monitor, procedure, source, sqlSecurity);
        } catch (SQLException e) {
            throw new DBException("Can't read source code of procedure '" + procedure.getName() + "'", e);
        } catch (Exception e) {
            log.debug(e);
            return null;
        }
    }

    public static String getViewSource(DBRProgressMonitor monitor, GenericTableBase view)
        throws DBException
    {
        try (JDBCSession session = DBUtils.openMetaSession(monitor, view, "Load view source code")) {
            DatabaseMetaData fbMetaData = session.getOriginal().getMetaData();
            String source = (String) fbMetaData.getClass().getMethod("getViewSourceCode", String.class).invoke(fbMetaData, view.getName());
            if (CommonUtils.isEmpty(source)) {
                return null;
            }

            return getViewSourceWithHeader(monitor, view, source);
        } catch (SQLException e) {
            throw new DBException("Can't read source code of view '" + view.getName() + "'", e);
        } catch (Exception e) {
            log.debug(e);
            return null;
        }
    }

    public static String getTriggerSource(DBRProgressMonitor monitor, FireBirdTrigger trigger)
        throws DBException
    {
        try (JDBCSession session = DBUtils.openMetaSession(monitor, trigger, "Load trigger source code")) {
            DatabaseMetaData fbMetaData = session.getOriginal().getMetaData();
            String source = (String) fbMetaData.getClass().getMethod("getTriggerSourceCode", String.class).invoke(fbMetaData, trigger.getName());
            if (CommonUtils.isEmpty(source)) {
                return null;
            }

            return getTriggerSourceWithHeader(monitor, trigger, source);
        } catch (SQLException e) {
            throw new DBException("Can't read source code of trigger '" + trigger.getName() + "'", e);
        } catch (Exception e) {
            log.debug(e);
            return null;
        }
    }

    private static String getProcedureSourceWithHeader(
        @NotNull DBRProgressMonitor monitor,
        @NotNull GenericProcedure procedure,
        @NotNull String source,
        @Nullable Boolean sqlSecurity
    ) throws DBException {
        StringBuilder sql = new StringBuilder();
        boolean isFunction = procedure.getProcedureType() == DBSProcedureType.FUNCTION;
        sql.append("CREATE OR ALTER ");
        if (isFunction) {
            sql.append(SQLConstants.KEYWORD_FUNCTION);
        } else {
            sql.append(SQLConstants.KEYWORD_PROCEDURE);
        }
        sql.append(" ").append(procedure.getName()).append(" ");
        Collection<GenericProcedureParameter> parameters = procedure.getParameters(monitor);
        if (parameters != null && !parameters.isEmpty()) {
            List<GenericProcedureParameter> args = new ArrayList<>();
            List<GenericProcedureParameter> results = new ArrayList<>();
            for (GenericProcedureParameter param : parameters) {
                if (param.getParameterKind() == DBSProcedureParameterKind.OUT || param.getParameterKind() == DBSProcedureParameterKind.RETURN) {
                    results.add(param);
                } else {
                    args.add(param);
                }
            }
            Map<String, List<String>> domainNames = new HashMap<>();
            try (JDBCSession session = DBUtils.openUtilSession(monitor, procedure, "Load domains used in procedure")) {
                try (JDBCPreparedStatement stmt = session.prepareStatement(
                        "SELECT RDB$PARAMETER_NAME, RDB$FIELD_SOURCE, RDB$DEFAULT_SOURCE " +
                        "FROM RDB$PROCEDURE_PARAMETERS rpp " +
                        "WHERE RDB$PROCEDURE_NAME = ? " +
                        "AND LEFT(rpp.RDB$FIELD_SOURCE, 4) <> 'RDB$'")) {
                    stmt.setString(1, procedure.getName());
                    try (JDBCResultSet rs = stmt.executeQuery()) {
                        while (rs.next()) {
                            String paramName = JDBCUtils.safeGetString(rs, 1);
                            String domainName = JDBCUtils.safeGetString(rs, 2);
                            String defaultValue = JDBCUtils.safeGetString(rs, 3);
                            if (paramName != null && domainName != null) {
                                if (CommonUtils.isNotEmpty(defaultValue)) {
                                    domainNames.put(
                                        paramName.trim(),
                                        new ArrayList<>(Arrays.asList((domainName.trim()), defaultValue.trim())));
                                } else {
                                    domainNames.put(paramName.trim(), new ArrayList<>(Collections.singletonList((domainName.trim()))));
                                }
                            }
                        }
                    }
                } catch (SQLException e) {
                    throw new DBException("Unable to load domains used in procedure", e);
                }
                domainNames = Collections.unmodifiableMap(domainNames);
            }
            if (!args.isEmpty()) {
                sql.append("(");
                for (int i = 0; i < args.size(); i++) {
                    GenericProcedureParameter param = args.get(i);
                    if (param.getParameterKind() == DBSProcedureParameterKind.RETURN) {
                        continue;
                    }
                    if (i > 0) sql.append(", ");
                    printParam(sql, param, domainNames);
                }
                sql.append(")\n");
            }
            if (!results.isEmpty()) {
                sql.append("RETURNS ");
                if (isFunction) {
                    GenericProcedureParameter param = results.get(0); // According Firebird documentation, functions return just one data type without parameter name
                    addProcedureType(sql, param);
                    sql.append("\n");
                } else {
                    sql.append("(\n");
                    for (int i = 0; i < results.size(); i++) {
                        sql.append('\t');
                        GenericProcedureParameter param = results.get(i);
                        printParam(sql, param, domainNames);
                        if (i < results.size() - 1) sql.append(",");
                        sql.append('\n');
                    }
                    sql.append(")\n");
                }
            }
        }

        if (sqlSecurity != null) {
            sql.append("SQL SECURITY ").append(sqlSecurity ? "DEFINER" : "INVOKER").append("\n");
        }

        sql.append("AS\n").append(source);

        return sql.toString();
    }

    private static void printParam(StringBuilder sql, GenericProcedureParameter param, Map<String, List<String>> domainNames) {
        String paramName = DBUtils.getQuotedIdentifier(param);
        sql.append(paramName).append(" ");
        List<String> domainParameters = domainNames.get(paramName.trim());
        if (!CommonUtils.isEmpty(domainParameters)) {
            StringJoiner paramsJoiner = new StringJoiner(" ");
            for (String parameter : domainParameters) {
                paramsJoiner.add(parameter);
            }
            sql.append(paramsJoiner.toString());
            return;
        }
        addProcedureType(sql, param);
        boolean notNull = param.isRequired();
        if (notNull) {
            sql.append(" NOT NULL");
        }
        if (param instanceof FireBirdProcedureParameter && param.getParameterKind() == DBSProcedureParameterKind.IN) {
            String defaultValue = ((FireBirdProcedureParameter) param).getDefaultValue();
            if (!CommonUtils.isEmpty(defaultValue)) {
                sql.append(" ").append(defaultValue);
            }
        }
    }

    private static void addProcedureType(@NotNull StringBuilder sql, @NotNull GenericProcedureParameter param) {
        GenericDataSource dataSource = param.getDataSource();
        if ((param instanceof FireBirdProcedureParameter par) &&
                CommonUtils.isNotEmpty(par.getFieldName()) && CommonUtils.isNotEmpty(par.getRelationName())
        ) {
            // We need to use link on the original column syntax here instead of the real type name and modification
            sql.append(" TYPE OF COLUMN ")
                    .append(DBUtils.getQuotedIdentifier(dataSource, par.getRelationName()))
                    .append(".")
                    .append(DBUtils.getQuotedIdentifier(dataSource, par.getFieldName()));
        } else {
            sql.append(param.getTypeName());
            String typeModifiers = SQLUtils.getColumnTypeModifiers(dataSource, param, param.getTypeName(), param.getDataKind());
            if (typeModifiers != null) {
                sql.append(typeModifiers);
            }
        }
    }

    public static String getViewSourceWithHeader(DBRProgressMonitor monitor, GenericTableBase view, String source) throws DBException {
        Version version = getFireBirdServerVersion(view.getDataSource());
        StringBuilder sql = new StringBuilder();
        sql.append("CREATE ");
        if (version.getMajor() > 2 || (version.getMajor() == 2 && version.getMinor() >= 5)) {
            sql.append("OR ALTER ");
        }
        sql.append("VIEW ").append(view.getName()).append(" ");
        Collection<? extends GenericTableColumn> columns = view.getAttributes(monitor);
        if (columns != null) {
            sql.append("(");
            boolean first = true;
            for (GenericTableColumn column : columns) {
                if (!first) {
                    sql.append(", ");
                }
                first = false;
                sql.append(DBUtils.getQuotedIdentifier(column));
            }
            sql.append(")\n");
        }
        sql.append("AS\n").append(source);

        return sql.toString();
    }

    @NotNull
    public static String getTriggerSourceWithHeader(
        @NotNull DBRProgressMonitor monitor,
        @NotNull FireBirdTrigger trigger,
        @NotNull String source
    ) throws DBException {
        StringBuilder sql = new StringBuilder();
        sql.append("CREATE TRIGGER ").append(trigger.getName());
        FireBirdTriggerType type = trigger.getType();
        if (type != null && type.isDbEvent()) {
            sql.append(" ").append(type.getDisplayName());
        } else if (trigger.getTable() != null) {
            sql.append(" FOR ").append(DBUtils.getQuotedIdentifier(trigger.getTable()));
            if (type != null) {
                sql.append(" ").append(type.getDisplayName());
            }
        }
        sql.append("\n").append(source);

        return sql.toString();
    }
    
    public static String getPlan(JDBCPreparedStatement statement, boolean verbose) {
    	String plan = "";
		try {
            if (verbose) {
                plan = (String) statement.getOriginal().getClass().getMethod("getExplainedExecutionPlan").invoke(statement.getOriginal());
            } else {
                plan = (String) statement.getOriginal().getClass().getMethod("getExecutionPlan").invoke(statement.getOriginal());
            }
		} catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException | NoSuchMethodException
				| SecurityException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
    	return plan;
    }

    private static Pattern VERSION_PATTERN = Pattern.compile(".+\\-V([0-9]+\\.[0-9]+\\.[0-9]+).+");

    /**
     * Collation declared on the column itself (DOMAIN_NAME COLLATE X) and the FROM clause over RDB$RELATION_FIELDS RF.
     * A column collation is stored in RDB$RELATION_FIELDS, its character set comes from the column's domain.
     */
    private static final String COLUMN_COLLATION_SELECT = "CO.RDB$COLLATION_NAME FROM RDB$RELATION_FIELDS RF\n" +
        "LEFT JOIN RDB$FIELDS F ON F.RDB$FIELD_NAME=RF.RDB$FIELD_SOURCE\n" +
        "LEFT JOIN RDB$COLLATIONS CO ON CO.RDB$CHARACTER_SET_ID=F.RDB$CHARACTER_SET_ID AND CO.RDB$COLLATION_ID=RF.RDB$COLLATION_ID";

    public static Version getFireBirdServerVersion(DBPDataSource dataSource) {
        String versionInfo = dataSource.getInfo().getDatabaseProductVersion();
        Matcher matcher = VERSION_PATTERN.matcher(versionInfo);
        if (matcher.matches()) {
            return new Version(matcher.group(1));
        }
        return new Version(0, 0, 0);
    }

    @NotNull
    public static Map<String, FireBirdColumnDomain> readColumnDomains(@NotNull DBRProgressMonitor monitor, @NotNull GenericTableBase table) throws DBException {
        try (JDBCSession session = DBUtils.openMetaSession(monitor, table, "Read column domain type")) {
            return readColumnDomains(session, table);
        } catch (SQLException ex) {
            throw new DBException("Error reading column domain types for " + table.getName(), ex);
        }
    }

    @NotNull
    public static Map<String, FireBirdColumnDomain> readColumnDomains(@NotNull JDBCSession session, @NotNull GenericTableBase table) throws SQLException {
        try (JDBCPreparedStatement dbStat = session.prepareStatement(
            "SELECT RF.RDB$FIELD_NAME,RF.RDB$FIELD_SOURCE," + COLUMN_COLLATION_SELECT + " WHERE RF.RDB$RELATION_NAME=?")) {
            dbStat.setString(1, table.getName());
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                Map<String, FireBirdColumnDomain> dtMap = new HashMap<>();
                while (dbResult.next()) {
                    String columnName = JDBCUtils.safeGetStringTrimmed(dbResult, 1);
                    String domainTypeName = JDBCUtils.safeGetStringTrimmed(dbResult, 2);
                    if (!CommonUtils.isEmpty(columnName) && !CommonUtils.isEmpty(domainTypeName)) {
                        dtMap.put(columnName, new FireBirdColumnDomain(domainTypeName, JDBCUtils.safeGetStringTrimmed(dbResult, 3)));
                    }
                }
                return dtMap;
            }
        }
    }

    @NotNull
    public static Map<String, Map<String, FireBirdColumnDomain>> readAllColumnDomains(@NotNull JDBCSession session) throws SQLException {
        try (JDBCPreparedStatement dbStat = session.prepareStatement(
            "SELECT RF.RDB$RELATION_NAME,RF.RDB$FIELD_NAME,RF.RDB$FIELD_SOURCE," + COLUMN_COLLATION_SELECT)) {
            try (JDBCResultSet dbResult = dbStat.executeQuery()) {
                Map<String, Map<String, FireBirdColumnDomain>> domainsByTable = new HashMap<>();
                while (dbResult.next()) {
                    String tableName = JDBCUtils.safeGetStringTrimmed(dbResult, 1);
                    String columnName = JDBCUtils.safeGetStringTrimmed(dbResult, 2);
                    String domainTypeName = JDBCUtils.safeGetStringTrimmed(dbResult, 3);
                    if (!CommonUtils.isEmpty(tableName) && !CommonUtils.isEmpty(columnName) && !CommonUtils.isEmpty(domainTypeName)) {
                        domainsByTable.computeIfAbsent(tableName, key -> new HashMap<>())
                            .put(columnName, new FireBirdColumnDomain(domainTypeName, JDBCUtils.safeGetStringTrimmed(dbResult, 4)));
                    }
                }
                return domainsByTable;
            }
        }
    }
}
