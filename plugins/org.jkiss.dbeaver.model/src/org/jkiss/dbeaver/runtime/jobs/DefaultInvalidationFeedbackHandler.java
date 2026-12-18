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
package org.jkiss.dbeaver.runtime.jobs;

import org.eclipse.osgi.util.NLS;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.DBeaverNotifications;
import org.jkiss.dbeaver.runtime.ui.UIServiceConnections;

import java.util.Collection;
import java.util.Set;

public class DefaultInvalidationFeedbackHandler implements InvalidateJob.InvalidationFeedbackHandler {
    @Override
    public boolean confirmInvalidate(@NotNull Set<DBPDataSourceContainer> containersToInvalidate) {
        return true;
    }

    @Override
    public void onInvalidateSuccess(
        @NotNull DBPDataSourceContainer container,
        @NotNull Collection<InvalidateJob.ContextInvalidateResult> results
    ) {
        DBeaverNotifications.showNotification(
            container.getDataSource(),
            DBeaverNotifications.NT_RECONNECT_SUCCESS,
            NLS.bind(ModelMessages.notification_invalidate_success, InvalidateJob.getSucceededCount(results), results.size()),
            DBPMessageType.INFORMATION,
            () -> {
                UIServiceConnections service = DBWorkbench.findService(UIServiceConnections.class);
                if (service != null) {
                    service.showConnectionInNavigator(container);
                }
            }
        );
    }

    @Override
    public void onInvalidateFailure(
        @NotNull DBPDataSourceContainer container,
        @NotNull Collection<InvalidateJob.ContextInvalidateResult> results
    ) {
        DBeaverNotifications.showNotification(
            container.getDataSource(),
            DBeaverNotifications.NT_RECONNECT_FAILURE,
            ModelMessages.notification_invalidate_failure,
            DBPMessageType.ERROR,
            () -> onNotificationFeedback(container)
        );
    }

    protected void onNotificationFeedback(@NotNull DBPDataSourceContainer container) {
        DBWorkbench.getPlatformUI().openConnectionEditor(container);
    }
}
