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
package org.jkiss.dbeaver.ui.datadam;

import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamChannelState;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamSubscription;
import com.dbeaver.messaging.rpc.MessagingRpcEndpoint;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Link;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.datadam.DDEndpoints;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.model.datadam.transport.DDConnectionMonitor;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableWithProgress;
import org.jkiss.dbeaver.model.runtime.DBRRunnableWithResult;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.DBeaverNotifications;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.CInfoLabel;
import org.jkiss.dbeaver.ui.dialogs.StandardErrorDialog;
import org.jkiss.dbeaver.utils.GeneralUtils;

import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public class DDUIUtils {
    private DDUIUtils() {
    }

    public enum ConnectionStatus {
        DISCONNECTED,
        CONNECTING,
        CONNECTED,
        CLOSED,
        RECONNECTING
    }

    /** Distinguishes an initial connection from a retry after a recorded channel failure. */
    @NotNull
    public static ConnectionStatus getConnectionStatus() throws DBException {
        DDConnectionMonitor.Snapshot snapshot = DBDamSessionService.getInstance().getMonitor().snapshot();
        return classifyConnectionStatus(snapshot.state(), snapshot.error());
    }

    @NotNull
    private static ConnectionStatus classifyConnectionStatus(@NotNull DDRemoteDamChannelState state, @Nullable String error) {
        return switch (state) {
            case DISCONNECTED -> ConnectionStatus.DISCONNECTED;
            case CONNECTING -> error == null ? ConnectionStatus.CONNECTING : ConnectionStatus.RECONNECTING;
            case CONNECTED -> ConnectionStatus.CONNECTED;
            case CLOSED -> ConnectionStatus.CLOSED;
        };
    }

    @NotNull
    public static DDRemoteDamSubscription observeConnectionStatus(@NotNull Consumer<ConnectionStatus> onChange) throws DBException {
        DBDamSessionService session = DBDamSessionService.getInstance();
        AtomicBoolean closed = new AtomicBoolean();
        DDRemoteDamSubscription observation = session.getChannel().observeState(status -> {
            ConnectionStatus uiStatus = classifyConnectionStatus(status.state(), session.getMonitor().snapshot().error());
            UIUtils.asyncExec(() -> {
                if (!closed.get()) {
                    onChange.accept(uiStatus);
                }
            });
        });
        return () -> {
            if (closed.compareAndSet(false, true)) {
                observation.close();
            }
        };
    }

    @NotNull
    public static String getDocumentationUrl(@NotNull String page) {
        return DDEndpoints.DATADAM_DOCS_URL + page;
    }

    @FunctionalInterface
    public interface RpcCall<S, R> {
        @Nullable
        R run(@NotNull S service) throws Exception;
    }

    @NotNull
    public static <S, R> AbstractJob createRpcJob(
        @NotNull String jobName,
        @NotNull String serviceId,
        @NotNull Class<S> serviceType,
        @NotNull RpcCall<S, R> operation,
        @NotNull Consumer<R> onSuccess,
        @NotNull Consumer<DBException> onFailure
    ) {
        return new AbstractJob(jobName) {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                if (monitor.isCanceled()) {
                    return Status.CANCEL_STATUS;
                }
                try {
                    MessagingRpcEndpoint rpc = DBDamSessionService.getInstance().getRpc();
                    // RPC methods can wait for remote replies; invoke them only in this job.
                    R result = operation.run(rpc.proxy(serviceId, serviceType));
                    UIUtils.asyncExec(() -> {
                        if (!monitor.isCanceled() && !isCanceled()) {
                            onSuccess.accept(result);
                        }
                    });
                    return Status.OK_STATUS;
                } catch (DBException e) {
                    notifyFailure(e, monitor);
                    return Status.error(jobName + " failed", e);
                } catch (Exception e) {
                    DBException failure = new DBException(jobName + " failed", e);
                    notifyFailure(failure, monitor);
                    return Status.error(failure.getMessage(), failure);
                }
            }

            private void notifyFailure(@NotNull DBException failure, @NotNull DBRProgressMonitor monitor) {
                UIUtils.asyncExec(() -> {
                    if (!monitor.isCanceled() && !isCanceled()) {
                        onFailure.accept(failure);
                    }
                });
            }
        };
    }

    @NotNull
    public static IStatus runRpcJobWithProgress(@NotNull AbstractJob job) throws InvocationTargetException {
        job.setSystem(true);
        UIUtils.runInProgressDialog(monitor -> {
            monitor.beginTask(job.getName(), IProgressMonitor.UNKNOWN);
            try {
                job.schedule();
                job.join(0, monitor.getNestedMonitor());
            } finally {
                if (monitor.isCanceled()) {
                    job.cancel();
                }
                monitor.done();
            }
        });
        IStatus status = job.getResult();
        return status == null ? Status.CANCEL_STATUS : status;
    }

    public static void openCredentialReset() {
        UIUtils.openWebBrowser(URI.create(DDEndpoints.getAccountBaseUrl()).resolve(DDEndpoints.SHARED_PROJECTS_PATH).toString());
    }

    public static void showNotification(
        @NotNull String title, @NotNull String message, @NotNull DBPMessageType type, @Nullable Runnable feedback
    ) {
        DBeaverNotifications.showNotification(DBeaverNotifications.NT_GENERIC, title, message, type, feedback);
    }

    public static void showError(@NotNull String title, @Nullable String message, @NotNull Throwable error) {
        UIUtils.syncExec(() -> new StandardErrorDialog(UIUtils.getActiveWorkbenchShell(), title, message,
            GeneralUtils.makeExceptionStatus(error), IStatus.ERROR).open());
    }

    public static void runWithProgressBlocking(
        @NotNull String description, @NotNull DBRRunnableWithProgress operation
    ) throws InvocationTargetException {
        Future<Void> completion = DBWorkbench.getPlatformUI().executeWithProgressBlocking(description,
            new DBRRunnableWithResult<Future<Void>>() {
                @Override
                public void run(@NotNull DBRProgressMonitor monitor) throws InvocationTargetException, InterruptedException {
                    operation.run(monitor);
                    result = CompletableFuture.completedFuture(null);
                }
            });
        try {
            completion.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InvocationTargetException(e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof InvocationTargetException invocation) {
                throw invocation;
            }
            throw new InvocationTargetException(e.getCause());
        }
    }

    @NotNull
    public static Label create(
        @NotNull Composite parent, @NotNull String text, @NotNull String linkText, @NotNull String linkUrl
    ) {
        CInfoLabel row = new CInfoLabel(parent, text, DBIcon.SMALL_INFO, 480);

        new Label(row, SWT.NONE);
        Link link = UIUtils.createLink(row, "<a>" + linkText + "</a>",
            SelectionListener.widgetSelectedAdapter(e -> UIUtils.openWebBrowser(linkUrl)));
        link.setLayoutData(new GridData(SWT.BEGINNING, SWT.BEGINNING, false, false));
        return row.getTextLabel();
    }
}
