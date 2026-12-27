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
package org.jkiss.dbeaver.ui.editors.sql.templates;

import org.eclipse.jface.text.templates.Template;
import org.eclipse.jface.text.templates.persistence.TemplatePersistenceData;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.WorkspaceConfigEventManager;
import org.jkiss.dbeaver.model.rm.RMConstants;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.xml.SAXListener;
import org.jkiss.utils.xml.SAXReader;
import org.jkiss.utils.xml.XMLBuilder;
import org.xml.sax.Attributes;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Settings of user-defined SQL templates: the action performed on apply and an optional shortcut.
 * <p>
 * Settings are keyed by a stable template key (see {@link SQLTemplatesUtils#getTemplateKey}) rather than
 * by the mutable template name, so renaming a template does not detach its action and shortcut. The
 * patterns themselves remain in the standard SQL template store, so templates and their settings are
 * managed as a single feature.
 */
public class SQLTemplateSettingsRegistry {

    private static final Log log = Log.getLog(SQLTemplateSettingsRegistry.class);

    private static final String ROOT_ELEMENT = "template-settings"; //$NON-NLS-1$
    private static final String TEMPLATE_ELEMENT = "template"; //$NON-NLS-1$
    private static final String ATTR_KEY = "key"; //$NON-NLS-1$
    private static final String ATTR_NAME = "name"; //$NON-NLS-1$
    private static final String ATTR_ACTION = "action"; //$NON-NLS-1$
    private static final String ATTR_BINDING = "binding"; //$NON-NLS-1$

    private static SQLTemplateSettingsRegistry instance;

    private final Map<String, SQLTemplateSettings> settings = new LinkedHashMap<>();
    private boolean loaded;

    public static synchronized SQLTemplateSettingsRegistry getInstance() {
        if (instance == null) {
            instance = new SQLTemplateSettingsRegistry();
        }
        return instance;
    }

    private SQLTemplateSettingsRegistry() {
    }

    /**
     * Returns the settings of the given template or the default settings if none are stored.
     */
    @NotNull
    public synchronized SQLTemplateSettings getSettings(@NotNull Template template) {
        return getSettingsByKey(SQLTemplatesUtils.getTemplateKey(template));
    }

    /**
     * Returns the settings stored for the given stable template key or the default settings.
     */
    @NotNull
    public synchronized SQLTemplateSettings getSettingsByKey(@NotNull String templateKey) {
        ensureLoaded();
        SQLTemplateSettings templateSettings = settings.get(templateKey);
        return templateSettings == null ? new SQLTemplateSettings(SQLTemplateAction.INSERT, null) : templateSettings;
    }

    /**
     * Returns an immutable copy of all configured template settings keyed by stable template key.
     */
    @NotNull
    public synchronized Map<String, SQLTemplateSettings> getAllSettings() {
        ensureLoaded();
        return Map.copyOf(settings);
    }

    /**
     * Stores the settings of the template with the given stable key.
     */
    public synchronized void updateSettings(@NotNull String templateKey, @NotNull SQLTemplateSettings templateSettings) {
        ensureLoaded();
        if (templateSettings.isDefault()) {
            settings.remove(templateKey);
        } else {
            settings.put(templateKey, templateSettings);
        }
        save();
    }

    /**
     * Removes the settings of the template with the given stable key.
     */
    public synchronized void removeSettings(@NotNull String templateKey) {
        ensureLoaded();
        if (settings.remove(templateKey) != null) {
            save();
        }
    }

    private void ensureLoaded() {
        if (!loaded) {
            loaded = true;
            load();
            WorkspaceConfigEventManager.addConfigChangedListener(SQLTemplatesConstants.SETTINGS_CONFIG_FILE, o -> load());
            WorkspaceConfigEventManager.addConfigChangedListener(SQLTemplateStore.TEMPLATES_CONFIG_XML, o -> {
                pruneMissingTemplates();
                SQLTemplatesBindingUtils.refreshTemplateBindings(getAllSettings());
            });
        }
    }

    /**
     * Removes settings of templates which no longer exist in the template store.
     * Prevents orphaned shortcuts from being restored if a template with the same name is created later.
     */
    public synchronized void pruneMissingTemplates() {
        ensureLoaded();
        Set<String> existingKeys = SQLTemplatesUtils.getTemplateKeys();
        if (settings.keySet().removeIf(key -> !existingKeys.contains(key))) {
            save();
        }
    }

    private synchronized void load() {
        settings.clear();
        try {
            String content = DBWorkbench.getPlatform().getProductConfigurationController()
                    .loadConfigurationFile(SQLTemplatesConstants.SETTINGS_CONFIG_FILE);
            if (CommonUtils.isNotEmpty(content)) {
                try (StringReader is = new StringReader(content)) {
                    SAXReader parser = new SAXReader(is);
                    parser.parse(new SettingsParser());
                }
                migrateLegacyKeys();
            }
        } catch (Throwable ex) {
            log.warn("Can't load SQL template settings from " + SQLTemplatesConstants.SETTINGS_CONFIG_FILE, ex);
        } finally {
            SQLTemplatesBindingUtils.refreshTemplateBindings(Map.copyOf(settings));
        }
    }

    /**
     * Moves settings stored by template name to the stable id-based key when the template has an id.
     */
    private void migrateLegacyKeys() {
        Map<String, SQLTemplateSettings> migrated = new LinkedHashMap<>();
        boolean changed = false;
        for (Map.Entry<String, SQLTemplateSettings> entry : settings.entrySet()) {
            String key = entry.getKey();
            if (SQLTemplatesUtils.isNameBasedKey(key)) {
                String templateName = SQLTemplatesUtils.getTemplateNameFromKey(key);
                TemplatePersistenceData data = SQLTemplatesUtils.findTemplateData(templateName);
                if (data != null) {
                    String idKey = SQLTemplatesUtils.getTemplateKey(data);
                    if (!idKey.equals(key)) {
                        migrated.put(idKey, entry.getValue());
                        changed = true;
                        continue;
                    }
                }
            }
            migrated.put(key, entry.getValue());
        }
        if (changed) {
            settings.clear();
            settings.putAll(migrated);
            save();
        }
    }

    private synchronized void save() {
        try {
            if (!DBWorkbench.getPlatform().getWorkspace().hasRealmPermission(RMConstants.PERMISSION_CONFIGURATION_MANAGER)) {
                log.warn("The user has no permission to save SQL template settings");
                return;
            }
            StringWriter out = new StringWriter();
            XMLBuilder xml = new XMLBuilder(out, GeneralUtils.UTF8_ENCODING);
            xml.setBeautify(true);
            xml.startElement(ROOT_ELEMENT);
            for (Map.Entry<String, SQLTemplateSettings> entry : settings.entrySet()) {
                SQLTemplateSettings templateSettings = entry.getValue();
                xml.startElement(TEMPLATE_ELEMENT);
                xml.addAttribute(ATTR_KEY, entry.getKey());
                if (templateSettings.hasShortcut()) {
                    xml.addAttribute(ATTR_BINDING, templateSettings.getShortcut());
                }
                xml.addAttribute(ATTR_ACTION, templateSettings.getAction().getId());
                xml.endElement();
            }
            xml.endElement();
            xml.flush();
            out.flush();

            DBWorkbench.getPlatform().getProductConfigurationController()
                    .saveConfigurationFile(SQLTemplatesConstants.SETTINGS_CONFIG_FILE, out.getBuffer().toString());
            SQLTemplatesBindingUtils.refreshTemplateBindings(Map.copyOf(settings));
        } catch (Throwable ex) {
            log.warn("Failed to save SQL template settings to " + SQLTemplatesConstants.SETTINGS_CONFIG_FILE, ex);
        }
    }

    private class SettingsParser implements SAXListener {

        @Override
        public void saxStartElement(
                @NotNull SAXReader reader,
                @Nullable String namespaceURI,
                @NotNull String localName,
                @NotNull Attributes attributes
        ) {
            if (TEMPLATE_ELEMENT.equals(localName)) {
                String key = attributes.getValue(ATTR_KEY);
                if (CommonUtils.isEmpty(key)) {
                    // Backward compatibility with settings written before stable keys were introduced
                    String name = attributes.getValue(ATTR_NAME);
                    if (CommonUtils.isEmpty(name)) {
                        return;
                    }
                    key = SQLTemplatesUtils.getNewTemplateKey(name);
                }
                SQLTemplateAction action = SQLTemplateAction.byId(attributes.getValue(ATTR_ACTION));
                String shortcut = attributes.getValue(ATTR_BINDING);
                settings.put(key, new SQLTemplateSettings(action, shortcut));
            }
        }

        @Override
        public void saxText(@NotNull SAXReader reader, @NotNull String data) {
        }

        @Override
        public void saxEndElement(@NotNull SAXReader reader, @Nullable String namespaceURI, @NotNull String localName) {
        }
    }
}
