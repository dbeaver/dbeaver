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

import org.apache.commons.jexl3.JexlScript;
import org.eclipse.osgi.util.NLS;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDAttributeBindingCustom;
import org.jkiss.dbeaver.model.data.DBDInsertReplaceMethod;
import org.jkiss.dbeaver.model.data.DBDValueHandler;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.impl.AbstractExecutionSource;
import org.jkiss.dbeaver.model.impl.struct.AbstractAttribute;
import org.jkiss.dbeaver.model.meta.DBSerializable;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.navigator.DBNEvent;
import org.jkiss.dbeaver.model.navigator.DBNModel;
import org.jkiss.dbeaver.model.navigator.DBNUtils;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialectInsertReplaceMethod;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.struct.*;
import org.jkiss.dbeaver.model.struct.rdb.DBSCatalog;
import org.jkiss.dbeaver.model.struct.rdb.DBSManipulationType;
import org.jkiss.dbeaver.model.struct.rdb.DBSSchema;
import org.jkiss.dbeaver.model.task.DBTTask;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ui.DBPPlatformUI;
import org.jkiss.dbeaver.tools.transfer.*;
import org.jkiss.dbeaver.tools.transfer.internal.DTMessages;
import org.jkiss.dbeaver.tools.transfer.registry.DataTransferEventProcessorDescriptor;
import org.jkiss.dbeaver.tools.transfer.registry.DataTransferRegistry;
import org.jkiss.dbeaver.tools.transfer.transformers.DataTransferTransformerExpression;
import org.jkiss.utils.CommonUtils;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Stream transfer consumer
 */
@DBSerializable(DatabaseTransferConsumer.NODE_ID)
public class DatabaseTransferConsumer implements IDataTransferConsumer<DatabaseConsumerSettings, IDataTransferProcessor>,
        IDataTransferNodePrimary, DBPReferentialIntegrityController {
    private static final Log log = Log.getLog(DatabaseTransferConsumer.class);

    public static final String NODE_ID = "databaseTransferConsumer";

    private final DBCStatistics statistics = new DBCStatistics();
    private DatabaseConsumerSettings settings;
    private DatabaseMappingContainer containerMapping;
    private ColumnMapping[] columnMappings;
    private final Set<String> expressionColumns = new HashSet<>();
    private DBDAttributeBinding[] sourceBindings;
    private DBCExecutionContext targetContext;
    private DBCSession targetSession;
    private DBSDataManipulator.ExecuteBatch executeBatch;
    private boolean useDirectTarget;
    private DBSDataBulkLoader.BulkLoadManager bulkLoadManager;
    private long rowsExported = 0;
    private boolean ignoreErrors = false;

    private List<DBSAttributeBase> targetAttributes;
    private boolean useIsolatedConnection;
    private Boolean oldAutoCommit;

    // Used only for non-explicit import
    // In this case consumer will be replaced with explicit consumers during configuration
    private DBSObjectContainer targetObjectContainer;
    // Used in deserialized or directly instantiated consumers
    private DBSDataManipulator localTargetObject;

    private boolean isPreview;
    private List<Object[]> previewRows;
    private DBDAttributeBinding[] rsAttributes;
    private DBSObjectContainer container;

    public void setContainer(DBSObjectContainer container) {
        this.container = container;
    }

    public static class ColumnMapping {
        public DBDAttributeBinding sourceAttr;
        public DatabaseMappingAttribute targetAttr;
        public DBDValueHandler sourceValueHandler;
        public DBDValueHandler targetValueHandler;
        public int targetIndex = -1;
        public IDataTransferAttributeTransformer valueTransformer;
        public Map<String, Object> valueTransformerProperties;

        ColumnMapping(DBDAttributeBinding sourceAttr) {
            this.sourceAttr = sourceAttr;
        }

        @Override
        public String toString() {
            return sourceAttr + "->" + targetAttr;
        }
    }

    public DatabaseTransferConsumer() {
    }

    public DatabaseTransferConsumer(DBSDataManipulator targetObject) {
        this.localTargetObject = targetObject;
    }

    public DatabaseTransferConsumer(DBSObjectContainer targetObjectContainer) {
        this.targetObjectContainer = targetObjectContainer;
    }

    public DBSObjectContainer getTargetObjectContainer() {
        return targetObjectContainer;
    }

    public ColumnMapping[] getColumnMappings() {
        return columnMappings;
    }

    @Override
    public DBSObject getDatabaseObject() {
        if (targetObjectContainer != null) {
            return targetObjectContainer;
        }
        return containerMapping == null ? localTargetObject : containerMapping.getTarget();
    }

    @Override
    @Nullable
    public DBPProject getProject() {
        return getDataSourceContainer() == null ? null : getDataSourceContainer().getProject();
    }

    protected boolean isPreview() {
        return isPreview;
    }

    protected void setPreview(boolean preview) {
        isPreview = preview;
    }

    protected List<Object[]> getPreviewRows() {
        return previewRows;
    }

    /**
     * @return list of target attributes
     */
    @Nullable
    public List<DBSAttributeBase> getTargetAttributes() {
        return targetAttributes;
    }

    @Override
    public void fetchStart(@NotNull DBCSession session, @NotNull DBCResultSet resultSet, long offset, long maxRows) throws DBException {
        try {
            initExporter(session.getProgressMonitor());
        } catch (DBException e) {
            throw new DBCException("Error initializing exporter", e);
        }
        if (containerMapping == null) {
            throw new DBCException("Internal error: consumer mappings not set");
        }

        containerMapping.validateColumnRules(session.getProgressMonitor());
        AbstractExecutionSource executionSource = new AbstractExecutionSource(containerMapping.getSource(), targetContext, this);

        DBSDataManipulator targetObject = getTargetObject();
        if (targetObject != null && !isPreview && offset <= 0 && settings.isTruncateBeforeLoad() && (containerMapping == null || containerMapping.getMappingType() == DatabaseMappingType.existing)) {
            // Truncate target tables
            // Note: all implementations support truncate in some way (e.g. DELETE FROM)
            // even if DBSDataManipulator.FEATURE_DATA_TRUNCATE is reported to be not supported.
            try {
                targetObject.truncateData(targetSession, executionSource);
            } catch (DBCFeatureNotSupportedException e) {
                log.warn("Table '" + targetObject.getName() + "' doesn't support truncate operation");
            }
        }

        boolean dynamicTarget = targetContext.getDataSource().getInfo().isDynamicMetadata();
        DBSDataContainer sourceObject = getSourceObject();
        if (dynamicTarget) {
            // Document-based datasource
            rsAttributes = DBUtils.getAttributeBindings(session, sourceObject, resultSet.getMeta());
        } else {
            rsAttributes = DTUtils.makeLeafAttributeBindings(session, sourceObject, resultSet);
        }
        columnMappings = new ColumnMapping[rsAttributes.length];
        expressionColumns.clear();
        sourceBindings = rsAttributes;
        targetAttributes = new ArrayList<>(columnMappings.length);
        for (int i = 0; i < rsAttributes.length; i++) {
            if (isSkipColumn(rsAttributes[i])) {
                continue;
            }
            ColumnMapping columnMapping = new ColumnMapping(rsAttributes[i]);
            if (containerMapping == null) {
                // No explicit mappings. Mapping must be provided by data producer
                // Map all attributes directly.
                if (targetObject instanceof DBSEntity) {
                    try {
                        DBSEntityAttribute attribute = ((DBSEntity) targetObject).getAttribute(session.getProgressMonitor(), columnMapping.sourceAttr.getName());
                        if (attribute != null) {
                            columnMapping.targetAttr = new DatabaseMappingAttribute(null, columnMapping.sourceAttr);
                            columnMapping.targetAttr.setTarget(attribute);
                            columnMapping.targetAttr.setMappingType(DatabaseMappingType.existing);
                        }
                    } catch (DBException e) {
                        log.error("Error getting target attribute");
                    }
                }
                if (columnMapping.targetAttr == null) {
                    throw new DBCException("Can't resolve target attribute for [" + columnMapping.sourceAttr.getName() + "]");
                }
            } else if (sourceObject instanceof DBSDocumentContainer && dynamicTarget) {
                try {
                    DBSDocumentContainer docContainer = (DBSDocumentContainer) (targetObject instanceof DBSDocumentContainer ? targetObject : sourceObject);
                    DBSEntityAttribute docAttribute = docContainer.getDocumentAttribute(session.getProgressMonitor());
                    if (docAttribute != null) {
                        columnMapping.targetAttr = new DatabaseMappingAttribute(containerMapping, columnMapping.sourceAttr);
                        columnMapping.targetAttr.setTarget(docAttribute);
                        columnMapping.targetAttr.setMappingType(DatabaseMappingType.existing);
                    }
                } catch (DBException e) {
                    throw new DBCException("Error getting document attribute", e);
                }
            } else {
                columnMapping.targetAttr = containerMapping.getAttributeMapping(columnMapping.sourceAttr);
                if (columnMapping.targetAttr == null) {
                    throw new DBCException("Can't find target attribute [" + columnMapping.sourceAttr.getName() + "]");
                }
            }
            if (columnMapping.targetAttr.getMappingType() == DatabaseMappingType.skip) {
                continue;
            }
            if (columnMapping.targetAttr.getTransformer() != null) {
                try {
                    columnMapping.valueTransformer = columnMapping.targetAttr.getTransformer().createTransformer();
                    columnMapping.valueTransformerProperties = columnMapping.targetAttr.getTransformerProperties();
                    if (columnMapping.valueTransformer instanceof DataTransferTransformerExpression expression) {
                        // Parsed JEXL expressions also implement JexlScript, which exposes their variable paths.
                        JexlScript script = (JexlScript) expression.getJexlExpression(columnMapping.valueTransformerProperties);
                        for (List<String> variable : script.getVariables()) {
                            for (int end = 1; end <= variable.size(); end++) {
                                String name = String.join(".", variable.subList(0, end));
                                if (DBUtils.findObject(rsAttributes, name) != null) {
                                    expressionColumns.add(name);
                                    break;
                                }
                            }
                        }
                    }
                } catch (DBException e) {
                    throw new DBCException("Can't create attribute transformer", e);
                }
            }
            DBSAttributeBase targetAttr = columnMapping.targetAttr.getTarget();
            if (targetAttr == null) {
                if (isPreview) {
                    targetAttr = new PreviewColumnInfo(null, columnMapping.sourceAttr, columnMapping.targetIndex);
                } else if (columnMapping.targetAttr.getSource() instanceof DBSEntityAttribute || targetObject instanceof DBSDocumentContainer) {
                    // Use source attr. Some datasource (e.g. document oriented do not have strict set of attributes)
                    targetAttr = columnMapping.targetAttr.getSource();
                } else {
                    throw new DBCException("Target attribute for [" + columnMapping.sourceAttr.getName() + "] wasn't resolved");
                }
            }
            columnMapping.sourceValueHandler = columnMapping.sourceAttr.getValueHandler();
            columnMapping.targetValueHandler = DBUtils.findValueHandler(targetContext.getDataSource(), targetAttr);
            columnMapping.targetIndex = targetAttributes.size();

            columnMappings[i] = columnMapping;

            targetAttributes.add(targetAttr);
        }
        DBSAttributeBase[] attributes = targetAttributes.toArray(new DBSAttributeBase[0]);

        Map<String, Object> options = new HashMap<>();
        options.put(DBSDataManipulator.OPTION_USE_MULTI_INSERT, settings.isUseMultiRowInsert());
        options.put(DBSDataManipulator.OPTION_SKIP_BIND_VALUES, settings.isSkipBindValues());

        if (!isPreview && targetObject != null) {
            if (settings.isUseBulkLoad()) {
                DBSDataBulkLoader bulkLoader = DBUtils.getAdapter(DBSDataBulkLoader.class, targetContext.getDataSource());
                if (bulkLoader != null) {
                    try {
                        bulkLoadManager = bulkLoader.createBulkLoad(
                            targetSession, targetObject, attributes, executionSource, settings.getCommitAfterRows(), options);
                    } catch (Exception e) {
                        throw new DBCException("Error creating bulk loader", e);
                    }
                }
            }
            if (bulkLoadManager == null) {
                if (targetObject instanceof DBSDataManipulatorExt) {
                    ((DBSDataManipulatorExt) targetObject).beforeDataChange(targetSession, DBSManipulationType.INSERT, attributes, executionSource);
                }
                executeBatch = targetObject.insertData(
                    targetSession,
                    attributes,
                    null,
                    executionSource,
                    options);
            }
        } else {
            previewRows = new ArrayList<>();
            executeBatch = new PreviewBatch();
        }
    }

    /**
     * Transformers read other column values by source attribute position, but row values are ordered by target columns,
     * which don't include skipped source columns. Their separately fetched values remain available to expressions.
     */
    @NotNull
    static Object[] makeSourceRow(
        @NotNull DBDAttributeBinding[] sourceAttributes,
        @NotNull ColumnMapping[] columnMappings,
        @NotNull Object[] rowValues,
        @Nullable Object[] skippedValues
    ) {
        int rowSize = 0;
        for (DBDAttributeBinding attr : sourceAttributes) {
            rowSize = Math.max(rowSize, attr.getOrdinalPosition() + 1);
        }
        Object[] sourceRow = new Object[rowSize];
        for (int i = 0; i < sourceAttributes.length; i++) {
            DBDAttributeBinding attribute = sourceAttributes[i];
            if (skippedValues != null && columnMappings[i] == null && !attribute.isPseudoAttribute() && !attribute.isCustom()) {
                sourceRow[attribute.getOrdinalPosition()] = skippedValues[i];
            }
        }
        for (ColumnMapping column : columnMappings) {
            if (column != null && column.targetIndex >= 0) {
                sourceRow[column.sourceAttr.getOrdinalPosition()] = rowValues[column.targetIndex];
            }
        }
        return sourceRow;
    }

    static void releaseSkippedSourceValues(@NotNull Object[] skippedValues, @NotNull Object[] rowValues) {
        // A transformer may return a skipped value into the target row, transferring ownership to the batch.
        Set<Object> retainedValues = Collections.newSetFromMap(new IdentityHashMap<>());
        Collections.addAll(retainedValues, rowValues);
        for (Object value : skippedValues) {
            if (retainedValues.add(value)) {
                DBUtils.releaseValue(value);
            }
        }
    }

    private boolean isSkipColumn(DBDAttributeBinding attr) {
        return attr.isPseudoAttribute() ||
            (!settings.isTransferAutoGeneratedColumns() && attr.isAutoGenerated()) ||
            attr instanceof DBDAttributeBindingCustom;
    }

    @Override
    public void fetchRow(@NotNull DBCSession session, @NotNull DBCResultSet resultSet) throws DBCException {
        if (isTransferCanceled(session)) {
            return;
        }

        final Object document;

        if (session.getDataSource().getInfo().isDynamicMetadata()) {
            final DBDAttributeBinding attr = DBUtils.getAttributeBindings(session, getSourceObject(), resultSet.getMeta())[0];
            document = attr.getValueHandler().fetchValueObject(session, resultSet, attr, attr.getOrdinalPosition());
        } else {
            document = null;
        }

        Object[] rowValues = new Object[targetAttributes.size()];
        Object[] skippedValues = document == null && !expressionColumns.isEmpty() ? new Object[rsAttributes.length] : null;
        boolean rowAdded = false;
        try {
            for (int i = 0; i < columnMappings.length; i++) {
                ColumnMapping column = columnMappings[i];
                if (column == null || column.targetIndex < 0) {
                    DBDAttributeBinding attribute = rsAttributes[i];
                    if (skippedValues != null && expressionColumns.contains(attribute.getName())
                        && !attribute.isPseudoAttribute() && !attribute.isCustom()) {
                        // Read skipped values in source order alongside the mapped columns.
                        skippedValues[i] = attribute.getValueHandler().fetchValueObject(
                            session, resultSet, attribute, attribute.getOrdinalPosition());
                    }
                    continue;
                }
                Object attrValue;
                if (column.sourceValueHandler != null) {
                    if (column.sourceAttr instanceof DBDAttributeBindingCustom) {
                        attrValue = DBUtils.getAttributeValue(column.sourceAttr, sourceBindings, rowValues);
                    } else {
                        attrValue = column.sourceValueHandler.fetchValueObject(
                            session,
                            resultSet,
                            column.sourceAttr,
                            column.sourceAttr.getOrdinalPosition());
                    }
                } else {
                    // No value handler - get raw value
                    attrValue = resultSet.getAttributeValue(i);
                }

                if (containerMapping != null && containerMapping.getTarget() instanceof DBSDocumentContainer) {
                    rowValues[column.targetIndex] = attrValue;
                } else {
                    DatabaseMappingAttribute targetAttr = column.targetAttr;
                    rowValues[column.targetIndex] = column.targetValueHandler.getValueFromObject(
                        targetSession,
                        targetAttr.getTarget() == null ? targetAttr.getSource() : targetAttr.getTarget(),
                        attrValue,
                        false, false);
                }
            }

            // Transform value
            Object[] sourceRow = null;
            for (ColumnMapping column : columnMappings) {
                if (column == null || column.targetIndex < 0) {
                    continue;
                }
                if (column.valueTransformer != null) {
                    if (document == null && sourceRow == null) {
                        sourceRow = makeSourceRow(rsAttributes, columnMappings, rowValues, skippedValues);
                    }
                    Object attrValue = rowValues[column.targetIndex];
                    try {
                        Object value = column.valueTransformer.transformAttribute(
                            session,
                            rsAttributes,
                            document != null ? new Object[]{document} : sourceRow,
                            column.sourceAttr,
                            document != null ? document : attrValue,
                            column.valueTransformerProperties);
                        rowValues[column.targetIndex] = value;
                        if (sourceRow != null) {
                            // Next transformers see the transformed value
                            sourceRow[column.sourceAttr.getOrdinalPosition()] = value;
                        }
                    } catch (DBException e) {
                        throw new DBCException(
                            "Error transforming attribute '" + column.sourceAttr.getName() +
                                "' value with transformer '" + column.targetAttr.getTransformer().getName() + "'", e);
                    }
                }
            }
            if (bulkLoadManager != null) {
                bulkLoadManager.addRow(targetSession, rowValues);
            } else {
                executeBatch.add(rowValues);
            }
            rowAdded = true;
        } finally {
            if (skippedValues != null) {
                releaseSkippedSourceValues(skippedValues, rowAdded ? rowValues : new Object[0]);
            }
        }

        rowsExported++;
        // No need. monitor is incremented in data reader
        //session.getProgressMonitor().worked(1);

        insertBatch(false);
    }

    private void insertBatch(boolean force) throws DBCException {
        if (isPreview || targetSession.getProgressMonitor().isCanceled()) {
            return;
        }
        boolean ignoreDuplicateRowsErrors = settings.isIgnoreDuplicateRows();
        boolean needCommit = force || ignoreDuplicateRowsErrors || ((rowsExported % settings.getCommitAfterRows()) == 0);
        // Do commit action in these cases:
        // 1. This is the end of the insert operation (fetchEnd)
        // 2. ignoreDuplicateRowsErrors option is enabled - that means, what we do not have batches, only single rows, and we can loose inserted rows without commit in some databases like PG
        // 3. We approached the amount of rows selected for commenting

        if (bulkLoadManager != null) {
            if (needCommit) {
                bulkLoadManager.flushRows(targetSession);
            }
            return;
        } else {
            boolean disableUsingBatches = settings.isDisableUsingBatches();
            if ((needCommit || disableUsingBatches) && executeBatch != null) {
                if (DBFetchProgress.monitorFetchProgress(rowsExported)) {
                    targetSession.getProgressMonitor().subTask("Insert rows (" + rowsExported + ")");
                }

                Map<String, Object> options = new HashMap<>();
                options.put(DBSDataManipulator.OPTION_DISABLE_BATCHES, disableUsingBatches);
                options.put(DBSDataManipulator.OPTION_MULTI_INSERT_BATCH_SIZE, settings.getMultiRowInsertBatch());
                options.put(DBSDataManipulator.OPTION_SKIP_BIND_VALUES, settings.isSkipBindValues());

                boolean onDuplicateKeyCaseOn = settings.getOnDuplicateKeyInsertMethodId() != null &&
                    !settings.getOnDuplicateKeyInsertMethodId().equals(DBSDataManipulator.INSERT_NONE_METHOD);
                if (onDuplicateKeyCaseOn) {
                    String insertMethodId = settings.getOnDuplicateKeyInsertMethodId();
                    if (!CommonUtils.isEmpty(insertMethodId)) {
                        SQLDialectInsertReplaceMethod insertReplaceMethod =
                            DBWorkbench.getPlatform().getSQLDialectRegistry().getInsertReplaceMethod(insertMethodId);
                        if (insertReplaceMethod != null) {
                            try {
                                DBDInsertReplaceMethod insertMethod = insertReplaceMethod.createInsertMethod();
                                options.put(DBSDataManipulator.OPTION_INSERT_REPLACE_METHOD, insertMethod);
                            } catch (DBException e) {
                                log.debug("Can't get insert replace method", e);
                            }
                        }
                    }
                }

                boolean retryInsert;
                do {
                    retryInsert = false;
                    try {
                        DBExecUtils.tryExecuteRecover(targetSession, targetSession.getDataSource(), param ->
                            statistics.accumulate(executeBatch.execute(targetSession, options)));
                    } catch (Throwable e) {
                        if (ignoreDuplicateRowsErrors && (e.getCause() instanceof SQLException)) {
                            DBPErrorAssistant.ErrorType errorType = DBExecUtils.discoverErrorType(targetSession.getDataSource(), e.getCause());
                            if (errorType == DBPErrorAssistant.ErrorType.UNIQUE_KEY_VIOLATION) {
                                break;
                            }
                        }
                        log.error("Error inserting row", e);
                        if (ignoreErrors) {
                            break;
                        }
                        if (DBWorkbench.getPlatform().getApplication().isHeadlessMode()) {
                            if (e instanceof DBCException dbe) {
                                throw dbe;
                            }
                            throw new DBCException(e.getMessage(), e);
                        }
                        String message;
                        if (disableUsingBatches) {
                            message = DTMessages.database_transfer_consumer_task_error_occurred_during_data_load;
                        } else {
                            message = DTMessages.database_transfer_consumer_task_error_occurred_during_batch_insert;
                        }
                        DBPPlatformUI.UserResponse response = DBWorkbench.getPlatformUI().showErrorStopRetryIgnore(message, e, true);
                        retryInsert = switch (response) {
                            case STOP -> throw new DBCException("Can't insert row", e);
                            case RETRY -> true;
                            case IGNORE -> false;
                            case IGNORE_ALL -> {
                                ignoreErrors = true;
                                yield false;
                            }
                            default -> retryInsert;
                        };
                    }
                } while (retryInsert);
            }
        }
        if (settings.isUseTransactions() && needCommit && !targetSession.getProgressMonitor().isCanceled()) {
            DBCTransactionManager txnManager = DBUtils.getTransactionManager(targetSession.getExecutionContext());
            if (txnManager != null && txnManager.isSupportsTransactions() && !txnManager.isAutoCommit()) {
                targetSession.getProgressMonitor().subTask("Commit changes");
                txnManager.commit(targetSession);
            }
        }
    }

    @Override
    public void fetchEnd(@NotNull DBCSession session, @NotNull DBCResultSet resultSet) throws DBCException {
        boolean canceled = isTransferCanceled(session);
        try {
            if (!canceled && rowsExported > 0) {
                insertBatch(true);
            }
            if (!canceled && bulkLoadManager != null) {
                bulkLoadManager.finishBulkLoad(targetSession);
            } else if (executeBatch != null) {
                executeBatch.close();
                executeBatch = null;
            }
        } finally {
            DBSDataManipulator targetObject = getTargetObject();
            if (!canceled && !isPreview && targetObject instanceof DBSDataManipulatorExt) {
                ((DBSDataManipulatorExt) targetObject).afterDataChange(
                    targetSession,
                    DBSManipulationType.INSERT,
                    targetAttributes.toArray(new DBSAttributeBase[0]),
                    new AbstractExecutionSource(getSourceObject(), targetContext, this));
            }
        }
    }

    private boolean isTransferCanceled(@NotNull DBCSession session) {
        return session.getProgressMonitor().isCanceled() ||
            (targetSession != null && targetSession.getProgressMonitor().isCanceled());
    }

    @Override
    public void close() {
        closeExporter();
    }

    private void initExporter(DBRProgressMonitor monitor) throws DBException {
        DBSObject targetDB = checkTargetContainer(monitor);

        DBPDataSourceContainer dataSourceContainer = targetDB.getDataSource().getContainer();
        if (!dataSourceContainer.hasModifyPermission(DBPDataSourcePermission.PERMISSION_IMPORT_DATA)) {
            throw new DBCException("Data transfer to database [" + dataSourceContainer.getName() + "] restricted by connection configuration");
        }

        try {
            useIsolatedConnection = !isPreview && settings.isOpenNewConnections() && !dataSourceContainer.getDriver().isEmbedded();
            targetContext = useIsolatedConnection ?
                DBUtils.getObjectOwnerInstance(targetDB).openIsolatedContext(monitor, "Data transfer consumer", null) : DBUtils.getDefaultContext(targetDB, false);
        } catch (DBException e) {
            throw new DBCException("Error opening new connection", e);
        }
        targetSession = targetContext.openSession(monitor, DBCExecutionPurpose.UTIL, "Data load");
        targetSession.enableLogging(settings.isEnableQmLogging());

        if (!isPreview) {
            DBCTransactionManager txnManager = DBUtils.getTransactionManager(targetSession.getExecutionContext());
            if (txnManager != null && txnManager.isSupportsTransactions()) {
                oldAutoCommit = txnManager.isAutoCommit();
                if (settings.isUseTransactions()) {
                    if (oldAutoCommit) {
                        txnManager.setAutoCommit(monitor, false);
                    }
                } else {
                    if (!oldAutoCommit) {
                        txnManager.setAutoCommit(monitor, true);
                    }
                }
            }
        }
    }

    private DBSObject checkTargetContainer(DBRProgressMonitor monitor) throws DBException {
        DBSDataManipulator targetObject = getTargetObject();
        if (targetObject == null) {
            DBSObjectContainer container = settings.getContainer();
            if (container instanceof DBPDataSourceContainer && container.getDataSource() == null) {
                // Init connection
                DBUtils.initDataSource(monitor, (DBPDataSourceContainer) settings.getContainer(), null);
            }
            if (settings.getContainer() == null) {
                throw new DBCException("Can't initialize database consumer. No target object and no target container");
            }
        }

        return targetObject == null ? settings.getContainer() : targetObject;
    }

    private void closeExporter() {
        if (!isPreview && targetSession != null && oldAutoCommit != null) {
            try {
                DBCTransactionManager txnManager = DBUtils.getTransactionManager(targetSession.getExecutionContext());
                if (txnManager != null && txnManager.isSupportsTransactions()) {
                    // Every uncommited data here is considered as fail, and we need to rollback them
                    if (!txnManager.isAutoCommit()) {
                        txnManager.rollback(targetSession, null);
                    }
                    txnManager.setAutoCommit(targetSession.getProgressMonitor(), oldAutoCommit);
                }
            } catch (Exception e) {
                log.debug("Error reverting auto-commit mode", e);
            }
        }

        try {
            if (targetSession != null) {
                targetSession.close();
                targetSession = null;
            }
        } catch (Throwable e) {
            log.debug(e);
        }
        if (targetContext != null && useIsolatedConnection) {
            DBUtils.closeSafely(targetContext);
            targetContext = null;
        }

        if (bulkLoadManager != null) {
            bulkLoadManager.close();
            bulkLoadManager = null;
        }
    }

    @Override
    public void initTransfer(
        @NotNull DBSObject sourceObject,
        @Nullable DatabaseConsumerSettings settings,
        @NotNull TransferParameters parameters,
        @Nullable IDataTransferProcessor processor,
        @Nullable Map<String, Object> processorProperties,
        @Nullable DBPProject project
    ) {
        this.settings = settings;
        if (settings != null) {
            this.containerMapping = settings.getDataMapping((DBSDataContainer) sourceObject);
        }
    }

    @Override
    public void startTransfer(@NotNull DBRProgressMonitor monitor) throws DBException {
        // Create all necessary database objects
        monitor.beginTask("Create necessary database objects", 1);
        try {
            validateTargetObject(getTargetObject());
            if (containerMapping != null && containerMapping.getMappingType() == DatabaseMappingType.unspecified) {
                throw new DBCException("Target mapping is not specified for " + containerMapping.getTargetName());
            }
            DBSObject dbObject = checkTargetContainer(monitor);
            if (containerMapping != null) {
                containerMapping.validateColumnRules(monitor);
            }

            if (!isPreview && containerMapping != null) {
                DBSObjectContainer container = settings.getContainer();
                if (container == null) {
                    throw new DBException("No target datasource - can't create target objects");
                }
                if (containerMapping.hasNewTargetObject() && containerMapping.getTarget() == null) {
                    validateTargetObject(DatabaseTransferUtils.findChildByStoredName(
                        container, monitor, containerMapping.getTargetName(), containerMapping.isTargetNameRaw()));
                    // Mapping rules may change the name again during DDL generation. Validate that name too.
                    boolean preserveCase = containerMapping.getMappingType() == DatabaseMappingType.recreate
                        && containerMapping.isTargetNameRaw();
                    String finalName = DatabaseTransferUtils.getTransformedName(
                        container.getDataSource(), containerMapping.getTargetName(), preserveCase);
                    validateTargetObject(DatabaseTransferUtils.findChildByStoredName(container, monitor, finalName, false));
                }

                boolean hasNewObjects = createTargetDatabaseObjects(monitor, dbObject);

                if (hasNewObjects) {
                    DatabaseTransferUtils.refreshDatabaseModel(monitor, settings, containerMapping);
                }
            }
        } finally {
            monitor.done();
        }
    }

    private static void validateTargetObject(@Nullable DBSObject targetObject) throws DBCException {
        if (targetObject != null && !DatabaseTransferUtils.isValidTargetTable(targetObject)) {
            throw new DBCException("Invalid data transfer target: " + targetObject.getName());
        }
    }

    private boolean createTargetDatabaseObjects(DBRProgressMonitor monitor, DBSObject dbObject) throws DBException {
        try (DBCSession session = DBUtils.openMetaSession(monitor, dbObject, "Create target metadata")) {
            // We may need to change active catalog to create target object in the proper location
            DBSCatalog oldCatalog = null;
            DBSSchema oldSchema = null;
            DBSCatalog catalog = dbObject instanceof DBSSchema ? DBUtils.getParentOfType(DBSCatalog.class, dbObject) : null;
            if (catalog != null) {
                var contextDefaults = session.getExecutionContext().getContextDefaults();
                if (contextDefaults != null && contextDefaults.supportsCatalogChange() && contextDefaults.getDefaultCatalog() != catalog) {
                    oldCatalog = contextDefaults.getDefaultCatalog();
                    oldSchema = contextDefaults.getDefaultSchema();
                    try {
                        contextDefaults.setDefaultCatalog(monitor, catalog, (DBSSchema) dbObject);
                    } catch (DBCException e) {
                        log.debug(e);
                    }
                }
            }
            try {
                return switch (containerMapping.getMappingType()) {
                    case create, recreate, existing -> createTargetTable(session, containerMapping);
                    default -> false;
                };
            } finally {
                if (oldCatalog != null) {
                    // Revert to old catalog
                    try {
                        session.getExecutionContext().getContextDefaults().setDefaultCatalog(monitor, oldCatalog, oldSchema);
                    } catch (DBCException e) {
                        log.debug(e);
                    }
                }
            }
        }
    }

    private boolean createTargetTable(DBCSession session, DatabaseMappingContainer containerMapping) throws DBException {
        DBSObjectContainer schema = settings.getContainer();
        if (schema == null) {
            throw new DBException("No target container selected");
        }
        if (session.getDataSource().getInfo().isDynamicMetadata()) {
            if (containerMapping.hasNewTargetObject()) {
                DBSDataManipulator target = DatabaseTransferUtils.createTargetDynamicTable(
                    session.getProgressMonitor(),
                    session.getExecutionContext(),
                    schema,
                    containerMapping,
                    containerMapping.getTarget() != null
                );
                if (target != null) {
                    DatabaseTransferUtils.setMappingTarget(containerMapping, target);
                    useDirectTarget = true;
                    return false;
                }
            }
            return true;
        } else {
            DBEPersistAction[] actions = DatabaseTransferUtils.generateTargetTableDDL(
                session.getProgressMonitor(),
                session.getExecutionContext(),
                schema,
                containerMapping,
                containerMapping.getChangedPropertiesMap(),
                settings);
            executeDDLWithScript(session, actions, DTMessages.database_transfer_target_table_error_title);
            return actions.length > 0;
        }
    }

    private void executeDDLWithScript(
        @NotNull DBCSession session, @NotNull DBEPersistAction[] actions, @NotNull String messagePrefix) throws DBCException {
        try {
            DatabaseTransferUtils.executeDDL(session, actions);
        } catch (DBException e) {
            throw new DBCException(messagePrefix + "\n" + SQLUtils.generateScript(session.getDataSource(), actions, false), e);
        }
    }

    @Override
    public void finishTransfer(@NotNull DBRProgressMonitor monitor, @Nullable Throwable error, @Nullable DBTTask task, boolean last) {
        boolean headlessMode = DBWorkbench.getPlatform().getApplication().isHeadlessMode();
        if (last && error == null) {
            try {
                if (settings.hasPostTransferActions()
                    && settings.executePostTransferActions(monitor, checkTargetContainer(monitor))
                    && settings.getContainer() != null) {
                    DatabaseTransferUtils.refreshDatabaseModel(monitor, settings, containerMapping);
                }
            } catch (Exception e) {
                log.error("Error executing post-transfer actions", e);
                if (!headlessMode) {
                    DBWorkbench.getPlatformUI().showError(
                        DTMessages.database_transfer_post_actions_error_title,
                        DTMessages.database_transfer_post_actions_error_message,
                        e);
                }
            }
            // Refresh navigator
            monitor.subTask("Refresh final database model");
            try {
                DBSObjectContainer container = settings.getContainer();
                DBNModel navigatorModel = DBNUtils.getNavigatorModel(container);
                if (navigatorModel != null) {
                    var node = DBNUtils.getNodeByObject(containerMapping.getTarget());
                    if (node == null) {
                        node = DBNUtils.getNodeByObject(container);
                    }
                    if (node != null) {
                        node.refreshNode(monitor, this);
                    }
                } else if (container instanceof DBPRefreshableObject refreshableObject) {
                    refreshableObject.refreshObject(monitor);
                }
            } catch (Exception e) {
                log.debug("Error refreshing database model after data consumer", e);
            }
        }

        if (!headlessMode && !last && settings.isOpenTableOnFinish() && error == null) {
            try {
                // Mappings can be outdated so is the target object.
                // This may happen when several database consumers point to the same container node
                if (!useDirectTarget) {
                    DatabaseTransferUtils.refreshDatabaseMappings(monitor, settings, containerMapping, true);
                }
            } catch (Exception e) {
                log.error("Error refreshing database model", e);
            }
            DBSDataManipulator targetObject = getTargetObject();
            if (targetObject != null) {
                // Refresh node first (this will refresh table data as well)
                try {
                    DBNModel navigatorModel = DBNUtils.getNavigatorModel(targetObject);
                    if (navigatorModel != null) {
                        DBNDatabaseNode objectNode = DBNUtils.getNodeByObject(targetObject);
                        if (objectNode != null) {
                            objectNode.refreshNode(monitor, DBNEvent.FORCE_REFRESH);
                        }
                    } else if (targetObject instanceof DBPRefreshableObject ro) {
                        ro.refreshObject(monitor);
                    }
                } catch (Exception e) {
                    log.error("Error refreshing object '" + targetObject.getName() + "'", e);
                }

                try {
                    DBWorkbench.getPlatformUI().openEntityEditor(targetObject);
                } catch (Exception e) {
                    log.error("Error opening entity editor for '" + targetObject.getName() + "'", e);
                }
            }
        }

        if (last) {
            final DataTransferRegistry registry = DataTransferRegistry.getInstance();
            for (Map.Entry<String, Map<String, Object>> entry : settings.getEventProcessors().entrySet()) {
                final DataTransferEventProcessorDescriptor descriptor = registry.getEventProcessorById(entry.getKey());
                if (descriptor == null) {
                    log.debug("Can't find event processor '" + entry.getKey() + "'");
                    continue;
                }
                try {
                    final IDataTransferEventProcessor<DatabaseTransferConsumer> processor = descriptor.create();

                    if (error == null) {
                        processor.processEvent(monitor, IDataTransferEventProcessor.Event.FINISH, this, task, entry.getValue());
                    } else {
                        processor.processError(monitor, error, this, task, entry.getValue());
                    }
                } catch (DBException e) {
                    DBWorkbench.getPlatformUI()
                        .showError(
                            DTMessages.data_transfer_event_processor_error_title,
                            NLS.bind(DTMessages.data_transfer_event_processor_error_message, descriptor.getLabel()),
                            e
                        );
                }
            }
        }
    }

    @Nullable
    public DBSDataContainer getSourceObject() {
        return containerMapping == null ? null : containerMapping.getSource();
    }

    @Nullable
    public DBSDataManipulator getTargetObject() {
        return containerMapping == null ? localTargetObject : containerMapping.getTarget();
    }

    public void setTargetObject(@Nullable DBSDataManipulator targetObject) {
        this.localTargetObject = targetObject;
    }

    public DBSObjectContainer getContainer() {
        return container;
    }

    @Override
    public String getObjectName() {
        if (targetObjectContainer != null) {
            return targetObjectContainer.getName();
        }

        DBSDataManipulator targetObject = getTargetObject();

        String targetName = null;
        if (targetObject != null) {
            targetName = DBUtils.getObjectFullName(targetObject, DBPEvaluationContext.UI);
        }

        if (targetName != null) {
            return targetName + " [Existing]";
        }

        if (containerMapping == null) {
            return "?";
        }

        targetName = containerMapping.getTargetFullName();

        // + " [No changes]";
        return switch (containerMapping.getMappingType()) {
            case create -> targetName + " [Create]";
            case recreate -> targetName + " [Recreate]";
            case existing -> {
                for (DatabaseMappingAttribute attr : containerMapping.getAttributeMappings(new VoidProgressMonitor())) {
                    if (attr.getMappingType() == DatabaseMappingType.create) {
                        yield targetName + " [Alter]";
                    }
                }
                yield targetName;
            }
            case skip -> "[Skip]";
            default -> targetName + " [Existing]";
        };
    }

    @Override
    public DBPImage getObjectIcon() {
        if (targetObjectContainer != null) {
            return DBIcon.TREE_FOLDER_TABLE;
        }
        DBSDataManipulator targetObject = getTargetObject();
        if (targetObject instanceof DBPImageProvider) {
            return DBValueFormatting.getObjectImage(targetObject);
        }
        return DBIcon.TREE_TABLE;
    }

    @Override
    public String getObjectContainerName() {
        if (targetObjectContainer != null) {
            return DBUtils.getObjectFullName(targetObjectContainer, DBPEvaluationContext.UI);
        }
        DBPDataSourceContainer container = getDataSourceContainer();
        return container != null ? container.getName() : "?";
    }

    @Override
    public DBPImage getObjectContainerIcon() {
        if (targetObjectContainer != null) {
            return DBIcon.TREE_FOLDER_TABLE;
        }
        DBPDataSourceContainer container = getDataSourceContainer();
        return container != null ? container.getDriver().getIcon() : null;
    }

    @Override
    public boolean isConfigurationComplete() {
        if (localTargetObject != null) {
            return true;
        }
        return containerMapping != null &&
            (containerMapping.getTarget() != null || !CommonUtils.isEmpty(containerMapping.getTargetName()));
    }

    @Override
    public DBPDataSourceContainer getDataSourceContainer() {
        if (targetObjectContainer != null) {
            return targetObjectContainer.getDataSource().getContainer();
        }
        DBSDataManipulator targetObject = getTargetObject();
        if (targetObject != null) {
            return targetObject.getDataSource().getContainer();
        }
        DBSObjectContainer container = settings.getContainer();
        if (container != null) {
            return container.getDataSource().getContainer();
        }
        return null;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof DatabaseTransferConsumer &&
            CommonUtils.equalObjects(getTargetObject(), ((DatabaseTransferConsumer) obj).getTargetObject());
    }

    @Override
    public boolean supportsChangingReferentialIntegrity(@NotNull DBRProgressMonitor monitor) throws DBException {
        return checkTargetContainer(monitor) instanceof DBPReferentialIntegrityController;
    }

    @Override
    public void enableReferentialIntegrity(@NotNull DBRProgressMonitor monitor, boolean enable) throws DBException {
        DBSObject dbsObject = checkTargetContainer(monitor);
        if (!(dbsObject instanceof DBPReferentialIntegrityController controller)) {
            throw new DBException("Changing referential integrity is unsupported!");
        }
        controller.enableReferentialIntegrity(monitor, enable);
    }

    @Nullable
    @Override
    public String getChangeReferentialIntegrityStatement(@NotNull DBRProgressMonitor monitor, boolean enable) throws DBException {
        DBSObject dbsObject = checkTargetContainer(monitor);
        if (dbsObject instanceof DBPReferentialIntegrityController) {
            return ((DBPReferentialIntegrityController) dbsObject).getChangeReferentialIntegrityStatement(monitor, enable);
        }
        return null;
    }

    public DatabaseConsumerSettings getSettings() {
        return settings;
    }

    @Override
    @NotNull
    public DBCStatistics getStatistics() {
        return statistics;
    }

    private class PreviewBatch implements DBSDataManipulator.ExecuteBatch {
        @NotNull
        @Override
        public DBSDataManipulator.ExecuteBatch add(@NotNull Object[] attributeValues) {
            previewRows.add(attributeValues);
            return this;
        }

        @NotNull
        @Override
        public DBCStatistics execute(@NotNull DBCSession session, @NotNull Map<String, Object> options) throws DBCException {
            return new DBCStatistics();
        }

        @Override
        public void generatePersistActions(@NotNull DBCSession session, @NotNull List<DBEPersistAction> actions, @NotNull Map<String, Object> options) throws DBCException {

        }

        @Override
        public void close() {

        }
    }

    /*
     * This class is only suitable for data transfer preview.
     */
    private static class PreviewColumnInfo extends AbstractAttribute implements DBSEntityAttribute {
        private final DBSEntity entity;
        private final DBDAttributeBinding binding;

        public PreviewColumnInfo(DBSEntity entity, DBDAttributeBinding binding, int index) {
            super(binding.getName(), binding.getTypeName(), -1, index, binding.getMaxLength(), null, null, false, false);
            this.entity = entity;
            this.binding = binding;
        }

        @Nullable
        @Override
        public String getDefaultValue() {
            return null;
        }

        @NotNull
        @Override
        public DBSEntity getParentObject() {
            return entity;
        }

        @NotNull
        @Override
        public DBPDataSource getDataSource() {
            return this.binding.getDataSource();
        }

        @NotNull
        @Override
        public DBPDataKind getDataKind() {
            return this.binding.getDataKind();
        }
    }

    public void setSettings(@Nullable DatabaseConsumerSettings settings) {
        this.settings = settings;
    }

    public void setContainerMapping(@Nullable DatabaseMappingContainer containerMapping) {
        this.containerMapping = containerMapping;
    }

    @Override
    public String toString() {
        return containerMapping.getTargetFullName();
    }
}
