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
package org.jkiss.dbeaver.model.connection;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPObject;
import org.jkiss.dbeaver.model.access.DBAAuthCredentials;
import org.jkiss.dbeaver.model.access.DBAAuthModel;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.model.net.DBWHandlerConfiguration;
import org.jkiss.dbeaver.model.net.DBWNetworkProfile;
import org.jkiss.dbeaver.model.runtime.DBRShellCommand;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.IVariableResolver;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.dbeaver.utils.SystemVariablesResolver;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.util.*;

/**
 * Connection configuration.
 */
public class DBPConnectionConfiguration implements DBPObject {
    public static final String ATTRIBUTE_TEST_CONNECTION_SOURCE = "test-connection-source";
    /** Runtime-only absolute Path for a database created in a fresh application-owned temporary directory. */
    public static final String ATTRIBUTE_TEMPORARY_DATABASE_PATH = "temporary-database-path";
    // Variables
    public static final String VARIABLE_HOST = "host";
    public static final String VARIABLE_HOST_TUNNEL = "host.tunnel";
    public static final String VARIABLE_PORT = "port";
    public static final String VARIABLE_SERVER = "server";
    public static final String VARIABLE_DATABASE = "database";
    public static final String VARIABLE_USER = "user";
    public static final String VARIABLE_PASSWORD = "password";
    public static final String VARIABLE_URL = "url";
    public static final String VARIABLE_CONN_TYPE = "connection.type";
    public static final String VARIABLE_CONN_TYPE_LEGACY = "connectionType";
    public static final String VARIABLE_DATASOURCE = "datasource";
    public static final String VAR_PROJECT_PATH = "project.path";
    public static final String VAR_PROJECT_NAME = "project.name";
    public static final String VAR_HOST_OR_DATABASE = "host_or_database";
    public static final String VAR_DRIVER_NAME = "driver.name";
    public static final String VAR_DRIVER_ID = "driver.id";
    public static final String VARIABLE_PREFIX_PROPERTIES = "properties.";
    public static final String VARIABLE_PREFIX_AUTH = "auth.";
    public static final String VARIABLE_PREFIX_ORIGIN = "origin.";
    public static final String VARIABLE_PREFIX_TAG = "tag.";

    public static final String VARIABLE_DATE = "date";
    public static final String VARIABLE_TIME = "time";

    public static final String[][] CONNECT_VARIABLES = new String[][]{
        {VARIABLE_HOST, "target database host"},
        {VARIABLE_HOST_TUNNEL, "tunnel host name"},
        {VARIABLE_PORT, "target database port"},
        {VARIABLE_SERVER, "target server name"},
        {VARIABLE_DATABASE, "target database name"},
        {VARIABLE_USER, "database user name"},
        {VARIABLE_URL, "connection URL"},
        {VARIABLE_CONN_TYPE, "connection type"},
        {VARIABLE_DATASOURCE, "datasource"},
        {VAR_PROJECT_PATH, "project path"},
        {VAR_PROJECT_NAME, "project name"},
        {VARIABLE_DATE, "current date"},

        {SystemVariablesResolver.VAR_WORKSPACE, "workspace path"},
        {SystemVariablesResolver.VAR_HOME, "OS user home path"},
        {SystemVariablesResolver.VAR_DBEAVER_HOME, "application install path"},
        {SystemVariablesResolver.VAR_APP_PATH, "application install path"},
        {SystemVariablesResolver.VAR_APP_NAME, "application name"},
        {SystemVariablesResolver.VAR_APP_VERSION, "application version"},
        {SystemVariablesResolver.VAR_LOCAL_IP, "local IP address"},
    };

    public static final String[][] INTERNAL_CONNECT_VARIABLES = ArrayUtils.concatArrays(
        CONNECT_VARIABLES,
        new String[][]{
            // {VARIABLE_PASSWORD, "database password (plain)"},  see dbeaver/pro#1861
        });

    public static final String PROP_SECRET_SUBJECT_ID = "shared.credentials.default.subject";
    public static final boolean CLOSE_IDLE_CONNECTION_DEFAULT = true;

    private static final Log log = Log.getLog(DBPConnectionConfiguration.class);
    public static final DBPConnectionEventType[] EMPTY_EVENTS = new DBPConnectionEventType[0];

    private String hostName;
    private String hostPort;
    private String serverName;
    private String databaseName;
    private String userName;
    private String userPassword;
    private String url;
    private String clientHomeId;

    private String configProfileSource;
    private String configProfileName;

    @NotNull
    private final Map<String, String> properties;
    @NotNull
    private final Map<String, String> providerProperties;
    @NotNull
    private final Map<String, Object> runtimeAttributes;
    @Nullable
    private Map<DBPConnectionEventType, DBRShellCommand> events;
    private List<DBWHandlerConfiguration> handlers;
    @NotNull
    private final DBPConnectionBootstrap bootstrap;
    @NotNull
    private DBPConnectionType connectionType;
    private DBPDriverConfigurationType configurationType;
    private transient String connectionColor;
    private int keepAliveInterval;
    private boolean closeIdleConnection;
    private int closeIdleInterval;

    private String authModelId;
    private Map<String, String> authProperties;

    public DBPConnectionConfiguration() {
        this.connectionType = DBPConnectionType.DEFAULT_TYPE;
        this.configurationType = DBPDriverConfigurationType.MANUAL;
        this.properties = new LinkedHashMap<>();
        this.providerProperties = new LinkedHashMap<>();
        this.runtimeAttributes = new HashMap<>();
        this.bootstrap = new DBPConnectionBootstrap();
        this.keepAliveInterval = 0;
        this.closeIdleConnection = CLOSE_IDLE_CONNECTION_DEFAULT;
        this.closeIdleInterval = 0;
    }

    public DBPConnectionConfiguration(@NotNull DBPConnectionConfiguration info) {
        this(info, true);
    }

    private DBPConnectionConfiguration(@NotNull DBPConnectionConfiguration info, boolean shareRuntimeAttributes) {
        this.hostName = info.hostName;
        this.hostPort = info.hostPort;
        this.serverName = info.serverName;
        this.databaseName = info.databaseName;
        this.userName = info.userName;
        this.userPassword = info.userPassword;
        this.url = info.url;
        this.clientHomeId = info.clientHomeId;
        this.configProfileSource = info.configProfileSource;
        this.configProfileName = info.configProfileName;
        this.authModelId = info.authModelId;
        this.authProperties = info.authProperties == null ? null : new LinkedHashMap<>(info.authProperties);
        this.connectionType = info.connectionType;
        this.configurationType = info.configurationType;
        this.properties = new LinkedHashMap<>(info.properties);
        this.providerProperties = new LinkedHashMap<>(info.providerProperties);
        this.runtimeAttributes = shareRuntimeAttributes
            ? info.runtimeAttributes
            : new HashMap<>(info.runtimeAttributes);
        if (info.events != null) {
            this.events = new LinkedHashMap<>(info.events.size());
            for (Map.Entry<DBPConnectionEventType, DBRShellCommand> entry : info.events.entrySet()) {
                this.events.put(entry.getKey(), new DBRShellCommand(entry.getValue()));
            }
        }
        if (info.handlers != null) {
            this.handlers = new ArrayList<>(info.handlers.size());
            for (DBWHandlerConfiguration handler : info.handlers) {
                this.handlers.add(new DBWHandlerConfiguration(handler));
            }
        }
        this.bootstrap = new DBPConnectionBootstrap(info.bootstrap);
        this.connectionColor = info.connectionColor;
        this.keepAliveInterval = info.keepAliveInterval;
        this.closeIdleConnection = info.closeIdleConnection;
        this.closeIdleInterval = info.closeIdleInterval;
    }

    @NotNull
    public static DBPConnectionConfiguration copyWithIndependentRuntimeAttributes(
        @NotNull DBPConnectionConfiguration info
    ) {
        return new DBPConnectionConfiguration(info, false);
    }

    @Nullable
    public String getClientHomeId() {
        return clientHomeId;
    }

    public void setClientHomeId(@Nullable String clientHomeId) {
        this.clientHomeId = clientHomeId;
    }

    @Nullable
    public String getHostName() {
        return hostName;
    }

    public void setHostName(@Nullable String hostName) {
        this.hostName = hostName;
    }

    @Nullable
    public String getHostPort() {
        return hostPort;
    }

    public void setHostPort(@Nullable String hostPort) {
        this.hostPort = hostPort;
    }

    @Nullable
    public String getServerName() {
        return serverName;
    }

    public void setServerName(@Nullable String serverName) {
        this.serverName = serverName;
    }

    @Nullable
    public String getDatabaseName() {
        return databaseName;
    }

    public void setDatabaseName(@Nullable String databaseName) {
        this.databaseName = databaseName;
    }

    @Nullable
    public String getUrl() {
        return url;
    }

    public void setUrl(@Nullable String url) {
        this.url = url;
    }

    @Nullable
    public String getUserName() {
        return userName;
    }

    public void setUserName(@Nullable String userName) {
        this.userName = userName;
    }

    @Nullable
    public String getUserPassword() {
        return userPassword;
    }

    public void setUserPassword(@Nullable String userPassword) {
        this.userPassword = userPassword;
    }

    ////////////////////////////////////////////////////
    // Properties (connection properties, usually used by driver)

    public boolean hasProperty(@NotNull String name) {
        return properties.containsKey(name);
    }

    @Nullable
    public String getProperty(@NotNull String name) {
        return properties.get(name);
    }

    public void setProperty(@NotNull String name, @Nullable String value) {
        properties.put(name, value);
    }

    public void removeProperty(@NotNull String name) {
        properties.remove(name);
    }
    
    @NotNull
    public Map<String, String> getProperties() {
        return properties;
    }

    public void setProperties(@NotNull Map<String, String> properties) {
        this.properties.clear();
        this.properties.putAll(properties);
    }

    ////////////////////////////////////////////////////
    // Provider properties (extra configuration parameters)

    @Nullable
    public String getProviderProperty(@NotNull String name) {
        return providerProperties.get(name);
    }

    public void setProviderProperty(@NotNull String name, @Nullable String value) {
        providerProperties.put(name, value);
    }

    public void removeProviderProperty(@NotNull String name) {
        providerProperties.remove(name);
    }

    @NotNull
    public Map<String, String> getProviderProperties() {
        return providerProperties;
    }

    public void setProviderProperties(@NotNull Map<String, String> properties) {
        this.providerProperties.clear();
        this.providerProperties.putAll(properties);
    }

    ////////////////////////////////////////////////////
    // Runtime attributes

    @Nullable
    public Object getRuntimeAttribute(@NotNull String name) {
        return runtimeAttributes.get(name);
    }

    public void setRuntimeAttribute(@NotNull String name, @Nullable Object value) {
        runtimeAttributes.put(name, value);
    }

    public void removeRuntimeAttribute(@NotNull String name) {
        runtimeAttributes.remove(name);
    }

    @NotNull
    public Map<String, Object> getRuntimeAttribute() {
        return runtimeAttributes;
    }

    ////////////////////////////////////////////////////
    // Events

    @Nullable
    public synchronized DBRShellCommand getEvent(@NotNull DBPConnectionEventType eventType) {
        return events == null ? null : events.get(eventType);
    }

    public synchronized void setEvent(@NotNull DBPConnectionEventType eventType, @Nullable DBRShellCommand command) {
        if (events == null) {
            events = new LinkedHashMap<>();
        }
        if (command == null) {
            events.remove(eventType);
        } else {
            events.put(eventType, command);
        }
    }

    public void clearEvents() {
        if (events != null) {
            events.clear();
        }
    }

    @NotNull
    public synchronized DBPConnectionEventType[] getDeclaredEvents() {
        if (events == null) {
            return EMPTY_EVENTS;
        }
        Set<DBPConnectionEventType> eventTypes = events.keySet();
        return eventTypes.toArray(EMPTY_EVENTS);
    }

    ////////////////////////////////////////////////////
    // Network handlers

    @NotNull
    public synchronized List<DBWHandlerConfiguration> getHandlers() {
        if (handlers == null) {
            return Collections.emptyList();
        }
        return handlers;
    }

    public synchronized void setHandlers(@NotNull List<DBWHandlerConfiguration> handlers) {
        if (this.handlers != null) {
            this.handlers.clear();
            this.handlers.addAll(handlers);
        }
    }

    public synchronized void updateHandler(@NotNull DBWHandlerConfiguration handler) {
        if (this.handlers != null) {
            for (int i = 0; i < handlers.size(); i++) {
                if (handlers.get(i).getId().equals(handler.getId())) {
                    handlers.set(i, handler);
                    return;
                }
            }
        } else {
            this.handlers = new ArrayList<>();
        }
        this.handlers.add(handler);
    }

    @Nullable
    public synchronized DBWHandlerConfiguration getHandler(@NotNull String id) {
        if (handlers != null) {
            for (DBWHandlerConfiguration cfg : handlers) {
                if (cfg.getId().equals(id)) {
                    return cfg;
                }
            }
        }
        return null;
    }

    public synchronized void removeHandler(@NotNull String id) {
        if (handlers != null) {
            handlers.removeIf(handler -> handler.getId().equals(id));
        }
    }

    public boolean hasHandler(@NotNull String id) {
        return getHandler(id) != null;
    }

    ////////////////////////////////////////////////////
    // Misc

    @NotNull
    public DBPConnectionType getConnectionType() {
        return connectionType;
    }

    public void setConnectionType(@NotNull DBPConnectionType connectionType) {
        this.connectionType = connectionType;
    }

    @NotNull
    public DBPDriverConfigurationType getConfigurationType() {
        return configurationType;
    }

    public void setConfigurationType(@NotNull DBPDriverConfigurationType configurationType) {
        this.configurationType = configurationType;
    }

    /**
     * Color in RGB format
     *
     * @return RGB color or null
     */
    @Nullable
    public String getConnectionColor() {
        return connectionColor;
    }

    public void setConnectionColor(@Nullable String color) {
        this.connectionColor = color;
    }

    @NotNull
    public DBPConnectionBootstrap getBootstrap() {
        return bootstrap;
    }

    /**
     * Keep-Alive interval (seconds).
     * Zero or negative means no keep-alive.
     */
    public int getKeepAliveInterval() {
        return keepAliveInterval;
    }

    public void setKeepAliveInterval(int keepAliveInterval) {
        this.keepAliveInterval = keepAliveInterval;
    }

    public boolean isCloseIdleConnection() {
        return closeIdleConnection;
    }

    public void setCloseIdleConnection(boolean closeIdleConnection) {
        this.closeIdleConnection = closeIdleConnection;
    }

    public int getCloseIdleInterval() {
        return closeIdleInterval;
    }

    public void setCloseIdleInterval(int closeIdleInterval) {
        this.closeIdleInterval = closeIdleInterval;
    }

    @Nullable
    public String getConfigProfileSource() {
        return configProfileSource;
    }

    public void setConfigProfileSource(@Nullable String configProfileSource) {
        this.configProfileSource = configProfileSource;
    }

    @Nullable
    public String getConfigProfileName() {
        return configProfileName;
    }

    public void setConfigProfileName(@Nullable String configProfileName) {
        this.configProfileName = configProfileName;
    }

    /**
     * Sets the network profile for this configuration.
     * <p>
     * If {@code null} is passed, only the profile configuration is cleared.
     * Otherwise, the profile configuration is updated, and the connection's
     * network handlers are replaced with the profile's outside of Team Edition.
     *
     * @param profile the network profile
     */
    public synchronized void setConfigProfile(@Nullable DBWNetworkProfile profile) {
        if (profile == null) {
            configProfileSource = null;
            configProfileName = null;
        } else {
            configProfileSource = profile.getProfileSource();
            configProfileName = profile.getProfileId();

            if (handlers != null) {
                handlers.clear();
            }
            if (!DBWorkbench.isDistributed()) {
                for (DBWHandlerConfiguration handlerConfig : profile.getConfigurations()) {
                    if (handlerConfig.isEnabled()) {
                        updateHandler(new DBWHandlerConfiguration(handlerConfig));
                    }
                }
            }
        }
    }

    ///////////////////////////////////////////////////////////
    // Authentication

    @Nullable
    public String getAuthModelId() {
        return authModelId;
    }

    @NotNull
    public <T extends DBAAuthCredentials> DBAAuthModel<T> getAuthModel() {
        if (!CommonUtils.isEmpty(authModelId)) {
            DBPAuthModelDescriptor authModelDesc = getAuthModelDescriptor(authModelId);
            if (authModelDesc != null) {
                return authModelDesc.getInstance();
            } else {
                log.error("Authentication model '" + authModelId + "' not found. Use default.");
            }
        }
        return AuthModelDatabaseNative.INSTANCE;
    }

    @NotNull
    public DBPAuthModelDescriptor getAuthModelDescriptor() {
        if (!CommonUtils.isEmpty(authModelId)) {
            DBPAuthModelDescriptor authModelDesc = getAuthModelDescriptor(authModelId);
            if (authModelDesc != null) {
                return authModelDesc;
            } else {
                log.error("Authentication model '" + authModelId + "' not found. Use default.");
            }
        }
        DBPAuthModelDescriptor defModel = getAuthModelDescriptor(AuthModelDatabaseNative.ID);
        assert defModel != null;
        return defModel;
    }

    @Nullable
    private DBPAuthModelDescriptor getAuthModelDescriptor(@NotNull String id) {
        return DBWorkbench.getPlatform().getDataSourceProviderRegistry().getAuthModel(id);
    }

    public void setAuthModelId(@NotNull String authModelId) {
        this.authModelId = authModelId;
    }

    public String getAuthProperty(@NotNull String name) {
        return authProperties == null ? null : authProperties.get(name);
    }

    @NotNull
    public Map<String, String> getAuthProperties() {
        if (authProperties == null) {
            return Collections.emptyMap();
        }
        return authProperties;
    }

    public void setAuthProperties(@Nullable Map<String, String> authProperties) {
        if (authProperties == null) {
            this.authProperties = null;
        } else {
            this.authProperties = new LinkedHashMap<>(authProperties);
        }
    }

    public void setAuthProperty(@NotNull String name, @Nullable String value) {
        if (authProperties == null) {
            authProperties = new LinkedHashMap<>();
        }
        if (value == null) {
            this.authProperties.remove(name);
        } else {
            this.authProperties.put(name, value);
        }
    }

    ///////////////////////////////////////////////////////////
    // Misc

    @Override
    public String toString() {
        return "ConnectionConfiguration: " + (url == null ? databaseName : url);
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof DBPConnectionConfiguration source)) {
            return false;
        }
        return
            CommonUtils.equalOrEmptyStrings(this.hostName, source.hostName) &&
                CommonUtils.equalOrEmptyStrings(this.hostPort, source.hostPort) &&
                CommonUtils.equalOrEmptyStrings(this.serverName, source.serverName) &&
                CommonUtils.equalOrEmptyStrings(this.databaseName, source.databaseName) &&
                CommonUtils.equalOrEmptyStrings(this.userName, source.userName) &&
                CommonUtils.equalOrEmptyStrings(this.userPassword, source.userPassword) &&
                CommonUtils.equalOrEmptyStrings(this.url, source.url) &&
                CommonUtils.equalObjects(this.configurationType, source.configurationType) &&
                CommonUtils.equalObjects(this.clientHomeId, source.clientHomeId) &&
                CommonUtils.equalObjects(this.configProfileSource, source.configProfileSource) &&
                CommonUtils.equalObjects(this.configProfileName, source.configProfileName) &&
                CommonUtils.equalObjects(this.authModelId, source.authModelId) &&
                CommonUtils.equalObjects(this.authProperties, source.authProperties) &&
                CommonUtils.equalObjects(this.connectionType, source.connectionType) &&
                CommonUtils.equalObjects(this.properties, source.properties) &&
                CommonUtils.equalObjects(this.providerProperties, source.providerProperties) &&
                CommonUtils.equalObjects(this.events, source.events) &&
                CommonUtils.equalObjects(this.handlers, source.handlers) &&
                CommonUtils.equalObjects(this.bootstrap, source.bootstrap) &&
                this.keepAliveInterval == source.keepAliveInterval &&
                this.closeIdleConnection == source.closeIdleConnection &&
                this.closeIdleInterval == source.closeIdleInterval;
    }

    public void resolveDynamicVariables(IVariableResolver variableResolver) {
        hostName = GeneralUtils.replaceVariables(hostName, variableResolver);
        hostPort = GeneralUtils.replaceVariables(hostPort, variableResolver);
        serverName = GeneralUtils.replaceVariables(serverName, variableResolver);
        databaseName = GeneralUtils.replaceVariables(databaseName, variableResolver);
        userName = GeneralUtils.replaceVariables(userName, variableResolver);
        userPassword = GeneralUtils.replaceVariables(userPassword, variableResolver);
        url = GeneralUtils.replaceVariables(url, variableResolver);

        resolveDynamicVariablesInMap(this.properties, variableResolver);
        resolveDynamicVariablesInMap(this.authProperties, variableResolver);
        resolveDynamicVariablesInMap(this.providerProperties, variableResolver);
        if (handlers != null) {
            synchronized (this) {
                for (DBWHandlerConfiguration handler : handlers) {
                    if (handler.isEnabled()) {
                        handler.resolveDynamicVariables(variableResolver);
                    }
                }
            }
        }
        bootstrap.resolveDynamicVariables(variableResolver);
    }

    private void resolveDynamicVariablesInMap(Map<String, String> map, IVariableResolver variableResolver) {
        if (map == null) {
            return;
        }
        for (Map.Entry<String, String> prop : map.entrySet()) {
            prop.setValue(GeneralUtils.replaceVariables(prop.getValue(), variableResolver));
        }
    }

}
