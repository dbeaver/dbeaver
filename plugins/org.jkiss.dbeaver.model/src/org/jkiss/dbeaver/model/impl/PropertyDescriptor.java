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
package org.jkiss.dbeaver.model.impl;

import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.InvalidRegistryObjectException;
import org.eclipse.core.runtime.RegistryFactory;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPConditionalProperty;
import org.jkiss.dbeaver.model.DBPNamedObject2;
import org.jkiss.dbeaver.model.DBPNamedObjectLocalized;
import org.jkiss.dbeaver.model.DBPObjectWithDescriptionLocalized;
import org.jkiss.dbeaver.model.meta.IPropertyValueListProvider;
import org.jkiss.dbeaver.model.meta.PropertyLength;
import org.jkiss.dbeaver.model.preferences.DBPPropertyDescriptor;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

/**
 * PropertyDescriptor
 */
public class PropertyDescriptor implements DBPPropertyDescriptor, IPropertyValueListProvider<Object>, DBPNamedObject2,
    DBPConditionalProperty, DBPNamedObjectLocalized, DBPObjectWithDescriptionLocalized {

    public static final String CURRENT_DATE_STRING_VAR_PREFIX = "${now as ";
    private static final String SHARED_TEXT_PREFIX = "@common.";
    private static final String SHARED_TEXT_BUNDLE = "OSGI-INF.l10n.bundle";

    public enum PropertyType {
        t_string(String.class),
        t_boolean(Boolean.class),
        t_short(Short.class),
        t_integer(Integer.class),
        t_long(Long.class),
        t_float(Float.class),
        t_double(Double.class),
        t_numeric(Double.class),
        t_file(String.class);
        private final Class<?> valueType;

        PropertyType(Class<?> valueType) {
            this.valueType = valueType;
        }

        public Class<?> getValueType() {
            return valueType;
        }
    }

    private static final Log log = Log.getLog(PropertyDescriptor.class);

    public static final String TAG_PROPERTY_GROUP = "propertyGroup"; //NON-NLS-1
    public static final String NAME_UNDEFINED = "<undefined>"; //NON-NLS-1
    public static final String TAG_PROPERTY = "property"; //NON-NLS-1

    public static final String ATTR_ID = "id"; //NON-NLS-1
    public static final String ATTR_LABEL = "label"; //NON-NLS-1
    public static final String ATTR_DESCRIPTION = "description"; //NON-NLS-1
    public static final String ATTR_HINT = "hint"; //NON-NLS-1
    public static final String ATTR_TYPE = "type"; //NON-NLS-1
    private static final String ATTR_REQUIRED = "required"; //NON-NLS-1
    private static final String ATTR_DEFAULT_VALUE = "defaultValue"; //NON-NLS-1
    private static final String ATTR_VALID_VALUES = "validValues"; //NON-NLS-1
    private static final String ATTR_ALLOW_CUSTOM_VALUES = "allowCustomValues";
    private static final String ATTR_FEATURES = "features";
    private static final String ATTR_LENGTH = "length";
    private static final String ATTR_DESKTOP = "desktop";
    private static final String ATTR_HIDDEN = "hidden";
    private static final String ATTR_HIDE_EXPR = "hideExpr";
    private static final String ATTR_READ_ONLY_EXPR = "readOnlyExpr";

    private static final String VALUE_SPLITTER = ","; //NON-NLS-1

    @NotNull
    private final String id;
    private String name;
    private final String description;
    private final String hint;
    private final String category;
    @Nullable
    private final transient IConfigurationElement configurationElement;
    private transient Class<?> type;
    private PropertyType propertyType;
    private final boolean required;
    private Object defaultValue;
    private Object[] validValues;
    private boolean allowCustomValues = true;
    private final boolean editable;
    private final boolean desktop;
    private final boolean hidden;
    @NotNull
    private final PropertyLength length;
    private String[] features;
    private String hideExpr;
    private String readOnlyExpr;

    public static DBPPropertyDescriptor[] extractPropertyGroups(IConfigurationElement config) {
        List<DBPPropertyDescriptor> props = new ArrayList<>();
        for (IConfigurationElement prop : ArrayUtils.safeArray(config.getChildren(PropertyDescriptor.TAG_PROPERTY_GROUP))) {
            props.addAll(PropertyDescriptor.extractProperties(prop));
        }
        return props.toArray(new DBPPropertyDescriptor[0]);
    }

    public static List<DBPPropertyDescriptor> extractProperties(IConfigurationElement config) {
        String category = getPropertyCategory(config);
        List<DBPPropertyDescriptor> properties = new ArrayList<>();
        IConfigurationElement[] propElements = config.getChildren(PropertyDescriptor.TAG_PROPERTY);
        for (IConfigurationElement prop : propElements) {
            properties.add(new PropertyDescriptor(category, prop));
        }
        return properties;
    }

    @NotNull
    protected static String getPropertyCategory(IConfigurationElement config) {
        String category = NAME_UNDEFINED;
        if (TAG_PROPERTY_GROUP.equals(config.getName())) {
            category = readDisplayAttribute(config, ATTR_LABEL, null);
            if (CommonUtils.isEmpty(category)) {
                category = NAME_UNDEFINED;
            }
        }
        return category;
    }

    public PropertyDescriptor(
        String category,
        @NotNull String id,
        String name,
        String description,
        boolean required,
        Class<?> type,
        Object defaultValue,
        Object[] validValues)
    {
        this.category = category;
        this.configurationElement = null;
        this.id = id;
        this.name = name;
        this.description = description;
        this.required = required;
        this.desktop = false;
        this.hidden = false;
        this.type = type;
        this.defaultValue = defaultValue;
        this.validValues = validValues;
        this.editable = true;
        this.length = PropertyLength.LONG;
        this.hint = null;
    }

    public PropertyDescriptor(String category, IConfigurationElement config) {
        this.category = category;
        this.configurationElement = config;
        this.id = config.getAttribute(ATTR_ID);
        this.name = readDisplayAttribute(config, ATTR_LABEL, null);
        if (CommonUtils.isEmpty(this.name)) {
            this.name = CommonUtils.toString(this.id);
        }
        this.description = readDisplayAttribute(config, ATTR_DESCRIPTION, null);
        this.hint = config.getAttribute(ATTR_HINT);
        this.required = CommonUtils.getBoolean(config.getAttribute(ATTR_REQUIRED));
        this.desktop = CommonUtils.getBoolean(config.getAttribute(ATTR_DESKTOP), false);
        this.hidden = CommonUtils.getBoolean(config.getAttribute(ATTR_HIDDEN), false);
        this.hideExpr = CommonUtils.nullIfEmpty(config.getAttribute(ATTR_HIDE_EXPR));
        this.readOnlyExpr = CommonUtils.nullIfEmpty(config.getAttribute(ATTR_READ_ONLY_EXPR));
        String typeString = config.getAttribute(ATTR_TYPE);
        if (typeString == null) {
            propertyType = PropertyType.t_string;
            type = String.class;
        } else {
            try {
                propertyType = PropertyType.valueOf("t_" + typeString);
                type = propertyType.getValueType();
            } catch (IllegalArgumentException ex) {
                log.warn(ex);
                type = String.class;
            }
        }
        this.defaultValue = convertString(config.getAttribute(ATTR_DEFAULT_VALUE), type);
        String valueList = config.getAttribute(ATTR_VALID_VALUES);
        if (valueList != null) {
            final String[] values = valueList.split(VALUE_SPLITTER);
            validValues = new Object[values.length];
            for (int i = 0, valuesLength = values.length; i < valuesLength; i++) {
                validValues[i] = convertString(values[i], type);
            }
        }
        this.allowCustomValues = CommonUtils.getBoolean(config.getAttribute(ATTR_ALLOW_CUSTOM_VALUES), true);
        String featuresString = config.getAttribute(ATTR_FEATURES);
        if (!CommonUtils.isEmpty(featuresString)) {
            this.features = featuresString.split(",");
        }

        this.editable = true;

        this.length = CommonUtils.valueOf(PropertyLength.class, config.getAttribute(ATTR_LENGTH), PropertyLength.LONG);
    }

    public static Object convertString(String value, Class<?> valueType) {
        if (!CommonUtils.isEmpty(value) && valueType == String.class && value.startsWith(CURRENT_DATE_STRING_VAR_PREFIX)) {
            String pattern = value.substring(9, value.length() - 1);
            return new SimpleDateFormat(pattern).format(new Date());
        } else {
            return GeneralUtils.convertString(value, valueType);
        }
    }

    public PropertyDescriptor(String category, @NotNull String id, String name, String description, Class<?> type, boolean required, Object defaultValue, String[] validValues, boolean editable) {
        this.category = category;
        this.configurationElement = null;
        this.id = id;
        this.name = name;
        this.description = description;
        this.type = type;
        this.required = required;
        this.desktop = false;
        this.hidden = false;
        this.defaultValue = defaultValue;
        this.validValues = validValues;
        this.editable = editable;
        if (type != null && type != String.class) {
            this.length = PropertyLength.LONG;
        } else {
            this.length = PropertyLength.MULTILINE;
        }
        this.hint = null;
    }

    @NotNull
    @Override
    public String getName() {
        return name;
    }

    @Override
    public void setName(@NotNull String name) {
        this.name = name;
    }

    @Nullable
    @Override
    public String getCategory() {
        return category;
    }

    @Nullable
    public String getLocalizedCategory(@NotNull String locale) {
        try {
            if (configurationElement != null &&
                configurationElement.getParent() instanceof IConfigurationElement group &&
                TAG_PROPERTY_GROUP.equals(group.getName())) {
                String localizedCategory = readDisplayAttribute(group, ATTR_LABEL, locale);
                if (!CommonUtils.isEmpty(localizedCategory)) {
                    return localizedCategory;
                }
            }
        } catch (InvalidRegistryObjectException e) {
            // The contribution may have been removed since the descriptor was created.
        }
        return getCategory();
    }

    @NotNull
    @Override
    public String getId() {
        return id;
    }

    @NotNull
    @Override
    public String getDisplayName() {
        return name;
    }

    @NotNull
    @Override
    public String getLocalizedName(@NotNull String locale) {
        String localizedName = getLocalizedAttribute(ATTR_LABEL, locale);
        return CommonUtils.isEmpty(localizedName) ? getDisplayName() : localizedName;
    }

    @Override
    public String getDescription() {
        return description;
    }

    @Nullable
    @Override
    public String getLocalizedDescription(@NotNull String locale) {
        String localizedDescription = getLocalizedAttribute(ATTR_DESCRIPTION, locale);
        return localizedDescription == null ? getDescription() : localizedDescription;
    }

    @Nullable
    private String getLocalizedAttribute(@NotNull String attribute, @NotNull String locale) {
        try {
            if (configurationElement != null) {
                return readDisplayAttribute(configurationElement, attribute, locale);
            }
        } catch (InvalidRegistryObjectException e) {
            // The contribution may have been removed since the descriptor was created.
        }
        return null;
    }

    private static boolean isMultiLanguage() {
        var registry = RegistryFactory.getRegistry();
        return registry != null && registry.isMultiLanguage();
    }

    /**
     * Ordinary Eclipse NLS keys belong to the contributing bundle.
     * {@code @common.*} references explicitly use the model bundle's shared connection text.
     */
    @Nullable
    public static String readDisplayAttribute(
        @NotNull IConfigurationElement element,
        @NotNull String attribute,
        @Nullable String locale
    ) {
        String value = element.getAttribute(attribute);
        if (value != null && value.startsWith(SHARED_TEXT_PREFIX)) {
            Locale displayLocale = locale == null ? Locale.getDefault() : Locale.forLanguageTag(locale.replace('_', '-'));
            try {
                return ResourceBundle.getBundle(
                    SHARED_TEXT_BUNDLE,
                    displayLocale,
                    PropertyDescriptor.class.getClassLoader(),
                    ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES)
                ).getString(value.substring(1));
            } catch (MissingResourceException e) {
                log.warn("Missing shared connection text: " + value, e);
                return value;
            }
        }
        return locale != null && isMultiLanguage() ? element.getAttribute(attribute, locale) : value;
    }

    @Override
    public String getHint() {
        return hint;
    }

    @Override
    public Object getDefaultValue() {
        return defaultValue;
    }

    public void setDefaultValue(Object defaultValue) {
        this.defaultValue = defaultValue;
    }

    @Override
    public boolean isEditable(Object object) {
        return editable;
    }

    @NotNull
    @Override
    public PropertyLength getLength() {
        return length;
    }

    public PropertyType getPropertyType() {
        return propertyType;
    }

    @Override
    public Class<?> getDataType() {
        return type;
    }

    @Override
    public boolean isRequired() {
        return required;
    }

    @Override
    public boolean isDesktop() {
        return desktop;
    }

    @Override
    public boolean isHidden() {
        return hidden;
    }

    @Override
    public boolean allowCustomValue() {
        return ArrayUtils.isEmpty(validValues) || allowCustomValues;
    }

    @Nullable
    @Override
    public Object[] getPossibleValues(Object object) {
        return validValues;
    }

    public String[] getFeatures() {
        String[] allFeatures = features;
        if (isRequired()) {
            if (allFeatures == null) {
                allFeatures = new String[] { "required" };
            } else {
                allFeatures = ArrayUtils.add(String.class, allFeatures, "required");
            }
        }
        return allFeatures;
    }

    @Nullable
    @Override
    public String[] getRequiredFeatures() {
        return null;
    }

    @Override
    public boolean hasFeature(@NotNull String feature) {
        return features != null && ArrayUtils.contains(features, feature);
    }

    @Nullable
    @Override
    public String getHideExpression() {
        return hideExpr;
    }

    @Nullable
    @Override
    public String getReadOnlyExpression() {
        return readOnlyExpr;
    }

    @Override
    public String toString() {
        return id + " (" + name + ")";
    }
}
