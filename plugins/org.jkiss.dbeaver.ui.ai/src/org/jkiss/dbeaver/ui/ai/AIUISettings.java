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
package org.jkiss.dbeaver.ui.ai;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.ai.AISettings;
import org.jkiss.dbeaver.model.ai.registry.AISettingsManager;
import org.jkiss.dbeaver.model.ai.utils.AIUtils;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.ui.UIUtils;

/** Non-blocking view of AI settings for navigator painting and UI expressions. */
public final class AIUISettings {
    private static final AIUISettings INSTANCE = new AIUISettings();

    private final AISettingsManager settingsManager = AISettingsManager.getInstance();
    private volatile Availability availability = new Availability(true, false);
    @Nullable
    private AbstractJob loadJob;
    private boolean refreshPending;

    private AIUISettings() {
        settingsManager.addChangedListener(registry -> UIUtils.asyncExec(this::refresh));
        UIUtils.asyncExec(this::refresh);
    }

    @NotNull
    public static AIUISettings getInstance() {
        return INSTANCE;
    }

    public boolean isAiEnabled() {
        return availability.aiEnabled();
    }

    public boolean isAiDisabled() {
        return availability.aiDisabled();
    }

    private void refresh() {
        if (loadJob != null) {
            refreshPending = true;
            return;
        }
        loadJob = new AbstractJob("Load AI settings") {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                AISettings settings = settingsManager.getSettings();
                Availability loaded = new Availability(settings.isAiDisabled(), AIUtils.isAiEnabled());
                UIUtils.asyncExec(() -> {
                    loadJob = null;
                    if (refreshPending) {
                        refreshPending = false;
                        refresh();
                        return;
                    }
                    availability = loaded;
                    AIPropertyTester.firePropertyChange(AIPropertyTester.PROP_IS_DISABLED);
                });
                return Status.OK_STATUS;
            }
        };
        loadJob.schedule();
    }

    private record Availability(boolean aiDisabled, boolean aiEnabled) {
    }
}
