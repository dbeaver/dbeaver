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
package org.jkiss.dbeaver.model.datadam.rpc;

import org.eclipse.core.runtime.jobs.Job;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.datadam.DDEndpoints;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamDesktopLifecycle;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamKeyBundleService;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamTokenManager;
import org.jkiss.dbeaver.runtime.IPluginService;

import java.net.URI;

public final class DBDamSessionPluginService implements IPluginService {
    private static final Log log = Log.getLog(DBDamSessionPluginService.class);

    @Nullable
    private DBDamDesktopLifecycle lifecycle;
    @Nullable
    private Job startupJob;
    private boolean stopped;

    @Override
    public synchronized void activateService() {
        if (stopped || lifecycle != null) {
            return;
        }
        DBDamDesktopLifecycle opened = new DBDamDesktopLifecycle(
            DBDamTokenManager.getInstance(),
            DBDamKeyBundleService.getInstance(),
            DBDamSessionService::getInstance, URI.create(DDEndpoints.getStorageBaseUrl()));
        lifecycle = opened;
        startupJob = Job.createSystem("Start DataDam desktop lifecycle", monitor -> {
            try {
                opened.start();
            } catch (DBException | RuntimeException e) {
                synchronized (this) {
                    if (lifecycle == opened) {
                        stopped = true;
                        lifecycle = null;
                        startupJob = null;
                    }
                }
                try {
                    opened.close();
                } catch (RuntimeException closeFailure) {
                    e.addSuppressed(closeFailure);
                }
                log.warn("DataDam desktop lifecycle could not be started", e);
            }
        });
        startupJob.schedule();
    }

    @Override
    public synchronized void deactivateService() {
        stopped = true;
        if (startupJob != null) {
            startupJob.cancel();
            startupJob = null;
        }
        DBDamDesktopLifecycle stoppedLifecycle = lifecycle;
        lifecycle = null;
        if (stoppedLifecycle != null) {
            stoppedLifecycle.close();
        }
    }
}
