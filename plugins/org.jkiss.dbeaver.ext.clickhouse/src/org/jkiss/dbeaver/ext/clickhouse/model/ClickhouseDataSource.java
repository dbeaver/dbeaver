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
package org.jkiss.dbeaver.ext.clickhouse.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.ext.clickhouse.ClickhouseConstants;
import org.jkiss.dbeaver.ext.clickhouse.ClickhouseDataSourceInfo;
import org.jkiss.dbeaver.ext.clickhouse.ClickhouseTypeParser;
import org.jkiss.dbeaver.ext.clickhouse.model.jdbc.ClickhouseJdbcFactory;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaModel;
import org.jkiss.dbeaver.ext.generic.model.meta.GenericMetaObject;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionPurpose;
import org.jkiss.dbeaver.model.exec.jdbc.*;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCExecutionContext;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCUtils;
import org.jkiss.dbeaver.model.impl.jdbc.cache.JDBCObjectCache;
import org.jkiss.dbeaver.model.impl.jdbc.exec.JDBCConnectionImpl;
import org.jkiss.dbeaver.model.impl.jdbc.exec.JDBCStatementImpl;
import org.jkiss.dbeaver.model.impl.net.SSLHandlerTrustStoreImpl;
import org.jkiss.dbeaver.model.net.DBWHandlerConfiguration;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSDataType;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectFilter;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.utils.BeanUtils;
import org.jkiss.utils.CommonUtils;
import org.osgi.framework.Version;

import java.io.IOException;
import java.lang.reflect.Method;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ClickhouseDataSource extends GenericDataSource {

    private static final Log log = Log.getLog(ClickhouseDataSource.class);

    private static Map<String, String> dataTypeMap = new HashMap<>();
    private final TableEnginesCache engineCache = new TableEnginesCache();
    // output_format_binary_write_json_as_string was introduced in ClickHouse 24.10.
    private static final Version JSON_AS_STRING_MIN_VERSION = new Version(24, 10, 0);
    // Vendor builds (e.g. Altinity's 26.8.39.20001.altinityantalya) append a suffix to the version
    // returned by VERSION(), which OSGi Version rejects because qualifiers may not contain dots.
    private static final Pattern SERVER_VERSION_PATTERN = Pattern.compile("\\d+(?:\\.\\d+){0,2}");
    private static final Pattern URL_SESSION_ID = Pattern.compile("[?&]" + ClickhouseConstants.CLICKHOUSE_SETTING_SESSION_ID + "=");
    // Driver methods used to enable JSON-as-string serialization. Resolved once (the driver class does not
    // change during a data source's lifetime) and reused, so we don't re-resolve on every connection.
    private Method getDefaultQuerySettingsMethod;
    private Method serverSettingMethod;
    private Method setDefaultQuerySettingsMethod;
    private volatile ScriptSettings scriptSettings;

    static {
        dataTypeMap.put(String.class.getName(), "String");
        dataTypeMap.put(Integer.class.getName(), "Int32");
        dataTypeMap.put(Long.class.getName(), "Int64");
        dataTypeMap.put(Short.class.getName(), "Int16");
        dataTypeMap.put(Byte.class.getName(), "Int8");
        dataTypeMap.put(Float.class.getName(), "Float32");
        dataTypeMap.put(Double.class.getName(), "Float64");
        dataTypeMap.put(Date.class.getName(), "DateTime");

    }

    public ClickhouseDataSource(DBRProgressMonitor monitor, DBPDataSourceContainer container, GenericMetaModel metaModel)
        throws DBException
    {
        super(monitor, container, metaModel, new ClickhouseSQLDialect());
        engineCache.getAllObjects(monitor, this);
    }

    List<ClickhouseTableEngine> getTableEngines() {
        return engineCache.getCachedObjects();
    }

    ClickhouseTableEngine getEngineByName(@NotNull String engineName) {
        return engineCache.getCachedObject(engineName);
    }

    @NotNull
    @Override
    protected Properties getAllConnectionProperties(
        @NotNull DBRProgressMonitor monitor,
        @Nullable JDBCExecutionContext context,
        @NotNull String purpose,
        @NotNull DBPConnectionConfiguration connectionInfo
    ) throws DBCException {
        Properties properties = super.getAllConnectionProperties(monitor, context, purpose, connectionInfo);
        if (!CommonUtils.toBoolean(properties.getProperty(ClickhouseConstants.PROP_USE_SERVER_TIME_ZONE)) &&
            !CommonUtils.toBoolean(properties.getProperty(ClickhouseConstants.PROP_USE_TIME_ZONE))
        ) {
            DBPPreferenceStore preferenceStore = DBWorkbench.getPlatform().getPreferenceStore();
            String customTimeZone = preferenceStore.getString(ModelPreferences.CLIENT_TIMEZONE);
            if (customTimeZone.equals(DBConstants.DEFAULT_TIMEZONE)) {
                customTimeZone = TimeZone.getDefault().getID();
            }
            properties.put(ClickhouseConstants.PROP_USE_TIME_ZONE, customTimeZone);
        }
        properties.put(ClickhouseConstants.PROP_IGNORE_UNKNOWN_CONFIG_KEY, "true");


        final DBWHandlerConfiguration sslConfig = getContainer().getActualConnectionConfiguration().getHandler("clickhouse-ssl");

        if (sslConfig != null && sslConfig.isEnabled()) {
            try {
                initSSL(monitor, properties, sslConfig);
            } catch (Exception e) {
                throw new DBCException("Error configuring SSL certificates", e);
            }
        }

        String url;
        try {
            url = getConnectionURL(connectionInfo);
        } catch (DBException e) {
            throw new DBCException("Connection URL preparation error", e);
        }
        // The driver parses URL parameters separately from the JDBC properties.
        if (hasSessionId(url)) {
            scriptSettings = null;
            return properties;
        }
        // SET readonly=1 needs connection-wide state. Older drivers lack statement-local settings.
        if (getContainer().isConnectionReadOnly() || properties.containsKey(ClickhouseConstants.CLICKHOUSE_SETTING_SESSION_ID)) {
            scriptSettings = null;
        } else if (scriptSettings == null) {
            try {
                Class<?> driverClass = getDriverInstance(monitor).getClass();
                if (!usesLegacyDriver(driverClass.getName(), url)) {
                    configureScriptSettings(driverClass.getClassLoader().loadClass(ClickhouseConstants.DRIVER_STATEMENT_CLASS));
                }
            } catch (ClassNotFoundException | NoSuchMethodException | DBException e) {
                log.debug("ClickHouse driver requires connection-wide sessions", e);
            }
        }
        if (scriptSettings == null) {
            properties.putIfAbsent(ClickhouseConstants.CLICKHOUSE_SETTING_SESSION_ID, "sess_" + UUID.randomUUID());
        }

        return properties;
    }

    private void initSSL(DBRProgressMonitor monitor, Properties properties, DBWHandlerConfiguration sslConfig) throws DBException {
        monitor.subTask("Initialising SSL configuration");
        properties.put(ClickhouseConstants.SSL_PARAM, "true");
        try {
            if ("com_clickhouse".equals(getContainer().getDriver().getId())) {
                if (DBWorkbench.isDistributed() || DBWorkbench.getPlatform().getApplication().isMultiuser()) {
                    String clientCertProp =
                        sslConfig.getSecureProperty(SSLHandlerTrustStoreImpl.PROP_SSL_CLIENT_CERT_VALUE);
                    if (!CommonUtils.isEmpty(clientCertProp)) {
                        properties.put(ClickhouseConstants.SSL_PATH, saveCertificateToFile(clientCertProp));
                    }
                    String clientKeyProp = sslConfig.getSecureProperty(SSLHandlerTrustStoreImpl.PROP_SSL_CLIENT_KEY_VALUE);
                    if (!CommonUtils.isEmpty(clientKeyProp)) {
                        properties.put(ClickhouseConstants.SSL_KEY_PASSWORD, saveCertificateToFile(clientKeyProp));
                    }
                } else {
                    properties.put(ClickhouseConstants.SSL_PATH,
                        sslConfig.getStringProperty(SSLHandlerTrustStoreImpl.PROP_SSL_CLIENT_CERT)
                    );
                    properties.put(ClickhouseConstants.SSL_KEY_PASSWORD,
                        sslConfig.getStringProperty(SSLHandlerTrustStoreImpl.PROP_SSL_CLIENT_KEY)
                    );
                }
                properties.put(ClickhouseConstants.SSL_MODE,
                    sslConfig.getStringProperty(ClickhouseConstants.SSL_MODE_CONF)
                );
            } else {
                // Old clickhouse used lowercase for sslmode, we should send it in the lowercase
                String mode = sslConfig.getStringProperty(ClickhouseConstants.SSL_MODE_CONF);
                if (mode != null) {
                    properties.put(ClickhouseConstants.SSL_MODE, mode.toLowerCase());
                }
            }
            if (DBWorkbench.isDistributed() || DBWorkbench.getPlatform().getApplication().isMultiuser()) {
                String caCertProp = sslConfig.getSecureProperty(SSLHandlerTrustStoreImpl.PROP_SSL_CA_CERT_VALUE);
                if (!CommonUtils.isEmpty(caCertProp)) {
                    properties.put(ClickhouseConstants.SSL_ROOT_CERTIFICATE, saveCertificateToFile(caCertProp));
                }
            } else {
                properties.put(ClickhouseConstants.SSL_ROOT_CERTIFICATE,
                    sslConfig.getStringProperty(SSLHandlerTrustStoreImpl.PROP_SSL_CA_CERT)
                );
            }
        } catch (IOException e) {
            throw new DBException("Can not configure SSL", e);
        }
    }

    static boolean hasSessionId(@Nullable String url) {
        return url != null && URL_SESSION_ID.matcher(url).find();
    }

    // The proxy driver bundles both implementations even when its URL or JVM flag selects V1.
    static boolean usesLegacyDriver(@NotNull String driverClass, @Nullable String url) {
        return ClickhouseConstants.DRIVER_V1_CLASS.equals(driverClass)
            || Boolean.getBoolean(ClickhouseConstants.DRIVER_V1_PROPERTY)
            || url != null && (url.contains(ClickhouseConstants.DRIVER_V1_PROPERTY + "=true")
                || url.contains(ClickhouseConstants.DRIVER_V2_PROPERTY + "=false"));
    }

    private record ScriptSettings(@NotNull Method getLocalSettings, @NotNull Method setSessionId) {
    }

    void configureScriptSettings(@NotNull Class<?> statementType) throws NoSuchMethodException {
        Method getter = statementType.getMethod(ClickhouseConstants.DRIVER_GET_LOCAL_SETTINGS_METHOD);
        Method setter = getter.getReturnType().getMethod(ClickhouseConstants.DRIVER_SET_SESSION_ID_METHOD, String.class);
        scriptSettings = new ScriptSettings(getter, setter);
    }

    @NotNull
    @Override
    protected JDBCConnectionImpl createConnection(
        @NotNull DBRProgressMonitor monitor,
        @NotNull JDBCExecutionContext context,
        @NotNull DBCExecutionPurpose purpose,
        @NotNull String taskTitle
    ) {
        ScriptSettings settings = scriptSettings;
        if (purpose != DBCExecutionPurpose.USER_SCRIPT || settings == null) {
            return super.createConnection(monitor, context, purpose, taskTitle);
        }
        // Temporary tables must survive between statements, but a shared HTTP session locks out
        // concurrent queries on the same JDBC connection. Scope the ID to this script execution.
        return new JDBCConnectionImpl(context, monitor, purpose, taskTitle) {
            private final String sessionId = "sess_" + UUID.randomUUID();

            @NotNull
            @Override
            protected JDBCStatement createStatementImpl(@NotNull JDBCObjectSupplier<Statement> supplier) throws SQLException {
                return super.createStatementImpl(() -> configure(supplier.get()));
            }

            @NotNull
            @Override
            protected JDBCPreparedStatement createPreparedStatementImpl(
                @NotNull JDBCObjectSupplier<PreparedStatement> supplier,
                @Nullable String sql
            ) throws SQLException {
                return super.createPreparedStatementImpl(() -> configure(supplier.get()), sql);
            }

            @NotNull
            private <T extends Statement> T configure(@NotNull T statement) throws SQLException {
                if (!settings.getLocalSettings().getDeclaringClass().isInstance(statement)) {
                    return statement;
                }
                try {
                    settings.setSessionId().invoke(settings.getLocalSettings().invoke(statement), sessionId);
                    return statement;
                } catch (ReflectiveOperationException e) {
                    try (statement) {
                        throw new SQLException("Cannot configure ClickHouse script session", e);
                    }
                }
            }
        };
    }

    // Canceling
    @Override
    public void cancelStatementExecute(@NotNull DBRProgressMonitor monitor, @NotNull JDBCStatement statement) throws DBException {
        try {

            super.cancelStatementExecute(monitor, statement);
        } catch (Throwable ex) {
            if (ex.getMessage().contains(ClickhouseConstants.SESSION_BUSY_ERROR_CODE_MESSAGE)) {
                fallbackForServerID(monitor, statement);
            }
        }
    }

    // same session_id will lead to impossibility of cancelling the query, because the session is already busy...
    // So we need to temporarily create a new one
    protected void fallbackForServerID(@NotNull DBRProgressMonitor monitor, @NotNull JDBCStatement statement) throws DBCException {
        try (Connection connection = openConnection(monitor, statement.getConnection().getExecutionContext(), "Close Query")) {
            try (Statement dbStat = connection.createStatement()) {
                Statement original = ((JDBCStatementImpl) statement).getOriginal();
                String getLastQueryId = (String) BeanUtils.invokeObjectDeclaredMethod(
                    original,
                    ClickhouseConstants.DRIVER_GET_LAST_QUERY_METHOD,
                    new Class[0],
                    new Object[0]
                );
                dbStat.execute("KILL QUERY WHERE query_id='%s'".formatted(getLastQueryId));
            }
        } catch (Throwable e) {
            throw new DBCException("Error during cancelling query", e);
        }
    }

    @Override
    protected synchronized void readDatabaseServerVersion(Connection session, DatabaseMetaData metaData) {
        if (databaseVersion == null) {
            try {
                String version = JDBCUtils.executeQuery(session, "SELECT VERSION()");
                Version serverVersion = parseServerVersion(version);
                if (serverVersion != null) {
                    databaseVersion = serverVersion;
                }
            } catch (Throwable e) {
                log.error("Error determining server version", e);
            }
            if (databaseVersion == null) {
                super.readDatabaseServerVersion(session, metaData);
            }
        }
    }

    /**
     * Parses the leading {@code major[.minor[.patch]]} of a server version string, so that vendor
     * suffixes (e.g. Altinity's {@code 26.8.39.20001.altinityantalya}) do not break the parsing.
     *
     * @return the parsed version or {@code null} if the string does not start with a version number
     */
    @Nullable
    static Version parseServerVersion(@Nullable String versionString) {
        if (CommonUtils.isEmpty(versionString)) {
            return null;
        }
        Matcher matcher = SERVER_VERSION_PATTERN.matcher(versionString.trim());
        if (!matcher.lookingAt()) {
            return null;
        }
        try {
            return Version.parseVersion(matcher.group());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Nullable
    @Override
    public DBSDataType getLocalDataType(@Nullable String typeName) {
        return super.getLocalDataType(ClickhouseTypeParser.getTypeNameWithoutModifiers(typeName));
    }

    @Nullable
    @Override
    public DBSDataType resolveDataType(@NotNull DBRProgressMonitor monitor, @NotNull String typeFullName) throws DBException {
        String shortName = dataTypeMap.get(typeFullName);
        if (shortName != null) {
            typeFullName = shortName;
        }
        if (ClickhouseTypeParser.isComplexType(typeFullName)) {
            final DBSDataType type = ClickhouseTypeParser.getType(monitor, this, typeFullName);
            if (type != null) {
                return type;
            }
        }

        DBSDataType type = super.resolveDataType(monitor, typeFullName);
        if (type != null) {
            return type;
        }

        // As a last resort, try to find the type without modifiers
        String baseTypeName = ClickhouseTypeParser.getTypeNameWithoutModifiers(typeFullName);
        return super.resolveDataType(monitor, baseTypeName);
    }

    @NotNull
    @Override
    public String getDefaultDataTypeName(@NotNull DBPDataKind dataKind) {
        switch (dataKind) {
            case STRING:
                return ClickhouseConstants.DATA_TYPE_STRING;
            default:
                return super.getDefaultDataTypeName(dataKind);
        }
    }

    @NotNull
    @Override
    protected DBPDataSourceInfo createDataSourceInfo(@NotNull DBRProgressMonitor monitor, @NotNull JDBCDatabaseMetaData metaData) {
        return new ClickhouseDataSourceInfo(metaData);
    }

    @Override
    public List<String> getCatalogsNames(
        @NotNull DBRProgressMonitor monitor,
        @NotNull JDBCDatabaseMetaData metaData,
        GenericMetaObject catalogObject,
        @Nullable DBSObjectFilter catalogFilters
    ) throws DBException {
        // We use custom catalog read because of https://github.com/ClickHouse/clickhouse-java/issues/1921
        try (JDBCSession session = DBUtils.openMetaSession(monitor, this, "Read Clickhouse databases")) {
            try (JDBCStatement dbStat = session.createStatement()) {
                try (JDBCResultSet dbResults = dbStat.executeQuery("SHOW DATABASES")) {
                    List<String> catalogNames = new ArrayList<>();
                    while (dbResults.next()) {
                        String catalogName = dbResults.getString(1);
                        if (catalogFilters == null || catalogFilters.matches(catalogName)) {
                            catalogNames.add(catalogName);
                            monitor.subTask("Extract catalogs - " + catalogName);
                        } else {
                            catalogsFiltered = true;
                        }
                    }
                    return catalogNames;
                }
            }
        } catch (SQLException e) {
            log.debug(e);
            return super.getCatalogsNames(monitor, metaData, catalogObject, catalogFilters);
        }
    }

    @NotNull
    @Override
    public JDBCFactory getJdbcFactory() {
        return new ClickhouseJdbcFactory();
    }

    @Override
    public boolean isOmitCatalog() {
        return isDriverVersionAtLeast(0, 8);
    }

    @NotNull
    @Override
    public DBPDataKind resolveDataKind(@NotNull String typeName, int valueType) {
        if (typeName.startsWith(ClickhouseConstants.DATA_TYPE_ARRAY)) {
            return DBPDataKind.ARRAY;
        } else if (typeName.startsWith(ClickhouseConstants.DATA_TYPE_TUPLE)) {
            return DBPDataKind.STRUCT;
        } else if (ClickhouseTypeParser.isScalarJsonType(typeName)) {
            // Render JSON columns through the JSON content viewer/editor (see ClickhouseJSONValueHandler).
            // Collection types retain their own data kinds and handlers.
            return DBPDataKind.CONTENT;
        }
        return super.resolveDataKind(typeName, valueType);
    }

    boolean isSupportTableComments() {
        return isServerVersionAtLeast(21, 6);
    }

    static class TableEnginesCache extends JDBCObjectCache<ClickhouseDataSource, ClickhouseTableEngine> {

        TableEnginesCache() {
            setListOrderComparator(DBUtils.nameComparator());
        }

        @NotNull
        @Override
        protected JDBCStatement prepareObjectsStatement(
            @NotNull JDBCSession session,
            @NotNull ClickhouseDataSource clickhouseDataSource) throws SQLException {
            return session.prepareStatement("SELECT name FROM system.table_engines");
        }
        
        @Override
        protected void detectCaseSensitivity(DBSObject object) {
            this.setCaseSensitive(true);
        }

        @Nullable
        @Override
        protected ClickhouseTableEngine fetchObject(
            @NotNull JDBCSession session,
            @NotNull ClickhouseDataSource clickhouseDataSource,
            @NotNull JDBCResultSet dbResult) {

            final String engineName = JDBCUtils.safeGetString(dbResult, 1);
            if (CommonUtils.isNotEmpty(engineName)) {
                return new ClickhouseTableEngine(engineName, clickhouseDataSource);
            }
            return null;
        }
    }

    @Override
    protected boolean isConnectionReadOnlyBroken() {
        return isDriverVersionAtLeast(0, 8);
    }

    @Override
    protected Connection openConnection(@NotNull DBRProgressMonitor monitor, @Nullable JDBCExecutionContext context, @NotNull String purpose) throws DBCException {
        Connection connection = super.openConnection(monitor, context, purpose);

        if (getContainer().isConnectionReadOnly() && isConnectionReadOnlyBroken()) {
            try (Statement stmt = connection.createStatement()) {
                stmt.execute("SET readonly=1");
            } catch (SQLException e) {
                log.error("Failed to set readonly mode", e);
            }
        }

        enableJsonStringSerialization(connection);

        return connection;
    }

    /**
     * Makes the driver serialize {@code JSON} columns as canonical JSON strings, so that
     * {@code getString()} returns valid JSON instead of a flattened {@code java.util.Map}. This is what
     * lets the JSON content viewer/editor render those columns (see {@code ClickhouseJSONValueHandler}).
     * <p>
     * The {@code output_format_binary_write_json_as_string} setting is applied through the driver's own
     * default query settings rather than a {@code SET} statement: a server-side {@code SET} changes the
     * wire format without the driver knowing, which desynchronizes its binary reader. The setting is only
     * applied when the server actually exposes it, so connecting to servers that predate it is unaffected.
     */
    private void enableJsonStringSerialization(@NotNull Connection connection) {
        if (!isJsonStringSerializationSupported(connection) || isReadOnlySession(connection)) {
            return;
        }
        try {
            if (getDefaultQuerySettingsMethod == null) {
                getDefaultQuerySettingsMethod = connection.getClass()
                    .getMethod(ClickhouseConstants.DRIVER_GET_DEFAULT_QUERY_SETTINGS_METHOD);
            }
            Object querySettings = getDefaultQuerySettingsMethod.invoke(connection);
            if (serverSettingMethod == null) {
                serverSettingMethod = querySettings.getClass()
                    .getMethod(ClickhouseConstants.DRIVER_SERVER_SETTING_METHOD, String.class, String.class);
                setDefaultQuerySettingsMethod = connection.getClass()
                    .getMethod(ClickhouseConstants.DRIVER_SET_DEFAULT_QUERY_SETTINGS_METHOD, querySettings.getClass());
            }
            serverSettingMethod.invoke(querySettings, ClickhouseConstants.SETTING_JSON_AS_STRING, "1");
            setDefaultQuerySettingsMethod.invoke(connection, querySettings);
        } catch (Throwable e) {
            log.debug("Can't enable JSON string serialization for ClickHouse JSON columns", e);
        }
    }

    /**
     * Whether the connected server is new enough to expose the
     * {@code output_format_binary_write_json_as_string} setting (introduced in ClickHouse 24.10). The
     * version is taken from the already-open connection, so it is available even for the very first
     * connection (before the data source caches the server version) and needs no access to
     * {@code system.settings}, which may be restricted or fail for some users.
     */
    private boolean isJsonStringSerializationSupported(@NotNull Connection connection) {
        try {
            String serverVersion = connection.getMetaData().getDatabaseProductVersion();
            Version version = parseServerVersion(serverVersion);
            if (version == null) {
                log.debug("Can't determine ClickHouse server version for JSON rendering: " + serverVersion);
                return false;
            }
            return version.compareTo(JSON_AS_STRING_MIN_VERSION) >= 0;
        } catch (Throwable e) {
            log.debug("Can't determine ClickHouse server version for JSON rendering", e);
            return false;
        }
    }

    /**
     * With {@code readonly=1} the server rejects any setting change, so forcing
     * {@code output_format_binary_write_json_as_string} would fail every query.
     */
    private boolean isReadOnlySession(@NotNull Connection connection) {
        try (Statement stmt = connection.createStatement()) {
            try (ResultSet rs = stmt.executeQuery("SELECT getSetting('readonly') = 1")) { //$NON-NLS-1$
                return rs.next() && rs.getBoolean(1);
            }
        } catch (Throwable e) {
            log.debug("Can't determine ClickHouse readonly mode", e);
            return false;
        }
    }
}
