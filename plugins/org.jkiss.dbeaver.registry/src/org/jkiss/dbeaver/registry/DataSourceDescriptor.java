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
package org.jkiss.dbeaver.registry;

import com.google.gson.JsonParseException;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.osgi.util.NLS;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.access.*;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspace;
import org.jkiss.dbeaver.model.auth.SMObjectType;
import org.jkiss.dbeaver.model.connection.*;
import org.jkiss.dbeaver.model.data.DBDDataFormatterProfile;
import org.jkiss.dbeaver.model.data.DBDFormatSettings;
import org.jkiss.dbeaver.model.data.DBDValueHandler;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.impl.SimpleExclusiveLock;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.model.impl.data.DefaultValueHandler;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.meta.PropertyLength;
import org.jkiss.dbeaver.model.navigator.DBNBrowseSettings;
import org.jkiss.dbeaver.model.net.*;
import org.jkiss.dbeaver.model.preferences.DBPPropertySource;
import org.jkiss.dbeaver.model.rm.RMProjectType;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProcessDescriptor;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRShellCommand;
import org.jkiss.dbeaver.model.secret.*;
import org.jkiss.dbeaver.model.sql.SQLDialectMetadata;
import org.jkiss.dbeaver.model.struct.DBSInstance;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectFilter;
import org.jkiss.dbeaver.model.struct.DBSObjectState;
import org.jkiss.dbeaver.model.virtual.DBVModel;
import org.jkiss.dbeaver.registry.driver.DriverDescriptor;
import org.jkiss.dbeaver.registry.formatter.DataFormatterProfile;
import org.jkiss.dbeaver.registry.internal.RegistryMessages;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.IVariableResolver;
import org.jkiss.dbeaver.runtime.properties.ObjectPropertyDescriptor;
import org.jkiss.dbeaver.runtime.properties.PropertyCollector;
import org.jkiss.dbeaver.runtime.ui.UIServiceShellCommands;
import org.jkiss.dbeaver.utils.DataSourceUtils;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.oauth.code.OAuthBrowserSession;

import java.io.StringReader;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.DateFormat;
import java.util.*;

/**
 * DataSourceDescriptor
 */
public class DataSourceDescriptor
    implements
    DBPDataSourceContainer,
    DBPImageProvider,
    DBPAdaptable,
    DBPStatefulObject,
    DBPRefreshableObject,
    DBSSecretObject {

    private static final Log log = Log.getLog(DataSourceDescriptor.class);

    public static final String CATEGORY_CONNECTIONS = "Connections";
    public static final String CATEGORY_SERVER = "Server";
    public static final String CATEGORY_DRIVER = "Driver";
    public static final String CATEGORY_DRIVER_FILES = "Driver Files";

    // Secret key prefix
    public static final String DATASOURCE_KEY_PREFIX = "/datasources/";

    @NotNull
    private final DBPDataSourceRegistry registry;
    @NotNull
    private final DBPDataSourceConfigurationStorage storage;
    @NotNull
    private DBPDataSourceOrigin origin;

    @NotNull
    private DBPDriver driver;
    @NotNull
    private final DBPDriver originalDriver;
    @Nullable
    private DBPDriverSubstitutionDescriptor driverSubstitution;
    @NotNull
    private DBPConnectionConfiguration connectionInfo;
    // Copy of connection info with resolved params (cache)
    private DBPConnectionConfiguration resolvedConnectionInfo;

    @NotNull
    private String id;
    private String name;
    private String description;
    // Password is saved in configuration
    private boolean savePassword;
    // Password is shared.
    // It will be saved in local configuration even if project uses secured storage
    private boolean sharedCredentials;
    // store original flag state to detect changes
    private transient boolean originalShareCredentials;
    @Nullable
    private transient List<DBSSecretValue> availableSharedCredentials;
    @Nullable
    private transient DBSSecretValue selectedSharedCredentials;
    // Keep revocation state until the connection is closed and its cached credentials can be safely cleared.
    transient boolean sharedCredentialsRevoked;

    private boolean connectionReadOnly;
    private boolean forceUseSingleConnection;
    private List<DBPDataSourcePermission> connectionModifyRestrictions;
    private final Map<String, FilterMapping> filterMap = new HashMap<>();
    private DBDDataFormatterProfile formatterProfile;
    @Nullable
    private DBPNativeClientLocation clientHome;
    @Nullable
    private String lockPasswordHash;
    @Nullable
    private DataSourceFolder folder;

    @NotNull
    private final DataSourcePreferenceStore preferenceStore;
    @NotNull
    private final Map<String, String> tags;
    @NotNull
    private final Map<String, Object> extensions;
    @NotNull
    private final Map<String, Map<Class<?>, Object>> extensionModels = new HashMap<>();
    @Nullable
    private DBPDataSource dataSource;
    @Nullable
    private String lastConnectionError;

    private boolean temporary;
    private boolean hidden;

    @NotNull
    private final DataSourceNavigatorSettings navigatorSettings;
    @NotNull
    private DBVModel virtualModel;
    private final boolean manageable;

    private boolean accessCheckRequired = true;

    private volatile boolean connectFailed = false;
    private volatile Date connectTime = null;
    private volatile boolean disposed = false;
    private volatile boolean connecting = false;
    @Nullable
    private volatile UUID connectionAuthId;

    private transient DBWNetworkHandler proxyHandler;
    private transient DBWTunnel tunnelHandler;

    // secrets resolved from secret controller
    private volatile boolean secretsResolved = false;
    // secrets resolved from secret controller and contains db creds (we may not have db creds in the case when we store only ssh)
    private volatile boolean secretsContainsDatabaseCreds = false;

    private transient final List<DBRProcessDescriptor> childProcesses = new ArrayList<>();
    private transient final List<DBPDataSourceTask> users = new ArrayList<>();
    private transient String clientApplicationName;

    private transient final DBPExclusiveResource exclusiveLock = new SimpleExclusiveLock();

    public DataSourceDescriptor(
        @NotNull DBPDataSourceRegistry registry,
        @NotNull String id,
        @NotNull DBPDriver driver,
        @NotNull DBPConnectionConfiguration connectionInfo) {
        this(registry, ((DataSourceRegistry<?>) registry).getDefaultStorage(), DataSourceOriginLocal.INSTANCE, id, driver, connectionInfo);
    }

    public DataSourceDescriptor(
        @NotNull DBPDataSourceRegistry registry,
        @NotNull DBPDataSourceConfigurationStorage storage,
        @NotNull DBPDataSourceOrigin origin,
        @NotNull String id,
        @NotNull DBPDriver driver,
        @NotNull DBPConnectionConfiguration connectionInfo
    ) {
        this(registry, storage, origin, id, driver, driver, connectionInfo);
    }

    public DataSourceDescriptor(
        @NotNull DBPDataSourceRegistry registry,
        @NotNull DBPDataSourceConfigurationStorage storage,
        @NotNull DBPDataSourceOrigin origin,
        @NotNull String id,
        @NotNull DBPDriver originalDriver,
        @NotNull DBPDriver substitutedDriver,
        @NotNull DBPConnectionConfiguration connectionInfo
    ) {
        this.registry = registry;
        this.storage = storage;
        this.origin = origin;
        this.manageable = storage.isDefault();
        this.id = id;
        this.originalDriver = originalDriver;
        this.driver = substitutedDriver;
        this.connectionInfo = connectionInfo;
        this.tags = new LinkedHashMap<>();
        this.extensions = new LinkedHashMap<>();
        this.preferenceStore = new DataSourcePreferenceStore(registry.getPreferenceStore(), this);
        this.virtualModel = new DBVModel(this);
        this.navigatorSettings = new DataSourceNavigatorSettings(DataSourceNavigatorSettings.getDefaultSettings());
        this.forceUseSingleConnection = driver.isSingleConnection();
    }

    // Copy constructor
    public DataSourceDescriptor(@NotNull DataSourceDescriptor source, @NotNull DBPDataSourceRegistry registry) {
        this(source, registry, true);
    }

    /**
     * Copies datasource configuration
     *
     * @param setDefaultStorage sets storage to default (in order to allow connection copy-paste with following save in default configuration)
     */
    public DataSourceDescriptor(@NotNull DataSourceDescriptor source, @NotNull DBPDataSourceRegistry registry, boolean setDefaultStorage) {
        this.registry = registry;
        this.storage = setDefaultStorage ? ((DataSourceRegistry<?>) registry).getDefaultStorage() : source.storage;
        this.origin = source.origin;
        this.manageable = setDefaultStorage && ((DataSourceRegistry<?>) registry).getDefaultStorage().isDefault();
        this.accessCheckRequired = manageable;
        this.id = source.id;
        this.name = source.name;
        this.description = source.description;
        this.savePassword = source.savePassword;
        this.sharedCredentials = source.sharedCredentials;
        this.sharedCredentialsRevoked = source.sharedCredentialsRevoked;
        this.originalShareCredentials = this.sharedCredentials;
        this.navigatorSettings = new DataSourceNavigatorSettings(source.navigatorSettings);
        if (navigatorSettings.isUserSettings()) {
            navigatorSettings.setOriginalSettings(source.getOriginalNavigatorSettings());
        }
        this.connectionReadOnly = source.connectionReadOnly;
        this.forceUseSingleConnection = source.forceUseSingleConnection;
        this.driver = source.driver;
        this.originalDriver = source.originalDriver;
        this.driverSubstitution = source.driverSubstitution;
        this.clientHome = source.clientHome;

        this.connectionModifyRestrictions = source.connectionModifyRestrictions == null ? null : new ArrayList<>(source.connectionModifyRestrictions);

        this.connectionInfo = new DBPConnectionConfiguration(source.connectionInfo);
        if (sharedCredentialsRevoked) {
            clearRevokedSharedCredentials();
        }
        for (Map.Entry<String, FilterMapping> fe : source.filterMap.entrySet()) {
            this.filterMap.put(fe.getKey(), new FilterMapping(fe.getValue()));
        }
        this.lockPasswordHash = source.lockPasswordHash;
        if (source.getRegistry() == registry) {
            this.folder = source.folder;
        } else if (source.folder != null) {
            // Cross-registry copy
            this.folder = (DataSourceFolder) registry.getFolder(source.folder.getFolderPath());
        }

        this.tags = new LinkedHashMap<>(source.tags);
        this.extensions = new LinkedHashMap<>(source.extensions);
        this.preferenceStore = new DataSourcePreferenceStore(this);
        this.preferenceStore.setProperties(source.preferenceStore.getProperties());
        this.preferenceStore.setDefaultProperties(source.preferenceStore.getDefaultProperties());

        if (source.formatterProfile == null || source.formatterProfile.getProfileName().equals(source.getId())) {
            this.formatterProfile = null;
        } else {
            this.formatterProfile = new DataFormatterProfile(source.formatterProfile.getProfileName(), preferenceStore);
        }

        this.virtualModel = new DBVModel(this, source.virtualModel);
    }


    public boolean isDisposed() {
        return disposed;
    }

    public void dispose() {
        if (disposed) {
            log.warn("Dispose of already disposed data source");
            return;
        }
        synchronized (users) {
            users.clear();
        }
        this.virtualModel.dispose();
        disposed = true;
    }

    @NotNull
    @Override
    @Property(name = "ID", viewable = false, order = 0)
    public String getId() {
        return id;
    }

    public void setId(@NotNull String id) {
        this.id = id;
    }

    @NotNull
    @Override
    public DBPDriver getDriver() {
        return driver;
    }

    @Nullable
    @Override
    public DBPDriverSubstitutionDescriptor getDriverSubstitution() {
        return driverSubstitution;
    }

    @Override
    public void setDriverSubstitution(@Nullable DBPDriverSubstitutionDescriptor driverSubstitution) {
        this.driverSubstitution = driverSubstitution;
    }

    @NotNull
    public DBPDriver getOriginalDriver() {
        return originalDriver;
    }

    @NotNull
    @Override
    public DBPDataSourceConfigurationStorage getConfigurationStorage() {
        return storage;
    }

    @Property(viewable = true, order = 3)
    @NotNull
    @Override
    public DBPDataSourceOrigin getOrigin() {
        if (origin instanceof DataSourceOriginLazy dsoLazy) {
            DBPDataSourceOrigin realOrigin;
            try {
                realOrigin = dsoLazy.resolveRealOrigin();
            } catch (DBException e) {
                log.debug("Error reading datasource origin", e);
                realOrigin = null;
            }
            if (realOrigin != null) {
                this.origin = realOrigin;
            } else {
                // Do not replace source origin config.
                // Possibly different product/config and origin is not available for now.
                return DataSourceOriginLocal.INSTANCE;
            }
        }
        return origin;
    }

    @NotNull
    DBPDataSourceOrigin getOriginSource() {
        return origin;
    }

    public void setDriver(@NotNull DriverDescriptor driver) {
        this.driver = driver;
        this.forceUseSingleConnection = driver.isSingleConnection();
    }

    @NotNull
    @Override
    public DBPConnectionConfiguration getConnectionConfiguration() {
        return connectionInfo;
    }

    public void setConnectionInfo(@NotNull DBPConnectionConfiguration connectionInfo) {
        this.connectionInfo = connectionInfo;
    }

    @NotNull
    @Override
    public DBPConnectionConfiguration getActualConnectionConfiguration() {
        return this.resolvedConnectionInfo != null ? this.resolvedConnectionInfo : this.connectionInfo;
    }

    @NotNull
    @Override
    public DataSourceNavigatorSettings getNavigatorSettings() {
        return navigatorSettings;
    }

    @NotNull
    public DataSourceNavigatorSettings getOriginalNavigatorSettings() {
        return (DataSourceNavigatorSettings) navigatorSettings.getOriginalSettings();
    }

    public void setNavigatorSettings(@NotNull DBNBrowseSettings copyFrom) {
        getOriginalNavigatorSettings().copyFrom(copyFrom);
    }

    @NotNull
    @Override
    @Property(viewable = true, order = 1)
    public String getName() {
        return name;
    }

    public void setName(@NotNull String name) {
        this.name = name;
    }

    @Nullable
    @Override
    @Property(viewable = true, length = PropertyLength.MULTILINE, order = 2)
    public String getDescription() {
        return description;
    }

    public boolean isSavePassword() {
        return savePassword;
    }

    @Override
    public void setSavePassword(boolean savePassword) {
        this.savePassword = savePassword;
    }

    public boolean isCredentialsSaved() throws DBException {
        if (!getProject().isUseSecretStorage()) {
            return savePassword;
        }
        resolveSecretsIfNeeded();

        if (isSharedCredentials() && !isSharedCredentialsSelected()) {
            return false;
        }

        if (secretsResolved && secretsContainsDatabaseCreds) {
            return true;
        }
        if (savePassword) {
            // Check actual credentials
            // They may be ready if we are in test connection mode
            DBAAuthCredentials authCreds = getConnectionConfiguration().getAuthModel().loadCredentials(this, getConnectionConfiguration());
            return authCreds.isComplete();
        }
        return false;
    }

    @Override
    public boolean isSharedCredentials() {
        return sharedCredentials;
    }

    @Override
    public boolean isSharedCredentialsRevoked() {
        return sharedCredentialsRevoked;
    }

    //ignore changed store type
    public void forceSetSharedCredentials(boolean sharedCredentials) {
        if (sharedCredentials) {
            sharedCredentialsRevoked = false;
        }
        this.sharedCredentials = sharedCredentials;
        this.originalShareCredentials = sharedCredentials;
    }

    @Override
    public void setSharedCredentials(boolean sharedCredentials) {
        if (sharedCredentials) {
            sharedCredentialsRevoked = false;
        } else if (this.sharedCredentials) {
            sharedCredentialsRevoked = true;
            if (!isConnected()) {
                clearRevokedSharedCredentials();
            }
        }
        this.sharedCredentials = sharedCredentials;
    }

    @Override
    public boolean isConnectionReadOnly() {
        return connectionReadOnly;
    }

    @Override
    public void setConnectionReadOnly(boolean connectionReadOnly) {
        this.connectionReadOnly = connectionReadOnly;
    }

    @Override
    public boolean hasModifyPermission(@NotNull DBPDataSourcePermission permission) {
        if ((permission == DBPDataSourcePermission.PERMISSION_EDIT_DATA ||
            permission == DBPDataSourcePermission.PERMISSION_EDIT_METADATA) && connectionReadOnly) {
            return false;
        }
        if (CommonUtils.isEmpty(connectionModifyRestrictions)) {
            return getConnectionConfiguration().getConnectionType().hasModifyPermission(permission);
        } else {
            return !connectionModifyRestrictions.contains(permission);
        }
    }

    @NotNull
    @Override
    public List<DBPDataSourcePermission> getModifyPermission() {
        if (CommonUtils.isEmpty(this.connectionModifyRestrictions)) {
            return Collections.emptyList();
        } else {
            return new ArrayList<>(this.connectionModifyRestrictions);
        }
    }

    @Override
    public void setModifyPermissions(@Nullable Collection<DBPDataSourcePermission> permissions) {
        if (CommonUtils.isEmpty(permissions)) {
            this.connectionModifyRestrictions = null;
        } else {
            this.connectionModifyRestrictions = new ArrayList<>(permissions);
        }
    }

    @Override
    public boolean isDefaultAutoCommit() {
        Boolean bootstrapAutoCommit = connectionInfo.getBootstrap().getDefaultAutoCommit();
        if (bootstrapAutoCommit != null) {
            return bootstrapAutoCommit;
        } else {
            return getConnectionConfiguration().getConnectionType().isAutocommit();
        }
    }

    public void resetAllSecrets() {
        this.secretsResolved = false;
        this.secretsContainsDatabaseCreds = false;
        this.availableSharedCredentials = null;
        this.selectedSharedCredentials = null;
        // we need to reset username and password for connection that are not connected to database
        // in some cases, when connection is established, username is needed (e.g. retrieving current user info in Cubrid)
        if ((sharedCredentials || sharedCredentialsRevoked) && !isConnected()) {
            // For shared credentials reset cache also
            if (sharedCredentialsRevoked) {
                clearRevokedSharedCredentials();
            } else {
                connectionInfo.setUserName(null);
                connectionInfo.setUserPassword(null);
            }
        }
    }

    private void clearRevokedSharedCredentials() {
        connectionInfo.setUserName(null);
        connectionInfo.setUserPassword(null);
        connectionInfo.setAuthProperties(null);
        savePassword = false;
        sharedCredentialsRevoked = false;
    }

    @Nullable
    @Override
    public DBPTransactionIsolation getActiveTransactionsIsolation() {
        if (dataSource != null && dataSource.hasDefaultInstance()) {
            DBSInstance defaultInstance = dataSource.getDefaultInstance();
            DBCTransactionManager txnManager = DBUtils.getTransactionManager(DBUtils.getDefaultContext(defaultInstance, false));
            if (txnManager != null) {
                try {
                    return txnManager.getTransactionIsolation();
                } catch (DBCException e) {
                    log.debug("Can't determine isolation level", e);
                    return null;
                }
            }
        }
        return null;
    }

    @Override
    public Integer getDefaultTransactionsIsolation() {
        return connectionInfo.getBootstrap().getDefaultTransactionIsolation();
    }

    @Override
    public boolean isExtraMetadataReadEnabled() {
        return !preferenceStore.getBoolean(ModelPreferences.META_DISABLE_EXTRA_READ);
    }

    public Collection<FilterMapping> getObjectFilters() {
        return filterMap.values();
    }

    @Nullable
    @Override
    public DBSObjectFilter getObjectFilter(Class<?> type, @Nullable DBSObject parentObject, boolean firstMatch) {
        FilterMapping filterMapping = getFilterMapping(type, parentObject, firstMatch);
        if (filterMapping != null) {
            return filterMapping.getFilter(parentObject, firstMatch);
        }
        return null;
    }

    @Nullable
    private FilterMapping getFilterMapping(@NotNull Class<?> type, @Nullable DBSObject parentObject, boolean firstMatch) {
        if (filterMap.isEmpty()) {
            return null;
        }
        // Test all interfaces
        for (Class<?> testType : type.getInterfaces()) {
            FilterMapping filterMapping = getTypeFilterMapping(parentObject, firstMatch, testType);
            if (filterMapping != null) {
                return filterMapping;
            }
        }
        // Test all super classes
        for (Class<?> testType = type; testType != null; testType = testType.getSuperclass()) {
            FilterMapping filterMapping = getTypeFilterMapping(parentObject, firstMatch, testType);
            if (filterMapping != null) {
                return filterMapping;
            }
        }

        return null;
    }

    private FilterMapping getTypeFilterMapping(@Nullable DBSObject parentObject, boolean firstMatch, Class<?> testType) {
        FilterMapping filterMapping = filterMap.get(testType.getName());
        DBSObjectFilter filter;
        if (filterMapping == null) {
            // Try to find using interfaces and superclasses
            for (Class<?> it : testType.getInterfaces()) {
                filterMapping = filterMap.get(it.getName());
                if (filterMapping != null) {
                    filter = filterMapping.getFilter(parentObject, firstMatch);
                    if (filter != null && (firstMatch || filter.isEnabled())) return filterMapping;
                }
            }
        }
        if (filterMapping != null) {
            filter = filterMapping.getFilter(parentObject, firstMatch);
            if (filter != null && (firstMatch || filter.isEnabled())) {
                return filterMapping;
            }
        }
        return null;
    }

    @Override
    public void setObjectFilter(@NotNull Class<?> type, @Nullable DBSObject parentObject, @Nullable DBSObjectFilter filter) {
        FilterMapping filterMapping = getFilterMapping(type, parentObject, true);
        if (filterMapping != null) {
            // Update filter
            if (parentObject == null) {
                filterMapping.globalFilter = filter;
            } else {
                filterMapping.customFilters.put(FilterMapping.getFilterContainerUniqueID(parentObject), filter);
            }
        } else {
            setObjectFilter(type.getName(), toObjectID(parentObject), filter);
        }
    }

    @Nullable
    protected String toObjectID(@Nullable DBSObject parentObject) {
        return parentObject == null ? null : FilterMapping.getFilterContainerUniqueID(parentObject);
    }

    @Nullable
    @Override
    public String getClientApplicationName() {
        return this.clientApplicationName;
    }

    @Override
    public void setClientApplicationName(@NotNull String applicationName) {
        this.clientApplicationName = applicationName;
    }

    protected void clearFilters() {
        filterMap.clear();
    }

    protected void setObjectFilter(@NotNull String typeName, @Nullable String objectID, @Nullable DBSObjectFilter filter) {
        FilterMapping filterMapping = filterMap.get(typeName);
        if (filterMapping == null) {
            filterMapping = new FilterMapping(typeName);
            filterMap.put(typeName, filterMapping);
        }
        if (objectID == null) {
            filterMapping.globalFilter = filter;
        } else {
            filterMapping.customFilters.put(objectID, filter);
        }
    }

    @Override
    @NotNull
    public DBVModel getVirtualModel() {
        return virtualModel;
    }

    public boolean hasSharedVirtualModel() {
        return !CommonUtils.equalObjects(virtualModel.getId(), getId());
    }

    public void setVirtualModel(@NotNull DBVModel virtualModel) {
        this.virtualModel.dispose();

        if (virtualModel.getId().equals(getId())) {
            // DS-specific model
            this.virtualModel = virtualModel;
            this.virtualModel.setDataSourceContainer(this);
        } else {
            // Shared model
            this.virtualModel = new DBVModel(this, virtualModel);
            this.virtualModel.setId(virtualModel.getId());
        }
    }

    @Nullable
    @Override
    public DBPNativeClientLocation getClientHome() {
        if (clientHome == null && !CommonUtils.isEmpty(connectionInfo.getClientHomeId())) {
            this.clientHome = DBUtils.findObject(driver.getNativeClientLocations(), connectionInfo.getClientHomeId());
        }
        return clientHome;
    }

    @NotNull
    @Override
    public DBWNetworkHandler[] getActiveNetworkHandlers() {
        if (proxyHandler == null && tunnelHandler == null) {
            return new DBWNetworkHandler[0];
        }
        return proxyHandler == null ?
            new DBWNetworkHandler[]{tunnelHandler} :
            tunnelHandler == null ?
                new DBWNetworkHandler[]{proxyHandler} :
                new DBWNetworkHandler[]{proxyHandler, tunnelHandler};
    }

    @NotNull
    DBPDataSourceConfigurationStorage getStorage() {
        return storage;
    }

    public boolean isDetached() {
        return hidden || temporary;
    }

    public boolean isManageable() {
        return manageable;
    }

    @Override
    public boolean isAccessCheckRequired() {
        return isManageable() && accessCheckRequired;
    }

    public void setAccessCheckRequired(boolean accessCheckRequired) {
        this.accessCheckRequired = accessCheckRequired;
    }

    @Override
    public boolean isProvided() {
        return !storage.isDefault();
    }

    @Override
    public boolean isExternallyProvided() {
        return getOrigin().isDynamic();
    }

    @Override
    public boolean isTemporary() {
        return temporary;
    }

    @Override
    public void setTemporary(boolean temporary) {
        this.temporary = temporary;
    }

    @Override
    public boolean isHidden() {
        return hidden;
    }

    public void setHidden(boolean hidden) {
        this.hidden = hidden;
    }

    @Override
    public DBSObject getParentObject() {
        return null;
    }

    @Override
    public DBSObject refreshObject(@NotNull DBRProgressMonitor monitor)
        throws DBException {
        if (dataSource instanceof DBPRefreshableObject refreshableObject) {
            dataSource = (DBPDataSource) refreshableObject.refreshObject(monitor);
        } else {
            this.reconnect(monitor, false);
        }

        getRegistry().notifyDataSourceListeners(new DBPEvent(
            DBPEvent.Action.OBJECT_UPDATE,
            DataSourceDescriptor.this));

        return this;
    }

    @Override
    public void setDescription(@Nullable String description) {
        this.description = description;
    }

    @Nullable
    public Date getConnectTime() {
        return connectTime;
    }

    @NotNull
    @Override
    public SQLDialectMetadata getScriptDialect() {
        return driver.getScriptDialect();
    }

    public boolean isLocked() {
        return !CommonUtils.isEmpty(lockPasswordHash);
    }

    @Nullable
    public String getLockPasswordHash() {
        return lockPasswordHash;
    }

    void setLockPasswordHash(@Nullable String lockPasswordHash) {
        this.lockPasswordHash = lockPasswordHash;
    }

    @Nullable
    @Override
    public DBPDataSource getDataSource() {
        return dataSource;
    }

    @Nullable
    @Override
    public DataSourceFolder getFolder() {
        return folder;
    }

    @Override
    public void setFolder(@Nullable DBPDataSourceFolder folder) {
        this.folder = (DataSourceFolder) folder;
    }

    @Override
    public boolean isPersisted() {
        return true;
    }

    @NotNull
    @Override
    public DBPDataSourceRegistry getRegistry() {
        return registry;
    }

    @NotNull
    @Override
    public DBPProject getProject() {
        return registry.getProject();
    }

    @Override
    public boolean persistConfiguration(boolean forcePersistSecrets) {
        try {
            registry.updateDataSource(this, forcePersistSecrets);
        } catch (DBException e) {
            DBWorkbench.getPlatformUI().showError(
                RegistryMessages.data_source_update_error_title, RegistryMessages.data_source_update_error_message, e);
            return false;
        }

        Throwable lastError = registry.getLastError();
        if (lastError != null) {
            DBWorkbench.getPlatformUI().showError(
                RegistryMessages.data_source_save_error_title, RegistryMessages.data_source_save_error_message, lastError);
            return false;
        }

        return true;
    }

    boolean persistSecretIfNeeded(boolean force, boolean isNewDataSource) throws DBException {
        if (isDetached()) {
            // Do not save secrets for hidden or temporary datasources
            return false;
        }

        if (shouldRemoveExistsSecrets()) {
            DBSSecretController secretController = DBSSecretController.getProjectSecretController(getProject());
            secretController.deleteObjectSecrets(this);
            this.originalShareCredentials = isSharedCredentials();
        }
        // Save only if secrets were already resolved or it is a new connection
        if ((secretsResolved || force) && getProject().isUseSecretStorage()) {
            DBSSecretController secretController = DBSSecretController.getProjectSecretController(getProject());
            persistSecrets(secretController, isNewDataSource);
        }
        return true;
    }

    void removeSecretIfNeeded() throws DBException {
        // Delete secrets (on connection delete)
        if (getProject().isUseSecretStorage()) {
            DBSSecretController secretController = DBSSecretController.getProjectSecretController(getProject());
            secretController.deleteObjectSecrets(this);
        }
    }

    @Override
    public void persistSecrets(@NotNull DBSSecretController secretController) throws DBException {
        persistSecrets(secretController, false);
    }

    //TODO move secret management logic to separate service
    void persistSecrets(DBSSecretController secretController, boolean isNewDataSource) throws DBException {
        if (!CommonUtils.isBitSet(
            secretController.getSupportedFeatures(),
            isSharedCredentials() ? DBSSecretController.FEATURE_SHARED_SECRETS_EDIT : DBSSecretController.FEATURE_PRIVATE_SECRETS_EDIT)
        ) {
            // Secret edit disabled
            log.debug("Secret save is disabled in secret controller. Auth settings won't be saved.");
            return;
        }

        var secret = saveToSecret();
        if (!isSharedCredentials()) {
            // Do not persist empty secrets for new datasources
            // If secret controller is external then it may take quite a time + may cause errors because of missing secret
            if (!isNewDataSource || secret != null) {
                secretController.setPrivateSecretValue(this, new DBSSecretValue(getSecretValueId(), "", secret));
            }
            secretsResolved = true;
        } else {
            if (selectedSharedCredentials != null) {
                String subjectId = DataSourceUtils.getSubjectFromSecret(selectedSharedCredentials);
                var selectedSharedCredentialsCopy = selectedSharedCredentials;
                selectedSharedCredentialsCopy.setValue(secret);
                try {
                    secretController.setSubjectSecretValue(subjectId, this,
                        new DBSSecretValue(subjectId, getSecretValueId(), "", secret));
                    //the list of available secrets has changed, force update
                    resetAllSecrets();
                    // to resave current secret without additional click in UI
                    setSelectedSharedCredentials(selectedSharedCredentialsCopy);
                } catch (DBException e) {
                    throw new DBException("Cannot set team '" + subjectId + "' credentials: " + e.getMessage(), e);
                }
            }
        }
    }

    /**
     * this method always forcibly updates available secrets and should always return actual secrets,
     * to get secrets using cache use {@link #listSharedCredentialFromCache}
     */
    @NotNull
    public synchronized List<DBSSecretValue> listSharedCredentials() throws DBException {
        if (!isSharedCredentials()) {
            return List.of();
        }
        resetAllSecrets();
        resolveSecretsIfNeeded();
        if (availableSharedCredentials == null) {
            this.availableSharedCredentials = List.of();
        }
        return availableSharedCredentials;
    }

    /**
     * returns secrets from the cache or reads them if they do not exist, may contain outdated secrets
     */
    private synchronized List<DBSSecretValue> listSharedCredentialFromCache() throws DBException {
        if (availableSharedCredentials != null) {
            return availableSharedCredentials;
        }
        return listSharedCredentials();
    }

    @Nullable
    public DBSSecretValue getSelectedSharedCredentials() {
        return selectedSharedCredentials;
    }

    @Override
    public synchronized void setSelectedSharedCredentials(@NotNull DBSSecretValue secretValue) {
        this.selectedSharedCredentials = secretValue;
        loadFromSecret(this.selectedSharedCredentials.getValue());
    }

    @Override
    public synchronized boolean isSharedCredentialsSelected() {
        return selectedSharedCredentials != null;
    }

    private boolean shouldRemoveExistsSecrets() {
        return isSharedCredentials() != originalShareCredentials;
    }

    @Override
    public void resolveSecrets(@NotNull DBSSecretController secretController) throws DBException {
        if (!isSharedCredentials()) {
            // try to load private user credentials
            String secretValue = secretController.getPrivateSecretValue(getSecretValueId());
            loadFromSecret(secretValue);
            if (secretValue == null && !DBWorkbench.isDistributed()) {
                // Backward compatibility
                loadFromLegacySecret(secretController);
            }
        } else {
            this.availableSharedCredentials = secretController.discoverCurrentUserSecrets(this);
            if (this.availableSharedCredentials.size() == 1) {
                setSelectedSharedCredentials(availableSharedCredentials.getFirst());
            }
        }

        secretsResolved = true;
    }

    @Override
    public boolean isConnected() {
        return dataSource != null && !connecting;
    }

    @Override
    public boolean isConnecting() {
        return connecting;
    }

    @Nullable
    @Override
    public String getConnectionError() {
        return lastConnectionError;
    }

    @Nullable
    @Override
    public UUID getConnectionAuthId() {
        return connectionAuthId;
    }

    @Override
    public boolean connectWithCredentials(
        @NotNull DBRProgressMonitor monitor, @NotNull DBPAuthInfo credentials, @NotNull UUID authId
    ) throws DBException {
        if (isSharedCredentials()) {
            throw new DBException("Explicit credentials are unavailable for shared authentication");
        }
        if (connectionInfo.getConfigurationType() != DBPDriverConfigurationType.MANUAL) {
            throw new DBException("Explicit credentials require a host-based database connection");
        }
        if (credentials instanceof DBPAuthInfo.OAuth oauth) {
            try (var ignored = OAuthBrowserSession.bind(oauth.getBrowser())) {
                return connect(monitor, true, credentials, authId);
            }
        }
        if ((!(credentials instanceof DBPAuthInfo.Model model) || AuthModelDatabaseNative.ID.equals(model.getModelId()))
            && CommonUtils.isEmpty(credentials.getUserPassword()) && !getDriver().isAllowsEmptyPassword()) {
            throw new DBException("A password is required for this database connection");
        }
        return connect(monitor, true, credentials, authId);
    }

    @Override
    public boolean connect(@NotNull DBRProgressMonitor monitor, boolean initialize, boolean reflect) throws DBException {
        return connect(monitor, initialize, null, null);
    }

    private boolean connect(
        @NotNull DBRProgressMonitor monitor, boolean initialize, @Nullable DBPAuthInfo credentials, @Nullable UUID authId
    ) throws DBException {
        boolean detachedProcess = DBWorkbench.getPlatform().getApplication().isDetachedProcess();
        // A browser submission can race with a normal Desktop connect. Reserve only the state transition.
        synchronized (this) {
            if (connecting || dataSource != null) {
                return false;
            }
            connecting = true;
        }
        boolean succeeded = false;
        try {
            getDriver().validateFilesPresence(monitor, this);
            if (monitor.isCanceled()) {
                return false;
            }

            if (credentials == null) {
                this.dataSource = openConnectionDetached(monitor, detachedProcess);
            }
            succeeded = this.dataSource != null;
            if (!succeeded) {
                if (!detachedProcess) {
                    updateDataSourceObject(succeeded, DBPEvent.Action.BEFORE_CONNECT);
                }

                try {
                    // Open local connection
                    succeeded = connect0(monitor, initialize, credentials);
                    if (succeeded) {
                        connectionAuthId = authId;
                    }
                } finally {
                    if (!succeeded && credentials != null) {
                        resolvedConnectionInfo = null;
                    }
                    if (!detachedProcess) {
                        updateDataSourceObject(succeeded, DBPEvent.Action.AFTER_CONNECT);
                    }
                }
            }

            return succeeded;
        }
        finally {
            connecting = false;

            if (!detachedProcess) {
                updateDataSourceObject(succeeded, DBPEvent.Action.OBJECT_UPDATE);
            }
        }
    }

    @Nullable
    protected DBPDataSource openConnectionDetached(@NotNull DBRProgressMonitor monitor, boolean detachedProcess) throws DBException {
        return null;
    }

    private void applyModelCredentials(@NotNull DBPAuthInfo.Model input, @Nullable String configuredUserName) throws DBException {
        var descriptor = DBAuthUtils.getRemoteCredentialsModel(this, resolvedConnectionInfo);
        if (descriptor == null || !descriptor.getId().equals(input.getModelId())) {
            throw new DBException("Database authentication model changed or requires interaction");
        }
        var target = new DBPConnectionConfiguration(resolvedConnectionInfo);
        var model = descriptor.getInstance();
        if (model instanceof AuthModelDatabaseNative<?> nativeModel && nativeModel.isUserNameApplicable()) {
            // Keep the configured login when an optional username field is left empty.
            resolvedConnectionInfo.setUserName(configuredUserName);
        }
        var credentials = model.loadCredentials(this, resolvedConnectionInfo);
        var source = new PropertyCollector(credentials, false);
        source.collectProperties(false);
        var mode = readAuthMode(source, credentials);
        try {
            var fields = DBAuthUtils.getRemoteCredentialFields(model, resolvedConnectionInfo, source);
            var values = input.getProperties();
            if (fields.isEmpty() || fields.size() != values.size()
                || fields.stream().anyMatch(field -> !values.containsKey(field.getId()))) {
                throw new DBException("Unexpected database credential fields");
            }
            for (var field : fields) {
                String value = values.get(field.getId());
                if (!field.isPassword() && value.isBlank()) {
                    if (DBAuthUtils.isRemoteCredentialRequired(field, credentials)) {
                        throw new DBException("Missing required database credential");
                    }
                    continue; // Preserve configured properties when no override was supplied.
                }
                Object typed = value;
                if (field.isBoolean()) {
                    if (!"true".equals(value) && !"false".equals(value)) {
                        throw new DBException("Invalid boolean credential property");
                    }
                    typed = Boolean.valueOf(value);
                } else if (field.getDataType().isEnum() || field.hasListValueProvider()) {
                    var options = field.getPossibleValues(credentials);
                    if (options == null) {
                        throw new DBException("Unavailable credential options");
                    }
                    typed = Arrays.stream(options)
                        .filter(option -> value.equals(option instanceof Enum<?> item ? item.name() : option))
                        .findFirst().orElseThrow();
                }
                field.writeValue(credentials, typed);
            }
        } catch (ReflectiveOperationException | RuntimeException | IllegalAccessError e) {
            // Setter failures may contain the submitted value.
            throw new DBException("Cannot apply database credentials");
        }
        if (!mode.equals(readAuthMode(source, credentials))) {
            throw new DBException("Database authentication mode changed");
        }
        if (!credentials.isComplete()) {
            throw new DBException("Incomplete database credentials");
        }
        model.provideCredentials(this, resolvedConnectionInfo, credentials);
        if (!DBAuthUtils.hasSameRemoteTarget(target, resolvedConnectionInfo)) {
            throw new DBException("Database connection settings changed");
        }
        var resolved = DBAuthUtils.getRemoteCredentialsModel(this, resolvedConnectionInfo);
        if (resolved == null || !resolved.getId().equals(input.getModelId())) {
            throw new DBException("Database authentication mode changed");
        }
        // Models can serialize a selector under a different configuration key.
        if (!mode.isEmpty() && !mode.equals(readAuthMode(source, model.loadCredentials(this, resolvedConnectionInfo)))) {
            throw new DBException("Database authentication mode changed");
        }
    }

    @NotNull
    private static Map<String, Object> readAuthMode(
        @NotNull DBPPropertySource source, @NotNull DBAAuthCredentials credentials
    ) throws DBException {
        Map<String, Object> values = new HashMap<>();
        try {
            for (var field : source.getProperties()) {
                if (field instanceof ObjectPropertyDescriptor property && property.isAuthMode()) {
                    values.put(property.getId(), property.readValue(credentials, null, false));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new DBException("Cannot verify database authentication mode");
        }
        return values;
    }

    private boolean connect0(
        @NotNull DBRProgressMonitor monitor, boolean initialize, @Nullable DBPAuthInfo credentials
    ) throws DBException {
        log.debug("Connect with '" + getName() + "' (" + getId() + ")");

        resolveSecretsIfNeeded();

        String forceSecretId = getPreferenceStore().getString(DBPConnectionConfiguration.PROP_SECRET_SUBJECT_ID);
        if (isSharedCredentials() && (!isSharedCredentialsSelected() || CommonUtils.isNotEmpty(forceSecretId))) {
            var sharedCreds = listSharedCredentialFromCache();
            if (CommonUtils.isNotEmpty(forceSecretId)) {
                DBSSecretValue found = null;
                for (DBSSecretValue secret : sharedCreds) {
                    if (forceSecretId.equals(secret.getSubjectId())) {
                        log.debug("Shared credentials forced by preference - use: " + secret.getDisplayName());
                        found = secret;
                        break;
                    }
                }
                if (found == null) {
                    throw new DBException("Shared credentials with subject ID '" + forceSecretId + "' not found");
                }
                setSelectedSharedCredentials(found);
            } else if (!CommonUtils.isEmpty(sharedCreds)) {
                log.debug("Shared credentials not selected - use first one: " + sharedCreds.getFirst().getDisplayName());
                setSelectedSharedCredentials(sharedCreds.getFirst());
                monitor.subTask("Use first available shared credentials");
            } else {
                log.debug("Shared credentials not found - attempt to connect as is");
            }
        }

        resolvedConnectionInfo = credentials == null
            ? new DBPConnectionConfiguration(connectionInfo)
            : DBPConnectionConfiguration.copyWithIndependentRuntimeAttributes(connectionInfo);
        if (credentials != null) {
            resolvedConnectionInfo.getRuntimeAttribute().clear();
        }
        // Update auth properties if possible
        lastConnectionError = null;
        try {
            processEvents(monitor, DBPConnectionEventType.BEFORE_CONNECT);

            // 1. Get credentials from origin
            boolean authProvidedFromOrigin = false;
            DBPDataSourceOrigin dsOrigin = getOrigin();
            if (credentials == null && dsOrigin instanceof DBACredentialsProvider cp) {
                String originID = dsOrigin.getType() +
                    (dsOrigin.getSubType() == null ? "" : ("/" + dsOrigin.getSubType()));
                monitor.beginTask("Read auth parameters from " + originID, 1);
                try {
                    authProvidedFromOrigin = cp.provideAuthParameters(monitor, this, resolvedConnectionInfo);
                    if (authProvidedFromOrigin) {
                        log.debug("Auth parameters were provided by origin " + originID);
                    }
                } finally {
                    monitor.done();
                }
            }
            resolvePropertiesFromProfile();

            if (credentials instanceof DBPAuthInfo.OAuth) {
                // Retain the configured OAuth client, URL and mode. No fields come from the browser.
                if (dsOrigin instanceof DBACredentialsProvider || registry.getAuthCredentialsProvider() != null) {
                    throw new DBException("External credentials are unavailable for browser authentication");
                }
            } else if (credentials != null) {
                // rebuild the URL without credentials so cached parameters cannot override the form
                String configuredUserName = resolvedConnectionInfo.getUserName();
                resolvedConnectionInfo.setUrl(null);
                resolvedConnectionInfo.setUserName(null);
                resolvedConnectionInfo.setUserPassword(null);
                var url = getDriver().getConnectionURL(resolvedConnectionInfo);
                if (CommonUtils.isEmpty(url)) {
                    throw new DBException("Could not generate a database connection URL for explicit credentials");
                }
                resolvedConnectionInfo.setUrl(url);
                if (credentials instanceof DBPAuthInfo.Model model) {
                    applyModelCredentials(model, configuredUserName);
                } else {
                    resolvedConnectionInfo.setUserName(credentials.getUserName());
                    resolvedConnectionInfo.setUserPassword(credentials.getUserPassword());
                }
            } else if (!authProvidedFromOrigin) {
                // 2. Get credentials from global provider
                boolean authProvidedFromCredProvider = true;
                DBACredentialsProvider authProvider = registry.getAuthCredentialsProvider();
                if (authProvider != null) {
                    authProvidedFromCredProvider = authProvider.provideAuthParameters(monitor, this, resolvedConnectionInfo);
                } else {
                    // 3. Use legacy password provider
                    if (!isSavePassword() && !getDriver().isAnonymousAccess()) {
                        // Ask for password
                        authProvidedFromCredProvider = askForPassword(this, null, DBWTunnel.AuthCredentials.CREDENTIALS);
                    }
                }
                if (!authProvidedFromCredProvider) {
                    // Auth parameters were canceled
                    return false;
                }
            }

            patchConnectionProperties(monitor, resolvedConnectionInfo);

            // Handle tunnelHandler
            // Open tunnelHandler and replace connection info with new one
            this.proxyHandler = null;
            this.tunnelHandler = null;
            DBWHandlerConfiguration tunnelConfiguration = null, proxyConfiguration = null;
            for (DBWHandlerConfiguration handler : resolvedConnectionInfo.getHandlers()) {
                if (handler.isEnabled()) {
                    // Set driver explicitly.
                    // Handler config may have null driver if it was copied from profile config.
                    handler.setDataSource(this);

                    if (handler.getType() == DBWHandlerType.TUNNEL) {
                        tunnelConfiguration = handler;
                    } else if (handler.getType() == DBWHandlerType.PROXY) {
                        proxyConfiguration = handler;
                    }
                }
            }

            String target = getActualConnectionConfiguration().getUrl();
            if (CommonUtils.isEmpty(target)) {
                target = getName();
            }
            monitor.beginTask("Connect to " + target, tunnelConfiguration != null ? 3 : 2);

            // Use ds exclusive lock to initialize network handlers
            Object dsLock = exclusiveLock.acquireExclusiveLock();
            try {
                // Setup proxy handler
                if (proxyConfiguration != null) {
                    monitor.subTask("Initialize proxy");
                    proxyHandler = proxyConfiguration.createHandler(DBWNetworkHandler.class);
                    proxyHandler.initializeHandler(monitor, proxyConfiguration, resolvedConnectionInfo);
                }

                if (tunnelConfiguration != null) {
                    monitor.subTask("Initialize tunnel");
                    resolvedConnectionInfo = credentials == null
                        ? initTunnelHandler(monitor, tunnelConfiguration, resolvedConnectionInfo)
                        : initTunnelHandler(monitor, tunnelConfiguration, resolvedConnectionInfo, false);
                    if (resolvedConnectionInfo == null) {
                        return false;
                    }
                    monitor.worked(1);
                }

                monitor.subTask("Connect to data source");

                if (credentials instanceof DBPAuthInfo.Model || credentials instanceof DBPAuthInfo.OAuth) {
                    resolvedConnectionInfo.setRuntimeAttribute(DBAuthUtils.RUNTIME_ATTR_REMOTE_CREDENTIALS, true);
                }
                openDataSource(monitor, initialize);

                if (credentials instanceof DBPAuthInfo.OAuth oauth && !oauth.getBrowser().wasExchanged()) {
                    throw new DBException("Database connection did not complete browser authentication");
                }
                if (monitor.isCanceled()) {
                    // A driver may return successfully after ignoring interruption during initialization.
                    // Throw so the connection failure path releases the partially initialized data source.
                    throw new DBException("Connection has been canceled");
                }

                if (dataSource != null) {
                    DBPDataSourceInfo info = dataSource.getInfo();
                    log.debug(
                        "Connected to a datasource: id='%s', databaseProductName='%s', databaseProductVersion='%s', driverName='%s', driverVersion='%s'."
                        .formatted(
                            id,
                            info.getDatabaseProductName(),
                            info.getDatabaseProductVersion(),
                            info.getDriverName(),
                            info.getDriverVersion())
                    );
                } else {
                    log.debug("Connected to datasource with id=" + id);
                }

                this.connectFailed = false;
            } finally {
                exclusiveLock.releaseExclusiveLock(dsLock);
            }

            processEvents(monitor, DBPConnectionEventType.AFTER_CONNECT);
            // A synchronous post-connect command may outlive the explicit sign-in that opened this connection.
            if (credentials != null && monitor.isCanceled()) {
                throw new DBException("Connection has been canceled");
            }

            return true;
        } catch (Throwable e) {
            terminateChildProcesses();
            handleConnectError(e);
            lastConnectionError = credentials == null ? e.getMessage() : null;
            //log.debug("Connection failed (" + getId() + ")", e);
            if (dataSource != null) {
                try {
                    dataSource.shutdown(monitor);
                } catch (Exception e1) {
                    log.debug("Error closing failed connection", e1);
                } finally {
                    dataSource = null;
                }
            }

            closeTunnelHandler(monitor);
            if (isSharedCredentials()) {
                this.resetAllSecrets();
            }
            proxyHandler = null;
            // Failed
            if (!CommonUtils.hasCause(e, DBCDriverLicenseException.class)) {
                connectFailed = true;
            }
            if (e instanceof DBException) {
                throw (DBException) e;
            } else {
                throw new DBException("Internal error connecting to " + getName(), e);
            }
        } finally {
            monitor.done();
        }
    }

    @Nullable
    protected DBPConnectionConfiguration initTunnelHandler(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBWHandlerConfiguration tunnelConfiguration,
        @NotNull DBPConnectionConfiguration connectionInfo
    ) throws DBException {
        return initTunnelHandler(monitor, tunnelConfiguration, connectionInfo, true);
    }

    @Nullable
    private DBPConnectionConfiguration initTunnelHandler(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBWHandlerConfiguration tunnelConfiguration,
        @NotNull DBPConnectionConfiguration connectionInfo,
        boolean allowPasswordPrompt
    ) throws DBException {
        // SSH tunneling can be disabled in multi-user apps
        DBPWorkspace workspace = getProject().getWorkspace();
        if (!workspace.supportsRealmFeature(DBAPermissionRealm.FEATURE_SSH_TUNNELING)) {
            throw new DBException(
                "SSH tunneling is required for this connection, but it is currently disabled. Please contact your administrator.");
        }

        tunnelHandler = tunnelConfiguration.createHandler(DBWTunnel.class);
        try {
            if (!tunnelConfiguration.isSavePassword()) {
                DBWTunnel.AuthCredentials rc = tunnelHandler.getRequiredCredentials(tunnelConfiguration);
                if (rc != DBWTunnel.AuthCredentials.NONE) {
                    if (!allowPasswordPrompt) {
                        throw new DBException("The connection requires separate network credentials");
                    }
                    if (!askForPassword(this, tunnelConfiguration, rc)) {
                        tunnelHandler = null;
                        return null;
                    }
                }
            }
            // We need to resolve jump server differently due to it being a part of ssh configuration
            DBExecUtils.startContextInitiation(this);
            try {
                DBPDataSourceProvider dataSourceProvider = driver.getDataSourceProvider();
                if (dataSourceProvider instanceof DBWHandlerConfigurator) {
                    ((DBWHandlerConfigurator) dataSourceProvider).activateHandler(tunnelHandler, connectionInfo, tunnelConfiguration);
                }
                return tunnelHandler.initializeHandler(monitor, tunnelConfiguration, connectionInfo);
            } finally {
                DBExecUtils.finishContextInitiation(this);
            }
        } catch (Exception e) {
            throw new DBCException("Error initializing tunnel", e);
        }
    }

    protected void closeTunnelHandler(@NotNull DBRProgressMonitor monitor) {
        if (tunnelHandler != null) {
            try {
                tunnelHandler.closeTunnel(monitor);
            } catch (Throwable e) {
                log.error("Error closing tunnel", e);
            } finally {
                tunnelHandler = null;
            }
        }
    }

    protected void handleConnectError(@NotNull Throwable e) {

    }


    protected void patchConnectionProperties(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPConnectionConfiguration resolvedConnectionInfo
    ) throws DBException {

    }

    private void terminateChildProcesses() {
        synchronized (childProcesses) {
            for (Iterator<DBRProcessDescriptor> iter = childProcesses.iterator(); iter.hasNext(); ) {
                DBRProcessDescriptor process = iter.next();
                if (process.isRunning() && process.getCommand().isTerminateAtDisconnect()) {
                    process.terminate();
                }
                iter.remove();
            }
        }
    }

    private void resolvePropertiesFromProfile() throws DBException {
        DBSSecretController secretController = getProject().isUseSecretStorage() ?
            DBSSecretController.getProjectSecretController(getProject()) : null;
        // Update config from profile
        if (!CommonUtils.isEmpty(resolvedConnectionInfo.getConfigProfileName())) {
            // Update config from profile
            DBWNetworkProfile profile = registry.getNetworkProfiles().getProfile(
                resolvedConnectionInfo.getConfigProfileSource(),
                resolvedConnectionInfo.getConfigProfileName());
            if (profile != null) {
                if (secretController != null) {
                    profile.resolveSecrets(secretController);
                } else if (profile.isGlobal() && !DBWorkbench.isMultiuserOrDistributed()) {
                    // Global profile secrets are stored in global secret controller for desktop apps
                    profile.resolveSecrets(DBSSecretController.getGlobalSecretController());
                }
                for (DBWHandlerConfiguration handlerCfg : profile.getConfigurations()) {
                    if (handlerCfg.isEnabled()) {
                        resolvedConnectionInfo.updateHandler(new DBWHandlerConfiguration(handlerCfg));
                    }
                }
            }
        }
        // Process variables
        if (preferenceStore.getBoolean(ModelPreferences.CONNECT_USE_ENV_VARS)) {
            IVariableResolver variableResolver = new DataSourceVariableResolver(
                this, this.resolvedConnectionInfo);
            this.resolvedConnectionInfo.resolveDynamicVariables(variableResolver);
        }

    }

    protected void resolveSecretsIfNeeded() throws DBException {
        if (secretsResolved || !getProject().isUseSecretStorage()) {
            return;
        }
        if (registry.getDataSource(getId()) == null) {
            // Datasource not saved yet - secrets are unavailable
            return;
        }
        var secretController = DBSSecretController.getProjectSecretController(getProject());
        resolveSecrets(secretController);
    }

    public void openDataSource(DBRProgressMonitor monitor, boolean initialize) throws DBException {
        final DBPDataSourceProvider provider = driver.getDataSourceProvider();
        final DBPDataSourceProviderSynchronizable providerSynchronizable = GeneralUtils.adapt(provider, DBPDataSourceProviderSynchronizable.class);

        if (providerSynchronizable != null && providerSynchronizable.isSynchronizationEnabled(this)) {
            try {
                monitor.beginTask("Synchronize local data source", 1);
                providerSynchronizable.syncLocalDataSource(monitor, this);
                monitor.worked(1);
            } catch (DBException e) {
                DBWorkbench.getPlatformUI().showError(
                    RegistryMessages.dialog_data_source_synchronization_fail_title,
                    NLS.bind(RegistryMessages.dialog_data_source_synchronization_fail_local_message, getName()),
                    e
                );
                throw e;
            } finally {
                monitor.done();
            }
        }

        this.dataSource = provider.openDataSource(monitor, this);
        this.connectTime = new Date();
        monitor.worked(1);

        if (initialize) {
            monitor.subTask("Initialize data source");
            // Disable manual commit for init stage (because it may produce errors and modify transaction scope)
            boolean revertMetaToManualCommit = false;
            try (DBCSession session = DBUtils.openMetaSession(monitor, this, "Read server information")) {
                DBCTransactionManager txnManager = DBUtils.getTransactionManager(session.getExecutionContext());
                if (txnManager != null && !txnManager.isAutoCommit()) {
                    try {
                        txnManager.setAutoCommit(monitor, true);
                        revertMetaToManualCommit = true;
                    } catch (Throwable e) {
                        log.debug("Cannot set auto-commit flag: " + e.getMessage());
                    }
                }

                try {
                    dataSource.initialize(monitor);
                    dataSource.getSQLDialect().afterDataSourceInitialization(dataSource);
                } catch (Throwable e) {
                    log.error("Error initializing datasource", e);
                    throw e;
                }
                if (revertMetaToManualCommit) {
                    txnManager.setAutoCommit(monitor, false);
                }
            }
        }
    }

    private void processEvents(DBRProgressMonitor monitor, DBPConnectionEventType eventType) throws DBException {
        DBPConnectionConfiguration info = getActualConnectionConfiguration();
        DBRShellCommand command = info.getEvent(eventType);
        if (command != null && command.isEnabled()) {
            UIServiceShellCommands shellCommandsService = DBWorkbench.getService(UIServiceShellCommands.class);
            if (shellCommandsService != null) {
                shellCommandsService.validateByUser(command, createApprovalContext(eventType));
            }
            final DBRProcessDescriptor processDescriptor = new DBRProcessDescriptor(command, getVariablesResolver(true));

            monitor.subTask("Execute process " + processDescriptor.getName());
            DBWorkbench.getPlatformUI().executeProcess(processDescriptor);

            {
                // Run output grab job
                new AbstractJob(processDescriptor.getName() + ": output reader") {
                    @NotNull
                    @Override
                    protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                        try {
                            String output = processDescriptor.dumpErrors();
                            log.debug("Process error output:\n" + output);
                        } catch (Exception e) {
                            log.debug(e);
                        }
                        return Status.OK_STATUS;
                    }
                }.schedule();
            }

            if (command.isWaitProcessFinish()) {
                int resultCode;
                if (command.getWaitProcessTimeoutMs() >= 0) {
                    resultCode = processDescriptor.waitFor(command.getWaitProcessTimeoutMs());
                } else {
                    resultCode = processDescriptor.waitFor();
                }
                log.debug(processDescriptor.getName() + " result code: " + resultCode);
            }
            addChildProcess(processDescriptor);
        }

        for (DataSourceHandlerDescriptor handlerDesc : DataSourceProviderRegistry.getInstance().getDataSourceHandlers()) {
            switch (eventType) {
                case BEFORE_CONNECT -> handlerDesc.getInstance().beforeConnect(monitor, this);
                case AFTER_DISCONNECT -> handlerDesc.getInstance().beforeDisconnect(monitor, this);
            }
        }
    }

    @NotNull
    private Map<String, String> createApprovalContext(@NotNull DBPConnectionEventType eventType) {
        Map<String, String> context = new LinkedHashMap<>();
        context.put(RegistryMessages.connection_add_shell_cmd_context_project, getProject().getName());
        context.put(RegistryMessages.connection_add_shell_cmd_context_data_source, getName());
        context.put(RegistryMessages.connection_add_shell_cmd_context_event_type, eventType.getTitle());
        return context;
    }

    @Override
    public boolean disconnect(@NotNull final DBRProgressMonitor monitor) {
        return disconnect(monitor, true);
    }

    private boolean disconnect(final DBRProgressMonitor monitor, boolean reflect) {
        if (dataSource == null) {
            log.error("Datasource is not connected");
            return true;
        }
        if (connecting) {
            log.error("Connect/disconnect is in progress");
            return false;
        }

        connecting = true;
        releaseDataSourceUsers(monitor);
        try {
            monitor.beginTask("Disconnect from '" + getName() + "'", 5 + dataSource.getAvailableInstances().size());

            processEvents(monitor, DBPConnectionEventType.BEFORE_DISCONNECT);

            monitor.worked(1);

            final var provider = driver.getDataSourceProvider();
            final var providerSynchronizable = GeneralUtils.adapt(provider, DBPDataSourceProviderSynchronizable.class);

            if (providerSynchronizable != null && providerSynchronizable.isSynchronizationEnabled(this)) {
                if (!providerSynchronizable.isLocalDataSourceSynchronized(monitor, this)) {
                    try {
                        monitor.beginTask("Synchronize remote data source", 1);
                        providerSynchronizable.syncRemoteDataSource(monitor, this);
                        monitor.worked(1);
                    } catch (DBException e) {
                        DBWorkbench.getPlatformUI().showError(
                            RegistryMessages.dialog_data_source_synchronization_fail_title,
                            NLS.bind(RegistryMessages.dialog_data_source_synchronization_fail_remote_message, dataSource.getName()),
                            e
                        );
                        throw e;
                    } finally {
                        monitor.done();
                    }
                }
            }

            // Close datasource
            monitor.subTask("Close connection");
            if (dataSource != null) {
                dataSource.shutdown(monitor);
            }
            closeConnectionDetached();
            monitor.worked(1);

            // Close tunnelHandler
            if (tunnelHandler != null) {
                monitor.subTask("Close tunnel");
                closeTunnelHandler(monitor);
            }
            monitor.worked(1);

            proxyHandler = null;

            processEvents(monitor, DBPConnectionEventType.AFTER_DISCONNECT);

            monitor.worked(1);

            monitor.done();

            return true;
        } catch (Exception e) {
            log.error("Error during datasource disconnect", e);
            return false;
        } finally {
            // Terminate child processes
            terminateChildProcesses();

            this.dataSource = null;
            this.resolvedConnectionInfo = null;
            connectionAuthId = null;
            // Reset resolved secrets
            resetAllSecrets();

            this.connectTime = null;

            if (reflect) {
                // Reflect UI
                updateDataSourceObject(false, DBPEvent.Action.OBJECT_UPDATE);
            }

            connecting = false;
            log.debug("Disconnected (" + getId() + ")");
        }
    }

    protected boolean closeConnectionDetached() {
        return false;
    }

    private void releaseDataSourceUsers(DBRProgressMonitor monitor) {
        List<DBPDataSourceTask> usersStamp;
        synchronized (users) {
            usersStamp = new ArrayList<>(users);
        }

        int jobCount = 0;
        // Save all unsaved data
        for (DBPDataSourceTask user : usersStamp) {
            if (user instanceof Job) {
                jobCount++;
            }
            if (user instanceof DBPDataSourceAcquirer) {
                ((DBPDataSourceAcquirer) user).beforeDisconnect();
            }
        }
        if (jobCount > 0) {
            monitor.beginTask("Waiting for all active tasks to finish", jobCount);
            // Stop all jobs
            for (DBPDataSourceTask user : usersStamp) {
                if (user instanceof Job job) {
                    monitor.subTask("Stop '" + job.getName() + "'");
                    if (job.getState() == Job.RUNNING) {
                        job.cancel();
                        try {
                            // Wait for 3 seconds
                            for (int i = 0; i < 30; i++) {
                                Thread.sleep(100);
                                if (job.getState() != Job.RUNNING) {
                                    break;
                                }
                            }
                        } catch (InterruptedException e) {
                            // its ok, do nothing
                        }
                    }
                    monitor.worked(1);
                }
            }
            monitor.done();
        }
    }

    @Override
    public boolean reconnect(@NotNull final DBRProgressMonitor monitor)
        throws DBException {
        return reconnect(monitor, true);
    }

    public boolean reconnect(final DBRProgressMonitor monitor, boolean reflect)
        throws DBException {
        if (connecting) {
            log.debug("Can't reconnect - connect/disconnect is in progress");
            return false;
        }
        if (isConnected() && !disconnect(monitor, reflect)) {
            return false;
        }
        return connect(monitor, true, reflect);
    }

    @Override
    public Collection<DBPDataSourceTask> getTasks() {
        synchronized (users) {
            return new ArrayList<>(users);
        }
    }

    @Override
    public void acquire(@NotNull DBPDataSourceTask user) {
        synchronized (users) {
            if (users.contains(user)) {
                log.debug("Datasource user '" + user + "' already registered in datasource '" + getName() + "'");
            } else {
                users.add(user);
            }
        }
    }

    @Override
    public void release(@NotNull DBPDataSourceTask user) {
        synchronized (users) {
            if (!users.remove(user)) {
                if (!isDisposed()) {
                    log.debug("Datasource user '" + user + "' is not registered in datasource '" + getName() + "'");
                }
            }
        }
    }

    @Override
    public void fireEvent(@NotNull DBPEvent event) {
        registry.notifyDataSourceListeners(event);
    }

    @NotNull
    @Override
    public Map<String, String> getTags() {
        return new LinkedHashMap<>(tags);
    }

    public void setTags(Map<String, String> tags) {
        this.tags.clear();
        this.tags.putAll(tags);
    }

    @Nullable
    @Override
    public String getTagValue(@NotNull String tagName) {
        return tags.get(tagName);
    }

    @Override
    public void setTagValue(@NotNull String tagName, @Nullable String tagValue) {
        tags.put(tagName, tagValue);
    }

    @Nullable
    @Override
    public <T> T getExtension(@NotNull String name) {
        synchronized (extensions) {
            return (T) extensions.get(name);
        }
    }

    @Nullable
    @Override
    public <T> T getExtensionModel(@NotNull String extId, @NotNull Class<T> modelType) {
        synchronized (extensions) {
            Map<Class<?>, Object> models = extensionModels.computeIfAbsent(extId, key -> new HashMap<>());
            if (!models.containsKey(modelType)) {
                T model = null;
                try {
                    Object extension = extensions.get(extId);
                    if (extension instanceof String string) {
                        // Older datasource serializers flattened extension maps to strings.
                        extension = JSONUtils.parseMap(JSONUtils.GSON, new StringReader(string));
                    }
                    if (extension instanceof Map<?, ?> map) {
                        model = JSONUtils.convertMapToObject((Map<String, Object>) map, modelType);
                    }
                } catch (JsonParseException e) {
                    log.error("Error loading datasource '" + getName() + "' extension " + extId, e);
                }
                models.put(modelType, model);
            }
            return modelType.cast(models.get(modelType));
        }
    }

    @Override
    public <T> void setExtensionModel(@NotNull String extId, @Nullable T model) {
        setExtension(extId, model == null ? null : JSONUtils.convertObjectToMap(model));
    }

    @Override
    public void setExtension(@NotNull String name, @Nullable Object value) {
        synchronized (extensions) {
            extensionModels.remove(name);
            if (value == null) {
                this.extensions.remove(name);
            } else {
                this.extensions.put(name, value);
            }
        }
    }

    @NotNull
    public Map<String, Object> getExtensions() {
        return extensions;
    }

    public void setExtensions(@NotNull Map<String, Object> extensions) {
        synchronized (this.extensions) {
            extensionModels.clear();
            this.extensions.clear();
            this.extensions.putAll(extensions);
        }
    }

    @NotNull
    @Override
    public DBDDataFormatterProfile getDataFormatterProfile() {
        if (this.formatterProfile == null) {
            this.formatterProfile = new DataFormatterProfile(getId(), preferenceStore);
        }
        return this.formatterProfile;
    }

    @Override
    public boolean isUseNativeDateTimeFormat() {
        return getPreferenceStore().getBoolean(ModelPreferences.RESULT_NATIVE_DATETIME_FORMAT);
    }

    @Override
    public boolean isUseNativeNumericFormat() {
        return getPreferenceStore().getBoolean(ModelPreferences.RESULT_NATIVE_NUMERIC_FORMAT);
    }

    @Override
    public boolean isUseScientificNumericFormat() {
        return getPreferenceStore().getBoolean(ModelPreferences.RESULT_SCIENTIFIC_NUMERIC_FORMAT);
    }

    @NotNull
    @Override
    public DBDValueHandler getDefaultValueHandler() {
        if (dataSource instanceof DBDFormatSettings) {
            return ((DBDFormatSettings) dataSource).getDefaultValueHandler();
        }
        return DefaultValueHandler.INSTANCE;
    }

    @NotNull
    @Override
    public DataSourcePreferenceStore getPreferenceStore() {
        return preferenceStore;
    }

    @Override
    public void resetPassword() {
        connectionInfo.setUserPassword(null);
        ObjectPropertyDescriptor.extractAnnotations(
                null,
                ObjectPropertyDescriptor.getObjectClass(connectionInfo.getAuthModel().createCredentials()),
                (o, p) -> true,
                null
            ).stream()
            .filter(ObjectPropertyDescriptor::isPassword)
            .forEach(passwordProperty -> connectionInfo.setAuthProperty(passwordProperty.getKeyName(), null));
    }

    @Nullable
    @Override
    public <T> T getAdapter(@NotNull Class<T> adapter) {
        if (DBPDataSourceContainer.class.isAssignableFrom(adapter)) {
            return adapter.cast(this);
        } else if (adapter == DBPPropertySource.class) {
            PropertyCollector coll = new PropertyCollector(this, true);
            coll.collectProperties();
            if (dataSource != null) {
                int conIndex = 0;
                for (DBSInstance instance : dataSource.getAvailableInstances()) {
                    for (DBCExecutionContext context : instance.getAllContexts()) {
                        conIndex++;
                        coll.addProperty(CATEGORY_CONNECTIONS, "context-" + context.getContextId(), String.valueOf(conIndex), context.getContextName());
                    }
                }
            }
            if (driver.getDefaultDriverLoader().getClassLoader() instanceof URLClassLoader urlClassLoader) {
                final URL[] urls = urlClassLoader.getURLs();
                for (int urlIndex = 0; urlIndex < urls.length; urlIndex++) {
                    Object path = urls[urlIndex];
                    try {
                        path = Paths.get(((URL) path).toURI());
                    } catch (Exception ignored) {
                    }
                    coll.addProperty(CATEGORY_DRIVER_FILES, "driver-file-" + urlIndex, String.valueOf(urlIndex), path);
                }
            }
            return adapter.cast(coll);
        }
        return null;
    }

    @Override
    @NotNull
    public DBPImage getObjectImage() {
        return driver.getPlainIcon();
    }

    @NotNull
    @Override
    public DBSObjectState getObjectState() {
        if (isConnected()) {
            return DBSObjectState.ACTIVE;
        } else if (connectFailed) {
            return DBSObjectState.INVALID;
        } else {
            return DBSObjectState.NORMAL;
        }
    }

    @Override
    public void refreshObjectState(@NotNull DBRProgressMonitor monitor) {
        // just do nothing
    }

    public static String generateNewId(DBPDriver driver) {
        long rnd = new Random().nextLong();
        if (rnd < 0) rnd = -rnd;
        return driver.getId() + "-" + Long.toHexString(System.currentTimeMillis()) + "-" + Long.toHexString(rnd);
    }

    @Property(viewable = true, order = 20, category = CATEGORY_DRIVER)
    public String getPropertyDriverType() {
        return driver.getName();
    }

    @Property(order = 30, category = CATEGORY_SERVER)
    public String getPropertyAddress() {
        StringBuilder addr = new StringBuilder();
        if (!CommonUtils.isEmpty(connectionInfo.getHostName())) {
            addr.append(connectionInfo.getHostName());
        }
        if (!CommonUtils.isEmpty(connectionInfo.getHostPort())) {
            addr.append(':').append(connectionInfo.getHostPort());
        }
        return addr.toString();
    }

    @Property(order = 31, category = CATEGORY_SERVER)
    public String getPropertyDatabase() {
        return connectionInfo.getDatabaseName();
    }

    @Property(order = 32, category = CATEGORY_SERVER)
    public String getPropertyURL() {
        return connectionInfo.getUrl();
    }

    @Nullable
    @Property(order = 33, category = CATEGORY_SERVER)
    public String getPropertyServerName() {
        if (dataSource != null) {
            String serverName = dataSource.getInfo().getDatabaseProductName();
            String serverVersion = dataSource.getInfo().getDatabaseProductVersion();
            if (serverName != null) {
                return serverName + (serverVersion == null ? "" : " [" + serverVersion + "]");
            }
        }
        return null;
    }

    @Nullable
    @Property(order = 34, category = CATEGORY_SERVER)
    public Map<String, Object> getPropertyServerDetails() {
        if (dataSource != null) {
            return dataSource.getInfo().getDatabaseProductDetails();
        }
        return null;
    }

    @Nullable
    @Property(order = 21, category = CATEGORY_DRIVER)
    public String getPropertyDriver() {
        if (dataSource != null) {
            String driverName = dataSource.getInfo().getDriverName();
            String driverVersion = dataSource.getInfo().getDriverVersion();
            if (driverName != null) {
                return driverName + (driverVersion == null ? "" : " [" + driverVersion + "]");
            }
        }
        return null;
    }

    @Nullable
    @Property(order = 8)
    public String getPropertyConnectTime() {
        if (connectTime != null) {
            return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(connectTime);
        }
        return null;
    }

    @Property(order = 9)
    public String getPropertyConnectType() {
        return connectionInfo.getConnectionType().getName();
    }

    private void addChildProcess(DBRProcessDescriptor process) {
        synchronized (childProcesses) {
            childProcesses.add(process);
        }
    }

    public void copyFrom(DataSourceDescriptor descriptor) {
        this.origin = descriptor.origin;
        this.filterMap.clear();
        for (FilterMapping mapping : descriptor.getObjectFilters()) {
            this.filterMap.put(mapping.typeName, new FilterMapping(mapping));
        }
        this.virtualModel.copyFrom(descriptor.getVirtualModel());

        this.description = descriptor.description;
        this.tags.putAll(descriptor.tags);
        synchronized (extensions) {
            this.extensions.putAll(descriptor.extensions);
            this.extensionModels.clear();
        }
        this.savePassword = descriptor.savePassword;
        this.connectionReadOnly = descriptor.connectionReadOnly;
        this.forceUseSingleConnection = descriptor.forceUseSingleConnection;

        setNavigatorSettings(descriptor.navigatorSettings);
    }

    @Override
    public String toString() {
        return name + " [" + driver + "]";
    }

    public boolean equalSettings(Object obj) {
        if (!(obj instanceof DataSourceDescriptor source)) {
            return false;
        }
        return isLooselyEqualTo(source) && equalConfiguration(source) && equalNavigation(source) &&
            equalInternalConfiguration(source);
    }

    public boolean isLooselyEqualTo(DataSourceDescriptor source) {
        return CommonUtils.equalOrEmptyStrings(this.name, source.name) &&
            CommonUtils.equalOrEmptyStrings(this.description, source.description);
    }

    public boolean equalInternalConfiguration(DataSourceDescriptor source) {
        return CommonUtils.equalObjects(this.extensions, source.extensions);
    }

    public boolean equalConfiguration(DataSourceDescriptor source) {
        return
            CommonUtils.equalObjects(this.savePassword, source.savePassword) &&
                CommonUtils.equalObjects(this.sharedCredentials, source.sharedCredentials) &&
                CommonUtils.equalObjects(this.connectionReadOnly, source.connectionReadOnly) &&
                CommonUtils.equalObjects(this.forceUseSingleConnection, source.forceUseSingleConnection) &&
                CommonUtils.equalObjects(this.navigatorSettings, source.navigatorSettings) &&
                CommonUtils.equalObjects(this.driver, source.driver) &&
                CommonUtils.equalObjects(this.originalDriver, source.originalDriver) &&
                CommonUtils.equalObjects(this.driverSubstitution, source.driverSubstitution) &&
                CommonUtils.equalObjects(this.connectionInfo, source.connectionInfo) &&
                CommonUtils.equalObjects(this.filterMap, source.filterMap) &&
                CommonUtils.equalObjects(this.formatterProfile, source.formatterProfile) &&
                CommonUtils.equalObjects(this.clientHome, source.clientHome) &&
                CommonUtils.equalObjects(this.lockPasswordHash, source.lockPasswordHash) &&
                CommonUtils.equalObjects(this.preferenceStore, source.preferenceStore) &&
                CommonUtils.equalsContents(this.connectionModifyRestrictions, source.connectionModifyRestrictions);
    }

    public boolean equalNavigation(DataSourceDescriptor source) {
        return CommonUtils.equalObjects(this.folder, source.folder);
    }

    @NotNull
    @Override
    public String getProjectId() {
        return getProject().getId();
    }

    @NotNull
    @Override
    public String getSecretObjectId() {
        return getId();
    }

    @NotNull
    public String getSecretValueId() {
        return RMProjectType.getPlainProjectId(getProject()) + DATASOURCE_KEY_PREFIX + getId();
    }

    @NotNull
    @Override
    public String getSecretObjectType() {
        return SMObjectType.datasource.name();
    }

    public static class ContextInfo implements DBPObject {
        private final DBCExecutionContext context;

        public ContextInfo(DBCExecutionContext context) {
            this.context = context;
        }

        @Property(viewable = true, order = 1)
        public String getName() {
            return context.getContextName();
        }

        @Override
        public String toString() {
            return getName();
        }
    }

    @NotNull
    @Override
    public IVariableResolver getVariablesResolver(boolean actualConfig) {
        DBPConnectionConfiguration configuration = actualConfig ? getActualConnectionConfiguration() : getConnectionConfiguration();
        return new DataSourceVariableResolver(this, configuration);
    }

    @NotNull
    @Override
    public DBPDataSourceContainer createCopy(DBPDataSourceRegistry forRegistry) {
        DataSourceDescriptor copy = new DataSourceDescriptor(this, forRegistry, true);
        copy.setId(DataSourceDescriptor.generateNewId(copy.getDriver()));
        return copy;
    }

    @NotNull
    @Override
    public DBPExclusiveResource getExclusiveLock() {
        return exclusiveLock;
    }

    @Override
    public boolean isForceUseSingleConnection() {
        return this.forceUseSingleConnection;
    }

    @Override
    public void setForceUseSingleConnection(boolean value) {
        this.forceUseSingleConnection = value;
    }

    @Nullable
    @Override
    public String getRequiredExternalAuth() {
        var dsOrigin = getOrigin();
        if (dsOrigin instanceof DBPDataSourceOriginExternal externalOrigin) {
            return externalOrigin.getSubType();
        }

        var reqAuthProvider = getConnectionConfiguration().getAuthModelDescriptor().getRequiredAuthProviderId();
        if (!CommonUtils.isEmpty(reqAuthProvider)) {
            return reqAuthProvider;
        }
        if (getConnectionConfiguration().getAuthModel() instanceof DBAAuthModelExternal<?> authModelExternal) {
            return authModelExternal.getRequiredExternalAuth(this, getConnectionConfiguration());
        }
        return CommonUtils.isEmpty(reqAuthProvider) ? null : reqAuthProvider;
    }

    public static boolean askForPassword(
        @NotNull DataSourceDescriptor dataSourceContainer,
        @Nullable DBWHandlerConfiguration networkHandler,
        @NotNull DBWTunnel.AuthCredentials authType
    ) {
        DBPConnectionConfiguration actualConfig = dataSourceContainer.getActualConnectionConfiguration();
        DBPConnectionConfiguration connConfig = dataSourceContainer.getConnectionConfiguration();

        if (networkHandler == null) {
            DBAAuthModel<?> authModel = actualConfig.getAuthModel();
            if (!authModel.isCredentialsPromptRequired()) {
                return true;
            }
            if (authModel.getClass() != AuthModelDatabaseNative.class) {
                boolean savedPasswordState = dataSourceContainer.isSavePassword();
                DBPConnectionConfiguration savedConnectionInfo = new DBPConnectionConfiguration(connConfig);
                if (!DBWorkbench.getPlatformUI().promptAuthModelCredentials(dataSourceContainer)) {
                    dataSourceContainer.setSavePassword(savedPasswordState);
                    return false;
                }
                DBPConnectionConfiguration promptConnectionInfo = new DBPConnectionConfiguration(connConfig);
                if (actualConfig != connConfig || !dataSourceContainer.isSavePassword()) {
                    dataSourceContainer.resolvedConnectionInfo = promptConnectionInfo;
                }
                if (!dataSourceContainer.isSavePassword()) {
                    dataSourceContainer.setConnectionInfo(savedConnectionInfo);
                    dataSourceContainer.setSavePassword(savedPasswordState);
                } else if (!dataSourceContainer.isTemporary()) {
                    // Updating an unregistered test connection would add it to the registry and navigator.
                    try {
                        dataSourceContainer.getRegistry().updateDataSource(dataSourceContainer);
                    } catch (DBException e) {
                        DBWorkbench.getPlatformUI().showError(RegistryMessages.data_source_save_error, null, e);
                    }
                }
                return true;
            }
        }

        final String prompt = networkHandler != null ?
            NLS.bind(RegistryMessages.dialog_connection_auth_title_for_handler, networkHandler.getTitle()) :
            "'" + dataSourceContainer.getName() + RegistryMessages.dialog_connection_auth_title; //$NON-NLS-1$
        final String user = networkHandler != null ? networkHandler.getUserName() : actualConfig.getUserName();
        final String password = networkHandler != null ? networkHandler.getPassword() : actualConfig.getUserPassword();

        DBPAuthInfo authInfo;
        try {
            authInfo = askCredentials(dataSourceContainer, authType, prompt, user, password, !dataSourceContainer.isTemporary());
        } catch (Exception e) {
            log.debug(e);
            authInfo = new DBPAuthInfo(user, password, false);
        }
        if (authInfo == null) {
            return false;
        }

        if (networkHandler != null) {
            networkHandler.setUserName(authInfo.getUserName());
            networkHandler.setPassword(authInfo.getUserPassword());
            networkHandler.setSavePassword(authInfo.isSavePassword());
            actualConfig.updateHandler(networkHandler);

            if (authInfo.isSavePassword() && connConfig != actualConfig) {
                // Save changes in real connection info
                connConfig.updateHandler(networkHandler);
            }
        } else {
            if (authType == DBWTunnel.AuthCredentials.CREDENTIALS) {
                actualConfig.setUserName(authInfo.getUserName());
            }
            actualConfig.setUserPassword(authInfo.getUserPassword());
            dataSourceContainer.setSavePassword(authInfo.isSavePassword());
        }
        if (authInfo.isSavePassword()) {
            if (connConfig != actualConfig) {
                if (authType == DBWTunnel.AuthCredentials.CREDENTIALS) {
                    if (networkHandler != null) {
                        networkHandler.setUserName(authInfo.getUserName());
                    } else {
                        connConfig.setUserName(authInfo.getUserName());
                    }
                }
                if (networkHandler != null) {
                    networkHandler.setPassword(authInfo.getUserPassword());
                } else {
                    connConfig.setUserPassword(authInfo.getUserPassword());
                }
            }
            try {
                // Update connection properties
                dataSourceContainer.getRegistry().updateDataSource(dataSourceContainer);
            } catch (DBException e) {
                DBWorkbench.getPlatformUI().showError(RegistryMessages.data_source_save_error, null, e);
            }
        }

        return true;
    }

    private static DBPAuthInfo askCredentials(
        @NotNull DataSourceDescriptor dataSourceContainer,
        @NotNull DBWTunnel.AuthCredentials authType,
        String prompt,
        String user,
        String password,
        boolean canSavePassword)
    {
        DBPAuthInfo authInfo;
        authInfo = DBWorkbench.getPlatformUI().promptUserCredentials(
            prompt,
            null,
            RegistryMessages.dialog_connection_auth_username,
            user,
            authType == DBWTunnel.AuthCredentials.PASSWORD
                ? RegistryMessages.dialog_connection_auth_passphrase
                : RegistryMessages.dialog_connection_auth_password,
            password,
            false,
            canSavePassword
        );
        return authInfo;
    }

    private void updateDataSourceObject(boolean succeeded, DBPEvent.Action action) {
        getRegistry().notifyDataSourceListeners(new DBPEvent(
            action,
            this,
            succeeded));
    }

    /**
     * Saves datasource secret credentials to secret value (json)
     */
    @Nullable
    //TODO move out?
    public String saveToSecret() {
        Map<String, Object> props = new LinkedHashMap<>();

        // Do not convert cached credentials awaiting revocation into a private secret.
        if (isSavePassword() && !sharedCredentialsRevoked) {
            // Primary props
            if (!CommonUtils.isEmpty(connectionInfo.getUserName())) {
                props.put(RegistryConstants.ATTR_USER, connectionInfo.getUserName());
            }
            if (!CommonUtils.isEmpty(connectionInfo.getUserPassword())) {
                props.put(RegistryConstants.ATTR_PASSWORD, connectionInfo.getUserPassword());
            }
            // Additional auth props
            if (!CommonUtils.isEmpty(connectionInfo.getAuthProperties())) {
                props.put(RegistryConstants.TAG_PROPERTIES, connectionInfo.getAuthProperties());
            }
            if (props.isEmpty()) {
                props.put(RegistryConstants.ATTR_EMPTY_DATABASE_CREDENTIALS, true);
            }
            this.secretsContainsDatabaseCreds = true;
        } else {
            this.secretsContainsDatabaseCreds = false;
        }

        //do not store handlers in secret for shared connections
        if (!isSharedCredentials()) {
            // Handlers. If config profile is set then props are saved there
            DBWNetworkProfile activeProfile = CommonUtils.isEmpty(connectionInfo.getConfigProfileName())
                ? null
                : this.getRegistry().getNetworkProfiles().getProfile(
                    connectionInfo.getConfigProfileSource(),
                    connectionInfo.getConfigProfileName()
                );

            List<Map<String, Object>> handlersConfigs = new ArrayList<>();
            for (DBWHandlerConfiguration hc : connectionInfo.getHandlers()) {
                DBWHandlerConfiguration profileConfig = activeProfile == null ?
                    null :
                    activeProfile.getConfiguration(hc.getHandlerDescriptor());
                if (profileConfig == null || !profileConfig.isEnabled()) {
                    Map<String, Object> handlerProps = hc.saveToSecret();
                    if (!handlerProps.isEmpty()) {
                        handlerProps.put(RegistryConstants.ATTR_ID, hc.getId());
                        handlersConfigs.add(handlerProps);
                    }
                }
            }
            if (!handlersConfigs.isEmpty()) {
                props.put(RegistryConstants.TAG_HANDLERS, handlersConfigs);
            }
        }
        if (props.isEmpty()) {
            return null;
        }

        // Info fields (we don't use them anyhow)
        // Add them only if we have real props
        // Add them first (just to make secret easy-to-read during debugging)
        Map<String, Object> propsFull = new LinkedHashMap<>();
        propsFull.put("datasource-name", getName());
        propsFull.put("datasource-driver", getDriver().getFullId());
        propsFull.putAll(props);

        return DBInfoUtils.SECRET_GSON.toJson(propsFull);
    }

    public void loadFromSecret(@Nullable String secretValue) {
        if (secretValue == null) {
            if (DBWorkbench.isDistributed()) {
                // In distributed mode we reset saved password in case of null secret
                connectionInfo.getHandlers().forEach(handler -> {
                    if (connectionInfo.getConfigProfileName() == null) {
                        handler.setSavePassword(false);
                    }
                });
                savePassword = false;
            }
            return;
        }

        Map<String, Object> props;
        try {
            props = JSONUtils.parseMap(DBInfoUtils.SECRET_GSON, new StringReader(secretValue));
        } catch (Exception e) {
            log.error("Error parsing secret value", e);
            return;
        }

        // Primary props
        var dbUserName = JSONUtils.getString(props, RegistryConstants.ATTR_USER);
        var dbPassword = JSONUtils.getString(props, RegistryConstants.ATTR_PASSWORD);
        var dbAuthProperties = JSONUtils.deserializeStringMapOrNull(props, RegistryConstants.TAG_PROPERTIES);
        connectionInfo.setUserName(dbUserName);
        connectionInfo.setUserPassword(dbPassword);
        // Additional auth props
        if (!CommonUtils.isEmpty(dbAuthProperties)) {
            for (Map.Entry<String, String> ap : dbAuthProperties.entrySet()) {
                connectionInfo.setAuthProperty(ap.getKey(), ap.getValue());
            }
        }

        boolean emptyDatabaseCredsSaved = CommonUtils.toBoolean(props.getOrDefault(RegistryConstants.ATTR_EMPTY_DATABASE_CREDENTIALS, false));
        this.secretsContainsDatabaseCreds = props.containsKey(RegistryConstants.ATTR_USER)
            || props.containsKey(RegistryConstants.ATTR_PASSWORD)
            || props.containsKey(RegistryConstants.TAG_PROPERTIES)
            || emptyDatabaseCredsSaved;

        if (DBWorkbench.isDistributed()) {
            // In distributed mode we detect saved password dynamically
            this.savePassword = secretsContainsDatabaseCreds;
        }


        // Handlers
        List<Map<String, Object>> handlerList = JSONUtils.getObjectList(props, RegistryConstants.TAG_HANDLERS);
        Set<String> handlersFromSecret = new HashSet<>(); // secrets do not store all handler configs
        if (!CommonUtils.isEmpty(handlerList)) {
            for (Map<String, Object> handlerMap : handlerList) {
                String handlerId = JSONUtils.getString(handlerMap, RegistryConstants.ATTR_ID);
                if (handlerId == null) {
                    log.warn("Network handler ID is missing in the configuration");
                    continue;
                }
                DBWHandlerConfiguration hc = connectionInfo.getHandler(handlerId);
                if (hc == null) {
                    log.warn("Handler '" + handlerId + "' not found in datasource '" + getId() + "'. Secret configuration will be lost.");
                    continue;
                }
                handlersFromSecret.add(handlerId);
                var hcUsername = JSONUtils.getString(handlerMap, RegistryConstants.ATTR_USER);
                var hcPassword = JSONUtils.getString(handlerMap, RegistryConstants.ATTR_PASSWORD);
                var hcProperties = JSONUtils.deserializeStringMap(handlerMap, RegistryConstants.TAG_PROPERTIES);
                hc.setUserName(hcUsername);
                hc.setPassword(hcPassword);
                hc.setSecureProperties(hcProperties);
                hc.setSavePassword(
                    CommonUtils.isNotEmpty(hcUsername) || CommonUtils.isNotEmpty(hcPassword) || !CommonUtils.isEmpty(hcProperties)
                );
            }
        }
        //private secret contains handlers config, shared - not
        if (!isSharedCredentials()) {
            connectionInfo.getHandlers().forEach(
                handler -> {
                    // password can be stored in config profile, so we don't reset it if config profile is set
                    if (connectionInfo.getConfigProfileName() == null && !handlersFromSecret.contains(handler.getId())) {
                        handler.setSavePassword(false);
                    }
                }
            );
        }
    }

    private void loadFromLegacySecret(DBSSecretController secretController) {
        if (!(secretController instanceof DBSSecretBrowser sBrowser)) {
            return;
        }

        // Datasource props
        String keyPrefix = "datasources/" + getId();
        Path itemPath = Path.of(keyPrefix);
        try {
            for (DBSSecret secret : sBrowser.listSecrets(itemPath.toString())) {
                String secretId = secret.getId();
                String secretValue = secretController.getPrivateSecretValue(secretId);
                switch (secret.getName()) {
                    case RegistryConstants.ATTR_USER -> connectionInfo.setUserName(secretValue);
                    case RegistryConstants.ATTR_PASSWORD -> connectionInfo.setUserPassword(secretValue);
                    default -> connectionInfo.setAuthProperty(secretId, secretValue);
                }
            }
            // Handlers
            for (DBWHandlerConfiguration hc : connectionInfo.getHandlers()) {
                itemPath = Path.of(keyPrefix + "/network/" + hc.getId());
                for (DBSSecret secret : sBrowser.listSecrets(itemPath.toString())) {
                    String secretId = secret.getId();
                    switch (secret.getName()) {
                        case RegistryConstants.ATTR_USER -> hc.setUserName(
                            secretController.getPrivateSecretValue(secretId));
                        case RegistryConstants.ATTR_PASSWORD -> hc.setPassword(
                            secretController.getPrivateSecretValue(secretId));
                        default -> hc.setProperty(
                            secretId,
                            secretController.getPrivateSecretValue(secretId));
                    }
                }
            }
        } catch (DBException e) {
            log.error("Error reading datasource '" + getId() + "' legacy secrets", e);
        }
    }
}
