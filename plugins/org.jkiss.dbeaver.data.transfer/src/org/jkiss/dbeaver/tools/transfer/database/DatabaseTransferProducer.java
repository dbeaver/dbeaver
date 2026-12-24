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

import org.eclipse.core.runtime.IAdaptable;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.DBDDataFilter;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.impl.AbstractExecutionSource;
import org.jkiss.dbeaver.model.impl.DataSourceContextProvider;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.meta.DBSerializable;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableContext;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLQueryContainer;
import org.jkiss.dbeaver.model.sql.SQLScriptContext;
import org.jkiss.dbeaver.model.sql.SQLScriptElement;
import org.jkiss.dbeaver.model.sql.data.SQLQueryDataContainer;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.task.DBTTask;
import org.jkiss.dbeaver.model.task.DBTaskUtils;
import org.jkiss.dbeaver.runtime.DBInterruptedException;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.tools.transfer.IDataTransferConsumer;
import org.jkiss.dbeaver.tools.transfer.IDataTransferNodePrimary;
import org.jkiss.dbeaver.tools.transfer.IDataTransferProcessor;
import org.jkiss.dbeaver.tools.transfer.IDataTransferProducer;
import org.jkiss.dbeaver.tools.transfer.internal.DTMessages;
import org.jkiss.dbeaver.tools.transfer.serialize.DTObjectSerializer;
import org.jkiss.dbeaver.tools.transfer.serialize.SerializerContext;
import org.jkiss.dbeaver.tools.transfer.stream.StreamTransferConsumer;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;

import java.io.IOException;
import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Data container transfer producer
 */
@DBSerializable("databaseTransferProducer")
public class DatabaseTransferProducer implements IDataTransferProducer<DatabaseProducerSettings>, IDataTransferNodePrimary {

    private static final Log log = Log.getLog(DatabaseTransferProducer.class);

    private final DBCStatistics producerStatistics = new DBCStatistics();

    private DBPDataSourceContainer dataSourceContainer;
    private DBSDataContainer dataContainer;
    private String objectId;
    @Nullable
    private DBDDataFilter dataFilter;
    @Nullable
    private String defaultCatalog;
    @Nullable
    private String defaultSchema;

    public DatabaseTransferProducer() {
    }

    public DatabaseTransferProducer(@NotNull DBSDataContainer dataContainer)
    {
        this.dataContainer = dataContainer;
    }

    public DatabaseTransferProducer(@NotNull DBSDataContainer dataContainer, @Nullable DBDDataFilter dataFilter)
    {
        this.dataContainer = dataContainer;
        this.dataFilter = dataFilter;
    }

    public void setDataContainer(@NotNull DBSDataContainer dataContainer) {
        this.dataContainer = dataContainer;
    }

    @Override
    public DBSDataContainer getDatabaseObject()
    {
        return dataContainer;
    }

    @Nullable
    @Override
    public DBPProject getProject() {
        return dataContainer == null ? null : DBUtils.getObjectOwnerProject(dataContainer);
    }

    @Override
    public String getObjectName() {
        final SQLQueryContainer queryContainer = GeneralUtils.adapt(dataContainer, SQLQueryContainer.class);
        if (queryContainer != null) {
            return CommonUtils.getSingleLineString(queryContainer.getQuery().toString());
        }
        return dataContainer == null ? objectId : DBUtils.getObjectFullName(dataContainer, DBPEvaluationContext.DML);
    }

    @Override
    public String getObjectFullName(@NotNull DBRProgressMonitor monitor) throws IOException {
        DBPDataSourceContainer container = getDataSourceContainer();
        return getObjectName() + (container == null ? "" : "@" + container.getName());
    }

    @Override
    public DBPImage getObjectIcon() {
        if (dataContainer instanceof DBPImageProvider) {
            return DBValueFormatting.getObjectImage(dataContainer);
        }
        return DBIcon.TREE_TABLE;
    }

    @Override
    public String getObjectContainerName() {
        DBPDataSourceContainer container = getDataSourceContainer();
        return container != null ? container.getName() : CommonUtils.notNull(objectId, "?");
    }

    @Override
    public DBPImage getObjectContainerIcon() {
        DBPDataSourceContainer container = getDataSourceContainer();
        return container != null ? container.getDriver().getIcon() : null;
    }

    @Override
    public boolean isConfigurationComplete() {
        return dataContainer != null;
    }

    @Override
    public DBPDataSourceContainer getDataSourceContainer() {
        if (dataContainer != null) {
            DBPDataSource dataSource = dataContainer.getDataSource();
            return dataSource == null ? null : dataSource.getContainer();
        }
        return dataSourceContainer;
    }

    @Nullable
    public String getDefaultCatalog() {
        return defaultCatalog;
    }

    public void setDefaultCatalog(@Nullable String defaultCatalog) {
        this.defaultCatalog = defaultCatalog;
    }

    @Nullable
    public String getDefaultSchema() {
        return defaultSchema;
    }

    public void setDefaultSchema(@Nullable String defaultSchema) {
        this.defaultSchema = defaultSchema;
    }

    @Override
    public void transferData(
        @NotNull DBRProgressMonitor monitor1,
        @NotNull IDataTransferConsumer consumer,
        @Nullable IDataTransferProcessor processor,
        @NotNull DatabaseProducerSettings settings,
        @Nullable DBTTask task,
        long maxRows
    ) throws DBException {
        String contextTask = DTMessages.data_transfer_wizard_job_task_export;

        DBSDataContainer databaseObject = getDatabaseObject();
        if (databaseObject == null) {
            throw new DBException("No input database object found");
        }
        DBPDataSource dataSource = requireDataSource(monitor1, databaseObject);

        DBExecUtils.tryExecuteRecover(monitor1, dataSource, monitor -> {
            checkCanceled(monitor);

            long readFlags = DBSDataContainer.FLAG_NONE;

            var useFetchedRows = settings.getFetchedRowsPolicy();
            if (useFetchedRows != null) {
                readFlags |= DBSDataContainer.FLAG_USE_FETCHED_ROWS;
                if (useFetchedRows.selectedRowsOnly()) {
                    readFlags |= DBSDataContainer.FLAG_USE_SELECTED_ROWS;
                }
                if (useFetchedRows.selectedColumnsOnly()) {
                    readFlags |= DBSDataContainer.FLAG_USE_SELECTED_COLUMNS;
                }
            }

            boolean selectiveExportFromUI = useFetchedRows != null;
            boolean newConnection = !selectiveExportFromUI && settings.isOpenNewConnections()
                && !dataSource.getContainer().getDriver().isEmbedded();
            boolean forceDataReadTransactions = !selectiveExportFromUI &&
                Boolean.TRUE.equals(dataSource.getDataSourceFeature(DBPDataSource.FEATURE_LOB_REQUIRE_TRANSACTIONS));
            final boolean extractInSegments = useFetchedRows == null &&
                settings.getExtractType() == DatabaseProducerSettings.ExtractType.SEGMENTS;
            final boolean prepareColumnMetadata = !selectiveExportFromUI && settings.getFetchSize() > 0
                && consumer instanceof StreamTransferConsumer
                && Boolean.TRUE.equals(dataSource.getDataSourceFeature(
                    DBPDataSource.FEATURE_JDBC_TABLE_READ_REQUIRES_PREPARED_COLUMN_METADATA));
            final boolean attemptSQLPagination = extractInSegments && Boolean.TRUE.equals(dataSource.getDataSourceFeature(
                DBPDataSource.FEATURE_JDBC_ATTEMPT_LIMIT_TRANSFORMER_FOR_PAGINATED_TABLE_READ));

            DBCExecutionContext context;
            if (dataContainer instanceof DBPContextProvider contextProvider) {
                context = contextProvider.getExecutionContext();
                if (context == null) {
                    // The SQL editor may still be opening its own connection after a reconnect.
                    SQLQueryContainer query = GeneralUtils.adapt(dataContainer, SQLQueryContainer.class);
                    if (query != null) {
                        context = query.awaitExecutionContext(monitor);
                        checkCanceled(monitor);
                    }
                }
            } else {
                context = DBUtils.getDefaultContext(dataContainer, false);
            }
            if (context == null) {
                throw new DBCException("Can't retrieve execution context from data container " + dataContainer);
            }
            try (DBCExecutionContext isolated = newConnection
                ? DBUtils.getObjectOwnerInstance(databaseObject).openIsolatedContext(monitor, "Data transfer producer", context)
                : null) {
                if (isolated != null) {
                    context = isolated;
                    DBExecUtils.setExecutionContextDefaults(monitor, dataSource, context, defaultCatalog, null, defaultSchema);
                }
                if (task != null) {
                    DBTaskUtils.initFromContext(monitor, task, context);
                }

                boolean countRows = settings.isQueryRowCount() && dataContainer.isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT);
                boolean manageTransaction = newConnection || forceDataReadTransactions || (countRows && !selectiveExportFromUI);
                try (
                    DBCSession session = context.openSession(monitor, DBCExecutionPurpose.UTIL, contextTask);
                    ExportTransaction transaction = manageTransaction
                        ? ExportTransaction.open(session, isolated != null, forceDataReadTransactions) : null
                ) {
                    TransferExecutionSource transferSource = new TransferExecutionSource(dataContainer, context, consumer);
                    long totalRows = 0;
                    if (countRows) {
                        checkCanceled(monitor);
                        monitor.beginTask(DTMessages.data_transfer_wizard_job_task_retrieve, 1);
                        try {
                            totalRows = dataContainer.countData(transferSource, session, dataFilter, readFlags);
                            checkCanceled(monitor);
                        } catch (DBInterruptedException e) {
                            throw e;
                        } catch (DBException | RuntimeException e) {
                            checkCanceled(monitor);
                            if (transaction != null && !transaction.rollback()) {
                                // We cannot recover a failed count by rolling back the user's transaction.
                                throw e;
                            }
                            log.warn("Can't retrieve row count from '" + dataContainer.getName() + "'", e);
                        } finally {
                            monitor.done();
                        }
                    }

                    monitor.beginTask(DTMessages.data_transfer_wizard_job_task_export_table_data, (int) totalRows);

                    try {
                        monitor.subTask("Read data");
                        if (prepareColumnMetadata) {
                            transferSource.setContextAttribute(DBSDataContainer.CONTEXT_READ_PREPARED_COLUMN_METADATA, Boolean.TRUE);
                        }
                        if (attemptSQLPagination) {
                            transferSource.setContextAttribute(DBSDataContainer.CONTEXT_READ_ATTEMPT_LIMIT_TRANSFORMER, Boolean.TRUE);
                        }

                        // Perform export
                        if (!extractInSegments) {
                            checkCanceled(monitor);
                            // Just do it in single query
                            producerStatistics.accumulate(dataContainer.readData(
                                transferSource,
                                session,
                                consumer,
                                dataFilter,
                                -1,
                                maxRows,
                                readFlags,
                                settings.getFetchSize()
                            ));
                            checkCanceled(monitor);
                        } else {
                            // Read all data by segments
                            long offset = 0;
                            int segmentSize = settings.getSegmentSize();
                            for (; ; ) {
                                checkCanceled(monitor);
                                DBCStatistics statistics = dataContainer.readData(
                                    transferSource, session, consumer, dataFilter, offset, segmentSize, readFlags,
                                    settings.getFetchSize());
                                checkCanceled(monitor);
                                if (statistics.getRowsFetched() < segmentSize) {
                                    // Done
                                    break;
                                }
                                producerStatistics.accumulate(statistics);
                                offset += statistics.getRowsFetched();
                            }
                        }
                    } finally {
                        if (prepareColumnMetadata) {
                            transferSource.removeContextAttribute(DBSDataContainer.CONTEXT_READ_PREPARED_COLUMN_METADATA);
                        }
                        monitor.done();
                    }
                }
            }
        });
    }

    // Only keep a manager for full rollback if the export owns the transaction.
    // A shared transaction without a savepoint cannot recover a failed row count.
    private record ExportTransaction(
        @NotNull DBCSession session,
        @Nullable DBCTransactionManager owner,
        boolean restoreAutoCommit,
        @Nullable DBCTransactionStateProvider.Savepoint savepoint
    ) implements AutoCloseable {
        @Nullable
        static ExportTransaction open(
            @NotNull DBCSession session,
            boolean isolated,
            boolean requiresTransaction
        ) throws DBCException {
            DBCTransactionManager manager = DBUtils.getTransactionManager(session.getExecutionContext());
            if (manager == null || !manager.isSupportsTransactions()) {
                return null;
            }
            boolean autoCommit = manager.isAutoCommit();
            if (!isolated) {
                if (autoCommit && !requiresTransaction) {
                    return null;
                }
                if (manager instanceof DBCTransactionStateProvider provider) {
                    // An explicit BEGIN can leave the JDBC auto-commit flag set.
                    var state = provider.getTransactionState();
                    if (state == DBCTransactionStateProvider.State.FAILED) {
                        throw new DBCException("Cannot export from an aborted transaction");
                    }
                    if (state == DBCTransactionStateProvider.State.UNKNOWN) {
                        return new ExportTransaction(session, null, false, null);
                    }
                    if (state == DBCTransactionStateProvider.State.OPEN || !autoCommit) {
                        return new ExportTransaction(session, null, false, provider.createSavepoint());
                    }
                } else if (!autoCommit) {
                    return new ExportTransaction(session, null, false, createSavepoint(session, manager));
                }
            }
            // A private connection or a transaction started here for reading LOBs belongs to the export.
            if (autoCommit) {
                manager.setAutoCommit(session.getProgressMonitor(), false);
            }
            return new ExportTransaction(session, manager, autoCommit, null);
        }

        @Nullable
        private static DBCTransactionStateProvider.Savepoint createSavepoint(
            @NotNull DBCSession session,
            @NotNull DBCTransactionManager manager
        ) throws DBCException {
            if (!manager.supportsSavepoints()) {
                return null;
            }
            DBRProgressMonitor monitor = session.getProgressMonitor();
            DBCSavepoint point = manager.setSavepoint(monitor, "Data transfer start");
            if (point == null) {
                return null;
            }
            return new DBCTransactionStateProvider.Savepoint() {
                @Override
                public void rollback() throws DBCException {
                    manager.rollback(session, point);
                }

                @Override
                public void close() throws DBCException {
                    try {
                        manager.releaseSavepoint(monitor, point);
                    } catch (DBCException e) {
                        // Some drivers support rollback to a savepoint but cannot explicitly release it.
                        if (!(e instanceof DBCFeatureNotSupportedException)
                            && CommonUtils.getCauseOfType(e, SQLFeatureNotSupportedException.class) == null) {
                            throw e;
                        }
                        log.debug("Savepoint release is not supported", e);
                    }
                }
            };
        }

        boolean rollback() throws DBCException {
            if (savepoint != null) {
                savepoint.rollback();
            } else if (owner != null) {
                owner.rollback(session, null);
            } else {
                return false;
            }
            return true;
        }

        @Override
        public void close() throws DBCException {
            try (savepoint) {
                rollback();
            }
            // Switching back to auto-commit after a failed rollback could commit pending changes.
            if (restoreAutoCommit && owner != null) {
                owner.setAutoCommit(session.getProgressMonitor(), true);
            }
        }
    }

    @NotNull
    private static DBPDataSource requireDataSource(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBSDataContainer databaseObject
    ) throws DBException {
        DBPDataSource dataSource = databaseObject.getDataSource();
        if (dataSource != null) {
            return dataSource;
        }
        // The SQL editor may have disconnected while the export wizard was open.
        SQLQueryContainer query = GeneralUtils.adapt(databaseObject, SQLQueryContainer.class);
        DBPDataSourceContainer container = query == null ? null : query.getDataSourceContainer();
        if (container != null) {
            checkCanceled(monitor);
            DBUtils.ConnectionAttempt connection = DBUtils.connectDataSourceIfNeeded(monitor, container);
            if (connection.canceled()) {
                throw new DBInterruptedException("Data transfer was canceled");
            }
            if (connection.error() != null) {
                throw connection.error();
            }
            dataSource = databaseObject.getDataSource();
        }
        if (dataSource == null) {
            throw new DBException(ModelMessages.error_not_connected_to_database);
        }
        return dataSource;
    }

    private static void checkCanceled(@NotNull DBRProgressMonitor monitor) throws DBInterruptedException {
        if (monitor.isCanceled()) {
            throw new DBInterruptedException("Data transfer was canceled");
        }
    }

    public static final class TransferExecutionSource extends AbstractExecutionSource implements DBPContextWithAttributes {

        @Nullable
        private Map<String, Object> contextAttributes;

        public TransferExecutionSource(
            @NotNull DBSDataContainer dataContainer,
            @NotNull DBCExecutionContext executionContext,
            @NotNull Object controller
        ) {
            super(dataContainer, executionContext, controller);
        }

        @NotNull
        @Override
        public Map<String, ?> getContextAttributes() {
            return contextAttributes == null ? Collections.emptyMap() :
                Collections.unmodifiableMap(new LinkedHashMap<>(contextAttributes));
        }

        @Nullable
        @SuppressWarnings("unchecked")
        @Override
        public <T> T getContextAttribute(@NotNull String attributeName) {
            return contextAttributes == null ? null : (T) contextAttributes.get(attributeName);
        }

        @Override
        public <T> void setContextAttribute(@NotNull String attributeName, @Nullable T attributeValue) {
            if (contextAttributes == null) {
                contextAttributes = new LinkedHashMap<>();
            }
            contextAttributes.put(attributeName, attributeValue);
        }

        @Override
        public void removeContextAttribute(@NotNull String attributeName) {
            if (contextAttributes != null) {
                contextAttributes.remove(attributeName);
                if (contextAttributes.isEmpty()) {
                    contextAttributes = null;
                }
            }
        }
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof DatabaseTransferProducer &&
            CommonUtils.equalObjects(dataContainer, ((DatabaseTransferProducer) obj).dataContainer) &&
            CommonUtils.equalObjects(dataFilter, ((DatabaseTransferProducer) obj).dataFilter);
    }

    @Override
    @NotNull
    public DBCStatistics getStatistics() {
        return producerStatistics;
    }

    public static class ObjectSerializer implements DTObjectSerializer<DBTTask, DatabaseTransferProducer> {

        @Override
        public void serializeObject(@NotNull DBRRunnableContext runnableContext, @NotNull DBTTask context, @NotNull DatabaseTransferProducer object, @NotNull Map<String, Object> state) {
            DBSDataContainer dataContainer = object.dataContainer;
            if (dataContainer instanceof IAdaptable) {
                DBSDataContainer nestedDataContainer = ((IAdaptable) dataContainer).getAdapter(DBSDataContainer.class);
                if (nestedDataContainer != null) {
                    dataContainer = nestedDataContainer;
                }
            }
            if (dataContainer instanceof DBSEntity) {
                state.put("type", "entity");
                if (dataContainer.getDataSource() != null) {
                    state.put("project", dataContainer.getDataSource().getContainer().getProject().getName());
                }
                state.put("entityId", DBUtils.getObjectFullId(dataContainer));
            } else if (dataContainer instanceof SQLQueryContainer) {
                state.put("type", "query");
                SQLQueryContainer queryContainer = (SQLQueryContainer) dataContainer;
                DBPDataSourceContainer dataSource = queryContainer.getDataSourceContainer();
                if (dataSource != null) {
                    state.put("project", dataSource.getProject().getName());
                    state.put("dataSource", dataSource.getId());
                    if (object.defaultCatalog != null) {
                        state.put("defaultCatalog", object.defaultCatalog);
                    }
                    if (object.defaultSchema != null) {
                        state.put("defaultSchema", object.defaultSchema);
                    }
                }
                SQLScriptElement query = queryContainer.getQuery();
                state.put("query", query.getOriginalText());
            } else {
                state.put("type", "unknown");
                log.error("Unsupported producer data container: " + dataContainer);
            }
            if (object.dataFilter != null) {
                Map<String, Object> dataFilterState = new LinkedHashMap<>();
                object.dataFilter.serialize(dataFilterState);
                state.put("dataFilter", dataFilterState);
            }
        }

        @Override
        public DatabaseTransferProducer deserializeObject(
            @NotNull DBRRunnableContext runnableContext,
            @NotNull SerializerContext serializeContext,
            @NotNull DBTTask objectContext,
            @NotNull Map<String, Object> state
        ) throws DBException {
            DatabaseTransferProducer producer = new DatabaseTransferProducer();
            try {
                runnableContext.run(true, true, monitor -> {
                    try {
                        String selType = CommonUtils.toString(state.get("type"));
                        String projectName = CommonUtils.toString(state.get("project"));
                        DBPProject project = CommonUtils.isEmpty(projectName) ? null : DBWorkbench.getPlatform().getWorkspace().getProject(projectName);
                        if (project == null) {
                            project = objectContext.getProject();
                        }
                        switch (selType) {
                            case "entity": {
                                String id = CommonUtils.toString(state.get("entityId"));
                                String[] pathItems = id.split("/");
                                if (pathItems.length > 2) {
                                    producer.objectId = String.join("/", List.of(pathItems).subList(2, pathItems.length));
                                } else {
                                    producer.objectId = id;
                                }
                                producer.dataSourceContainer = DBUtils.findDataSourceByObjectId(project, id);
                                if (producer.dataSourceContainer != null && !serializeContext.isDataSourceFailed(producer.dataSourceContainer)) {
                                    try {
                                        producer.dataContainer = (DBSDataContainer) DBUtils.findObjectById(monitor, project, id, true);
                                    } catch (DBException e) {
                                        serializeContext.addError(e);
                                        serializeContext.addDataSourceFail(producer.dataSourceContainer);
                                    }
                                }
                                break;
                            }
                            case "query": {
                                String dsId = CommonUtils.toString(state.get("dataSource"));
                                String queryText = CommonUtils.toString(state.get("query"));
                                DBPDataSourceContainer ds = project.getDataSourceRegistry().getDataSource(dsId);
                                if (ds == null) {
                                    throw new DBCException("Can't find datasource "+ dsId);
                                }
                                if (!ds.isConnected()) {
                                    ds.connect(monitor, true, true);
                                }
                                DBPDataSource dataSource = ds.getDataSource();
                                SQLQuery query = new SQLQuery(dataSource, queryText);
                                DataSourceContextProvider taskContextProvider = new DataSourceContextProvider(dataSource);
                                SQLScriptContext scriptContext = new SQLScriptContext(null,
                                    taskContextProvider, null, new PrintWriter(System.err, true), null);
                                scriptContext.setVariables(DBTaskUtils.getVariables(objectContext));
                                producer.defaultCatalog = CommonUtils.toString(state.get("defaultCatalog"), null);
                                producer.defaultSchema = CommonUtils.toString(state.get("defaultSchema"), null);
                                producer.dataContainer = new SQLQueryDataContainer(
                                    taskContextProvider,
                                    query,
                                    scriptContext,
                                    log);
                                break;
                            }
                            default:
                                serializeContext.addError(new DBException("Unsupported selector type: " + selType));
                                break;
                        }
                    } catch (Exception e) {
                        throw new InvocationTargetException(e);
                    }
                });
            } catch (InvocationTargetException e) {
                throw new DBCException("Error instantiating data producer", e.getTargetException());
            } catch (InterruptedException e) {
                throw new DBCException("Deserialization canceled", e);
            }

            return producer;
        }
    }
}
