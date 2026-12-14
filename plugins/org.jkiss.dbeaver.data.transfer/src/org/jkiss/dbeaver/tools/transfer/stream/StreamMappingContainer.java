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
package org.jkiss.dbeaver.tools.transfer.stream;

import org.eclipse.osgi.util.NLS;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDResultSetModel;
import org.jkiss.dbeaver.model.data.json.JSONUtils;
import org.jkiss.dbeaver.model.exec.DBCAttributeMetaData;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.impl.data.AttributeMetaDataProxy;
import org.jkiss.dbeaver.model.impl.struct.AbstractAttribute;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLQueryContainer;
import org.jkiss.dbeaver.model.sql.SQLScriptElement;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.parser.SQLScriptParser;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryModelRecognizer;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryRecognitionContext;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryResultColumn;
import org.jkiss.dbeaver.model.sql.semantics.model.SQLQueryModel;
import org.jkiss.dbeaver.model.sql.semantics.model.dml.SQLQuerySelectIntoModel;
import org.jkiss.dbeaver.model.sql.semantics.model.select.SQLQueryRowsSourceModel;
import org.jkiss.dbeaver.model.struct.DBSAttributeBase;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.tools.transfer.DTUtils;
import org.jkiss.dbeaver.tools.transfer.internal.DTMessages;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class StreamMappingContainer implements DBPNamedObject, DBPImageProvider {
    private static final String QUERY_ATTRIBUTES = "queryAttributes";
    private static final String COLUMN_LABEL = "label";
    private static final String INFERRED_LABEL = "inferredLabel";

    private final DBSDataContainer source;
    private final List<StreamMappingAttribute> attributes;
    @Nullable
    private Map<String, Object> rejectedQueryAttributes;
    @Nullable
    private Map<String, Object> restoredQueryAttributes;

    public StreamMappingContainer(@NotNull DBSDataContainer source) {
        this.source = source;
        this.attributes = new ArrayList<>();
    }

    public StreamMappingContainer(@NotNull StreamMappingContainer other) {
        this.source = other.source;
        this.attributes = new ArrayList<>();
        this.rejectedQueryAttributes = other.rejectedQueryAttributes;
        this.restoredQueryAttributes = other.restoredQueryAttributes;
        for (StreamMappingAttribute attribute : other.attributes) {
            this.attributes.add(new StreamMappingAttribute(this, attribute));
        }
    }

    public boolean isComplete() {
        boolean valid = false;

        for (StreamMappingAttribute attribute : attributes) {
            if (attribute.getMappingType() == StreamMappingType.unspecified) {
                return false;
            }

            if (attribute.getMappingType() == StreamMappingType.export) {
                valid = true;
            }
        }

        return valid;
    }

    @NotNull
    @Override
    public DBPImage getObjectImage() {
        return DBIcon.TREE_TABLE;
    }

    @NotNull
    @Override
    public String getName() {
        return DBUtils.getObjectFullName(source, DBPEvaluationContext.UI);
    }

    @NotNull
    public DBSDataContainer getSource() {
        return source;
    }

    @Nullable
    public StreamMappingAttribute getAttribute(@NotNull DBSAttributeBase sourceAttribute) {
        if (DBUtils.getAdapter(SQLQueryContainer.class, source) != null) {
            int position = getQueryColumnPosition(sourceAttribute);
            for (StreamMappingAttribute attribute : attributes) {
                if (getQueryColumnPosition(attribute.getAttribute()) == position) {
                    return attribute;
                }
            }
            return null;
        }
        for (StreamMappingAttribute mappingAttribute : attributes) {
            if (mappingAttribute.getAttribute().getName().equals(sourceAttribute.getName())) {
                return mappingAttribute;
            }
        }

        return null;
    }

    static int getQueryColumnPosition(@NotNull DBSAttributeBase attribute) {
        if (attribute instanceof DBDAttributeBinding binding) {
            // A selected result column includes its descendants. Local result sets can also
            // renumber visible columns, so use the ordinal of the original metadata.
            DBDAttributeBinding root = binding.getTopParent();
            if (root.getMetaAttribute() != null) {
                attribute = root.getMetaAttribute();
            } else {
                attribute = root;
            }
        }
        while (attribute instanceof AttributeMetaDataProxy proxy) {
            attribute = proxy.getProxyAttribute();
        }
        return attribute.getOrdinalPosition();
    }

    @NotNull
    public List<StreamMappingAttribute> getLoadedAttributes() {
        return attributes;
    }

    public void loadAttributes(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (!attributes.isEmpty()) {
            return;
        }
        SQLQueryContainer query = DBUtils.getAdapter(SQLQueryContainer.class, source);
        List<? extends DBSAttributeBase> sourceAttributes = query == null
            ? DTUtils.getAttributes(monitor, source, this)
            : getQueryAttributes(monitor, query);
        for (DBSAttributeBase attribute : sourceAttributes) {
            if (!DBUtils.isHiddenObject(attribute)) {
                attributes.add(new StreamMappingAttribute(this, attribute, StreamMappingType.unspecified));
            }
        }
    }

    @NotNull
    private List<? extends DBSAttributeBase> getQueryAttributes(
        @NotNull DBRProgressMonitor monitor,
        @NotNull SQLQueryContainer query
    ) throws DBException {
        DBDResultSetModel resultSet = DBUtils.getAdapter(DBDResultSetModel.class, source);
        if (resultSet != null) {
            return List.of(resultSet.getAttributes());
        }

        // Never call readData or prepare the user's SQL to discover its columns. Some drivers
        // execute SQL even when asked only for prepared-statement metadata.
        DBCExecutionContext context = query.getExecutionContext();
        if (context == null) {
            return List.of();
        }
        DBPDataSource dataSource = context.getDataSource();
        SQLDialect dialect = dataSource.getSQLDialect();
        List<SQLScriptElement> statements = SQLScriptParser.parseScript(dataSource, query.getQuery().getText());
        if (statements.size() != 1) {
            return List.of();
        }
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        syntaxManager.init(dialect, dataSource.getContainer().getPreferenceStore());
        SQLQueryRecognitionContext recognition = new SQLQueryRecognitionContext(monitor, context, true, false, syntaxManager, dialect);
        SQLQueryModel model = SQLQueryModelRecognizer.recognizeQuery(recognition, statements.getFirst().getText());
        if (model == null || !(model.getQueryModel() instanceof SQLQueryRowsSourceModel rows)
            || rows instanceof SQLQuerySelectIntoModel || !rows.isResolved()) {
            return List.of();
        }
        return rows.getRowsDataContext().getColumnsList().stream().map(column -> new QueryColumn(dialect, column)).toList();
    }

    void validateQueryColumns(@NotNull DBDAttributeBinding[] actualColumns) throws DBCException {
        if (hasInvalidQueryProjection()) {
            throw new DBCException("The saved export columns do not match the query projection. Configure the export columns again.");
        }
        if (attributes.isEmpty() || !(attributes.getFirst().getAttribute() instanceof QueryColumn)) {
            return;
        }
        // A changed wildcard expansion must not silently apply the selection to different columns.
        if (attributes.size() != actualColumns.length) {
            throw new DBCException("The query result columns differ from the configured export columns");
        }
        for (int i = 0; i < actualColumns.length; i++) {
            StreamMappingAttribute attribute = getAttribute(actualColumns[i]);
            if (attribute == null) {
                throw new DBCException("The query result columns differ from the configured export columns");
            }
            QueryColumn expected = (QueryColumn) attribute.getAttribute();
            DBCAttributeMetaData actual = actualColumns[i].getMetaAttribute();
            Map<String, Object> saved = getRestoredQueryColumn(attribute);
            // A cached result knows labels the SQL analyzer cannot infer. Keep those labels
            // for validation against the actual cursor rather than discarding them at load time.
            boolean matches = saved != null && isDriverLabel(saved)
                ? actual != null && JSONUtils.getString(saved, COLUMN_LABEL).equals(actual.getLabel())
                : !expected.hasKnownName || actual != null && expected.getName().equalsIgnoreCase(actual.getLabel());
            if (!matches) {
                throw new DBCException("The query result columns differ from the configured export columns");
            }
        }
    }

    private static final class QueryColumn extends AbstractAttribute {
        private final DBPDataKind dataKind;
        private final boolean hasKnownName;

        private QueryColumn(@NotNull SQLDialect dialect, @NotNull SQLQueryResultColumn column) {
            // The semantic model uses "?" for expressions without a driver-assigned label.
            this(dialect.getUnquotedIdentifier(column.symbol.getName(), true),
                Objects.toString(column.type.getDisplayName(), ""), column.index, column.type.getDataKind(),
                !"?".equals(column.symbol.getName()));
        }

        private QueryColumn(
            @NotNull String label,
            @NotNull String type,
            int position,
            @NotNull DBPDataKind dataKind,
            boolean hasKnownName
        ) {
            super(label, type, 0, position, 0, null, null, false, false);
            this.dataKind = dataKind;
            this.hasKnownName = hasKnownName;
        }

        @NotNull
        @Override
        public DBPDataKind getDataKind() {
            return dataKind;
        }
    }

    @NotNull
    public List<StreamMappingAttribute> getAttributes(@NotNull DBRProgressMonitor monitor) {
        if (attributes.isEmpty()) {
            try {
                monitor.beginTask("Load attributes from '" + getName() + "'", 1);
                loadAttributes(monitor);
            } catch (DBException e) {
                DBWorkbench.getPlatformUI().showError(
                    DTMessages.stream_transfer_consumer_title_attributes_read_failed,
                    NLS.bind(DTMessages.stream_transfer_consumer_message_cannot_get_attributes_from, getName()),
                    e
                );
            } finally {
                monitor.done();
            }
        }
        return attributes;
    }

    @Nullable
    public StreamMappingType getMappingType() {
        final StreamMappingType[] types = attributes.stream()
            .map(StreamMappingAttribute::getMappingType)
            .distinct()
            .toArray(StreamMappingType[]::new);

        if (types.length == 1) {
            return types[0];
        } else {
            return null;
        }
    }

    public void setMappingType(@NotNull StreamMappingType type) {
        for (StreamMappingAttribute attribute : attributes) {
            attribute.setMappingType(type);
        }
    }

    public void loadSettings(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> containerSettings) {
        if (containerSettings.containsKey(QUERY_ATTRIBUTES)) {
            loadSavedQueryAttributes(monitor, JSONUtils.getObject(containerSettings, QUERY_ATTRIBUTES));
            return;
        }
        Map<String, Object> savedAttributes = JSONUtils.getObject(containerSettings, "attributes");
        for (StreamMappingAttribute attribute : getAttributes(monitor)) {
            Map<String, Object> attributeSettings = JSONUtils.getObjectOrNull(savedAttributes, attribute.getName());
            if (attributeSettings != null) {
                attribute.loadSettings(monitor, attributeSettings);
            }
        }
    }

    private void loadSavedQueryAttributes(@NotNull DBRProgressMonitor monitor, @NotNull Map<String, Object> savedAttributes) {
        // The task's catalog and schema are applied later by the producer. Validate the
        // stored projection against the actual cursor, not the connection's current defaults.
        attributes.clear();
        restoredQueryAttributes = savedAttributes;
        for (String key : savedAttributes.keySet()) {
            Map<String, Object> settings = JSONUtils.getObjectOrNull(savedAttributes, key);
            if (settings == null || !(settings.get(COLUMN_LABEL) instanceof String label)) {
                break;
            }
            int position;
            try {
                position = Integer.parseInt(key);
            } catch (NumberFormatException e) {
                break;
            }
            if (position < 0 || !Integer.toString(position).equals(key)) {
                break;
            }
            QueryColumn column = new QueryColumn(label, "", position, DBPDataKind.UNKNOWN, isDriverLabel(settings) || !"?".equals(label));
            StreamMappingAttribute attribute = new StreamMappingAttribute(this, column, StreamMappingType.unspecified);
            attribute.loadSettings(monitor, settings);
            attributes.add(attribute);
        }
        rejectedQueryAttributes = attributes.size() == savedAttributes.size() && isComplete() ? null : savedAttributes;
    }

    @NotNull
    public StreamMappingContainer copyForConfiguration(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (restoredQueryAttributes == null) {
            return new StreamMappingContainer(this);
        }
        StreamMappingContainer copy = new StreamMappingContainer(source);
        copy.loadAttributes(monitor);
        if (!hasInvalidQueryProjection() && matchesQueryProjection(restoredQueryAttributes, copy.attributes)) {
            copy.restoredQueryAttributes = restoredQueryAttributes;
            for (StreamMappingAttribute attribute : copy.attributes) {
                Map<String, Object> saved = copy.getRestoredQueryColumn(attribute);
                if (saved != null) {
                    attribute.loadSettings(monitor, saved);
                }
            }
        } else {
            copy.setMappingType(StreamMappingType.export);
        }
        return copy;
    }

    public void saveSettings(@NotNull Map<String, Object> containerSettings) {
        if (rejectedQueryAttributes != null) {
            // Keep the original mapping if the task is saved without reconfiguring its columns.
            containerSettings.put(QUERY_ATTRIBUTES, rejectedQueryAttributes);
            return;
        }
        boolean queryMapping = DBUtils.getAdapter(SQLQueryContainer.class, source) != null;
        final Map<String, Object> attributesSettings = new LinkedHashMap<>();
        for (StreamMappingAttribute attribute : attributes) {
            final Map<String, Object> attributeSettings = new LinkedHashMap<>();
            attribute.saveSettings(attributeSettings);
            if (queryMapping) {
                Map<String, Object> saved = getRestoredQueryColumn(attribute);
                attributeSettings.put(COLUMN_LABEL, saved != null
                    ? JSONUtils.getString(saved, COLUMN_LABEL) : getQueryColumnLabel(attribute.getAttribute()));
                attributeSettings.put(INFERRED_LABEL, saved != null
                    ? !isDriverLabel(saved) : attribute.getAttribute() instanceof QueryColumn);
            }
            attributesSettings.put(queryMapping ? getQueryColumnKey(attribute) : attribute.getName(), attributeSettings);
        }
        containerSettings.put(queryMapping ? QUERY_ATTRIBUTES : "attributes", attributesSettings);
    }

    public boolean hasInvalidQueryProjection() {
        return rejectedQueryAttributes != null;
    }

    private static boolean matchesQueryProjection(
        @NotNull Map<String, Object> savedAttributes,
        @NotNull List<StreamMappingAttribute> currentAttributes
    ) {
        if (savedAttributes.size() != currentAttributes.size()) {
            return false;
        }
        for (StreamMappingAttribute attribute : currentAttributes) {
            Map<String, Object> settings = JSONUtils.getObjectOrNull(savedAttributes, getQueryColumnKey(attribute));
            if (settings == null || !matchesQueryColumnLabel(attribute.getAttribute(), settings)) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesQueryColumnLabel(
        @NotNull DBSAttributeBase attribute,
        @NotNull Map<String, Object> settings
    ) {
        String current = getQueryColumnLabel(attribute);
        String saved = JSONUtils.getString(settings, COLUMN_LABEL);
        if (settings.containsKey(COLUMN_LABEL) && attribute instanceof QueryColumn column && isDriverLabel(settings)) {
            return !column.hasKnownName || current.equalsIgnoreCase(saved);
        }
        return current.equals(saved);
    }

    private static boolean isDriverLabel(@NotNull Map<String, Object> settings) {
        return Boolean.FALSE.equals(settings.get(INFERRED_LABEL));
    }

    @Nullable
    private Map<String, Object> getRestoredQueryColumn(@NotNull StreamMappingAttribute attribute) {
        return restoredQueryAttributes == null ? null : JSONUtils.getObjectOrNull(restoredQueryAttributes, getQueryColumnKey(attribute));
    }

    @NotNull
    private static String getQueryColumnLabel(@NotNull DBSAttributeBase attribute) {
        if (attribute instanceof DBDAttributeBinding binding && binding.getMetaAttribute() != null) {
            return binding.getMetaAttribute().getLabel();
        }
        return attribute.getName();
    }

    @NotNull
    private static String getQueryColumnKey(@NotNull StreamMappingAttribute attribute) {
        return Integer.toString(getQueryColumnPosition(attribute.getAttribute()));
    }
}

