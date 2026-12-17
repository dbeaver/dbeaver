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

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Helpers for reading and modifying the SQL template store.
 * <p>
 * Template settings are keyed by a stable template key rather than by the template name, so renaming
 * a template does not detach its action and shortcut. Contributed templates and user templates added
 * through this class have an id, which is used as the key. Old user templates without an id fall back
 * to a name-based key.
 */
public final class SQLTemplatesUtils {

    private static final Log log = Log.getLog(SQLTemplatesUtils.class);

    private static final String ID_KEY_PREFIX = "id:"; //$NON-NLS-1$
    private static final String NAME_KEY_PREFIX = "name:"; //$NON-NLS-1$

    private SQLTemplatesUtils() {
    }

    /**
     * Returns the persistence data of the template with the specified name or null if none exists.
     */
    @Nullable
    public static TemplatePersistenceData findTemplateData(@Nullable String templateName) {
        if (templateName == null) {
            return null;
        }
        for (TemplatePersistenceData data : getTemplateStore().getTemplateData(false)) {
            if (templateName.equals(data.getTemplate().getName())) {
                return data;
            }
        }
        return null;
    }

    /**
     * Returns the stable settings key of the given template.
     */
    @NotNull
    public static String getTemplateKey(@NotNull Template template) {
        TemplatePersistenceData data = findTemplateData(template.getName());
        return data == null ? getNewTemplateKey(template.getName()) : getTemplateKey(data);
    }

    /**
     * Returns the stable settings key of the given template persistence data.
     */
    @NotNull
    public static String getTemplateKey(@NotNull TemplatePersistenceData data) {
        String id = data.getId();
        return id == null ? getNewTemplateKey(data.getTemplate().getName()) : ID_KEY_PREFIX + id;
    }

    /**
     * Returns the settings key of a template that is not saved in the store yet.
     */
    @NotNull
    public static String getNewTemplateKey(@NotNull String templateName) {
        return NAME_KEY_PREFIX + templateName;
    }

    /**
     * Returns true if the key is based on a template name rather than a stable template id.
     */
    public static boolean isNameBasedKey(@NotNull String templateKey) {
        return templateKey.startsWith(NAME_KEY_PREFIX);
    }

    /**
     * Returns the template name from a name-based settings key.
     */
    @NotNull
    public static String getTemplateNameFromKey(@NotNull String templateKey) {
        return templateKey.substring(NAME_KEY_PREFIX.length());
    }

    /**
     * Returns the persistence data of the template with the specified settings key or null.
     */
    @Nullable
    public static TemplatePersistenceData findTemplateDataByKey(@NotNull String templateKey) {
        for (TemplatePersistenceData data : getTemplateStore().getTemplateData(false)) {
            if (templateKey.equals(getTemplateKey(data))) {
                return data;
            }
        }
        return null;
    }

    /**
     * Returns the template with the specified settings key or null if it no longer exists.
     */
    @Nullable
    public static Template findTemplateByKey(@NotNull String templateKey) {
        TemplatePersistenceData data = findTemplateDataByKey(templateKey);
        return data == null ? null : data.getTemplate();
    }

    /**
     * Returns the settings keys of all templates currently present in the store.
     */
    @NotNull
    public static Set<String> getTemplateKeys() {
        Set<String> keys = new HashSet<>();
        for (TemplatePersistenceData data : getTemplateStore().getTemplateData(false)) {
            keys.add(getTemplateKey(data));
        }
        return keys;
    }

    /**
     * Adds a user template and assigns it a stable id.
     */
    @NotNull
    public static TemplatePersistenceData addTemplate(@NotNull Template template) {
        TemplatePersistenceData data = new TemplatePersistenceData(
            template, true, UUID.randomUUID().toString());
        getTemplateStore().add(data);
        return data;
    }

    public static void save() {
        try {
            getTemplateStore().save();
        } catch (IOException e) {
            log.error("Can't save SQL templates", e);
        }
    }

    @NotNull
    private static SQLTemplateStore getTemplateStore() {
        return SQLTemplatesRegistry.getInstance().getTemplateStore();
    }
}
