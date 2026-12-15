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

import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;

import java.util.ArrayList;
import java.util.List;

/** Unapplied integration setting shared by preference pages in one dialog. */
public final class DDIntegrationPreferenceState {
    private final List<Runnable> listeners = new ArrayList<>();
    private boolean enabled = DDProductConfig.isIntegrationEnabled();

    private DDIntegrationPreferenceState() {
    }

    @NotNull
    public static DDIntegrationPreferenceState get(@NotNull Shell shell) {
        String key = DDIntegrationPreferenceState.class.getName();
        if (shell.getData(key) instanceof DDIntegrationPreferenceState state) {
            return state;
        }
        DDIntegrationPreferenceState state = new DDIntegrationPreferenceState();
        shell.setData(key, state);
        return state;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        if (this.enabled != enabled) {
            this.enabled = enabled;
            for (Runnable listener : listeners) {
                listener.run();
            }
        }
    }

    public void addListener(@NotNull Runnable listener) {
        listeners.add(listener);
    }

    public void removeListener(@NotNull Runnable listener) {
        listeners.remove(listener);
    }
}
