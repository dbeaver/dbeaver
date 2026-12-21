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

import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamSubscription;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.ui.controls.CInfoLabel;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;

import java.util.function.Consumer;

/** Inline connection status shared by DataDam preference pages. */
public final class DDServerUnavailableControl {
    private static final Log log = Log.getLog(DDServerUnavailableControl.class);

    private final Control label;
    private final DBDamSessionService session;
    private final DDRemoteDamSubscription observation;
    private final Runnable onConnected;
    private final Consumer<Boolean> onUnavailableChanged;
    private boolean active;
    private boolean ready;

    public DDServerUnavailableControl(
        @NotNull Composite parent,
        @NotNull DBDamSessionService session,
        int horizontalSpan,
        @NotNull Runnable onConnected,
        @NotNull Consumer<Boolean> onUnavailableChanged
    ) throws DBException {
        this.session = session;
        this.onConnected = onConnected;
        this.onUnavailableChanged = onUnavailableChanged;
        label = new CInfoLabel(parent, DDTrackingUIMessages.sync_preference_page_server_unavailable, DBIcon.SMALL_WARNING, 480);
        GridData layout = (GridData) label.getLayoutData();
        layout.horizontalSpan = horizontalSpan;
        layout.exclude = true;
        label.setVisible(false);
        observation = DDUIUtils.observeConnectionStatus(status -> {
            if (!label.isDisposed()) {
                update(status, true);
            }
        });
    }

    public void setActive(boolean active) {
        boolean wasActive = this.active;
        this.active = active;
        update(wasActive);
    }

    public void dispose() {
        observation.close();
    }

    public boolean isConnected() {
        return ready;
    }

    public boolean isUnavailable() {
        return label.getVisible();
    }

    private void update(boolean notifyConnected) {
        try {
            update(DDUIUtils.getConnectionStatus(), notifyConnected);
        } catch (DBException e) {
            log.debug("Cannot read DataDam connection status", e);
            ready = false;
            show(false);
        }
    }

    private void update(@NotNull DDUIUtils.ConnectionStatus status, boolean notifyConnected) {
        boolean wasReady = ready;
        ready = status == DDUIUtils.ConnectionStatus.CONNECTED;
        boolean failed = session.getMonitor().snapshot().error() != null;
        show(active && !ready && session.getMonitor().getRegistrationRejection() == null
            && (wasReady || status == DDUIUtils.ConnectionStatus.RECONNECTING || failed));
        if (active && ready && !wasReady && notifyConnected) {
            onConnected.run();
        }
    }

    private void show(boolean visible) {
        if (label.getVisible() == visible) {
            return;
        }
        label.setVisible(visible);
        ((GridData) label.getLayoutData()).exclude = !visible;
        onUnavailableChanged.accept(visible);
        label.getParent().layout(true, true);
    }
}
