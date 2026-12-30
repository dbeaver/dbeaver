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
package org.jkiss.dbeaver.registry.network;

import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.InvalidRegistryObjectException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.impl.AbstractContextDescriptor;
import org.jkiss.dbeaver.model.impl.PropertyDescriptor;
import org.jkiss.dbeaver.model.net.DBWHandlerDescriptor;
import org.jkiss.dbeaver.model.net.DBWHandlerType;
import org.jkiss.dbeaver.model.net.DBWNetworkHandler;
import org.jkiss.dbeaver.model.preferences.DBPPropertyDescriptor;
import org.jkiss.dbeaver.registry.RegistryConstants;
import org.jkiss.dbeaver.runtime.properties.ObjectAttributeDescriptor;
import org.jkiss.dbeaver.utils.ExtensionLocalizationUtils;
import org.jkiss.utils.CommonUtils;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * NetworkHandlerDescriptor
 */
public class NetworkHandlerDescriptor extends AbstractContextDescriptor implements DBWHandlerDescriptor {
    public static final String EXTENSION_ID = "org.jkiss.dbeaver.networkHandler"; //$NON-NLS-1$
    private static final Log log = Log.getLog(NetworkHandlerDescriptor.class);

    private final IConfigurationElement configurationElement;
    private final String id;
    private final String label;
    private final String codeName;
    private final String prefix;
    private final String description;
    private final DBWHandlerType type;
    private final boolean secured;
    private final ObjectType handlerType;
    private final int order;
    private final List<String> replacesIDs;
    private NetworkHandlerDescriptor replacedBy;
    private final ObjectType propertiesType;
    @Nullable
    private DBPPropertyDescriptor[] properties;
    private final boolean isDistributed; // see getter
    private final boolean isDesktop;

    NetworkHandlerDescriptor(
        IConfigurationElement config) {
        super(config);

        this.configurationElement = config;
        this.id = config.getAttribute(RegistryConstants.ATTR_ID);
        this.codeName = config.getAttribute("codeName") == null ? this.id : config.getAttribute("codeName");
        this.prefix = config.getAttribute("prefix") == null ? this.id : config.getAttribute("prefix");
        this.label = ExtensionLocalizationUtils.readDisplayAttribute(config, RegistryConstants.ATTR_LABEL, null);
        this.description = ExtensionLocalizationUtils.readDisplayAttribute(config, RegistryConstants.ATTR_DESCRIPTION, null);
        this.type = DBWHandlerType.valueOf(config.getAttribute(RegistryConstants.ATTR_TYPE).toUpperCase(Locale.ENGLISH));
        this.secured = CommonUtils.getBoolean(config.getAttribute(RegistryConstants.ATTR_SECURED), false);
        this.handlerType = new ObjectType(config.getAttribute(RegistryConstants.ATTR_HANDLER_CLASS));
        this.order = CommonUtils.toInt(config.getAttribute(RegistryConstants.ATTR_ORDER), 1);
        this.isDistributed = CommonUtils.getBoolean(config.getAttribute("distributed"), false);
        this.isDesktop = CommonUtils.getBoolean(config.getAttribute("desktop"), true);

        this.replacesIDs = Arrays.stream(config.getChildren("replace"))
            .map(re -> re.getAttribute("id"))
            .collect(Collectors.toList());

        this.propertiesType = new ObjectType(config, "propertiesClass");
        if (propertiesType.getImplName() == null) {
            this.properties = PropertyDescriptor.extractPropertyGroups(config);
        }
    }

    @Override
    @NotNull
    public String getId() {
        return id;
    }

    @Override
    @NotNull
    public String getCodeName() {
        return codeName;
    }

    @NotNull
    @Override
    public String getPrefix() {
        return prefix;
    }

    @Override
    public String getLabel() {
        return label;
    }

    @Override
    public String getDescription() {
        return description;
    }

    public String getLocalizedLabel(@NotNull String locale) {
        return getLocalizedAttribute(RegistryConstants.ATTR_LABEL, locale, getLabel());
    }

    @Nullable
    public String getLocalizedDescription(@NotNull String locale) {
        return getLocalizedAttribute(RegistryConstants.ATTR_DESCRIPTION, locale, getDescription());
    }

    @Nullable
    private String getLocalizedAttribute(@NotNull String attribute, @NotNull String locale, @Nullable String defaultValue) {
        try {
            String localizedValue = ExtensionLocalizationUtils.readDisplayAttribute(configurationElement, attribute, locale);
            if (localizedValue != null) {
                return localizedValue;
            }
        } catch (InvalidRegistryObjectException e) {
            // The contribution may have been removed since the descriptor was created.
        }
        return defaultValue;
    }

    @NotNull
    @Override
    public DBWHandlerType getType() {
        return type;
    }

    @Override
    public boolean isSecured() {
        return secured;
    }

    @NotNull
    @Override
    public synchronized DBPPropertyDescriptor[] getHandlerProperties() {
        // Avoid activating handler bundles while the registry is being populated.
        if (properties == null) {
            properties = ObjectAttributeDescriptor.extractAnnotations(null, propertiesType.getImplClass(), null, null)
                .stream().filter(property -> !property.isHidden()).toArray(DBPPropertyDescriptor[]::new);
        }
        return properties;
    }

    public int getOrder() {
        return order;
    }

    public boolean matches(DBPDriver driver) {
        try {
            return appliesTo(driver.getDataSourceProvider(), driver);
        } catch (Exception e) {
            log.debug(e);
            return false;
        }
    }

    @NotNull
    public ObjectType getHandlerType() {
        return handlerType;
    }

    @NotNull
    @Override
    public String getImplClassName() {
        return getHandlerType().getImplName();
    }

    @NotNull
    @Override
    public <T extends DBWNetworkHandler> T createHandler(@NotNull Class<T> impl) throws DBException {
        return handlerType.createInstance(impl);
    }

    public boolean replaces(NetworkHandlerDescriptor otherDesc) {
        return replacesIDs.contains(otherDesc.id);
    }

    @Override
    public String toString() {
        return id;
    }

    NetworkHandlerDescriptor getReplacedBy() {
        return replacedBy;
    }

    void setReplacedBy(NetworkHandlerDescriptor replacedBy) {
        this.replacedBy = replacedBy;
    }

    @Override
    public boolean isDistributed() {
        return isDistributed;
    }

    // Handler works in desktop application only
    public boolean isDesktopHandler() {
        return isDesktop;
    }
}
