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
package org.jkiss.dbeaver.model.impl.jdbc;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.jkiss.api.ObjectWithContextParameters;
import org.jkiss.api.verification.FileSystemAccessVerifyer;
import org.jkiss.api.verification.ObjectWithVerification;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBDatabaseException;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.access.DBAAuthCredentials;
import org.jkiss.dbeaver.model.access.DBAAuthModel;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.connection.*;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCFactory;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCStatement;
import org.jkiss.dbeaver.model.impl.AbstractDataSource;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.model.impl.jdbc.exec.JDBCConnectionImpl;
import org.jkiss.dbeaver.model.impl.jdbc.exec.JDBCFactoryDefault;
import org.jkiss.dbeaver.model.impl.jdbc.internal.JDBCModelMessages;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRBlockingObject;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLState;
import org.jkiss.dbeaver.model.struct.DBSDataType;
import org.jkiss.dbeaver.model.struct.DBSInstanceContainer;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectContainer;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.IOUtils;
import org.osgi.framework.Version;

import java.io.IOException;
import java.net.SocketException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * JDBC data source
 */
public abstract class JDBCDataSource extends AbstractDataSource
    implements
        DBPDataTypeProvider,
        DBPErrorAssistant,
        DBPRefreshableObject,
        DBSObject,
        DBSObjectContainer,
        DBSInstanceContainer,
        DBCQueryTransformProvider
{
    private static final Log log = Log.getLog(JDBCDataSource.class);

    private static final boolean REFRESH_CREDENTIALS_ON_CONNECT = false;

    @NotNull
    protected volatile DBPDataSourceInfo dataSourceInfo;
    protected final SQLDialect sqlDialect;
    protected final JDBCFactory jdbcFactory;
    @Nullable
    private JDBCRemoteInstance defaultRemoteInstance;

    protected Version databaseVersion = null;
    protected Version driverVersion = null;

    private final transient List<Connection> closingConnections = new ArrayList<>();
    protected List<Path> tempFiles;


    protected JDBCDataSource(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDataSourceContainer container,
        @NotNull SQLDialect dialect
    ) throws DBException {
        this(monitor, container, dialect, true);
    }

    protected JDBCDataSource(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDataSourceContainer container,
        @NotNull SQLDialect dialect,
        boolean initContext
    ) throws DBException {
        this(container, dialect);
        if (initContext) {
            try {
                initializeRemoteInstance(monitor);
            } catch (DBException e) {
                shutdown(monitor);
                throw e;
            }
        }
    }

    protected JDBCDataSource(@NotNull DBPDataSourceContainer container, @NotNull SQLDialect dialect) {
        super(container);
        this.dataSourceInfo = new JDBCDataSourceInfo(container);
        this.sqlDialect = dialect;
        this.jdbcFactory = createJdbcFactory();
    }

    protected void initializeRemoteInstance(@NotNull DBRProgressMonitor monitor) throws DBException {
        this.defaultRemoteInstance = new JDBCRemoteInstance(monitor, this, true);
    }

    protected Connection openConnection(
        @NotNull DBRProgressMonitor monitor,
        @Nullable JDBCExecutionContext context,
        @NotNull String purpose
    ) throws DBCException {
        return openConnection(
            monitor,
            context,
            new DBPConnectionConfiguration(container.getActualConnectionConfiguration()),
            purpose);
    }

    public void validateUserPassword(
        @NotNull DBRProgressMonitor monitor,
        @NotNull String userName,
        @NotNull String userPassword
    ) throws DBCException {
        DBPConnectionConfiguration actualConnectionInfo = container.getActualConnectionConfiguration();
        if (!isUserPasswordAuthentication(actualConnectionInfo)) {
            throw new DBCException("Current password validation requires database username/password authentication");
        }
        DBPConnectionConfiguration connectionInfo = new DBPConnectionConfiguration(actualConnectionInfo);
        prepareUserPasswordValidationConfiguration(connectionInfo);
        connectionInfo.setUserName(userName);
        connectionInfo.setUserPassword(userPassword);
        try (Connection ignored = openConnectionForPasswordValidation(monitor, connectionInfo)) {
            // The successful connection validates the supplied credentials.
            log.trace("Connection has been established");
        } catch (SQLException e) {
            throw new DBCException("Error validating current user password", e);
        }
    }

    protected boolean isUserPasswordAuthentication(@NotNull DBPConnectionConfiguration connectionInfo) {
        return CommonUtils.isEmpty(connectionInfo.getAuthModelId())
            || AuthModelDatabaseNative.ID.equals(connectionInfo.getAuthModelId());
    }

    protected void prepareUserPasswordValidationConfiguration(@NotNull DBPConnectionConfiguration connectionInfo) {
        connectionInfo.setAuthModelId(AuthModelDatabaseNative.ID);
        connectionInfo.setAuthProperties(null);
    }

    protected Connection openConnectionForPasswordValidation(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPConnectionConfiguration connectionInfo
    ) throws DBCException {
        return openConnection(monitor, null, connectionInfo, "Validate current user password");
    }

    protected Connection openConnection(
        @NotNull DBRProgressMonitor monitor,
        @Nullable JDBCExecutionContext context,
        @NotNull DBPConnectionConfiguration connectionInfo,
        @NotNull String purpose
    ) throws DBCException {
        DBPDriver driver = container.getDriver();
        Properties connectProps = getAllConnectionProperties(monitor, context, purpose, connectionInfo);
        String url;
        try {
            url = getConnectionURL(connectionInfo);
        } catch (DBException ex) {
            throw new DBCException("Connection URL preparation error", ex);
        }

        url = substituteDriverIfNeeded(monitor, connectionInfo, connectProps, url);

        final JDBCConnectionConfigurer connectionConfigurer = GeneralUtils.adapt(this, JDBCConnectionConfigurer.class);

        DBPAuthModelDescriptor authModelDescriptor = driver.getDataSourceProvider().detectConnectionAuthModel(driver, connectionInfo);
        if (!authModelDescriptor.isApplicableTo(driver)) {
            throw new DBCException(
                "Authentication model '" + authModelDescriptor.getId() + "' is not applicable to connection '" + getName() + "'");
        }

        DBAAuthModel<DBAAuthCredentials> authModel = authModelDescriptor.getInstance();

        // Obtain connection
        try {
            if (connectionConfigurer != null) {
                connectionConfigurer.beforeConnection(monitor, connectionInfo, connectProps);
            }
            boolean isInvalidURL = false;

            monitor.subTask("Connecting " + purpose);
            int openTimeout = container.getPreferenceStore().getInt(ModelPreferences.CONNECTION_OPEN_TIMEOUT);

            // Init authentication first (it may affect driver properties or driver configuration or even driver libraries)
            Object authResult;
            try {
                DBAAuthCredentials credentials = authModel.loadCredentials(container, connectionInfo);

                if (REFRESH_CREDENTIALS_ON_CONNECT) {
                    // Refresh credentials
                    authModel.refreshCredentials(monitor, container, connectionInfo, credentials);
                }
                final String host = connectionInfo.getHostName();
                final String port = connectionInfo.getHostPort();
                final String database = connectionInfo.getDatabaseName();
                authResult = authModel.initAuthentication(monitor, this, credentials, connectionInfo, connectProps);
                if (!CommonUtils.equalObjects(host, connectionInfo.getHostName()) ||
                    !CommonUtils.equalObjects(port, connectionInfo.getHostPort()) ||
                    !CommonUtils.equalObjects(database, connectionInfo.getDatabaseName())) {
                    url = getConnectionURL(connectionInfo);
                    log.debug("Configuration info was changed after auth initialization. Connection URL was updated to: " + url);
                }
            } catch (DBException e) {
                throw new DBCException("Authentication error: " + e.getMessage(), e);
            }

            JDBCConnectionOpener connectTask = null;
            boolean openTaskFinished;
            try {
                try {
                    this.fixupConnectionProperties(monitor, connectionInfo, url, connectProps);
                } catch (DBException e) {
                    throw new DBCException("Error preparing connection properties", e);
                }
                // Authentication and driver substitution may have changed both the URL and properties.
                // Validate before creating the driver or invoking any of its URL-processing APIs.
                validateConnectionProperties(url, connectProps);
                validateConnectionParameters(monitor, url, connectProps);
                Driver driverInstance = createDriverInstance(monitor, driver);
                if (driverInstance != null) {
                    try {
                        if (!driverInstance.acceptsURL(url)) {
                            // Just set the mark. Some drivers are poorly coded and always returns false here.
                            isInvalidURL = true;
                        }
                    } catch (Throwable e) {
                        log.debug("Error in " + driverInstance.getClass().getName() + ".acceptsURL() - " + url, e);
                    }
                    initializeDriverContext(driverInstance);
                }

                connectTask = new JDBCConnectionOpener(
                    this,
                    driver,
                    driverInstance,
                    url,
                    connectProps,
                    authResult
                );
                if (openTimeout <= 0) {
                    connectTask.run(monitor);
                    openTaskFinished = true;
                } else {
                    openTaskFinished = RuntimeUtils.runTask(connectTask, "Opening database connection", openTimeout + 2000);
                }
            } finally {
                authModel.endAuthentication(container, connectionInfo, connectProps);

                if (connectionConfigurer != null && connectTask != null) {
                    try {
                        connectionConfigurer.afterConnection(
                            monitor,
                            connectionInfo,
                            connectProps,
                            connectTask.getConnection(),
                            connectTask.getError());
                    } catch (Exception e) {
                        log.debug(e);
                    }
                }
            }

            if (connectTask.getError() != null) {
                throw connectTask.getError();
            }
            if (!openTaskFinished) {
                throw new DBCException("Connection has timed out");
            }
            if (connectTask.getConnection() == null) {
                if (isInvalidURL) {
                    throw new DBCException("Invalid JDBC URL: " + url);
                } else {
                    throw new DBCException("Null connection returned");
                }
            }

            // Set read-only flag
            if (container.isConnectionReadOnly() && !isConnectionReadOnlyBroken()) {
                connectTask.getConnection().setReadOnly(true);
            }

            return connectTask.getConnection();
        }
        catch (SQLException ex) {
            throw new DBCConnectException(ex.getMessage(), ex, this);
        }
        catch (DBCException ex) {
            throw ex;
        }
        catch (Throwable e) {
            throw new DBCConnectException("Unexpected driver error occurred while connecting to the database", e);
        }
    }

    protected void validateConnectionParameters(
        @NotNull DBRProgressMonitor monitor,
        @Nullable String url,
        @NotNull Properties connectProps
    ) throws DBCException {
    }

    /**
     * Adjusts final runtime properties after driver substitution and authentication initialization, before opening a connection.
     * The URL is supplied for interpreting overrides; implementations must not modify the saved connection configuration.
     */
    protected void fixupConnectionProperties(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPConnectionConfiguration connectionInfo,
        @NotNull String connectionUrl,
        @NotNull Properties connectionProperties
    ) throws DBException {
    }

    /**
     * Enforces connection policy on the final connection inputs, before any driver URL parsing.
     * Implementations may sanitize the transient properties or reject the connection with a DBCException.
     */
    protected void validateConnectionProperties(@Nullable String url, @NotNull Properties connectProps) throws DBCException {
        if (DBWorkbench.getPlatform().getApplication().isMultiuser()
            || DBWorkbench.getPlatform().getPreferenceStore().getBoolean(ModelPreferences.CONNECTION_SANITIZE_DRIVER_PROPERTIES)) {
            Object validatorId = container.getDriver().getDriverParameter(DBPDriverConstants.PARAM_CONNECTION_VALIDATOR);
            JDBCConnectionValidator validator = validatorId == null
                ? GeneralUtils.adapt(this, JDBCConnectionValidator.class)
                : JDBCConnectionValidatorRegistry.getInstance().createValidator(CommonUtils.toString(validatorId));
            if (validator != null) {
                validator.validateConnectionProperties(url, connectProps);
            }
        }
    }

    private void initializeDriverContext(@NotNull Driver driverInstance) {
        if (driverInstance instanceof ObjectWithContextParameters owcp) {
            DBPProject project = getContainer().getProject();
            owcp.setObjectContextParameter(DBConstants.CONTEXT_PARAMETER_PROJECT, getContainer().getProject());
            owcp.setObjectContextParameter(DBConstants.CONTEXT_PARAMETER_DATA_SOURCE, getContainer());
            if (driverInstance instanceof ObjectWithVerification
                && DBWorkbench.getPlatform().getApplication().isMultiuser()
            ) {
                owcp.setObjectContextParameter(ObjectWithVerification.CONTEXT_PARAMETER_FILE_SYSTEM_VERIFIER,
                    (FileSystemAccessVerifyer) path -> {
                        if (IOUtils.isFileFromDefaultFS(path)) {
                            return path.normalize().startsWith(project.getAbsolutePath());
                        }
                        //allow all files from external storage
                        return true;
                    });

            }
        }
    }

    private String substituteDriverIfNeeded(@NotNull DBRProgressMonitor monitor, @NotNull DBPConnectionConfiguration connectionInfo, Properties connectProps, String url) {
        final DBPDriverSubstitutionDescriptor driverSubstitution = container.getDriverSubstitution();
        if (driverSubstitution != null) {
            final DBPDataSourceProviderDescriptor dataSourceProvider = DBWorkbench.getPlatform().getDataSourceProviderRegistry()
                .getDataSourceProvider(driverSubstitution.getProviderId());

            if (dataSourceProvider != null) {
                final DBPDriver substitutedDriver = dataSourceProvider.getDriver(driverSubstitution.getDriverId());

                if (substitutedDriver != null) {
                    final DBPDriverSubstitution substitution = driverSubstitution.getInstance();
                    final Properties substitutedProperties = substitution.getConnectionProperties(monitor, container, connectionInfo);
                    final String substitutedUrl = substitution.getConnectionURL(container, connectionInfo);

                    if (substitutedProperties != null) {
                        connectProps.putAll(substitutedProperties);
                    }

                    if (substitutedUrl != null) {
                        url = substitutedUrl;
                    }
                } else {
                    log.warn("Couldn't find driver '" + driverSubstitution.getDriverId()
                        + "' for driver substitution '" + driverSubstitution.getId() + "', using original driver");
                }
            } else {
                log.warn("Couldn't find data source provider '" + driverSubstitution.getProviderId()
                    + "' for driver substitution '" + driverSubstitution.getId() + "', using original driver");
            }
        }
        return url;
    }

    @Nullable
    protected Driver createDriverInstance(@NotNull DBRProgressMonitor monitor, DBPDriver driver) throws DBCException {
        // It MUST be a JDBC driver
        Driver driverInstance = null;
        String driverClassName = driver.getDriverClassName();
        if (driver.isInstantiable() && !CommonUtils.isEmpty(driverClassName)) {
            try {
                driverInstance = getDriverInstance(monitor);
            } catch (DBException e) {
                throw new DBCConnectException("Can't create driver instance"
                    + " (class '"
                    + driverClassName
                    + "').",
                    e, this);
            }
        } else {
            if (!CommonUtils.isEmpty(driverClassName)) {
                try {
                    DBPDriverLoader driverLoader = driver.getDriverLoader(getContainer());
                    driverLoader.loadDriver(monitor);
                    Class.forName(driverClassName, true, driverLoader.getClassLoader());
                } catch (Exception e) {
                    throw new DBCConnectException("Driver class '" + driverClassName + "' not found", e, this);
                }
            }
        }
        return driverInstance;
    }

    protected void fillConnectionProperties(
        @NotNull DBPConnectionConfiguration connectionInfo,
        @NotNull Properties connectProps
    ) {
        {
            // Use driver properties
            final Map<String, Object> driverProperties = container.getDriver().getConnectionProperties();
            for (Map.Entry<String, Object> prop : driverProperties.entrySet()) {
                connectProps.setProperty(prop.getKey(), CommonUtils.toString(prop.getValue()));
            }
        }

        for (Map.Entry<String, String> prop : connectionInfo.getProperties().entrySet()) {
            connectProps.setProperty(CommonUtils.toString(prop.getKey()), CommonUtils.toString(prop.getValue()));
        }
    }

    @NotNull
    protected Properties getAllConnectionProperties(
        @NotNull DBRProgressMonitor monitor,
        @Nullable JDBCExecutionContext context,
        @NotNull String purpose,
        @NotNull DBPConnectionConfiguration connectionInfo
    ) throws DBCException {
        // Set properties
        Properties connectProps = new Properties();

        {
            // Use properties defined by datasource itself
            Map<String,String> internalProps = getInternalConnectionProperties(monitor, getContainer().getDriver(), context, purpose, connectionInfo);
            if (internalProps != null) {
                connectProps.putAll(internalProps);
            }
        }

        fillConnectionProperties(connectionInfo, connectProps);

        return connectProps;
    }

    @Nullable
    protected String getConnectionURL(@NotNull DBPConnectionConfiguration connectionInfo) throws DBException {
        String url = connectionInfo.getUrl();
        if (CommonUtils.isEmpty(url)) {
            url = getContainer().getDriver().getConnectionURL(connectionInfo);
        }
        return url;
    }

    /**
     * Closes JDBC connection.
     * Do actual close in separate thread.
     * After ModelPreferences.CONNECTION_CLOSE_TIMEOUT delay returns false.
     * @return true on successful connection close
     */
    public boolean closeConnection(@Nullable Connection connection, @NotNull String purpose, boolean doRollback) {
        if (connection != null) {
            synchronized (closingConnections) {
                if (closingConnections.contains(connection)) {
                    return true;
                }
                closingConnections.add(connection);
            }
            try {
                String name = getContainer().getName() + " (" + purpose + ")";
                ConnectionCloser closer = new ConnectionCloser(connection);
                boolean finished = RuntimeUtils.runTask(
                    monitor -> closer.close(doRollback),
                    "Close JDBC connection " + name,
                    getContainer().getPreferenceStore().getInt(ModelPreferences.CONNECTION_CLOSE_TIMEOUT)
                );
                if (!finished) {
                    // The original job can still be blocked in driver I/O. Even abort itself may block.
                    RuntimeUtils.scheduleJob("Abort JDBC connection " + name, monitor -> closer.abort());
                }
                return finished;
            } finally {
                synchronized (closingConnections) {
                    closingConnections.remove(connection);
                }
            }
        } else {
            log.debug("Null connection parameter");
            return true;
        }
    }

    private static final class ConnectionCloser {
        private final Connection connection;
        private final AtomicBoolean closeStarted = new AtomicBoolean();
        private volatile boolean closed;

        private ConnectionCloser(@NotNull Connection connection) {
            this.connection = connection;
        }

        private void close(boolean doRollback) {
            if (doRollback && !closed) {
                try {
                    // User transactions have already been handled. Some drivers require rollback before close.
                    connection.rollback();
                } catch (Throwable e) {
                    if (e instanceof SQLException se && JDBCUtils.isRollbackWarning(se)) {
                        log.debug("Warning during active transaction close: " + e.getMessage());
                    } else {
                        log.debug("Error closing active transaction", e);
                    }
                }
            }
            // An unsupported abort may have already closed the connection to unblock rollback.
            if (closeStarted.compareAndSet(false, true)) {
                try {
                    connection.close();
                    closed = true;
                } catch (Throwable e) {
                    log.debug("Error closing connection", e);
                }
            }
        }

        private void abort() {
            if (closed) {
                return;
            }
            try {
                connection.abort(Runnable::run);
                closed = true;
            } catch (SQLException | RuntimeException | AbstractMethodError e) {
                log.debug("Error aborting connection", e);
                close(false);
            }
        }
    }

    protected void initializeContextState(
        @NotNull DBRProgressMonitor monitor,
        @NotNull JDBCExecutionContext context,
        @Nullable JDBCExecutionContext initFrom
    ) throws DBException {

    }

    @NotNull
    protected JDBCConnectionImpl createConnection(
        @NotNull DBRProgressMonitor monitor,
        @NotNull JDBCExecutionContext context,
        @NotNull DBCExecutionPurpose purpose,
        @NotNull String taskTitle)
    {
        return new JDBCConnectionImpl(context, monitor, purpose, taskTitle);
    }

    @NotNull
    @Override
    public DBPDataSourceInfo getInfo()
    {
        return dataSourceInfo;
    }

    @NotNull
    @Override
    public SQLDialect getSQLDialect() {
        return sqlDialect;
    }

    @NotNull
    public JDBCFactory getJdbcFactory() {
        return jdbcFactory;
    }

    @NotNull
    @Override
    public JDBCRemoteInstance getDefaultInstance() {
        JDBCRemoteInstance instance = defaultRemoteInstance;
        if (instance == null) {
            throw new IllegalStateException("Default JDBC instance is not initialized");
        }
        return instance;
    }

    @Override
    public boolean hasDefaultInstance() {
        return defaultRemoteInstance != null;
    }

    @NotNull
    @Override
    public List<? extends JDBCRemoteInstance> getAvailableInstances() {
        return !hasDefaultInstance() ?
            Collections.emptyList() :
            Collections.singletonList(getDefaultInstance());
    }

    @Override
    public void shutdown(@NotNull DBRProgressMonitor monitor) {
        for (JDBCRemoteInstance instance : getAvailableInstances()) {
            Object exclusiveLock = instance.getExclusiveLock().acquireExclusiveLock();
            try {
                monitor.subTask("Disconnect from '" + instance.getName() + "'");
                instance.shutdown(monitor);
                monitor.worked(1);
            } finally {
                instance.getExclusiveLock().releaseExclusiveLock(exclusiveLock);
            }
        }
        defaultRemoteInstance = null;

        if (tempFiles != null) {
            for (Path tmpFile : tempFiles) {
                try {
                    if (Files.isDirectory(tmpFile)) {
                        IOUtils.deleteDirectory(tmpFile);
                    } else {
                        Files.delete(tmpFile);
                    }
                } catch (IOException e) {
                    log.debug("Error deleting temp file for '" + getContainer().getName() + "'", e);
                }
            }
            tempFiles = null;
        }
    }

    @Override
    public void initialize(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (!hasDefaultInstance()) {
            throw new DBCException("Can't obtain default instance");
        }
        JDBCRemoteInstance defaultInstance = getDefaultInstance();
        defaultInstance.initializeMetaContext(monitor);
        try (JDBCSession session = DBUtils.openMetaSession(monitor, this, JDBCModelMessages.model_jdbc_read_database_meta_data)) {
            JDBCDatabaseMetaData metaData = session.getMetaData();

            readDatabaseServerVersion(session, metaData);
            readDriverVersion(metaData);

            if (this.sqlDialect instanceof JDBCSQLDialect jdbcDialect) {
                try {
                    jdbcDialect.initDriverSettings(session, this, metaData);
                } catch (Throwable e) {
                    log.error("Error initializing dialect driver settings", e);
                }
            }

            try {
                dataSourceInfo = createDataSourceInfo(monitor, metaData);
            } catch (Throwable e) {
                log.error("Error obtaining database info", e);
            }
        } catch (SQLException ex) {
            throw new DBDatabaseException("Error getting JDBC meta data", ex, this);
        } finally {
            if (dataSourceInfo == null) {
                log.warn("NULL datasource info was created");
                dataSourceInfo = new JDBCDataSourceInfo(container);
            }
        }
    }

    Version getDatabaseServerVersion() {
        return databaseVersion;
    }

    protected synchronized void readDatabaseServerVersion(Connection session, DatabaseMetaData metaData) {
        if (databaseVersion == null) {
            try {
                databaseVersion = new Version(
                    metaData.getDatabaseMajorVersion(),
                    metaData.getDatabaseMinorVersion(),
                    0);
            } catch (Throwable e) {
                log.error("Error determining server version", e);
                databaseVersion = new Version(0, 0, 0);
            }
        }
    }

    protected synchronized void readDriverVersion(@NotNull DatabaseMetaData metaData) {
        if (driverVersion == null) {
            try {
                driverVersion = new Version(
                    metaData.getDriverMajorVersion(),
                    metaData.getDriverMinorVersion(),
                    0);
            } catch (Throwable e) {
                log.error("Error determining driver version", e);
                driverVersion = new Version(0, 0, 0);
            }
        }
    }

    public boolean isServerVersionAtLeast(int major, int minor) {
        if (databaseVersion == null) {
            log.warn(new DBException("Checking server version before connection initialization"));
            return false;
        }
        if (databaseVersion.getMajor() < major) {
            return false;
        } else if (databaseVersion.getMajor() == major && databaseVersion.getMinor() < minor) {
            return false;
        }
        return true;
    }

    public boolean isDriverVersionAtLeast(int major, int minor) {
        if (driverVersion != null) {
            if (driverVersion.getMajor() < major) {
                return false;
            } else {
                return driverVersion.getMajor() != major || driverVersion.getMinor() >= minor;
            }
        }
        try {
            Driver driver = getDriverInstance(new VoidProgressMonitor());
            int majorVersion = driver.getMajorVersion();
            if (majorVersion < major) {
                return false;
            } else {
                return majorVersion != major || driver.getMinorVersion() >= minor;
            }
        } catch (DBException e) {
            log.debug("Can't obtain driver instance", e);
            return false;
        }
    }

    @Override
    public DBSObject refreshObject(@NotNull DBRProgressMonitor monitor) throws DBException {
        this.dataSourceInfo = new JDBCDataSourceInfo(container);
        return this;
    }

    @NotNull
    protected JDBCExecutionContext createExecutionContext(
        @NotNull JDBCRemoteInstance instance,
        @NotNull String type
    ) throws DBCException {
        return new JDBCExecutionContext(instance, type);
    }

    @Nullable
    @Override
    public DBCQueryTransformer createQueryTransformer(@NotNull DBCQueryTransformType type) {
        return null;
    }

    private static int getValueTypeByTypeName(@NotNull String typeName, int valueType) {
        // [JDBC: SQLite driver uses VARCHAR value type for all LOBs]
        if (valueType == Types.OTHER || valueType == Types.VARCHAR) {
            if ("BLOB".equalsIgnoreCase(typeName)) {
                return Types.BLOB;
            } else if ("CLOB".equalsIgnoreCase(typeName)) {
                return Types.CLOB;
            } else if ("NCLOB".equalsIgnoreCase(typeName)) {
                return Types.NCLOB;
            }
        } else if (valueType == Types.BIT) {
            // Workaround for MySQL (and maybe others) when TINYINT(1) == BOOLEAN
            if (SQLConstants.DATA_TYPE_TINYINT.equalsIgnoreCase(typeName)) {
                return Types.TINYINT;
            }
        }
        return valueType;
    }

    @NotNull
    public DBPDataKind resolveDataKind(@NotNull String typeName, int valueType)
    {
        return getDataKind(typeName, valueType);
    }

    @NotNull
    public static DBPDataKind getDataKind(@NotNull String typeName, int valueType) {
        int typeId = getValueTypeByTypeName(typeName, valueType);
        return JDBCUtils.getDataKindByTypeID(typeId, typeName);
    }

    @Nullable
    @Override
    public DBSDataType resolveDataType(
        @NotNull DBRProgressMonitor monitor,
        @NotNull String typeFullName
    ) throws DBException {
        return getLocalDataType(typeFullName);
    }

    @Nullable
    @Override
    public DBSDataType getLocalDataType(int typeID) {
        for (DBSDataType dataType : getLocalDataTypes()) {
            if (dataType.getTypeID() == typeID) {
                return dataType;
            }
        }
        return null;
    }

    @NotNull
    @Override
    public String getDefaultDataTypeName(@NotNull DBPDataKind dataKind) {
        String typeName = getStandardSQLDataTypeName(dataKind);
        DBSDataType dataType = getLocalDataType(typeName);
        if (dataType == null) {
            // No such data type
            // Try to find first data type of this kind
            for (DBSDataType type : getLocalDataTypes()) {
                if (type.getDataKind() == dataKind) {
                    return type.getName();
                }
            }
        }
        return typeName;
    }

    @NotNull
    protected String getStandardSQLDataTypeName(@NotNull DBPDataKind dataKind) {
        return JDBCUtils.getTypeNameByDataKind(dataKind);
    }

    /////////////////////////////////////////////////
    // Overridable functions

    protected boolean isConnectionReadOnlyBroken() {
        return false;
    }

    @NotNull
    protected Driver getDriverInstance(@NotNull DBRProgressMonitor monitor) throws DBException {
        final DBPDriverSubstitutionDescriptor driverSubstitution = container.getDriverSubstitution();
        if (driverSubstitution != null) {
            return driverSubstitution.getInstance().getSubstitutingDriverInstance(monitor);
        } else {
            return container.getDriver().getDriverLoader(getContainer()).getDriverInstance(monitor);
        }
    }

    /**
     * Could be overridden by extenders. May contain any additional connection properties.
     * Note: these properties may be overwritten by connection advanced properties.
     * @return predefined connection properties
     */
    @Nullable
    protected Map<String, String> getInternalConnectionProperties(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDriver driver,
        @Nullable JDBCExecutionContext context,
        @NotNull String purpose,
        @NotNull DBPConnectionConfiguration connectionInfo
    ) throws DBCException {
        return null;
    }

    @NotNull
    protected DBPDataSourceInfo createDataSourceInfo(
        @NotNull DBRProgressMonitor monitor,
        @NotNull JDBCDatabaseMetaData metaData
    ) {
        return new JDBCDataSourceInfo(metaData);
    }

    @NotNull
    protected JDBCFactory createJdbcFactory() {
        return new JDBCFactoryDefault();
    }

    /////////////////////////////////////////////////
    // Error assistance

    @NotNull
    @Override
    public ErrorType discoverErrorType(@NotNull Throwable error) {
        String sqlState = SQLState.getStateFromException(error);
        if (sqlState != null) {
            if (SQLState.SQL_HY008.getCode().equals(sqlState)) {
                return ErrorType.EXECUTION_CANCELED;
            }
            if (SQLState.SQL_08000.getCode().equals(sqlState) ||
                    SQLState.SQL_08003.getCode().equals(sqlState) ||
                    SQLState.SQL_08006.getCode().equals(sqlState) ||
                    SQLState.SQL_08007.getCode().equals(sqlState) ||
                    SQLState.SQL_08S01.getCode().equals(sqlState)) {
                return ErrorType.CONNECTION_LOST;
            }
            if (SQLState.SQL_23000.getCode().equals(sqlState) ||
                SQLState.SQL_23505.getCode().equals(sqlState)) {
                return ErrorType.UNIQUE_KEY_VIOLATION;
            }
            if (SQLState.SQL_28000.getCode().equals(sqlState) ||
                SQLState.SQL_28P01.getCode().equals(sqlState)) {
                return ErrorType.AUTHENTICATION_FAILED;
            }
        }
        if (CommonUtils.getRootCause(error) instanceof SocketException) {
            return ErrorType.CONNECTION_LOST;
        }
        if (error instanceof DBCConnectException) {
            Throwable rootCause = CommonUtils.getRootCause(error);
            if (rootCause instanceof ClassNotFoundException) {
                // Looks like bad driver configuration
                return ErrorType.DRIVER_CLASS_MISSING;
            }
        }

        return ErrorType.NORMAL;
    }

    @Nullable
    @Override
    public ErrorPosition[] getErrorPosition(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext context,
        @NotNull String query,
        @NotNull Throwable error
    ) {
        return null;
    }

    @Nullable
    @Override
    public <T> T getAdapter(@NotNull Class<T> adapter) {
        if (adapter == DBCTransactionManager.class) {
            if (!hasDefaultInstance()) {
                return null;
            }
            return adapter.cast(DBUtils.getDefaultContext(getDefaultInstance(), false));
        } else if (adapter == DBCQueryTransformProvider.class) {
            return adapter.cast(this);
        }
        return null;
    }

    /////////////////////////////////////////////////
    // Canceling

    public void cancelStatementExecute(
        @NotNull DBRProgressMonitor monitor,
        @NotNull JDBCStatement statement
    ) throws DBException {
        try {
            statement.cancel();
        } catch (SQLException e) {
            if (JDBCUtils.isFeatureNotSupportedError(this, e)) {
                // ignore
                return;
            }
            throw new DBDatabaseException(e, this);
        }
    }

    public boolean cancelCurrentExecution(
        @NotNull Connection connection,
        @Nullable Thread connectionThread
    ) throws DBException {
        if (connectionThread != null) {
            connectionThread.interrupt();
        }
        return true;
    }

    /**
     * Cancels the operation running on the context connection. If it does not end in time, the connection is closed
     * (see {@link #scheduleCanceledExecutionAbort}).
     */
    public boolean cancelCurrentExecution(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBRBlockingObject block,
        @NotNull JDBCExecutionContext context,
        @Nullable Thread connectionThread
    ) throws DBException {
        Connection connection = context.getConnectionOrNull();
        if (connection == null) {
            return false;
        }
        if (isClosedQuietly(connection)) {
            // Already closed by scheduleCanceledExecutionAbort: nothing left to cancel on it
            return false;
        }
        scheduleCanceledExecutionAbort(monitor, block, context);
        try {
            return cancelCurrentExecution(connection, connectionThread);
        } catch (DBException e) {
            if (isClosedQuietly(connection)) {
                // The abort closed the connection while the driver was canceling: the operation ends anyway
                log.debug("Cancel skipped, the connection was closed meanwhile: " + e.getMessage());
                return false;
            }
            throw e;
        }
    }

    private static boolean isClosedQuietly(@NotNull Connection connection) {
        try {
            return connection.isClosed();
        } catch (SQLException e) {
            log.debug("Can't check whether the connection is closed: " + e.getMessage());
            return false;
        }
    }

    /**
     * Closes the physical connection if a canceled operation still waits on the driver after
     * {@link ModelPreferences#EXECUTE_CANCEL_CHECK_TIMEOUT} ("Close connection after timeout" in the connection
     * settings, Errors and timeouts; 0, the default, never closes it). Call it before asking the driver to cancel:
     * the cancel request itself may block on the same dead connection.
     * A canceled statement returns as soon as the server answers. When the network is gone (VPN dropped, NAT entry
     * expired) the driver waits on a socket that never answers, and so would every next statement on this connection.
     * Closing the connection makes the waiting call fail; the next execution reconnects
     * (see {@link DBExecUtils#tryExecuteRecover}).
     * Auto-commit connections only: closing a connection with an open transaction would roll it back.
     */
    public void scheduleCanceledExecutionAbort(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBRBlockingObject block,
        @NotNull JDBCExecutionContext context
    ) {
        int timeout = getContainer().getPreferenceStore().getInt(ModelPreferences.EXECUTE_CANCEL_CHECK_TIMEOUT);
        // The connection the operation runs on now: if the context reconnects meanwhile, the new one must stay
        Connection connection = context.getConnectionOrNull();
        if (timeout <= 0 || connection == null) {
            return;
        }
        AbstractJob abortJob = new AbstractJob("Abort canceled operation") {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor abortMonitor) {
                if (!CommonUtils.safeList(monitor.getActiveBlocks()).contains(block)) {
                    // The operation ended
                    return Status.OK_STATUS;
                }
                try {
                    if (!context.isAutoCommit()) {
                        return Status.OK_STATUS;
                    }
                } catch (DBException e) {
                    log.debug("Can't determine auto-commit state, connection is not aborted: " + e.getMessage());
                    return Status.OK_STATUS;
                }
                log.warn("Canceled operation did not end in " + timeout + "ms, closing connection '" +
                    context.getContextName() + "' of '" + getContainer().getName() + "'");
                try {
                    connection.abort(Runnable::run);
                } catch (Throwable e) {
                    // Not supported by the driver (JDBC 4.1): close it instead, within connection.close.timeout
                    log.debug("Error aborting connection: " + e.getMessage());
                    closeConnection(connection, context.getContextName(), false);
                }
                return Status.OK_STATUS;
            }
        };
        abortJob.setSystem(true);
        abortJob.schedule(timeout);
    }

    /////////////////////////////////////////////////
    // Certs

    @NotNull
    protected String saveCertificateToFile(@NotNull String rootCertProp) throws IOException {
        Path certPath = Files.createTempFile(
            DBWorkbench.getPlatform().getCertificateStorage().getStorageFolder(),
            getContainer().getDriver().getId() + "-" + getContainer().getId(),
            ".cert");
        Files.writeString(certPath, rootCertProp);
        trackTempFile(certPath);
        return certPath.toAbsolutePath().toString();
    }

    @NotNull
    protected String saveTrustStoreToFile(@NotNull byte[] trustStoreData) throws IOException {
        Path trustStorePath = Files.createTempFile(
            DBWorkbench.getPlatform().getCertificateStorage().getStorageFolder(),
            getContainer().getDriver().getId() + "-" + getContainer().getId(),
            ".jks");
        Files.write(trustStorePath, trustStoreData);
        trackTempFile(trustStorePath);
        return trustStorePath.toAbsolutePath().toString();
    }

    public void trackTempFile(@NotNull Path file) {
        if (this.tempFiles == null) {
            this.tempFiles = new ArrayList<>();
        }
        this.tempFiles.add(file);
    }

}
