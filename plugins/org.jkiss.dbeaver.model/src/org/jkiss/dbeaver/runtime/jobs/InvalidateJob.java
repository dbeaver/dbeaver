/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2027 DBeaver Corp and others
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
package org.jkiss.dbeaver.runtime.jobs;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.osgi.util.NLS;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPExclusiveResource;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.net.DBWNetworkHandler;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSInstance;
import org.jkiss.dbeaver.runtime.DBWorkbench;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Invalidate datasource job.
 * Invalidates all datasource contexts (not just the one passed in constructor).
 */
public class InvalidateJob extends DataSourceJob {
    private static final Log log = Log.getLog(InvalidateJob.class);

    private static final String TASK_INVALIDATE = "dsInvalidate";
    private static final Map<DBPDataSourceContainer, Long> LOCK_ORDER = new WeakHashMap<>();
    private static long nextLockOrder;

    public static class ContextInvalidateResult {

        private final DBPDataSource dataSource;
        private final Exception exception;

        public ContextInvalidateResult(@NotNull DBPDataSource dataSource) {
            this.dataSource = dataSource;
            this.exception = null;
        }

        public ContextInvalidateResult(@NotNull DBPDataSource dataSource, @NotNull Exception exception) {
            this.dataSource = dataSource;
            this.exception = exception;
        }

        @NotNull
        public static ContextInvalidateResult newSuccess(@NotNull DBPDataSource dataSource) {
            return new ContextInvalidateResult(dataSource);
        }

        @NotNull
        public static ContextInvalidateResult newError(@NotNull DBPDataSource dataSource, @NotNull Exception exception) {
            return new ContextInvalidateResult(dataSource, exception);
        }

        @NotNull
        public DBPDataSource getDataSource() {
            return dataSource;
        }

        @Nullable
        public Exception getException() {
            return exception;
        }

        public boolean isSuccess() {
            return exception == null;
        }

        public boolean isError() {
            return exception != null;
        }

        @Override
        public String toString() {
            return exception == null ? "Success" : exception.getMessage();
        }
    }

    public interface InvalidationFeedbackHandler {
        boolean confirmInvalidate(@NotNull Set<DBPDataSourceContainer> containersToInvalidate);

        void onInvalidateSuccess(
            @NotNull DBPDataSourceContainer container,
            @NotNull Collection<ContextInvalidateResult> results
        );

        void onInvalidateFailure(
            @NotNull DBPDataSourceContainer container,
            @NotNull Collection<ContextInvalidateResult> results
        );
    }

    private List<ContextInvalidateResult> invalidateResults = new ArrayList<>();
    private InvalidationFeedbackHandler feedbackHandler;

    public InvalidateJob(@NotNull DBPDataSource dataSource) {
        super(
            "Invalidate " + dataSource.getContainer().getName(),
            DBUtils.getDefaultContext(dataSource.getDefaultInstance(), false)
        );
    }

    @NotNull
    public List<ContextInvalidateResult> getInvalidateResults() {
        return invalidateResults;
    }

    public void setFeedbackHandler(@Nullable InvalidationFeedbackHandler feedbackHandler) {
        this.feedbackHandler = feedbackHandler;
    }

    @NotNull
    @Override
    protected IStatus run(@NotNull DBRProgressMonitor monitor) {
        DBPDataSource dataSource = getExecutionContext().getDataSource();

        // Disable disconnect on failure. It is the worst case anyway.
        // Not sure that we should force disconnect even here.
        this.invalidateResults = invalidateDataSource(monitor, dataSource, false, true, feedbackHandler);

        return Status.OK_STATUS;
    }

    @NotNull
    public static List<ContextInvalidateResult> invalidateDataSource(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDataSource dataSource,
        boolean disconnectOnFailure,
        boolean showErrors,
        @Nullable InvalidationFeedbackHandler feedbackHandler
    ) {
        final Set<DBPDataSourceContainer> containers = new LinkedHashSet<>();
        collectDependentDataSources(dataSource, containers);

        // Shared network handlers can yield the same containers in different traversal orders.
        // Use runtime ordering: separate containers can have identical persisted project/datasource IDs.
        // Weak keys avoid retaining containers after their connections are disposed.
        List<DBPDataSourceContainer> lockOrder = new ArrayList<>(containers);
        synchronized (LOCK_ORDER) {
            for (DBPDataSourceContainer container : lockOrder) {
                LOCK_ORDER.computeIfAbsent(container, key -> nextLockOrder++);
            }
            lockOrder.sort(Comparator.comparingLong(LOCK_ORDER::get));
        }

        final Map<DBPDataSourceContainer, Object> locks = new HashMap<>();
        try {
            for (DBPDataSourceContainer container : lockOrder) {
                monitor.subTask("Obtain exclusive datasource lock for '" + container.getName() + "'");

                final Object lock = container.getExclusiveLock().acquireTaskLock(TASK_INVALIDATE, true);
                if (lock == DBPExclusiveResource.TASK_PROCESED) {
                    log.debug("Datasource '" + container.getName() + "' was already invalidated");
                    containers.remove(container);
                } else {
                    locks.put(container, lock);
                }
            }

            if (locks.isEmpty()) {
                log.debug("Nothing to invalidate");
                return List.of();
            }

            if (feedbackHandler == null || feedbackHandler.confirmInvalidate(containers)) {
                return invalidateDataSources0(monitor, containers, disconnectOnFailure, showErrors, feedbackHandler);
            } else {
                log.debug("Invalidate cancelled by user");
                return List.of();
            }
        } finally {
            monitor.subTask("Release exclusive datasource locks");
            for (Map.Entry<DBPDataSourceContainer, Object> entry : locks.entrySet()) {
                entry.getKey().getExclusiveLock().releaseTaskLock(TASK_INVALIDATE, entry.getValue());
            }

            monitor.done();
        }
    }

    @NotNull
    private static List<ContextInvalidateResult> invalidateDataSources0(
        @NotNull DBRProgressMonitor monitor,
        @NotNull Set<DBPDataSourceContainer> containers,
        boolean disconnectOnFailure,
        boolean showErrors,
        @Nullable InvalidationFeedbackHandler feedbackHandler
    ) {
        monitor.beginTask("Invalidate data sources", containers.size());

        final Map<DBPDataSourceContainer, List<ContextInvalidateResult>> networkErrors = new HashMap<>();
        final Map<DBPDataSourceContainer, Map<DBCExecutionContext, ContextInvalidateResult>> contextResults = new HashMap<>();
        for (DBCInvalidatePhase phase : DBCInvalidatePhase.values()) {
            for (DBPDataSourceContainer container : containers) {
                DBPDataSource dataSource = container.getDataSource();
                if (dataSource == null) {
                    continue;
                }
                var errors = invalidateNetworkHandlers(monitor, dataSource, phase);
                if (!errors.isEmpty()) {
                    networkErrors.computeIfAbsent(container, key -> new ArrayList<>()).addAll(errors);
                }
            }

            for (DBPDataSourceContainer container : containers) {
                if (networkErrors.containsKey(container)) {
                    continue;
                }

                DBPDataSource dataSource = container.getDataSource();
                if (dataSource == null) {
                    continue;
                }
                var results = contextResults.computeIfAbsent(container, key -> new LinkedHashMap<>());
                invalidateInstances(monitor, dataSource, phase, results);
            }
        }

        final List<ContextInvalidateResult> finalResults = new ArrayList<>();
        for (DBPDataSourceContainer container : containers) {
            // A working tunnel alone doesn't mean that a database connection was reopened.
            var results = new ArrayList<>(contextResults.getOrDefault(container, Map.of()).values());
            if (networkErrors.containsKey(container)) {
                results.removeIf(ContextInvalidateResult::isSuccess);
                results.addAll(networkErrors.get(container));
            } else if (disconnectOnFailure && !results.isEmpty() && allFailed(results)) {
                // Close whole datasource. Target host seems to be unavailable
                try {
                    container.disconnect(monitor);
                } catch (Exception e) {
                    log.error("Error closing inaccessible datasource", e);
                }
                String errors = results.stream()
                    .map(result ->
                        result.getException() == null ? ModelMessages.forced_disconnect_unknown_error : result.getException().getMessage())
                    .collect(Collectors.joining("\n"));
                DBWorkbench.getPlatformUI().showError(
                    ModelMessages.forced_disconnect_title,
                    NLS.bind(ModelMessages.forced_disconnect_message, container.getName(), errors)
                );
            }
            if (feedbackHandler != null && !results.isEmpty()) {
                if (anySucceeded(results)) {
                    feedbackHandler.onInvalidateSuccess(container, results);
                } else if (showErrors) {
                    feedbackHandler.onInvalidateFailure(container, results);
                }
            }
            finalResults.addAll(results);
            monitor.worked(1);
        }
        return finalResults;
    }

    private static void collectDependentDataSources(
        @NotNull DBPDataSource dataSource,
        @NotNull Set<DBPDataSourceContainer> result
    ) {
        final Deque<DBPDataSourceContainer> pending = new ArrayDeque<>();
        pending.add(dataSource.getContainer());

        while (!pending.isEmpty()) {
            final DBPDataSourceContainer container = pending.remove();
            if (!result.add(container)) {
                continue;
            }
            for (DBWNetworkHandler handler : container.getActiveNetworkHandlers()) {
                final DBPDataSourceContainer[] dataSources = handler.getDependentDataSources();
                for (DBPDataSourceContainer other : dataSources) {
                    pending.offer(other);
                }
            }
        }
    }

    @NotNull
    private static List<ContextInvalidateResult> invalidateNetworkHandlers(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDataSource dataSource,
        @NotNull DBCInvalidatePhase phase
    ) {
        final List<ContextInvalidateResult> errors = new ArrayList<>();

        monitor.subTask("Invalidate network connection");

        for (DBWNetworkHandler nh : dataSource.getContainer().getActiveNetworkHandlers()) {
            log.debug("\tInvalidate network handler '" + nh.getClass().getSimpleName() + "' for " + dataSource.getContainer().getId());
            monitor.subTask("Invalidate handler [" + nh.getClass().getSimpleName() + "]");

            try {
                nh.invalidateHandler(monitor, dataSource, phase);
            } catch (Exception e) {
                errors.add(ContextInvalidateResult.newError(dataSource, e));
            }
        }

        return errors;
    }

    private static void invalidateInstances(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDataSource dataSource,
        @NotNull DBCInvalidatePhase phase,
        @NotNull Map<DBCExecutionContext, ContextInvalidateResult> results
    ) {
        monitor.subTask("Invalidate connections of " + dataSource.getContainer().getName());

        for (DBSInstance instance : dataSource.getAvailableInstances()) {
            for (DBCExecutionContext context : instance.getAllContexts()) {
                log.debug("\tInvalidate context '" + context.getContextName()
                    + "' for " + dataSource.getContainer().getId() + " (" + phase + ")");

                ContextInvalidateResult result;
                final Object exclusiveLock = instance.getExclusiveLock().acquireExclusiveLock();
                try {
                    context.invalidateContext(monitor, phase);
                    result = ContextInvalidateResult.newSuccess(dataSource);
                } catch (Exception e) {
                    log.debug("\tFailed: " + e.getMessage());
                    result = ContextInvalidateResult.newError(dataSource, e);
                } finally {
                    instance.getExclusiveLock().releaseExclusiveLock(exclusiveLock);
                }
                // AFTER_INVALIDATE can be a no-op. Keep the first failure across all phases.
                results.merge(context, result, (previous, current) -> previous.isError() ? previous : current);
            }
        }
    }

    public static void invalidateTransaction(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDataSource dataSource,
        @Nullable DBCExecutionContext executionContext
    ) {
        // Invalidate transactions
        if (executionContext != null) {
            monitor.subTask("Invalidate context [" + executionContext.getDataSource().getContainer().getName() +
                "/" + executionContext.getContextName() + "] transactions");
            invalidateTransaction(monitor, executionContext);
        } else {
            monitor.subTask("Invalidate datasource [" + dataSource.getContainer().getName() + "] transactions");
            for (DBSInstance instance : dataSource.getAvailableInstances()) {
                for (DBCExecutionContext context : instance.getAllContexts()) {
                    invalidateTransaction(monitor, context);
                }
            }
        }
    }

    public static void invalidateTransaction(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBCExecutionContext context
    ) {
        DBCTransactionManager txnManager = DBUtils.getTransactionManager(context);
        if (txnManager != null) {
            try {
                if (!txnManager.isAutoCommit()) {
                    try (DBCSession session = context.openSession(monitor, DBCExecutionPurpose.UTIL, "Rollback failed transaction")) {
                        // Disable logging to avoid QM handlers notifications.
                        // These notifications may trigger smart commit mode during txn recover. See #9066
                        session.enableLogging(false);
                        txnManager.rollback(session, null);
                    }
                }
            } catch (DBException e) {
                log.error("Error invalidating aborted transaction", e);
            }
        }
    }

    public static boolean allSucceeded(@NotNull Collection<ContextInvalidateResult> results) {
        return results.stream().allMatch(ContextInvalidateResult::isSuccess);
    }

    public static boolean anySucceeded(@NotNull Collection<ContextInvalidateResult> results) {
        return results.stream().anyMatch(ContextInvalidateResult::isSuccess);
    }

    public static boolean allFailed(@NotNull Collection<ContextInvalidateResult> results) {
        return results.stream().allMatch(ContextInvalidateResult::isError);
    }

    public static boolean anyFailed(@NotNull Collection<ContextInvalidateResult> results) {
        return results.stream().anyMatch(ContextInvalidateResult::isError);
    }

    public static int getSucceededCount(@NotNull Collection<ContextInvalidateResult> results) {
        return (int) results.stream().filter(ContextInvalidateResult::isSuccess).count();
    }

    @Override
    protected void canceling()
    {
        getThread().interrupt();
    }

}
