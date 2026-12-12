package org.jkiss.dbeaver.ext.firebird.ui.config;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import org.jkiss.dbeaver.ext.firebird.model.FireBirdDataSource;
import org.jkiss.dbeaver.ext.firebird.ui.internal.FireBirdUIMessages;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.edit.DBECommandContext;
import org.jkiss.dbeaver.model.edit.DBEObjectConfigurator;
import org.jkiss.dbeaver.model.exec.plan.DBCQueryPlanner;
import org.jkiss.dbeaver.model.exec.plan.DBCQueryPlannerConfiguration;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;

import org.jkiss.dbeaver.ui.UITask;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.dialogs.BaseDialog;


import java.util.Map;

public class FirebirdExplainPlanConfigurator implements DBEObjectConfigurator<DBCQueryPlannerConfiguration> {

    // It is static as we want to save it between plan explains
    private static boolean verbose;

    @NotNull
    @Override
    public DBCQueryPlannerConfiguration configureObject(@NotNull DBRProgressMonitor monitor, @Nullable DBECommandContext commandContext, @Nullable Object container, @NotNull DBCQueryPlannerConfiguration configuration, @NotNull Map<String, Object> options) {
        return new UITask<DBCQueryPlannerConfiguration>() {
            @Override
            protected DBCQueryPlannerConfiguration runTask() {
                PlanConfigDialog dialog = new PlanConfigDialog();
                if (dialog.open() == IDialogConstants.OK_ID) {
                    Map<String, Object> parameters = configuration.getParameters();
                    parameters.put(FireBirdDataSource.PLANNER_PARAM_VERBOSE, verbose);
                    return configuration;
                }
                return null;
            }
        }.execute();
    }

    private static class PlanConfigDialog extends BaseDialog {

        private Button walCheckbox;
        private Button timingCheckbox;
        private Button buffersCheckbox;

        public PlanConfigDialog() {
            super(UIUtils.getActiveWorkbenchShell(), FireBirdUIMessages.dialog_query_planner_settings_title, null);
        }

        @NotNull
        @Override
        protected Composite createDialogArea(@NotNull Composite parent) {
            Composite dialogArea = super.createDialogArea(parent);

            Composite settingsGroup = UIUtils.createTitledComposite(
                    dialogArea,
                    FireBirdUIMessages.dialog_query_planner_settings,
                    2,
                    GridData.FILL_BOTH);

            Button verboseCheckbox = UIUtils.createCheckbox(
                    settingsGroup,
                    FireBirdUIMessages.dialog_query_planner_settings_verbose,
                    FireBirdUIMessages.dialog_query_planner_settings_verbose_tip,
                    verbose,
                    2);
            verboseCheckbox.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> verbose = verboseCheckbox.getSelection()));

            return dialogArea;
        }
    }
}
