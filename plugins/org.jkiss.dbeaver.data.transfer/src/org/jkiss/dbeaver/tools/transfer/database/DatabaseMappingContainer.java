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
package org.jkiss.dbeaver.tools.transfer.database;

import net.sf.jsqlparser.schema.Table;
import net.sf.jsqlparser.statement.select.Select;
import org.eclipse.core.runtime.IAdaptable;
import org.eclipse.osgi.util.NLS;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.preferences.DBPPropertyDescriptor;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableContext;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLQueryContainer;
import org.jkiss.dbeaver.model.sql.parser.SQLSemanticProcessor;
import org.jkiss.dbeaver.model.struct.*;
import org.jkiss.dbeaver.model.struct.rdb.DBSCatalog;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.tools.transfer.DTUtils;
import org.jkiss.dbeaver.tools.transfer.internal.DTMessages;
import org.jkiss.dbeaver.tools.transfer.stream.StreamEntityMapping;
import org.jkiss.utils.CommonUtils;

import java.util.*;

/**
 * DatabaseMappingContainer
 */
public class DatabaseMappingContainer implements DatabaseMappingObject {

    private static final Log log = Log.getLog(DatabaseMappingContainer.class);
    private static final String SETTING_TARGET_NAME_IS_RAW = "targetNameIsRaw";

    private final DatabaseConsumerSettings consumerSettings;
    private final DBSDataContainer source;
    private DBSDataManipulator target;
    private String targetName;
    private boolean targetNameIsRaw;
    private DatabaseMappingType mappingType;
    private final List<DatabaseMappingAttribute> attributeMappings = new ArrayList<>();
    private Map<DBPPropertyDescriptor, Object> changedPropertiesMap;
    private Map<String, Object> rawChangedPropertiesMap; // For tasks with empty container
    private Object extraMappingState;

    public DatabaseMappingContainer(DatabaseConsumerSettings consumerSettings, DBSDataContainer source) {
        this.consumerSettings = consumerSettings;
        this.source = source;
        this.mappingType = DatabaseMappingType.unspecified;
    }

    public DatabaseMappingContainer(DBRProgressMonitor monitor, DatabaseConsumerSettings consumerSettings, DBSDataContainer sourceObject, DBSDataManipulator targetObject) throws DBException {
        this.consumerSettings = consumerSettings;
        this.source = sourceObject;
        this.target = targetObject;
        this.targetNameIsRaw = targetObject != null;
        refreshMappingType(monitor, DatabaseMappingType.existing, false, false);
    }

    public DatabaseMappingContainer(DatabaseMappingContainer container, DBSDataContainer sourceObject) {
        this.consumerSettings = container.consumerSettings;
        this.source = sourceObject;
        this.target = container.target;
        this.targetName = container.targetName;
        this.targetNameIsRaw = container.targetNameIsRaw;
        this.mappingType = container.mappingType;
        for (DatabaseMappingAttribute attribute : container.attributeMappings) {
            this.attributeMappings.add(new DatabaseMappingAttribute(attribute, this));
        }
    }

    public DatabaseConsumerSettings getSettings() {
        return consumerSettings;
    }

    @Nullable
    @Override
    public DBSDataManipulator getTarget() {
        return target;
    }

    public void setTarget(DBSDataManipulator target) {
        this.target = target;
        this.targetName = null;
        this.targetNameIsRaw = target != null;
    }

    @NotNull
    @Override
    public DatabaseMappingType getMappingType() {
        return mappingType;
    }

    public void refreshMappingType(DBRRunnableContext context, DatabaseMappingType mappingType, boolean forceRefresh) throws DBException {
        refreshMappingType(new VoidProgressMonitor(), mappingType, forceRefresh, false);
    }

    public void refreshMappingType(
        DBRProgressMonitor monitor,
        DatabaseMappingType mappingType,
        boolean forceRefresh,
        boolean updateAttributesNames
    ) throws DBException {
        this.mappingType = mappingType;
        refreshAttributesMappingTypes(monitor, forceRefresh, updateAttributesNames);
    }

    public void refreshAttributesMappingTypes(
        DBRProgressMonitor monitor,
        boolean forceRefresh,
        boolean updateAttributesNames
    ) throws DBException {
        if (mappingType == DatabaseMappingType.skip && consumerSettings.hasColumnRules()) {
            // Skipping a table must preserve any manual column choices for when it is enabled again.
            return;
        }
        if (usesColumnRules()) {
            refreshColumnRules(monitor);
        } else {
            for (DatabaseMappingAttribute attr : getAttributeMappings(monitor)) {
                attr.updateMappingType(monitor, forceRefresh, updateAttributesNames);
            }
        }
    }

    private boolean usesColumnRules() {
        return consumerSettings.hasColumnRules() && !(source instanceof StreamEntityMapping) && mappingType.isValid();
    }

    /** Recompute after a rule edit, including removal of the last rule. */
    public void refreshColumnRules(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (mappingType.isValid() && !(source instanceof StreamEntityMapping)) {
            if (attributeMappings.isEmpty()) {
                readAttributes(monitor);
            } else {
                resolveColumnRules(monitor);
            }
        }
    }

    private void resolveColumnRules(@NotNull DBRProgressMonitor monitor) throws DBException {
        Set<String> manualTargets = new HashSet<>();
        Set<String> renamedTargets = new HashSet<>();
        for (DatabaseMappingAttribute attr : attributeMappings) {
            if (attr.isManualMapping()) {
                attr.updateMappingType(monitor, false, false);
                if (attr.getMappingType().isValid()) {
                    manualTargets.add(attr.getMappedColumnName());
                }
            } else {
                String renamed = attr.getRuleTargetName();
                attr.resetAutomaticMapping(renamed);
                attr.updateMappingType(monitor, false, false);
                if (consumerSettings.isSkipMissingColumns() && mappingType == DatabaseMappingType.existing
                    && attr.getMappingType() == DatabaseMappingType.create) {
                    attr.skipAutomaticMapping();
                } else if (renamed != null) {
                    renamedTargets.add(attr.getMappedColumnName());
                }
            }
        }
        // Gather claims before resolving collisions so source column order cannot decide the winner.
        for (DatabaseMappingAttribute attr : attributeMappings) {
            if (!attr.isManualMapping() && attr.getMappingType().isValid()) {
                String name = attr.getMappedColumnName();
                if (manualTargets.contains(name) || (attr.getRuleTargetName() == null && renamedTargets.contains(name))) {
                    attr.skipAutomaticMapping();
                }
            }
        }
    }

    void validateColumnRules(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (!usesColumnRules() || consumerSettings.getColumnRenames().size() < 2) {
            return;
        }
        if (attributeMappings.isEmpty()) {
            readAttributes(monitor);
        }
        Set<String> targets = new HashSet<>();
        for (DatabaseMappingAttribute attr : attributeMappings) {
            if (!attr.isManualMapping() && attr.getRuleTargetName() != null && attr.getMappingType().isValid()) {
                String name = attr.getMappedColumnName();
                if (!targets.add(name)) {
                    throw new DBException("Multiple column mapping rules resolve to target column '" + name + "' in " + getTargetName());
                }
            }
        }
    }

    void setMappingType(DatabaseMappingType mappingType) {
        this.mappingType = mappingType;
    }

    public boolean isCompleted() {
        if (mappingType == DatabaseMappingType.skip) {
            return true;
        }
        for (DatabaseMappingAttribute attr : attributeMappings) {
            if (attr.getMappingType() == DatabaseMappingType.unspecified) {
                return false;
            }
        }
        return true;
    }

    @NotNull
    @Override
    public DBPImage getIcon() {
        return DBIcon.TREE_TABLE;
    }

    @Nullable
    @Override
    public DBSDataContainer getSource() {
        return source;
    }

    public Map<DBPPropertyDescriptor, Object> getChangedPropertiesMap() {
        return changedPropertiesMap;
    }

    public void setChangedPropertiesMap(Map<DBPPropertyDescriptor, Object> changedPropertiesMap) {
        this.changedPropertiesMap = changedPropertiesMap;
    }

    public Map<String, Object> getRawChangedPropertiesMap() {
        return rawChangedPropertiesMap;
    }

    @NotNull
    @Override
    public String getTargetName() {
        String targetTableName = targetName;
        if (CommonUtils.isEmpty(targetTableName)) {
            if (target != null) {
                targetTableName = target.getName();
            } else {
                DBSDataContainer theSource = this.source;
                if (theSource != null) {
                    if (theSource instanceof IAdaptable adaptable) {
                        DBSDataContainer adapterSource = adaptable.getAdapter(DBSDataContainer.class);
                        if (adapterSource != null) {
                            theSource = adapterSource;
                        }
                    }
                    if (theSource instanceof SQLQueryContainer sqlQueryContainer) {
                        if (sqlQueryContainer.getQuery() instanceof SQLQuery sqlQuery) {
                            if (sqlQuery.getStatement() instanceof Select) {
                                final Table table = SQLSemanticProcessor.getTableFromSelect((Select) sqlQuery.getStatement());
                                if (table != null) {
                                    targetTableName = table.getName();
                                }
                            }
                        }
                    }
                    if (CommonUtils.isEmpty(targetTableName)) {
                        targetTableName = theSource.getName();
                    }
                } else {
                    targetTableName = "";
                }
            }
        }
        return switch (mappingType) {
            case existing, recreate -> {
                if (target != null) {
                    yield target.getName();
                }
                yield targetTableName;
            }
            case skip -> DatabaseMappingAttribute.TARGET_NAME_SKIP;
            default -> targetTableName;
        };
    }

    public void setTargetName(@NotNull String targetName) {
        setTargetName(targetName, false);
    }

    public void setTargetName(@NotNull String targetName, boolean isRaw) {
        this.targetName = targetName;
        this.targetNameIsRaw = isRaw;
    }

    /**
     * Returns true if the stored target name is a raw database name rather than a SQL-encoded value.
     */
    public boolean isTargetNameRaw() {
        return targetNameIsRaw;
    }

    /**
     * Returns true if the source name must be quoted to preserve its case or special characters.
     * Target names derived from such sources must not be case-transformed.
     */
    public boolean isSourceNameQuoted() {
        if (!(source instanceof DBSEntity)) {
            return false;
        }
        DBPDataSource sourceDataSource = source.getDataSource();
        String sourceName = source.getName();
        return sourceDataSource != null
            && CommonUtils.isNotEmpty(sourceName)
            && sourceDataSource.getSQLDialect().mustBeQuoted(sourceName, true);
    }

    /**
     * Returns true if the target name must keep the case of a quoted source name.
     * Only an unchanged auto-derived target name is preserved: existing and recreated mappings
     * already hold a real database name, and explicitly typed names follow the target naming rules.
     */
    public boolean shouldPreserveSourceCase(@NotNull String targetName) {
        return isSourceNameQuoted() && targetName.equals(getTargetName());
    }

    @Nullable
    public Object getExtraMappingState() {
        return extraMappingState;
    }

    public void setExtraMappingState(@Nullable Object extraMappingState) {
        this.extraMappingState = extraMappingState;
    }


    @Nullable
    DatabaseMappingAttribute getAttributeMapping(@NotNull DBDAttributeBinding sourceAttr) {
        return getAttributeMapping((DBSAttributeBase) sourceAttr);
    }

    @Nullable
    public DatabaseMappingAttribute getAttributeMapping(@NotNull DBSAttributeBase sourceAttr) {
        return CommonUtils.findBestCaseAwareMatch(
            attributeMappings,
            sourceAttr instanceof DBDAttributeBinding binding
                ? CommonUtils.notNull(binding.getLabel(), binding.getName())
                : sourceAttr.getName(),
            attr -> attr.getSourceLabelOrName(attr.getSource(), false, false));
    }

    /**
     * Returns attribute mappings collection without a monitor
     */
    @NotNull
    public Collection<DatabaseMappingAttribute> getAttributeMappings() {
        if (attributeMappings.isEmpty()) {
            try {
                // Do not use runnable context! It changes active focus and locks UI, which breaks the whole jface editing framework
                readAttributes(new VoidProgressMonitor());
            } catch (DBException e) {
                DBWorkbench.getPlatformUI().showError(DTMessages.database_mapping_container_title_attributes_read_failed,
                        NLS.bind(DTMessages.database_mapping_container_message_get_attributes_from, DBUtils.getObjectFullName(source, DBPEvaluationContext.UI)), e);
            }
        }
        return attributeMappings;
    }

    @NotNull
    public Collection<DatabaseMappingAttribute> getAttributeMappings(@NotNull DBRProgressMonitor monitor) {
        if (attributeMappings.isEmpty()) {
            try {
                readAttributes(monitor);
            } catch (DBException e) {
                DBWorkbench.getPlatformUI().showError(
                    DTMessages.database_mapping_container_title_attributes_read_failed,
                    NLS.bind(
                        DTMessages.database_mapping_container_message_get_attributes_from,
                        DBUtils.getObjectFullName(source, DBPEvaluationContext.UI)),
                    e);
            }
        }
        return attributeMappings;
    }

    private void readAttributes(@NotNull DBRProgressMonitor monitor) throws DBException {
        for (DBSAttributeBase attr : DTUtils.getAttributes(monitor, source, this)) {
            DatabaseMappingAttribute mapping = new DatabaseMappingAttribute(this, attr);
            if (!usesColumnRules()) {
                mapping.updateMappingType(monitor, false, false);
            }
            attributeMappings.add(mapping);
        }
        if (usesColumnRules()) {
            resolveColumnRules(monitor);
        }
    }

    public void saveSettings(@NotNull Map<String, Object> settings) {
        if (target != null) {
            // The target object holds the real database name; targetName may be a stale encoded value.
            targetNameIsRaw = true;
            settings.put("targetName", target.getName());
            settings.put(SETTING_TARGET_NAME_IS_RAW, true);
        } else if (!CommonUtils.isEmpty(targetName)) {
            settings.put("targetName", targetName);
            settings.put(SETTING_TARGET_NAME_IS_RAW, targetNameIsRaw);
        }
        if (mappingType != null) {
            settings.put("mappingType", mappingType.name());
        }
        if (!attributeMappings.isEmpty()) {
            Map<String, Object> attrsSection = new LinkedHashMap<>();
            settings.put("attributes", attrsSection);
            for (DatabaseMappingAttribute attrMapping : attributeMappings) {
                DBSAttributeBase sourceAttr = attrMapping.getSource();
                if (sourceAttr != null) {
                    Map<String, Object> attrSettings = new LinkedHashMap<>();
                    attrsSection.put(attrMapping.getSourceLabelOrName(sourceAttr, false, false), attrSettings);
                    attrMapping.saveSettings(attrSettings);
                }
            }
        }
        if (!CommonUtils.isEmpty(changedPropertiesMap)) {
            Map<String, Object> propertiesMap = new LinkedHashMap<>();
            settings.put("changedProperties", propertiesMap);
            for (Map.Entry<DBPPropertyDescriptor, Object> entry : changedPropertiesMap.entrySet()) {
                Object value = entry.getValue();
                propertiesMap.put(entry.getKey().getId(), value.toString());
            }
        } else if (!CommonUtils.isEmpty(rawChangedPropertiesMap)) {
            // In case then we have only the raw map of changed container properties
            settings.put("changedProperties", rawChangedPropertiesMap);
        }
        consumerSettings.saveContainerExtraSettings(this, settings);
    }

    public void loadSettings(@NotNull DBRRunnableContext context, @NotNull Map<String, Object> settings) {
        targetName = CommonUtils.toString(settings.get("targetName"), targetName);
        if (settings.get("mappingType") != null) {
            try {
                DatabaseMappingType newMappingType = DatabaseMappingType.valueOf((String) settings.get("mappingType"));
                // New tasks persist the provenance. Legacy tasks stored raw target names for
                // existing/recreate mappings and encoded names for generated targets.
                targetNameIsRaw = JSONUtils.getBoolean(
                    settings,
                    SETTING_TARGET_NAME_IS_RAW,
                    newMappingType == DatabaseMappingType.existing
                        || newMappingType == DatabaseMappingType.recreate);
                if (!CommonUtils.isEmpty(targetName)) {
                    DBSObjectContainer objectContainer = consumerSettings.getContainer();
                    if (objectContainer != null) {
                        boolean storedNameIsRaw = targetNameIsRaw;
                        VoidProgressMonitor monitor = new VoidProgressMonitor();
                        DBSObject child = DatabaseTransferUtils.findChildByStoredName(
                            objectContainer,
                            monitor,
                            targetName,
                            storedNameIsRaw);
                        target = DatabaseTransferUtils.isValidTargetTable(child)
                            ? (DBSDataManipulator) child
                            : null;
                        if (child != null && target == null && newMappingType != DatabaseMappingType.skip) {
                            // An invalid existing object is a conflict, not a missing table to create.
                            newMappingType = DatabaseMappingType.unspecified;
                        }
                    }
                }

                if (target != null && newMappingType == DatabaseMappingType.create) {
                    // Change create to existing.
                    newMappingType = DatabaseMappingType.existing;
                } else if (target == null && newMappingType == DatabaseMappingType.existing) {
                    newMappingType = DatabaseMappingType.create;
                }
                refreshMappingType(context, newMappingType, false);

            } catch (Exception e) {
                log.error(e);
            }
        }
        if (!attributeMappings.isEmpty()) {
            Map<String, Object> attrsSection = JSONUtils.getObject(settings, "attributes");
            if (!attrsSection.isEmpty()) {
                for (DatabaseMappingAttribute attrMapping : attributeMappings) {
                    DBSAttributeBase sourceAttr = attrMapping.getSource();
                    if (sourceAttr != null) {
                        Map<String, Object> attrSettings = JSONUtils.getObject(
                            attrsSection,
                            attrMapping.getSourceLabelOrName(sourceAttr, false, false));
                        if (!attrSettings.isEmpty()) {
                            attrMapping.loadSettings(attrSettings);
                        }
                    }
                }
            }
        }
        if (usesColumnRules()) {
            try {
                resolveColumnRules(new VoidProgressMonitor());
            } catch (DBException e) {
                log.error("Error resolving column mappings", e);
            }
        }
        rawChangedPropertiesMap = JSONUtils.getObject(settings, "changedProperties");
        consumerSettings.loadContainerExtraSettings(this, settings);
    }

    public boolean isSameMapping(DatabaseMappingContainer mapping) {
        if (!CommonUtils.equalObjects(source, mapping.source) ||
            attributeMappings.size() != mapping.attributeMappings.size()) {
            return false;
        }
        for (int i = 0; i < attributeMappings.size(); i++) {
            if (!CommonUtils.equalObjects(
                attributeMappings.get(i).getSource().getName(),
                mapping.attributeMappings.get(i).getSource().getName())) {
                return false;
            }
        }
        return true;
    }

    public boolean hasNewTargetObject() {
        return mappingType == DatabaseMappingType.create || mappingType == DatabaseMappingType.recreate;
    }

    public String getTargetFullName() {
        DBSObjectContainer container = consumerSettings.getContainer();
        String name = getTargetName();

        if (container instanceof DBSSchema || container instanceof DBSCatalog) {
            return DBUtils.getObjectFullName(container, DBPEvaluationContext.DML) + "." + name;
        }
        return name;
    }
}
