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
package org.jkiss.dbeaver.tasks.ui.wizard;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.osgi.util.NLS;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.qm.QMTaskExecution;
import org.jkiss.dbeaver.model.runtime.DBRRunnable;
import org.jkiss.dbeaver.model.runtime.DBRRunnableContext;
import org.jkiss.dbeaver.model.runtime.DBRRunnableWithProgress;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.task.DBTTask;
import org.jkiss.dbeaver.model.task.DBTTaskEvent;
import org.jkiss.dbeaver.model.task.DBTTaskExecutionListener;
import org.jkiss.dbeaver.model.task.DBTTaskOutputFiles;
import org.jkiss.dbeaver.model.task.DBTTaskRun;
import org.jkiss.dbeaver.registry.task.TaskRegistry;
import org.jkiss.dbeaver.runtime.DBInterruptedException;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.DBeaverNotifications;
import org.jkiss.dbeaver.runtime.ui.UIServiceSystemAgent;
import org.jkiss.dbeaver.tasks.nativetool.AbstractNativeToolSettings;
import org.jkiss.dbeaver.tasks.ui.internal.TaskUIMessages;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.utils.IOUtils;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;

public class TaskProcessorUI implements DBRRunnableContext, DBTTaskExecutionListener {
    private static final Log log = Log.getLog(TaskProcessorUI.class);

    @NotNull
    private final DBTTask task;
    @NotNull
    private final DBRRunnableContext staticContext;
    private long startTime;
    private boolean started;
    private long timeSincePreviousTask;
    private Throwable error;
    private QMTaskExecution executionHistory;

    public TaskProcessorUI(@NotNull DBRRunnableContext staticContext, @NotNull DBTTask task) {
        this.staticContext = staticContext;
        this.task = task;
    }

    protected void runTask() throws DBException {
        throw new DBException("Empty task execute implementation");
    }

    protected boolean isShowFinalMessage() {
        return true;
    }

    @NotNull
    public DBTTask getTask() {
        return task;
    }

    @Nullable
    public Throwable getError() {
        return error;
    }

    public void executeTask() throws DBException {
        runTask();
    }

    protected void executeTaskWithHistory(@NotNull DBRRunnable operation) throws DBException {
        executeTaskWithHistory(null, operation);
    }

    protected void executeTaskWithHistory(@Nullable DBTTaskRun run, @NotNull DBRRunnable operation) throws DBException {
        executionHistory = new QMTaskExecution(getTask(), run);
        try {
            operation.run();
        } catch (Throwable e) {
            executionHistory.recordError(e);
            throw e;
        } finally {
            executionHistory.close();
            executionHistory = null;
        }
    }

    @Override
    public void taskStarted(@Nullable DBTTask task) {
        this.started = true;
        this.startTime = System.currentTimeMillis();
        this.timeSincePreviousTask = startTime;
    }

    @Override
    public void taskFinished(
        @Nullable DBTTask task,
        @Nullable Object result,
        @Nullable Throwable error,
        @Nullable Object settings
    ) {
        this.started = false;
        this.error = error;
        if (executionHistory != null) {
            executionHistory.recordError(error);
        }

        long elapsedTime = System.currentTimeMillis() - startTime;

        if (!(error instanceof DBInterruptedException)) {
            sendNotification(task, error, elapsedTime, settings);
        }

    }

    private void sendNotification(@Nullable DBTTask theTask, @Nullable Throwable error, long elapsedTime, @Nullable Object settings) {
        UIUtils.asyncExec(() -> {
            boolean hasErrors = error != null;

            StringBuilder completeMessage = new StringBuilder();
            completeMessage.append(theTask == null ?
                this.task.getType().getName() :
                theTask.getType().getName()).append(" ")
                    .append(TaskUIMessages.task_processor_ui_message_task_completed)
                    .append(" (").append(RuntimeUtils.formatExecutionTime(elapsedTime)).append(")");
            List<String> objects = new ArrayList<>();
            if (settings instanceof AbstractNativeToolSettings) {
                for (DBSObject databaseObject : ((AbstractNativeToolSettings<?>) settings).getDatabaseObjects()) {
                    objects.add(databaseObject.getName());
                }
                completeMessage.append("\n").append(NLS.bind(
                    TaskUIMessages.task_processor_ui_objects_processed, String.join(",", objects)));
            }
            String notificationMessage = error == null ? completeMessage.toString() : GeneralUtils.getExceptionMessage(error);
            UIServiceSystemAgent serviceSystemAgent = DBWorkbench.getService(UIServiceSystemAgent.class);
            if (serviceSystemAgent != null && elapsedTime > serviceSystemAgent.getLongOperationTimeout() * 1000) {
                serviceSystemAgent.notifyAgent(
                    notificationMessage, hasErrors ? IStatus.ERROR : IStatus.INFO);
            }

            if (isShowFinalMessage() && !hasErrors) {
                DBeaverNotifications.showNotification(
                    "task.execute.success",
                    theTask == null ? this.task.getName() : theTask.getName(),
                    completeMessage.toString(),
                    DBPMessageType.INFORMATION,
                    () -> {
                        if (settings instanceof DBTTaskOutputFiles outputFiles) {
                            outputFiles.getOutputFiles().stream()
                                .filter(file -> IOUtils.isLocalURI(file.toUri()))
                                .findFirst()
                                .ifPresent(file -> DBWorkbench.getPlatformUI().showInSystemExplorer(
                                    file.toAbsolutePath().toString()));
                        } else {
                            TaskRegistry.getInstance().notifyTaskListeners(
                                new DBTTaskEvent(theTask == null ? this.task : theTask, DBTTaskEvent.Action.TASK_ACTIVATE));
                        }
                    });
            } else if (error != null && !(error instanceof InterruptedException)) {
                DBeaverNotifications.showNotification(
                    "task.execute.failure",
                    theTask == null ? this.task.getName() : theTask.getName(),
                    notificationMessage,
                    DBPMessageType.ERROR,
                    () -> DBWorkbench.getPlatformUI().showError(
                        TaskUIMessages.task_processor_ui_error_title, TaskUIMessages.task_processor_ui_error_message, error)
                );
            }
        });
    }


    @Override
    public void subTaskFinished(@Nullable DBTTask task, @Nullable Throwable error, @Nullable Object settings) {
        long elapsedTime = System.currentTimeMillis() - timeSincePreviousTask;
        timeSincePreviousTask = System.currentTimeMillis();
        sendNotification(task, error, elapsedTime, settings);

    }

    @Override
    public void run(
        boolean fork,
        boolean cancelable,
        @NotNull DBRRunnableWithProgress runnable
    ) throws InvocationTargetException, InterruptedException {
        if (executionHistory == null) {
            staticContext.run(fork, cancelable, runnable);
        } else {
            executionHistory.run(staticContext, fork, cancelable, runnable);
        }
    }

}
