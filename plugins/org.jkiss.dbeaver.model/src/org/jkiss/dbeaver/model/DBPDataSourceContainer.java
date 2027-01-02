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
package org.jkiss.dbeaver.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.connection.DBPAuthInfo;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.connection.DBPDriverSubstitutionDescriptor;
import org.jkiss.dbeaver.model.connection.DBPNativeClientLocation;
import org.jkiss.dbeaver.model.data.DBDFormatSettings;
import org.jkiss.dbeaver.model.navigator.DBNBrowseSettings;
import org.jkiss.dbeaver.model.navigator.meta.DBXTreeDescriptor;
import org.jkiss.dbeaver.model.net.DBWNetworkHandler;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.secret.DBPSecretHolder;
import org.jkiss.dbeaver.model.secret.DBSSecretValue;
import org.jkiss.dbeaver.model.sql.SQLDialectMetadata;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectFilter;
import org.jkiss.dbeaver.model.virtual.DBVModel;
import org.jkiss.dbeaver.runtime.IVariableResolver;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DBPDataSourceContainer
 */
public interface DBPDataSourceContainer extends
    DBSObject, DBDFormatSettings, DBPNamedObject2, DBPDataSourcePermissionOwner, DBPSecretHolder
{
    /**
     * Container unique ID
     * @return id
     */
    @NotNull
    String getId();

    /**
     * Associated driver
     * @return driver descriptor reference
     */
    @NotNull
    DBPDriver getDriver();

    @NotNull
    DBPDataSourceConfigurationStorage getConfigurationStorage();

    @NotNull
    DBPDataSourceOrigin getOrigin();

    /**
     * Connection configuration.
     * @return connection details
     */
    @NotNull
    DBPConnectionConfiguration getConnectionConfiguration();

    /**
     * Actual connection configuration. Contains actual parameters used to connect to this datasource.
     * Differs from getConnectionConfiguration() in case if tunnel or proxy was used.
     * @return actual connection configuration.
     */
    @NotNull
    DBPConnectionConfiguration getActualConnectionConfiguration();

    @NotNull
    DBNBrowseSettings getNavigatorSettings();

    boolean isProvided();

    /*
     * Returns true if datasource can be managed (edited or deleted).
     * Datasource is manageable if it belongs to its owner registry.
     */
    boolean isManageable();

    boolean isAccessCheckRequired();

    /**
     * @return true if datasource is provided by some dynamic DS provider. E.g. cloud configuration.
     */
    boolean isExternallyProvided();

    /**
     * Temporary datasources are not saved in project. They exist until project refresh or application shutdown
     */
    boolean isTemporary();

    void setTemporary(boolean temporary);

    // We do not implement DBPHiddenObject because it is not really hidden.
    // This flag means that datasource shouldn't be included in the primary connection list.
    // Also hidden connections are excluded from persistence
    boolean isHidden();

    boolean isSharedCredentials();

    // revoked shared credentials may still be in use until disconnect
    default boolean isSharedCredentialsRevoked() {
        return false;
    }

    /**
     * find all available shared credentials for the current user
     */
    @NotNull
    List<DBSSecretValue> listSharedCredentials() throws DBException;
    void setSharedCredentials(boolean sharedCredentials);
    boolean isSharedCredentialsSelected();
    void setSelectedSharedCredentials(@NotNull DBSSecretValue secretValue);

    boolean isConnectionReadOnly();

    /**
     * Updates read-only param in data source.
     */
    void setConnectionReadOnly(boolean connectionReadOnly);

    /**
     * Flag saying that password value was saved in configuration.
     * It is a legacy flag, to determine that credentials are really saved use isCredentialsSaved.
     */
    boolean isSavePassword();

    void setSavePassword(boolean savePassword);

    /**
     * Credentials are resolved from OS environment variables at connect time.
     * User/password are kept in connection configuration instead of secret storage.
     */
    default boolean isCredentialsFromEnvironment() {
        return false;
    }

    /**
     * Enables or disables environment-variable credential mode for this connection.
     *
     * @param credentialsFromEnvironment {@code true} to resolve credentials from OS environment variables
     */
    default void setCredentialsFromEnvironment(boolean credentialsFromEnvironment) {
        // no-op; implemented by DataSourceDescriptor
    }

    /**
     * Determines that credentials for this datasource are saved
     */
    boolean isCredentialsSaved() throws DBException;

    void setDescription(String description);

    boolean isDefaultAutoCommit();

    @Nullable
    DBPTransactionIsolation getActiveTransactionsIsolation();

    @Nullable
    Integer getDefaultTransactionsIsolation();

    boolean isExtraMetadataReadEnabled();

    /**
     * Search for object filter which corresponds specified object type and parent object.
     * Search filter which match any super class or interface implemented by specified type.
     * @param type object type
     * @param parentObject parent object (in DBS objects hierarchy)
     * @return object filter or null if not filter was set for specified type
     */
    @Nullable
    DBSObjectFilter getObjectFilter(Class<?> type, @Nullable DBSObject parentObject, boolean firstMatch);

    /**
     * Finds an object filter for a server-side metadata query using the type exposed by the driver's navigator tree.
     * If a compatible navigator folder subtype exists, it is preferred over the getter-declared type; otherwise,
     * the getter-declared type or the requested base type is used.
     * <p>
     * Unlike {@link #getObjectFilter(Class, DBSObject, boolean)}, which searches for a filter using the supplied type,
     * this method first resolves the effective navigator type and then delegates to that lookup. This allows metadata
     * queries to honor filters configured on subtype-specific folders. Queries loading multiple object types must
     * apply each resolved filter only to rows of its corresponding type.
     *
     * @param type base object type requested by the metadata query
     * @param parentObject parent object in the DBS object hierarchy
     * @param firstMatch whether to use the first matching filter
     * @return matching filter, or {@code null} if none is configured
     */
    @Nullable
    default DBSObjectFilter getEffectiveObjectFilter(Class<? extends DBSObject> type, @Nullable DBSObject parentObject, boolean firstMatch) {
        Class<?> effectiveType = DBXTreeDescriptor.getDataSourceObjectType(this, type, true);
        return this.getObjectFilter(effectiveType, parentObject, firstMatch);
    }

    void setObjectFilter(@NotNull Class<?> type, @Nullable DBSObject parentObject, @Nullable DBSObjectFilter filter);

    @Nullable
    String getClientApplicationName();

    void setClientApplicationName(@NotNull String applicationName);

    @NotNull
    DBVModel getVirtualModel();

    @Nullable
    DBPNativeClientLocation getClientHome();

    @NotNull
    DBWNetworkHandler[] getActiveNetworkHandlers();

    /**
     * Checks this data source is connected.
     * Do not check whether underlying connection is alive or not.
     */
    boolean isConnected();

    /**
     * Checks that this data source is in the connecting process
     */
    boolean isConnecting();

    /**
     * Returns last connection instantiation error if any
     */
    @Nullable
    String getConnectionError();

    /**
     * Connects to datasource.
     * This is sync method and returns after actual connection establishment.
     * @param monitor progress monitor
     * @param initialize initialize datasource after connect (call DBPDataSource.initialize)
     * @param reflect notify UI about connection state change
     * @throws DBException on error
     */
    boolean connect(@NotNull DBRProgressMonitor monitor, boolean initialize, boolean reflect) throws DBException;

    /** Identifies the explicit sign-in that opened the current connection, if any. Never persisted. */
    @Nullable
    default UUID getConnectionAuthId() {
        return null;
    }

    /** Opens this container with credentials scoped to the live connection, without changing its saved settings. */
    default boolean connectWithCredentials(
        @NotNull DBRProgressMonitor monitor, @NotNull DBPAuthInfo credentials, @NotNull UUID authId
    ) throws DBException {
        throw new DBException("Explicit credentials are unavailable for this connection");
    }

    /**
     * Disconnects from datasource.
     * This is async method and returns immediately.
     * Connection will be closed in separate job, so no progress monitor is required.
     * @param monitor progress monitor
     * @throws DBException on error
     * @return true on disconnect, false if disconnect action was canceled
     */
    boolean disconnect(@NotNull DBRProgressMonitor monitor) throws DBException;

    /**
     * Reconnects datasource.
     * @param monitor progress monitor
     * @return true on reconnect, false if reconnect action was canceled
     * @throws org.jkiss.dbeaver.DBException on any DB error
     */
    boolean reconnect(@NotNull DBRProgressMonitor monitor) throws DBException;

    @Nullable
    DBPDataSource getDataSource();

    @Nullable
    DBPDataSourceFolder getFolder();

    void setFolder(@Nullable DBPDataSourceFolder folder);

    Collection<DBPDataSourceTask> getTasks();

    void acquire(@NotNull DBPDataSourceTask user);

    void release(@NotNull DBPDataSourceTask user);

    void fireEvent(@NotNull DBPEvent event);

    /**
     * Preference store associated with this datasource
     * @return preference store
     */
    @NotNull
    DBPPreferenceStore getPreferenceStore();

    @NotNull
    DBPDataSourceRegistry getRegistry();

    @NotNull
    DBPProject getProject();

    /**
     * @return false on any error. Actual error can be read in registry.
     */
    default boolean persistConfiguration() {
        return persistConfiguration(true);
    }

    boolean persistConfiguration(boolean forcePersistSecrets);

    @Nullable
    Date getConnectTime();

    @NotNull
    SQLDialectMetadata getScriptDialect();

    /**
     * reset all secured properties
     */
    void resetPassword();

    /**
     * Marks all secrets (credentials) as unresolved
     */
    void resetAllSecrets();

    /**
     * Make variable resolver for datasource properties.
     *
     * @param actualConfig if true then actual connection config will be used (e.g. with preprocessed host/port values).
     */
    @NotNull
    IVariableResolver getVariablesResolver(boolean actualConfig);

    @NotNull
    DBPDataSourceContainer createCopy(DBPDataSourceRegistry forRegistry);

    @NotNull
    DBPExclusiveResource getExclusiveLock();
    
    boolean isForceUseSingleConnection();
    
    void setForceUseSingleConnection(boolean value);

    /**
     * Returns the type of required external authorization.
     * Null - if additional authorization is not required
     */
    @Nullable
    String getRequiredExternalAuth();

    @Nullable
    DBPDriverSubstitutionDescriptor getDriverSubstitution();

    void setDriverSubstitution(@Nullable DBPDriverSubstitutionDescriptor driverSubstitution);

    /**
     * Datasource tags. Tags can be used in various 3rd party integrations.
     */
    @NotNull
    Map<String, String> getTags();

    @Nullable
    String getTagValue(@NotNull String tagName);

    void setTagValue(@NotNull String tagName, @Nullable String tagValue);

    /**
     * Extension settings. Any custom attributes assigned by product plugins for internal configuration purposes
     */
    @Nullable
    <T> T getExtension(@NotNull String name);

    // WARNING: This method is referenced in plugin.xml to check extensions dynamically
    default boolean hasExtension(@NotNull String name) {
        Object extension = getExtension(name);
        if (extension == null) {
            return false;
        } else if (extension instanceof Collection<?> col) {
            return !col.isEmpty();
        } else {
            return !extension.toString().isEmpty();
        }
    }

    void setExtension(@NotNull String name, @Nullable Object value);

    /**
     * Reads extension settings as a typed model. The returned model may be cached and must not be modified.
     */
    @Nullable
    <T> T getExtensionModel(@NotNull String extId, @NotNull Class<T> modelType);

    /**
     * Stores a snapshot of a typed model using the existing extension map format.
     */
    <T> void setExtensionModel(@NotNull String extId, @Nullable T model);

    void dispose();

}
