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
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.application.IWorkbenchWindowConfigurer;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.ui.IWorkbenchWindowInitializer;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.DDProjectUIManager;
import org.jkiss.dbeaver.ui.workbench.WorkbenchUtils;

import java.util.concurrent.atomic.AtomicBoolean;

public class DBDamInitializer implements IWorkbenchWindowInitializer {

    private static final Log log = Log.getLog(DBDamInitializer.class);
    private static final String DATADAM_TOOLBAR_ID = "dbeaver-datadam-monitor";
    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);
    private static boolean upgradePromptShown;

    @Override
    public void initializeWorkbenchWindow(@NotNull IWorkbenchWindowConfigurer configurer) {
        WorkbenchUtils.positionNotificationToolbar(configurer.getWindow(), DATADAM_TOOLBAR_ID);
        if (!DDProductConfig.isIntegrationAvailable() || !INITIALIZED.compareAndSet(false, true)) {
            return;
        }
        AbstractJob startupJob = new AbstractJob(DDUIMessages.datadam_desktop_initialize_job) {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                observeProtocolVersionRejection();
                try {
                    if (!DDProductConfig.isIntegrationEnabled()) {
                        return Status.CANCEL_STATUS;
                    }
                    boolean tokenReady = DBDamTokenUIManager.getInstance().ensureTokenReady(monitor);
                    DDProjectUIManager.getInstance();
                    return tokenReady ? Status.OK_STATUS : Status.CANCEL_STATUS;
                } catch (DBException e) {
                    log.debug("DataDam Desktop initialization failed", e);
                    return Status.CANCEL_STATUS;
                }
            }
        };
        startupJob.setSystem(true);
        startupJob.schedule();
    }

    private static void observeProtocolVersionRejection() {
        DBDamSessionService session;
        try {
            session = DBDamSessionService.getInstance();
        } catch (DBException e) {
            log.debug("Could not observe DataDam protocol version rejections", e);
            return;
        }
        session.getChannel().observeState(status -> {
            if (status.state() != DDRemoteDamChannelState.DISCONNECTED) {
                return;
            }
            String reason = session.getMonitor().getProtocolVersionRejection();
            if (reason != null) {
                UIUtils.asyncExec(() -> {
                    if (upgradePromptShown || !PlatformUI.isWorkbenchRunning() || PlatformUI.getWorkbench().isClosing()) {
                        return;
                    }
                    upgradePromptShown = true;
                    new DDProtocolVersionDialog(UIUtils.findActiveWorkbenchWindow(), reason).open();
                });
            }
        });
    }
}
