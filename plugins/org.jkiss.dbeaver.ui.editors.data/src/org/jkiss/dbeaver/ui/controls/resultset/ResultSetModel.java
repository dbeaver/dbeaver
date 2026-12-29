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
package org.jkiss.dbeaver.ui.controls.resultset;

import org.jkiss.code.NotNull;
import org.jkiss.code.NotNullWhen;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.*;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.exec.trace.DBCTrace;
import org.jkiss.dbeaver.model.impl.data.ResultSetHintContext;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.struct.*;
import org.jkiss.dbeaver.model.virtual.DBVEntity;
import org.jkiss.dbeaver.model.virtual.DBVUtils;
import org.jkiss.dbeaver.runtime.jobs.DataSourceJob;
import org.jkiss.dbeaver.ui.controls.findandreplace.SearchQuickFilterInfo;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.util.*;
import java.util.function.Predicate;

/**
 * Result set model
 */
public class ResultSetModel implements DBDResultSetModel {

    private static final Log log = Log.getLog(ResultSetModel.class);

    // Attributes
    private DBDAttributeBinding[] attributes = new DBDAttributeBinding[0];
    private List<DBDAttributeBinding> visibleAttributes = new ArrayList<>();
    private final Set<NavigatorAttributeKey> navigatorHiddenAttributes = new HashSet<>();
    private final Set<NavigatorAttributeKey> navigatorHiddenPreviouslyVisibleAttributes = new HashSet<>();
    private DBDAttributeBinding documentAttribute = null;
    private DBDDataFilter dataFilter;
    private DBSEntity singleSourceEntity;
    private DBCExecutionSource executionSource;
    @Nullable
    private DBDFormatSettings formatSettings;
    @Nullable
    private DBCResultSetProperties resultProperties;

    private final ResultSetHintContext hintContext;

    // Data
    private List<ResultSetRow> curRows = new ArrayList<>();
    private Long totalRowCount = null;
    private int changesCount = 0;
    private volatile boolean hasData = false;
    // Flag saying that edited values update is in progress
    private volatile DataSourceJob updateInProgress = null;

    @Nullable
    private SearchQuickFilterInfo quickFilter = null;
    @Nullable
    private List<ResultSetRow> filteredRows = null;

    private DBCStatistics statistics;
    private DBCTrace trace;
    private transient boolean metadataChanged;
    private transient boolean metadataDynamic;

    private final Comparator<DBDAttributeBinding> POSITION_SORTER = new Comparator<>() {
        @Override
        public int compare(DBDAttributeBinding o1, DBDAttributeBinding o2) {
            final DBDAttributeConstraint c1 = dataFilter.getConstraint(o1);
            final DBDAttributeConstraint c2 = dataFilter.getConstraint(o2);
            if (c1 == null) {
                log.debug("Missing constraint for " + o1);
                return -1;
            }
            if (c2 == null) {
                log.debug("Missing constraint for " + o2);
                return 1;
            }
            return c1.getVisualPosition() - c2.getVisualPosition();
        }
    };

    // Coloring
    private final ResultSetRowColorHelper colorHelper;

    public ResultSetModel() {
        this.colorHelper = new ResultSetRowColorHelper(this, POSITION_SORTER);
        this.hintContext = new ResultSetHintContext(this::getDataContainer, this::getSingleSource);
        this.dataFilter = createDataFilter();
    }

    public void setQuickFilter(@Nullable SearchQuickFilterInfo filter) {
        this.quickFilter = filter;
        this.applyQuickFilter();
    }

    @Nullable
    public SearchQuickFilterInfo getQuickFilter() {
        return this.quickFilter;
    }

    private static boolean rowMatchesQuickFilter(@NotNull ResultSetRow row, @NotNull SearchQuickFilterInfo quickFilter) {
        for (Object value : row.getValues()) {
            if (value != null) {
                String valueString = value.toString();
                boolean result = CommonUtils.isNotEmpty(valueString) && quickFilter.stringMatch(valueString);
                if (result) {
                    return true;
                }
            }
        }
        return false;
    }

    private void applyQuickFilter() {
        if (this.quickFilter == null) {
            this.filteredRows = null;
        } else {
            this.filteredRows = new ArrayList<>(this.curRows.size());
            for (ResultSetRow row : this.curRows) {
                if (rowMatchesQuickFilter(row, this.quickFilter)) {
                    this.filteredRows.add(row);
                }
            }
        }
        this.updateAllVisualNumbers();
    }

    @NotNull
    @Override
    public ResultSetHintContext getHintContext() {
        return hintContext;
    }

    @Nullable
    @Override
    public String getReadOnlyStatus(@Nullable DBPDataSourceContainer dataSourceContainer) {
        if (isUpdateInProgress()) {
            return "Update in progress";
        }
        String containerReadOnlyStatus = DBExecUtils.getResultSetReadOnlyStatus(dataSourceContainer);
        if (containerReadOnlyStatus != null) {
            return containerReadOnlyStatus;
        }
        if (dataSourceContainer == null) {
            return null;
        }
        if (isUniqueKeyUndefinedButRequired(dataSourceContainer)) {
            return "No unique key defined";
        }
        return null;
    }

    public boolean isUniqueKeyUndefinedButRequired(@NotNull DBPDataSourceContainer dataSourceContainer) {
        final DBPPreferenceStore store = dataSourceContainer.getPreferenceStore();

        if (store.getBoolean(ResultSetPreferences.RS_EDIT_DISABLE_IF_KEY_MISSING)) {
            final DBDRowIdentifier identifier = this.getDefaultRowIdentifier();
            return identifier == null || !identifier.isValidIdentifier();
        }

        return false;
    }

    @NotNull
    public DBDDataFilter createDataFilter() {
        fillVisibleAttributes();
        List<DBDAttributeConstraint> constraints = new ArrayList<>(attributes.length);
        for (DBDAttributeBinding binding : attributes) {
            addConstraints(constraints, binding);
        }

        return new DBDDataFilter(constraints);
    }

    private void addConstraints(@NotNull List<DBDAttributeConstraint> constraints, @NotNull DBDAttributeBinding binding) {
        int constraintsSize = constraints.size();
        DBDAttributeConstraint constraint = new DBDAttributeConstraint(binding, constraintsSize, constraintsSize);
        constraint.setVisible(visibleAttributes.contains(binding) || binding.getParentObject() != null);
        constraints.add(constraint);
        List<DBDAttributeBinding> nestedBindings = binding.getNestedBindings();
        if (nestedBindings != null) {
            for (DBDAttributeBinding nested : nestedBindings) {
                addConstraints(constraints, nested);
            }
        }
    }

    public boolean isSingleSource() {
        return singleSourceEntity != null;
    }

    /**
     * Returns single source of this result set. Usually it is a table.
     * If result set is a result of joins or contains synthetic attributes then
     * single source is null. If driver doesn't support meta information
     * for queries then is will null.
     *
     * @return single source entity
     */
    @Nullable
    @Override
    public DBSEntity getSingleSource() {
        return singleSourceEntity;
    }

    public void refreshChangeCount() {
        changesCount = 0;
        for (ResultSetRow row : curRows) {
            if (row.getState() != ResultSetRow.STATE_NORMAL) {
                changesCount++;
            } else if (row.isChanged()) {
                changesCount += row.getChangesCount();
            }
        }
    }

    @Nullable
    @Override
    public DBDAttributeBinding getDocumentAttribute() {
        return documentAttribute;
    }

    @NotNull
    @Override
    public DBDAttributeBinding[] getAttributes() {
        return attributes;
    }

    @NotNull
    public DBDAttributeBinding getAttribute(int index) {
        return attributes[index];
    }

    /**
     * Returns real (non-virtual) attribute bindings
     */
    @NotNull
    public DBDAttributeBinding[] getRealAttributes() {
        List<DBDAttributeBinding> result = new ArrayList<>();
        for (DBDAttributeBinding attr : attributes) {
            if (!attr.isCustom()) {
                result.add(attr);
            }
        }
        return result.toArray(new DBDAttributeBinding[0]);
    }

    @NotNull
    @Override
    public List<DBDAttributeBinding> getVisibleAttributes() {
        return visibleAttributes;
    }

    public int getVisibleAttributeCount() {
        return visibleAttributes.size();
    }

    @Nullable
    public List<DBDAttributeBinding> getVisibleAttributes(@NotNull DBDAttributeBinding parent) {
        final List<DBDAttributeBinding> nestedBindings = parent.getNestedBindings();
        if (nestedBindings == null || nestedBindings.isEmpty()) {
            return null;
        }
        List<DBDAttributeBinding> result = new ArrayList<>(nestedBindings);
        for (Iterator<DBDAttributeBinding> iter = result.iterator(); iter.hasNext(); ) {
            final DBDAttributeConstraint constraint = dataFilter.getConstraint(iter.next());
            if (constraint != null && !constraint.isVisible()) {
                iter.remove();
            }
        }
        return result;
    }

    @NotNull
    public DBDAttributeBinding getVisibleAttribute(int index) {
        return visibleAttributes.get(index);
    }

    @NotNull
    public List<DBDAttributeBinding> getVisibleLeafAttributes() {
        final List<DBDAttributeBinding> children = new ArrayList<>();
        final Deque<DBDAttributeBinding> parents = new ArrayDeque<>(getVisibleAttributes());

        while (!parents.isEmpty()) {
            final DBDAttributeBinding attribute = parents.removeFirst();
            final List<DBDAttributeBinding> nested = getVisibleAttributes(attribute);

            if (CommonUtils.isEmpty(nested)) {
                children.add(attribute);
            } else {
                for (int i = nested.size() - 1; i >= 0; i--) {
                    parents.offerFirst(nested.get(i));
                }
            }
        }

        return children;
    }

    public void setAttributeVisibility(@NotNull DBDAttributeBinding attribute, boolean visible) {
        DBDAttributeConstraint constraint = dataFilter.getConstraint(attribute);
        if (constraint != null && constraint.isVisible() != visible) {
            recordManualVisibilityChange(attribute, constraint.isVisible(), visible);
            setAttributeVisibilityInternal(attribute, visible);
        }
    }

    private boolean recordManualVisibilityChange(@NotNull DBDAttributeBinding attribute, boolean previousVisibility, boolean visibility) {
        if (previousVisibility != visibility &&
            (attribute.getParentObject() == null || attribute.getParentObject() == documentAttribute))
        {
            navigatorHiddenPreviouslyVisibleAttributes.remove(new NavigatorAttributeKey(attribute));
            return true;
        }
        return false;
    }

    private void setAttributeVisibilityInternal(@NotNull DBDAttributeBinding attribute, boolean visible) {
        DBDAttributeConstraint constraint = dataFilter.getConstraint(attribute);
        if (constraint != null && constraint.isVisible() != visible) {
            constraint.setVisible(visible);
            if (attribute.getParentObject() == null || attribute.getParentObject() == documentAttribute) {
                if (visible) {
                    if (!visibleAttributes.contains(attribute)) {
                        final int position = Math.min(constraint.getVisualPosition(), visibleAttributes.size());
                        visibleAttributes.add(position, attribute);
                    }
                } else {
                    visibleAttributes.remove(attribute);
                }
            }
        }
    }

    @Nullable
    public DBDAttributeBinding getAttributeBinding(@Nullable DBSAttributeBase attribute) {
        return DBUtils.findBinding(attributes, attribute);
    }

    @Nullable
    DBDAttributeBinding getAttributeBinding(@Nullable DBSEntity entity, @NotNull String attrName) {
        for (DBDAttributeBinding attribute : visibleAttributes) {
            DBDRowIdentifier rowIdentifier = attribute.getRowIdentifier();
            if ((entity == null || (rowIdentifier != null && rowIdentifier.getEntity() == entity)) &&
                attribute.getName().equals(attrName)) {
                return attribute;
            }
        }
        return null;
    }

    @Override
    @Nullable
    public DBDRowIdentifier getDefaultRowIdentifier() {
        for (DBDAttributeBinding column : attributes) {
            DBDRowIdentifier rowIdentifier = column.getRowIdentifier();
            if (rowIdentifier != null) {
                return rowIdentifier;
            }
        }
        return null;
    }

    void refreshValueHandlersConfiguration() {
        for (DBDAttributeBinding binding : attributes) {
            DBDValueHandler valueHandler = binding.getValueHandler();
            if (valueHandler instanceof DBDValueHandlerConfigurable vhc) {
                vhc.refreshValueHandlerConfiguration(binding);
            }
            DBDValueRenderer valueRenderer = binding.getValueRenderer();
            if (valueRenderer != valueHandler && valueRenderer instanceof DBDValueHandlerConfigurable vhc) {
                vhc.refreshValueHandlerConfiguration(binding);
            }
        }
    }

    @NotNullWhen("create")
    public DBVEntity getVirtualEntity(boolean create) {
        DBSEntity entity = isSingleSource() ? getSingleSource() : null;
        return getVirtualEntity(entity, create);
    }

    @Nullable
    public DBVEntity getVirtualEntity(DBSEntity entity, boolean create) {
        if (entity != null) {
            return DBVUtils.getVirtualEntity(entity, true);
        }
        DBSDataContainer dataContainer = getDataContainer();
        if (dataContainer != null) {
            return DBVUtils.getVirtualEntity(dataContainer, create);
        }
        return null;
    }

    @Nullable
    protected DBSDataContainer getDataContainer() {
        return executionSource == null ? null : executionSource.getDataContainer();
    }

    /**
     * Returns the format settings of the session which produced the current result set.
     * They stay the same if the editor is switched to another connection later.
     */
    @Nullable
    public DBDFormatSettings getFormatSettings() {
        return formatSettings;
    }

    @Nullable
    public DBCResultSetProperties getResultProperties() {
        return resultProperties;
    }

    @Nullable
    private DBVEntity resolveVirtualEntity() {
        DBSDataContainer dataContainer = getDataContainer();
        return dataContainer == null ? null : DBVUtils.getVirtualEntity(dataContainer, false);
    }

    public boolean isEmpty() {
        return getRowCount() <= 0 || visibleAttributes.size() <= 0;
    }

    public int getRowCount() {
        return this.filteredRows != null ? this.filteredRows.size() : this.curRows.size();
    }

    public int getFetchedRowCount() {
        return curRows.size();
    }

    @Override
    @NotNull
    public List<ResultSetRow> getAllRows() {
        return this.filteredRows != null ? this.filteredRows : this.curRows;
    }

    boolean containsRow(@NotNull ResultSetRow row) {
        // ResultSetRow.equals compares row numbers, which can be reused after a reload.
        return curRows.stream().anyMatch(current -> current == row);
    }

    @NotNull
    public Object[] getRowData(int index) {
        return (this.filteredRows != null ? this.filteredRows : this.curRows).get(index).values;
    }

    @NotNull
    public ResultSetRow getRow(int index) {
        return (this.filteredRows != null ? this.filteredRows : this.curRows).get(index);
    }

    @Nullable
    public Long getTotalRowCount() {
        return totalRowCount;
    }

    void setTotalRowCount(@Nullable Long totalRowCount) {
        this.totalRowCount = totalRowCount;
    }

    @Nullable
    public Object getCellValue(@NotNull ResultSetCellLocation cellLocation) {
        return getCellValue(
            cellLocation.getAttribute(),
            cellLocation.getRow(),
            cellLocation.getRowIndexes(),
            cellLocation.getValuePath(),
            false
        );
    }

    @Nullable
    @Override
    public Object getCellValue(@NotNull DBDAttributeBinding attribute, @NotNull DBDValueRow row) {
        return getCellValue(attribute, row, null, null, false);
    }

    @Nullable
    @Override
    public Object getCellValue(
        @NotNull DBDAttributeBinding attribute,
        @NotNull DBDValueRow row,
        @Nullable int[] rowIndexes,
        @Nullable ResultSetValuePath valuePath,
        boolean retrieveDeepestCollectionElement
    ) {
        if (valuePath != null) {
            return DBUtils.getRowValueByPath(row, valuePath);
        } else {
            return DBUtils.getAttributeValue(
                attribute,
                attributes,
                row.getValues(),
                rowIndexes,
                retrieveDeepestCollectionElement
            );
        }
    }

    /**
     * Updates a cell, retaining the original top-level value for persistence and reset.
     * A nested path identifies the root column and each step down to the edited member; otherwise
     * the attribute binding and flat indexes determine the location. Nested edits change the root
     * value, while a child binding is recorded only when it belongs to that root.
     *
     * @param valuePath ordered location for record-mode cells, or null for legacy binding/index traversal
     * @param value new value
     * @return true if the value was updated
     */
    boolean updateCellValue(
        @NotNull DBDAttributeBinding attr,
        @NotNull ResultSetRow row,
        @Nullable int[] rowIndexes,
        @Nullable ResultSetValuePath valuePath,
        @Nullable Object value,
        boolean updateChanges
    ) throws DBException {
        if (valuePath != null && valuePath.pathItems().size() > 1) {
            return updateNestedValueByPath(attr, row, valuePath, value, updateChanges);
        }
        // 1. Update root attribute
        // 2. Save old value in history (if it is complex then save root element)
        //
        // For complex values we save original value in history only once.
        // Then copy it into a new value and edit new value
        int depth = attr.getLevel();
        int rootIndex;
        DBDAttributeBinding topAttribute;
        if (depth == 0) {
            topAttribute = attr;
            rootIndex = attr.getOrdinalPosition();
        } else {
            topAttribute = attr.getTopParent();
            rootIndex = topAttribute.getOrdinalPosition();
        }
        if (row.getState() != ResultSetRow.STATE_NORMAL) {
            updateChanges = false;
        }

        boolean isOldHistoricValueAbsent = !row.isChanged(topAttribute);
        Object currentValue = row.values[rootIndex];
        Object valueToEdit = currentValue;

        // Check for changes
        if (!attr.getDataKind().isComplex() && !(value instanceof DBDValue) && Objects.equals(
            CommonUtils.toString(currentValue, null),
            CommonUtils.toString(value, null))
        ) {
            return false;
        }

        if (currentValue instanceof DBDValue) {
            // It is complex
            if (updateChanges && isOldHistoricValueAbsent) {
                // Save original to history and create a copy
                if (currentValue instanceof DBDValueCloneable vc) {
                    try {
                        valueToEdit = vc.cloneValue(new VoidProgressMonitor());
                    } catch (DBCException e) {
                        log.error("Error copying cell value", e);
                    }
                } else {
                    log.debug("Cannot copy complex value. Undo is not possible!");
                }
                row.addChange(topAttribute, currentValue);
            }
        } else {
            if (updateChanges && isOldHistoricValueAbsent) {
                row.addChange(topAttribute, currentValue);
            }
        }
        if (updateChanges && attr != topAttribute) {
            // Save reference on top attribute
            row.addChange(attr, topAttribute);
        }

        if (value instanceof DBDValue) {
            // New value if also a complex value. Probably DBDContent
            // In this case it must be root attribute
            if (attr != topAttribute && valueToEdit instanceof DBDValue ownerValue) {
                DBUtils.updateAttributeValue(ownerValue, attr, rowIndexes, value);
            } else {
                valueToEdit = value;
            }
        } else if (valueToEdit instanceof DBDValue complexValue
            && (attr != topAttribute || (rowIndexes != null && rowIndexes.length > 0))) {
            DBUtils.updateAttributeValue(complexValue, attr, rowIndexes, value);
        } else {
            valueToEdit = value;
        }
        row.values[rootIndex] = valueToEdit;

        if (updateChanges && row.getState() == ResultSetRow.STATE_NORMAL) {
            if (isOriginalValueRestored(attr, topAttribute, row, valueToEdit)) {
                // The value is back to the original one, so there is nothing left to save
                row.clearChange(topAttribute);
                refreshChangeCount();
            } else {
                changesCount++;
            }
        }

        return true;
    }

    private boolean updateNestedValueByPath(
        @NotNull DBDAttributeBinding attr,
        @NotNull ResultSetRow row,
        @NotNull ResultSetValuePath valuePath,
        @Nullable Object value,
        boolean updateChanges
    ) throws DBException {
        DBDAttributeBinding root = DBUtils.getRootValueBinding(valuePath);
        // The path root must identify a top-level value stored in this row.
        boolean validRowRoot = root != null && root.getParentObject() == null
            && root.getOrdinalPosition() >= 0 && root.getOrdinalPosition() < row.values.length;
        // Flattened documents keep their root outside attributes; other roots must occur there.
        boolean validModelRoot = validRowRoot && (root == documentAttribute
            || (root.getOrdinalPosition() < attributes.length && attributes[root.getOrdinalPosition()] == root));
        if (!validRowRoot || !validModelRoot) {
            throw new DBException("Nested value path does not identify a result-set attribute");
        }
        Object currentRoot = row.values[root.getOrdinalPosition()];
        if (!(currentRoot instanceof DBDValue complexRoot)) {
            throw new DBException("Cannot edit a member of a non-complex root value");
        }
        Object currentLeaf = DBUtils.getRowValueByPath(row, valuePath);
        if (!(value instanceof DBDValue) && Objects.equals(currentLeaf, value)) {
            return false;
        }

        boolean trackChange = updateChanges && row.getState() == ResultSetRow.STATE_NORMAL;
        boolean firstChange = trackChange && !row.isChanged(root);
        DBDValue editedRoot = complexRoot;
        if (firstChange && complexRoot instanceof DBDValueCloneable cloneable) {
            try {
                editedRoot = cloneable.cloneValue(new VoidProgressMonitor());
            } catch (DBCException e) {
                // Preserve the existing in-place edit behavior if copying the root is not possible.
                log.error("Error copying cell value", e);
            }
        }
        try {
            DBUtils.updateValueByPath(editedRoot, valuePath, value);
        } catch (DBCException e) {
            if (editedRoot != complexRoot) {
                DBUtils.releaseValue(editedRoot);
            }
            throw e;
        }

        if (firstChange) {
            row.addChange(root, currentRoot);
        }
        // A name-based nested binding may belong to another column; only mark children of this path's root.
        if (trackChange && attr != root && attr.getTopParent() == root) {
            row.addChange(attr, root);
        }
        row.values[root.getOrdinalPosition()] = editedRoot;
        if (trackChange) {
            changesCount++;
        }
        return true;
    }

    private boolean isOriginalValueRestored(
        @NotNull DBDAttributeBinding attr,
        @NotNull DBDAttributeBinding topAttribute,
        @NotNull ResultSetRow row,
        @Nullable Object value
    ) {
        if (attr != topAttribute || attr.getDataKind().isComplex() || value instanceof DBDValue
            || !row.isChanged(topAttribute)) {
            return false;
        }
        Object originalValue = row.getChange(topAttribute);
        return !(originalValue instanceof DBDValue) && DBUtils.compareDataValues(value, originalValue) == 0;
    }

    /**
     * Resets a changed cell to its saved top-level value. The path locates the selected member to
     * reset its contents, but restoring the original value must not traverse that nested path.
     */
    void resetCellValue(
        @NotNull DBDAttributeBinding attr,
        @NotNull ResultSetRow row,
        @Nullable int[] rowIndexes,
        @Nullable ResultSetValuePath valuePath
    ) {
        DBDAttributeBinding pathRoot = DBUtils.getRootValueBinding(valuePath);
        // A binding from another hierarchy cannot mark this path's edit, so restore the path root.
        // An unchanged sibling must not discard another member's changes.
        if (pathRoot != null && attr.getTopParent() != pathRoot) {
            attr = pathRoot;
            rowIndexes = null;
        }
        if (row.getState() == ResultSetRow.STATE_REMOVED) {
            row.setState(ResultSetRow.STATE_NORMAL);
        } else if (row.isChanged(attr)) {
            DBUtils.resetValue(getCellValue(attr, row, rowIndexes, valuePath, false));
            try {
                Object origValue = row.getChange(attr);
                if (origValue instanceof DBDAttributeBinding refAttr) {
                    // We reset top attribute value
                    attr = refAttr;
                    origValue = row.getChange(attr);
                    rowIndexes = null;
                }
                updateCellValue(
                    attr,
                    row,
                    rowIndexes,
                    null,
                    origValue,
                    false);
            } catch (DBException e) {
                log.error(e);
            }
            row.clearChange(attr);
        }
        refreshChangeCount();
    }

    boolean isDynamicMetadata() {
        return metadataDynamic;
    }

    public boolean isMetadataChanged() {
        return metadataChanged;
    }

    /**
     * Sets new metadata of result set
     *
     * @param resultSet     resultset
     * @param newAttributes attributes metadata
     */
    public void setMetaData(@NotNull DBCResultSet resultSet, @NotNull DBDAttributeBinding[] newAttributes) {
        setMetaData(resultSet, newAttributes, null);
    }

    void setMetaData(
        @NotNull DBCResultSet resultSet,
        @NotNull DBDAttributeBinding[] newAttributes,
        @Nullable DBCResultSetProperties properties
    ) {
        DBSDataContainer previousDataContainer = getDataContainer();
        DBCStatement sourceStatement = resultSet.getSourceStatement();
        if (sourceStatement != null) {
            this.executionSource = sourceStatement.getStatementSource();
        } else {
            this.executionSource = null;
        }
        if (!Objects.equals(previousDataContainer, getDataContainer())) {
            navigatorHiddenAttributes.clear();
            navigatorHiddenPreviouslyVisibleAttributes.clear();
        }
        if (resultSet instanceof DBCResultSetTrace rst) {
            this.trace = rst.getExecutionTrace();
        } else {
            this.trace = null;
        }
        this.formatSettings = resultSet.getSession();
        this.resultProperties = properties;

        this.clearData();
        this.updateMetaData(newAttributes);
    }

    void updateMetaData(@NotNull DBDAttributeBinding[] newAttributes) {
        boolean update = false;
        if (documentAttribute != null && newAttributes.length == 1 && newAttributes[0].getDataKind() == DBPDataKind.DOCUMENT &&
            isSameSource(this.documentAttribute, newAttributes[0]))
        {
            // The same document source
            update = false;
        } else if (this.attributes == null || this.attributes.length == 0 || this.attributes.length != newAttributes.length || isDynamicMetadata()) {
            update = true;
        } else {
            for (int i = 0; i < this.attributes.length; i++) {
                DBCAttributeMetaData oldMeta = this.attributes[i].getMetaAttribute();
                DBCAttributeMetaData newMeta = newAttributes[i].getMetaAttribute();
                if ((oldMeta == null && newMeta != null) || (oldMeta != null && newMeta == null)) {
                    update = true;
                    break;
                } else if (oldMeta == newMeta) {
                    continue;
                }
                if (!DBExecUtils.equalAttributes(oldMeta, newMeta)) {
                    update = true;
                    break;
                }
            }
        }

        this.metadataChanged = update;
        if (update) {
            if (!ArrayUtils.isEmpty(this.attributes) && !ArrayUtils.isEmpty(newAttributes) && isDynamicMetadata() &&
                this.attributes[0].getTopParent().getMetaAttribute() != null && newAttributes[0].getTopParent().getMetaAttribute() != null &&
                this.attributes[0].getTopParent().getMetaAttribute().getSource() == newAttributes[0].getTopParent().getMetaAttribute().getSource())
            {
                // the same source
                metadataChanged = false;
            } else {
                metadataChanged = true;
            }
        }

        this.attributes = newAttributes;
        this.documentAttribute = null;

        this.metadataDynamic =
            this.attributes.length > 0 &&
                this.attributes[0].getTopParent().getDataSource().getInfo().isDynamicMetadata();

        {
            // Detect document attribute
            // It has to be only one attribute in list (excluding pseudo attributes).
            DBDAttributeBinding realAttr = null;
            if (this.attributes.length == 1) {
                realAttr = attributes[0];
            } else {
                for (DBDAttributeBinding attr : attributes) {
                    if (!attr.isPseudoAttribute()) {
                        if (realAttr != null) {
                            // more than one
                            realAttr = null;
                            break;
                        }
                        realAttr = attr;
                    }
                }
            }
            if (realAttr != null) {
                if (realAttr.getDataKind() == DBPDataKind.DOCUMENT || realAttr.getDataKind() == DBPDataKind.CONTENT) {
                    documentAttribute = realAttr;
                }
            }
        }

        if (metadataChanged) {
            hintContext.resetCache();
        }
    }

    private boolean isSameSource(@NotNull DBDAttributeBinding attr1, @NotNull DBDAttributeBinding attr2) {
        if (attr1.getMetaAttribute() == null || attr2.getMetaAttribute() == null) {
            return false;
        }
        DBCEntityMetaData ent1 = attr1.getMetaAttribute().getEntityMetaData();
        DBCEntityMetaData ent2 = attr2.getMetaAttribute().getEntityMetaData();
        if (ent1 == null || ent2 == null) {
            return false;
        }
        return
            CommonUtils.equalObjects(ent1.getCatalogName(), ent2.getCatalogName()) &&
                CommonUtils.equalObjects(ent1.getSchemaName(), ent2.getSchemaName()) &&
                CommonUtils.equalObjects(ent1.getEntityName(), ent2.getEntityName());
    }

    void resetMetaData() {
        this.resultProperties = null;
        this.attributes = new DBDAttributeBinding[0];
        this.visibleAttributes.clear();
        this.navigatorHiddenAttributes.clear();
        this.navigatorHiddenPreviouslyVisibleAttributes.clear();
        this.documentAttribute = null;
        this.singleSourceEntity = null;
    }

    // Bindings are recreated on refresh; use metadata positions rather than visual ordering.
    private record NavigatorAttributeKey(@NotNull String name, int ordinalPosition, @Nullable NavigatorAttributeKey parent) {
        private NavigatorAttributeKey(@NotNull DBDAttributeBinding attribute) {
            this(attribute.getName(), attribute.getOrdinalPosition(),
                attribute.getParentObject() == null ? null : new NavigatorAttributeKey(attribute.getParentObject()));
        }
    }

    private record ColumnVisibility(boolean visible, boolean navigatorHidden, boolean navigatorOwned) {
    }

    record NavigatorVisibilityState(
        @NotNull DBSEntity entity,
        @NotNull Map<NavigatorAttributeKey, ColumnVisibility> columns
    ) {
    }

    @Nullable
    NavigatorVisibilityState captureNavigatorVisibility() {
        if (!(getDataContainer() instanceof DBSEntity entity)) {
            return null;
        }
        Map<NavigatorAttributeKey, ColumnVisibility> columns = new HashMap<>();
        for (DBDAttributeBinding attribute : attributes) {
            DBDAttributeConstraint constraint = dataFilter.getConstraint(attribute);
            if (constraint != null) {
                NavigatorAttributeKey key = new NavigatorAttributeKey(attribute);
                columns.put(key, new ColumnVisibility(
                    constraint.isVisible(),
                    navigatorHiddenAttributes.contains(key),
                    navigatorHiddenPreviouslyVisibleAttributes.contains(key)));
            }
        }
        return new NavigatorVisibilityState(entity, Map.copyOf(columns));
    }

    private void restoreNavigatorVisibility(
        @NotNull NavigatorVisibilityState state,
        @NotNull Set<NavigatorAttributeKey> manualVisibilityChanges
    ) {
        if (!Objects.equals(state.entity(), getDataContainer())) {
            return;
        }
        // Restore the historical baseline before applying any subsequent navigator filter changes.
        for (DBDAttributeBinding attribute : attributes) {
            NavigatorAttributeKey key = new NavigatorAttributeKey(attribute);
            ColumnVisibility visibility = state.columns().get(key);
            if (visibility == null) {
                continue;
            }
            setAttributeVisibilityInternal(attribute, visibility.visible());
            if (visibility.navigatorHidden()) {
                navigatorHiddenAttributes.add(key);
            } else {
                navigatorHiddenAttributes.remove(key);
            }
            if (visibility.navigatorOwned()) {
                navigatorHiddenPreviouslyVisibleAttributes.add(key);
            } else {
                navigatorHiddenPreviouslyVisibleAttributes.remove(key);
            }
            manualVisibilityChanges.remove(key);
        }
        visibleAttributes.sort(POSITION_SORTER);
    }

    @NotNull
    private Set<NavigatorAttributeKey> getNavigatorHiddenAttributes() {
        Set<NavigatorAttributeKey> hiddenAttributes = new HashSet<>();
        DBSObjectFilter columnFilter = getNavigatorColumnFilter();

        if (columnFilter != null) {
            for (DBDAttributeBinding attribute : attributes) {
                if (!columnFilter.matches(attribute.getName())) {
                    hiddenAttributes.add(new NavigatorAttributeKey(attribute));
                }
            }
        }

        return hiddenAttributes;
    }

    void updateDataFilter() {
        updateDataFilter(false);
    }

    private void updateDataFilter(boolean deferNavigatorVisibility) {
        DBDDataFilter prevFilter = dataFilter;
        this.dataFilter = createDataFilter();

        if (metadataChanged) {
            Set<NavigatorAttributeKey> currentNavigatorHiddenAttributes = getNavigatorHiddenAttributes();
            navigatorHiddenPreviouslyVisibleAttributes.clear();

            for (DBDAttributeBinding attribute : attributes) {
                NavigatorAttributeKey key = new NavigatorAttributeKey(attribute);
                if (DBDAttributeConstraint.isVisibleByDefault(attribute) &&
                    currentNavigatorHiddenAttributes.contains(key))
                {
                    navigatorHiddenPreviouslyVisibleAttributes.add(key);
                }
            }

            navigatorHiddenAttributes.clear();
            navigatorHiddenAttributes.addAll(currentNavigatorHiddenAttributes);
        } else {
            updateDataFilter(prevFilter, false);
            if (!deferNavigatorVisibility) {
                synchronizeNavigatorVisibility(prevFilter, Collections.emptySet());
            }
        }
    }

    private void synchronizeNavigatorVisibility(
        @NotNull DBDDataFilter previousFilter,
        @NotNull Set<NavigatorAttributeKey> manualVisibilityChanges
    ) {
        Set<NavigatorAttributeKey> currentNavigatorHiddenAttributes = getNavigatorHiddenAttributes();

        if (executionSource != null &&
            executionSource.getDataContainer() instanceof DBSEntity &&
            !navigatorHiddenAttributes.equals(currentNavigatorHiddenAttributes))
        {
            // Apply only navigator visibility transitions that were not overridden by the incoming filter.
            for (DBDAttributeBinding attribute : attributes) {
                if (!DBDAttributeConstraint.isVisibleByDefault(attribute)) {
                    continue;
                }

                NavigatorAttributeKey key = new NavigatorAttributeKey(attribute);
                if (manualVisibilityChanges.contains(key)) {
                    continue;
                }

                boolean wasHidden = navigatorHiddenAttributes.contains(key);
                boolean isHidden = currentNavigatorHiddenAttributes.contains(key);

                if (!wasHidden && isHidden) {
                    DBDAttributeConstraint previousConstraint = previousFilter.getConstraint(attribute, true);
                    if (previousConstraint != null && previousConstraint.isVisible()) {
                        navigatorHiddenPreviouslyVisibleAttributes.add(key);
                    }

                    setAttributeVisibilityInternal(attribute, false);
                } else if (wasHidden && !isHidden) {
                    if (navigatorHiddenPreviouslyVisibleAttributes.remove(key)) {
                        setAttributeVisibilityInternal(attribute, true);
                    }
                }
            }

            visibleAttributes.sort(POSITION_SORTER);
        }

        navigatorHiddenPreviouslyVisibleAttributes.retainAll(currentNavigatorHiddenAttributes);
        navigatorHiddenAttributes.clear();
        navigatorHiddenAttributes.addAll(currentNavigatorHiddenAttributes);
    }

    public void setData(@NotNull DBRProgressMonitor monitor, @NotNull List<Object[]> rows) {
        // Clear previous data
        this.releaseAllData();
        this.clearData();

        {
            boolean isDocumentBased = false;

            // Extract nested attributes from single top-level attribute
            if (attributes.length == 1 && attributes[0].getDataSource().getContainer().getPreferenceStore().getBoolean(ModelPreferences.RESULT_TRANSFORM_COMPLEX_TYPES)) {
                DBDAttributeBinding topAttr = attributes[0];
                if (topAttr.getDataKind() == DBPDataKind.DOCUMENT) {
                    isDocumentBased = true;
                    List<DBDAttributeBinding> nested = topAttr.getNestedBindings();
                    if (nested != null && !nested.isEmpty()) {
                        attributes = nested.toArray(new DBDAttributeBinding[0]);
                        fillVisibleAttributes();
                    }
                }
            }

            if (isDocumentBased) {
                DBSDataContainer dataContainer = getDataContainer();
                if (dataContainer instanceof DBSEntity) {
                    singleSourceEntity = (DBSEntity) dataContainer;
                }
            }
        }

        // Explicit filters are merged after the read. Compare their visibility with the previous
        // result-set state before applying navigator transitions, not with an already synchronized state.
        boolean deferNavigatorVisibility =
            executionSource instanceof ResultSetExecutionSource source && source.getDataFilter() != null;

        // Add new data
        updateDataFilter(deferNavigatorVisibility);

        if (singleSourceEntity == null) {
            singleSourceEntity = DBExecUtils.detectSingleSourceTable(
                visibleAttributes.toArray(new DBDAttributeBinding[0]));
        }

        updateColorMapping(false);
        appendData(monitor, rows, true);
        updateDataFilter(deferNavigatorVisibility);

        this.visibleAttributes.sort(POSITION_SORTER);

        hasData = true;
    }

    public void updateColorMapping(@NotNull DBVEntity virtualEntity, boolean reset) {
        colorHelper.updateColorMapping(virtualEntity, reset);
    }

    public void updateColorMapping(boolean reset) {
        colorHelper.updateColorMapping(reset);
    }

    void appendData(@NotNull DBRProgressMonitor monitor, @NotNull List<Object[]> rows, boolean resetOldRows) {
        if (resetOldRows) {
            this.curRows.clear();
            if (this.filteredRows != null) {
                this.filteredRows.clear();
            }
        }
        int rowCount = rows.size();
        int firstRowNum = this.curRows.size();
        List<ResultSetRow> newRows = new ArrayList<>(rowCount);
        for (int i = 0; i < rowCount; i++) {
            newRows.add(new ResultSetRow(firstRowNum + i, rows.get(i)));
        }
        this.curRows.addAll(newRows);

        if (this.filteredRows != null && this.quickFilter != null && !resetOldRows) {
            // preserve existing filtered state, only filter newRows and update their visual numbers
            for (ResultSetRow row : newRows) {
                if (rowMatchesQuickFilter(row, this.quickFilter)) {
                    row.setVisualNumber(this.filteredRows.size());
                    this.filteredRows.add(row);
                }
            }
        } else if (this.quickFilter != null) {
            this.applyQuickFilter();
        }

        this.colorHelper.handleAppendDataColors(resolveVirtualEntity(), resetOldRows, newRows);

        refreshHintsInfo(monitor, newRows, resetOldRows);
    }

    void refreshHintsInfo(@NotNull DBRProgressMonitor monitor, @NotNull List<? extends DBDValueRow> newRows, boolean cleanupOldCache) {
        try {
            if (cleanupOldCache) {
                hintContext.resetCache();
                hintContext.initProviders(attributes);
            }
            hintContext.cacheRequiredData(monitor, null, newRows, cleanupOldCache);
        } catch (Exception e) {
            log.debug("Error caching data for column hints", e);
        }
    }

    void clearData() {
        // Refresh all rows
        this.curRows = new ArrayList<>();
        this.totalRowCount = null;
        this.singleSourceEntity = null;

        if (this.filteredRows != null) {
            this.filteredRows = new ArrayList<>();
        }

        this.hasData = false;
    }

    public boolean hasData() {
        return hasData;
    }

    public boolean isDirty() {
        return changesCount != 0;
    }

    public boolean isUpdateInProgress() {
        return updateInProgress != null;
    }

    public DataSourceJob getUpdateJob() {
        return updateInProgress;
    }

    void setUpdateInProgress(DataSourceJob updateService) {
        this.updateInProgress = updateService;
    }

    @NotNull
    ResultSetRow addNewRow(int rowNum, @NotNull Object[] data) {
        ResultSetRow newRow = new ResultSetRow(this.curRows.size(), data);
        newRow.setVisualNumber(rowNum);
        newRow.setState(ResultSetRow.STATE_ADDED);
        if (this.filteredRows != null) {
            newRow.setVisualNumber(this.filteredRows.size());
            this.filteredRows.add(newRow);
        }

        this.shiftRows(newRow, 1);
        this.curRows.add(rowNum, newRow);
        this.changesCount++;
        return newRow;
    }

    @NotNull
    List<ResultSetRow> preserveNewRows(int rowNum, @NotNull List<Object[]> data) {
        if (this.filteredRows != null) {
            int firstRowNumber = this.curRows.size();
            int firstVisualNumber = this.filteredRows.size() + 1;
            List<ResultSetRow> newRows = new ArrayList<>(data.size());
            for (int i = 0; i < data.size(); i++) {
                ResultSetRow newRow = new ResultSetRow(firstRowNumber + i, data.get(i));
                newRow.setVisualNumber(firstVisualNumber + i);
                newRow.setState(ResultSetRow.STATE_ADDED);
                newRows.add(newRow);
            }
            this.filteredRows.addAll(newRows);
            this.curRows.addAll(rowNum, newRows);
            this.changesCount += newRows.size();
            return newRows;
        }

        int rowCount = data.size();
        for (ResultSetRow row : this.curRows) {
            if (row.getVisualNumber() >= rowNum) {
                row.setVisualNumber(row.getVisualNumber() + rowCount);
            }
        }

        int firstRowNumber = this.curRows.size();
        List<ResultSetRow> newRows = new ArrayList<>(rowCount);
        for (int i = 0; i < rowCount; i++) {
            ResultSetRow newRow = new ResultSetRow(firstRowNumber + i, data.get(i));
            newRow.setVisualNumber(rowNum + i);
            newRow.setState(ResultSetRow.STATE_ADDED);
            newRows.add(newRow);
        }
        this.curRows.addAll(rowNum, newRows);
        this.changesCount += rowCount;
        return newRows;
    }

    /**
     * Removes row with specified index from data
     *
     * @param row row
     * @return true if row was physically removed (only in case if this row was previously added)
     * or false if it just marked as deleted
     */
    boolean deleteRow(@NotNull ResultSetRow row) {
        if (row.getState() == ResultSetRow.STATE_ADDED) {
            cleanupRow(row);
            changesCount--;
            return true;
        } else {
            // Mark row as deleted
            row.setState(ResultSetRow.STATE_REMOVED);
            changesCount++;
            return false;
        }
    }

    void cleanupRow(@NotNull ResultSetRow row) {
        row.release();
        int index = row.getVisualNumber();
        if (this.filteredRows != null) {
            if (this.filteredRows.size() > index) {
                this.filteredRows.remove(index);
                this.curRows.remove(row);
                this.shiftRows(row, -1);
            } else {
                log.debug("Error removing row from list: invalid row index: " + index);
            }
        } else {
            if (this.curRows.size() > index) {
                this.curRows.remove(index);
                this.shiftRows(row, -1);
            } else {
                log.debug("Error removing row from list: invalid row index: " + index);
            }
        }
    }

    boolean cleanupRows(@Nullable Collection<ResultSetRow> rows) {
        if (rows != null && !rows.isEmpty()) {
            // Remove rows (in descending order to prevent concurrent modification errors)
            List<ResultSetRow> rowsToRemove = new ArrayList<>(rows);
            rowsToRemove.sort(Comparator.comparingInt(ResultSetRow::getVisualNumber));
            for (ResultSetRow row : rowsToRemove) {
                cleanupRow(row); // TODO consider optimize shiftRows(..) usage
            }
            return true;
        } else {
            return false;
        }
    }

    private void shiftRows(@NotNull ResultSetRow relative, int delta) {
        for (ResultSetRow row : (this.filteredRows != null ? this.filteredRows : this.curRows)) {
            if (row.getVisualNumber() >= relative.getVisualNumber()) {
                row.setVisualNumber(row.getVisualNumber() + delta);
            }
            if (row.getRowNumber() >= relative.getRowNumber()) {
                row.setRowNumber(row.getRowNumber() + delta);
            }
        }
    }

    void releaseAllData() {
        final List<ResultSetRow> oldRows = curRows;
        if (oldRows.isEmpty()) {
            return;
        }
        // Cleanup in separate job.
        // Sometimes model cleanup takes much time (e.g. freeing LOB values)
        // So let's do it in separate job to avoid UI locking
        RuntimeUtils.runTask(monitor -> {
            for (ResultSetRow row : oldRows) {
                row.release();
            }
        }, "Release values", 5000);
    }

    @NotNull
    public DBDDataFilter getDataFilter() {
        return dataFilter;
    }

    /**
     * Sets new data filter
     *
     * @param dataFilter data filter
     * @return true if visible attributes were changed. Spreadsheet has to be refreshed
     */
    boolean setDataFilter(@NotNull DBDDataFilter dataFilter) {
        return setDataFilter(dataFilter, constraint -> false);
    }

    boolean setDataFilter(
        @NotNull DBDDataFilter dataFilter,
        @NotNull Predicate<DBDAttributeConstraint> explicitVisibility
    ) {
        for (DBDAttributeBinding attribute : attributes) {
            NavigatorAttributeKey key = new NavigatorAttributeKey(attribute);
            if (navigatorHiddenPreviouslyVisibleAttributes.contains(key)) {
                DBDAttributeConstraint previousConstraint = this.dataFilter.getConstraint(attribute, true);
                DBDAttributeConstraint newConstraint = dataFilter.getConstraint(attribute);
                if (newConstraint == null) {
                    newConstraint = dataFilter.getConstraint(attribute, true);
                }
                if (newConstraint != null && explicitVisibility.test(newConstraint)) {
                    navigatorHiddenPreviouslyVisibleAttributes.remove(key);
                } else if (previousConstraint != null && newConstraint != null) {
                    recordManualVisibilityChange(attribute, previousConstraint.isVisible(), newConstraint.isVisible());
                }
            }
        }
        this.dataFilter = dataFilter;
        // Check if filter misses some attributes
        List<DBDAttributeConstraint> newConstraints = new ArrayList<>();
        for (DBDAttributeBinding binding : attributes) {
            if (dataFilter.getConstraint(binding) == null) {
                addConstraints(newConstraints, binding);
            }
        }
        if (!newConstraints.isEmpty()) {
            dataFilter.addConstraints(newConstraints);
        }

        // Construct new bindings from constraints. Exclude nested bindings
        List<DBDAttributeBinding> newBindings = new ArrayList<>();

        for (DBSAttributeBase attr : this.dataFilter.getOrderedVisibleAttributes()) {
            DBDAttributeBinding binding = getAttributeBinding(attr);
            if (binding != null && (binding.getParentObject() == null || binding.getParentObject() == documentAttribute)) {
                newBindings.add(binding);
            }
        }
        if (!newBindings.isEmpty() && !newBindings.equals(visibleAttributes)) {
            visibleAttributes = newBindings;
            updateColorMapping(true);
            return true;
        }
        return false;
    }

    void updateDataFilter(@NotNull DBDDataFilter filter, boolean forceUpdate) {
        updateDataFilter(filter, forceUpdate, null, constraint -> false);
    }

    void updateDataFilter(
        @NotNull DBDDataFilter filter,
        boolean forceUpdate,
        @Nullable NavigatorVisibilityState historyVisibility,
        @NotNull Predicate<DBDAttributeConstraint> explicitVisibility
    ) {
        Set<NavigatorAttributeKey> manualVisibilityChanges = forceUpdate ? new HashSet<>() : Collections.emptySet();
        this.visibleAttributes.clear();
        Collections.addAll(this.visibleAttributes, this.attributes);
        List<DBDAttributeConstraint> missingConstraints = new ArrayList<>();
        for (DBDAttributeConstraint constraint : filter.getConstraints()) {
            DBDAttributeConstraint filterConstraint = this.dataFilter.getConstraint(constraint.getAttribute(), true);
            if (filterConstraint == null) {
                // Constraint not found
                // Let's add it just to visualize condition in filters text
                if (constraint.getOperator() != null) {
                    missingConstraints.add(constraint);
                }
                continue;
            }
            if ((!forceUpdate &&
                constraint.getVisualPosition() != DBDAttributeConstraint.NULL_VISUAL_POSITION
                && constraint.getVisualPosition() != filterConstraint.getVisualPosition()
                && constraint.getVisualPosition() == constraint.getOriginalVisualPosition())
            ) {
                // If ordinal position doesn't match then probably it is a wrong attribute.
                // There can be multiple attributes with the same name in rs (in some databases)

                // Also check that original visual pos is the same as current position.
                // Otherwise this means that column was reordered visually and we must respect this change

                // We check order position only when forceUpdate=true (otherwise all previous filters will be reset, see #6311)
                continue;
            }
            if (constraint.getOperator() != null) {
                filterConstraint.setOperator(constraint.getOperator());
                filterConstraint.setReverseOperator(constraint.isReverseOperator());
                filterConstraint.setValue(constraint.getValue());
            } else {
                filterConstraint.setCriteria(constraint.getCriteria());
            }
            filterConstraint.setOrderPosition(constraint.getOrderPosition());
            filterConstraint.setOrderDescending(constraint.isOrderDescending());
            if (forceUpdate && filterConstraint.getAttribute() instanceof DBDAttributeBinding binding) {
                NavigatorAttributeKey key = new NavigatorAttributeKey(binding);
                if (metadataChanged || explicitVisibility.test(constraint)) {
                    // Explicit visibility is authoritative, even if its value has not changed.
                    navigatorHiddenPreviouslyVisibleAttributes.remove(key);
                    manualVisibilityChanges.add(key);
                } else if (recordManualVisibilityChange(binding, filterConstraint.isVisible(), constraint.isVisible())) {
                    manualVisibilityChanges.add(key);
                }
            }
            filterConstraint.setVisible(constraint.isVisible());
            if (constraint.getVisualPosition() != DBDAttributeConstraint.NULL_VISUAL_POSITION) {
                filterConstraint.setVisualPosition(constraint.getVisualPosition());
            }
            filterConstraint.setOptions(constraint.getOptions());
            DBSAttributeBase cAttr = filterConstraint.getAttribute();
            if (cAttr instanceof DBDAttributeBinding attribute) {
                if (!constraint.isVisible()) {
                    visibleAttributes.remove(cAttr);
                } else {
                    if (!visibleAttributes.contains(cAttr)) {
                        if (attribute.getParentObject() == null || attribute.getParentObject() == documentAttribute) {
                            // Add only root attributes
                            visibleAttributes.add(attribute);
                        }
                    }
                }
            }
        }

        if (!missingConstraints.isEmpty()) {
            this.dataFilter.addConstraints(missingConstraints);
        }
        // Partial filters may omit attributes; use the merged constraints to determine visibility.
        visibleAttributes.removeIf(attribute -> {
            DBDAttributeConstraint constraint = this.dataFilter.getConstraint(attribute);
            return constraint != null
                ? !constraint.isVisible()
                : !DBDAttributeConstraint.isVisibleByDefault(attribute);
        });

        this.visibleAttributes.sort(POSITION_SORTER);

        this.dataFilter.setWhere(filter.getWhere());
        this.dataFilter.setOrder(filter.getOrder());
        this.dataFilter.setAnyConstraint(filter.isAnyConstraint());

        if (forceUpdate) {
            if (historyVisibility != null) {
                restoreNavigatorVisibility(historyVisibility, manualVisibilityChanges);
            }
            synchronizeNavigatorVisibility(this.dataFilter, manualVisibilityChanges);
        }

        updateColorMapping(true);
    }

    public void resetOrdering(@NotNull Collection<? extends DBDAttributeBinding> bindings) {
        for (DBDAttributeBinding binding : bindings) {
            resetOrdering(binding);
        }
        this.updateAllVisualNumbers();
    }

    public void resetOrdering(@NotNull DBDAttributeBinding columnElement) {
        this.resetOrderingImpl(columnElement);
        this.updateAllVisualNumbers();
    }

    private void resetOrderingImpl(@NotNull DBDAttributeBinding columnElement) {
        final boolean hasOrdering = dataFilter.hasOrdering();

        // First sort in original order to reset multi-column orderings
        curRows.sort(Comparator.comparingInt(ResultSetRow::getRowNumber));

        if (hasOrdering) {
            // Sort locally
            final List<DBDAttributeConstraint> orderConstraints = dataFilter.getOrderConstraints();
            curRows.sort((row1, row2) -> {
                int result = 0;
                for (DBDAttributeConstraint co : orderConstraints) {
                    final DBDAttributeBinding binding = getAttributeBinding(co.getAttribute());
                    if (binding == null) {
                        continue;
                    }
                    Object cell1 = getCellValue(new ResultSetCellLocation(binding, row1));
                    Object cell2 = getCellValue(new ResultSetCellLocation(binding, row2));
                    Comparator<Object> comparator = columnElement.getValueHandler().getComparator();
                    if (comparator != null) {
                        result = comparator.compare(cell1, cell2);
                    } else if (cell1 instanceof String && cell2 instanceof String) {
                        result = (cell1.toString()).compareToIgnoreCase(cell2.toString());
                    } else {
                        result = DBUtils.compareDataValues(cell1, cell2);
                    }

                    if (co.isOrderDescending()) {
                        result = -result;
                    }
                    if (result != 0) {
                        break;
                    }
                }
                return result;
            });
        }
        colorHelper.handlePostOrdering(resolveVirtualEntity());
    }

    private void updateAllVisualNumbers() {
        List<ResultSetRow> rows = this.filteredRows != null ? this.filteredRows : this.curRows;
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).setVisualNumber(i);
        }
    }

    @Nullable
    private DBSObjectFilter getNavigatorColumnFilter() {
        if (executionSource != null &&
            executionSource.getDataContainer() instanceof DBSEntity entity)
        {
            DBPDataSourceContainer container = entity.getDataSource().getContainer();
            if (container.getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_SET_USE_NAVIGATOR_FILTERS) && attributes.length > 0) {
                DBSEntityAttribute entityAttribute = attributes[0].getEntityAttribute();
                if (entityAttribute != null) {
                    return container.getObjectFilter(entityAttribute.getClass(), entity, false);
                }
            }
        }
        return null;
    }

    private void fillVisibleAttributes() {
        this.visibleAttributes.clear();

        boolean entityDataView = executionSource != null && executionSource.getDataContainer() instanceof DBSEntity;
        DBSObjectFilter columnFilter = getNavigatorColumnFilter();

        // Filter pseudo attributes if we query single entity
        for (DBDAttributeBinding binding : this.attributes) {
            if (!entityDataView || DBDAttributeConstraint.isVisibleByDefault(binding)) {
                // Make visible "real" attributes
                if (columnFilter != null && !columnFilter.matches(binding.getName())) {
                    // Filtered out by column filter
                    continue;
                }
                this.visibleAttributes.add(binding);
            }
        }
    }

    @Nullable
    public DBCStatistics getStatistics() {
        return statistics;
    }

    public void setStatistics(@Nullable DBCStatistics statistics) {
        this.statistics = statistics;
    }

    @Nullable
    public DBCTrace getTrace() {
        return trace;
    }
}
