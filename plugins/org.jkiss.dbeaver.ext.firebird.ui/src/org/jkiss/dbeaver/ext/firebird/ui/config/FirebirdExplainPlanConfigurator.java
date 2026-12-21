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
package org.jkiss.dbeaver.ext.firebird.ui.config;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdDataSource;
import org.jkiss.dbeaver.ext.firebird.ui.internal.FireBirdUIMessages;
import org.jkiss.dbeaver.model.edit.DBECommandContext;
import org.jkiss.dbeaver.model.edit.DBEObjectConfigurator;
import org.jkiss.dbeaver.model.exec.plan.DBCQueryPlannerConfiguration;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.ui.UITask;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.dialogs.BaseDialog;

import java.util.Map;

public class FirebirdExplainPlanConfigurator implements DBEObjectConfigurator<DBCQueryPlannerConfiguration> {

    // Remember the last confirmed choice for servers that support detailed plans.
    private static boolean verbose;

    @Nullable
    @Override
    public DBCQueryPlannerConfiguration configureObject(
        @NotNull DBRProgressMonitor monitor,
        @Nullable DBECommandContext commandContext,
        @Nullable Object container,
        @NotNull DBCQueryPlannerConfiguration configuration,
        @NotNull Map<String, Object> options
    ) {
        boolean supportsVerbose = container instanceof FireBirdDataSource dataSource && dataSource.supportsVerbosePlans();
        return UITask.run(() -> {
            PlanConfigDialog dialog = new PlanConfigDialog(supportsVerbose);
            if (dialog.open() != IDialogConstants.OK_ID) {
                return null;
            }
            configuration.getParameters().put(FireBirdDataSource.PLANNER_PARAM_VERBOSE, supportsVerbose && verbose);
            return configuration;
        });
    }

    private static class PlanConfigDialog extends BaseDialog {

        private final boolean supportsVerbose;
        private Button verboseCheckbox;

        PlanConfigDialog(boolean supportsVerbose) {
            super(UIUtils.getActiveWorkbenchShell(), FireBirdUIMessages.dialog_query_planner_settings_title, null);
            this.supportsVerbose = supportsVerbose;
        }

        @NotNull
        @Override
        protected Composite createDialogArea(@NotNull Composite parent) {
            Composite dialogArea = super.createDialogArea(parent);
            Composite settingsGroup = UIUtils.createTitledComposite(
                dialogArea,
                FireBirdUIMessages.dialog_query_planner_settings,
                2,
                GridData.FILL_BOTH
            );
            verboseCheckbox = UIUtils.createCheckbox(
                settingsGroup,
                FireBirdUIMessages.dialog_query_planner_settings_verbose,
                FireBirdUIMessages.dialog_query_planner_settings_verbose_tip,
                supportsVerbose && verbose,
                2
            );
            verboseCheckbox.setEnabled(supportsVerbose);
            return dialogArea;
        }

        @Override
        protected void okPressed() {
            if (supportsVerbose) {
                verbose = verboseCheckbox.getSelection();
            }
            super.okPressed();
        }
    }
}
