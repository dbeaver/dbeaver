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

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.wizard.IWizardPage;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.eclipse.ui.*;
import org.eclipse.ui.views.IViewDescriptor;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.rm.RMConstants;
import org.jkiss.dbeaver.model.runtime.DBRRunnableContext;
import org.jkiss.dbeaver.model.task.*;
import org.jkiss.dbeaver.registry.configurator.UIPropertyConfiguratorDescriptor;
import org.jkiss.dbeaver.registry.configurator.UIPropertyConfiguratorRegistry;
import org.jkiss.dbeaver.registry.task.TaskConstants;
import org.jkiss.dbeaver.registry.task.TaskRegistry;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.tasks.ui.internal.TaskUIMessages;
import org.jkiss.dbeaver.tasks.ui.registry.TaskUIRegistry;
import org.jkiss.dbeaver.ui.IObjectPropertyConfigurator;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.dialogs.BaseWizard;
import org.jkiss.dbeaver.ui.dialogs.IWizardPageActive;
import org.jkiss.dbeaver.ui.dialogs.IWizardPageNavigable;
import org.jkiss.dbeaver.ui.navigator.NavigatorUtils;
import org.jkiss.utils.CommonUtils;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

public abstract class TaskConfigurationWizard<SETTINGS extends DBTTaskSettings> extends BaseWizard implements IWorkbenchWizard {

    private static final Log log = Log.getLog(TaskConfigurationWizard.class);

    private static final String TASKS_VIEW_ID = "org.jkiss.dbeaver.tasks";

    private DBTTask currentTask;
    private IStructuredSelection currentSelection;
    private TaskConfigurationWIzardActionConfigurator<SETTINGS> actionsConfigurator;

    private Map<String, Object> variables;
    private boolean promptVariables;
    private DBTTaskContext taskContext;
    @Nullable private DBTTaskFolder currentSelectedTaskFolder;

    protected TaskConfigurationWizard() {
    }

    protected TaskConfigurationWizard(@Nullable DBTTask task) {
        this.currentTask = task;
    }

    protected void initializeWizard(Composite parent) {

    }

    protected abstract SETTINGS getSettings();

    protected abstract String getDefaultWindowTitle();

    public boolean isTaskEditor() {
        return currentTask != null;
    }

    public abstract String getTaskTypeId();

    public abstract void saveTaskState(DBRRunnableContext runnableContext, DBTTask task, Map<String, Object> state) throws DBException;

    public boolean isRunTaskOnFinish() {
        return getCurrentTask() != null && !getCurrentTask().isTemporary() && !getContainer().isSelectorMode();
    }
    
    protected boolean isToolTask() {
        return getCurrentTask() != null &&
            getCurrentTask().getProperties().getOrDefault(TaskConstants.TOOL_TASK_PROP, false).equals(true);
    }

    public IStructuredSelection getCurrentSelection() {
        return currentSelection;
    }

    @Nullable
    public DBTTask getCurrentTask() {
        return currentTask;
    }

    public void setCurrentTask(DBTTask currentTask) {
        this.currentTask = currentTask;
        updateWizardTitle();
        getContainer().updateButtons();
    }

    @Nullable
    public DBTTaskFolder getCurrentSelectedTaskFolder() {
        return currentSelectedTaskFolder;
    }

    public void setCurrentSelectedTaskFolder(@Nullable DBTTaskFolder taskFolder) {
        this.currentSelectedTaskFolder = taskFolder;
    }

    public DBPProject getProject() {
        return currentTask != null ? currentTask.getProject() : NavigatorUtils.getSelectedProject();
    }

    public DBTTaskType getTaskType() {
        return TaskRegistry.getInstance().getTaskType(getTaskTypeId());
    }

    protected void updateWizardTitle() {
        String wizTitle = getDefaultWindowTitle();
        if (isTaskEditor()) {
            TaskConfigurationWizardPageTask taskPage = getContainer() == null ? null : getContainer().getTaskPage();
            wizTitle += " - [" + (taskPage == null ? currentTask.getName() : taskPage.getTaskName()) + "]";
        }
        setWindowTitle(wizTitle);
    }

    @Override
    public TaskConfigurationWizardDialog getContainer() {
        return (TaskConfigurationWizardDialog) super.getContainer();
    }

    @Override
    public void init(@NotNull IWorkbench workbench, @Nullable IStructuredSelection currentSelection) {
        updateWizardTitle();
        setNeedsProgressMonitor(true);
        this.currentSelection = currentSelection;
        getContainer().addPageChangedListener(event -> updateWizardTitle());
    }

    @Override
    public void addPages() {
        super.addPages();
        addTaskConfigPages();
    }

    protected boolean isTaskConfigPage(@NotNull IWizardPage page) {
        return page instanceof TaskConfigurationWizardPageTask || page instanceof TaskConfigurationWizardPageSettings;
    }

    protected void addTaskConfigPages() {
        // If we are in task edit mode then add special first page.
        // Do not add it if this is an ew task wizard (because this page is added separately)
        if (isTaskEditor() && !currentTask.isTemporary()) {
            // Task editor. Add first page
            addPage(new TaskConfigurationWizardPageTask(getCurrentTask()));
            addPage(new TaskConfigurationWizardPageSettings(getCurrentTask()));
        }
    }

    public boolean isTaskSaveEnabled() {
        return !getContainer().isSelectorMode() && PlatformUI.getWorkbench().getViewRegistry().find(TASKS_VIEW_ID) != null;
    }

    public boolean isNewTaskEditor() {
        return currentTask != null && getProject().getTaskManager().getTaskById(currentTask.getId()) == null;
    }

    public boolean isCurrentTaskSaved() {
        return getCurrentTask() != null && getCurrentTask().getProject().getTaskManager().getTaskById(getCurrentTask().getId()) != null;
    }

    @Override
    public IWizardPage getNextPage(@NotNull IWizardPage page) {
        IWizardPage nextPage = super.getNextPage(page);
        if (nextPage instanceof TaskConfigurationWizardPageSettings &&
            page instanceof TaskConfigurationWizardPageTask &&
            !TaskUIRegistry.getInstance().supportsConfiguratorPage(getContainer().getTaskPage().getSelectedTaskType()))
        {
            // Skip settings page (not supported by task type)
            return getNextPage(nextPage);
        }
        return nextPage;
    }

    @Override
    public IWizardPage getPreviousPage(@NotNull IWizardPage page) {
        IWizardPage prevPage = super.getPreviousPage(page);
        if (prevPage instanceof TaskConfigurationWizardPageSettings &&
            !TaskUIRegistry.getInstance().supportsConfiguratorPage(getContainer().getTaskPage().getSelectedTaskType()))
        {
            // Skip settings page (not supported by task type)
            return getPreviousPage(prevPage);
        }
        return prevPage;
    }

    @Override
    public boolean canFinish() {
        if (isCurrentTaskSaved()) {
            TaskConfigurationWizardPageTask taskPage = getContainer().getTaskPage();
            return taskPage == null || taskPage.isPageComplete();
        }
        for (IWizardPage page : getPages()) {
            if (isPageNeedsCompletion(page) && isPageValid(page) && !page.isPageComplete()) {
                return false;
            }
        }
        TaskConfigurationWizardPageTask taskPage = getContainer().getTaskPage();
        return taskPage == null || taskPage.isPageComplete();
    }

    protected boolean isPageNeedsCompletion(@NotNull IWizardPage page) {
        if (page instanceof TaskConfigurationWizardPageTask) {
            return false;
        }
        return !(page instanceof IWizardPageNavigable pageNavigable) || pageNavigable.isPageApplicable();
    }

    @Override
    public boolean performFinish() {
        if (currentTask != null && !currentTask.isTemporary()) {
            if (!saveTask()) {
                return false;
            }
        }

        if (isRunTaskOnFinish()) {
            return runTask();
        }

        return true;
    }

    protected boolean runTask() {
        try {
            DBTTask task = getCurrentTask();
            if (task == null) {
                task = getProject().getTaskManager().createTemporaryTask(getTaskType(), getWindowTitle());
                saveConfigurationToTask(task);
            }
            // Run task thru task manager
            // Pass executor to visualize task progress in UI
            TaskWizardExecutor executor = new TaskWizardExecutor(getRunnableContext(), task, log, System.out);
            if (getCurrentTask() == null) {
                // Execute directly in wizard
                executor.executeTask();
            } else {
                task.getProject().getTaskManager().scheduleTask(task, executor);
            }
        } catch (DBException e) {
            DBWorkbench.getPlatformUI().showError(TaskUIMessages.task_run_error_title, e.getMessage(), e);
            return false;
        }
        return true;
    }

    protected boolean isPageValid(@NotNull IWizardPage page) {
        return true;
    }

    boolean saveTask() {
        TaskConfigurationWizardPageTask taskPage = getContainer().getTaskPage();
        if (taskPage != null && !taskPage.isPageComplete()) {
            return false;
        }
        IWizardPage currentPage = getContainer().getCurrentPage();
        // Save current page settings
        if (currentPage instanceof IWizardPageActive) {
            ((IWizardPageActive) currentPage).deactivatePage();
            ((IWizardPageActive) currentPage).activatePage();
        }
        // Save task
        DBTTask currentTask = getCurrentTask();
        if (currentTask == null || currentTask.isTemporary()) {
            // Create new task
            DBTTaskType taskType = getTaskType();
            if (taskType == null) {
                DBWorkbench.getPlatformUI().showError(
                    TaskUIMessages.task_type_missing_title, NLS.bind(TaskUIMessages.task_type_missing_message, getTaskTypeId()));
                return false;
            }
            EditTaskConfigurationDialog dialog = new EditTaskConfigurationDialog(
                getContainer().getShell(),
                getProject(),
                taskType,
                currentTask != null ? currentTask.getMaxExecutionTime() : Duration.ZERO
            );
            if (dialog.open() == IDialogConstants.OK_ID) {
                setCurrentTask(currentTask = dialog.getTask());
            } else {
                return false;
            }
        } else {
            if (taskPage != null) {
                taskPage.saveSettings();
            }
        }
        DBTTask theTask = currentTask;
        return saveConfigurationToTask(theTask);
    }

    protected boolean saveConfigurationToTask(DBTTask theTask) {
        try {
            Map<String, Object> state = new LinkedHashMap<>();
            saveTaskState(getRunnableContext(), theTask, state);

            DBTTaskContext context = getTaskContext();
            if (context != null) {
                DBTaskUtils.saveTaskContext(state, context);
            }
            if (theTask.getType().supportsVariables()) {
                DBTaskUtils.setVariables(state, getTaskVariables());
                if (promptVariables) {
                    state.put(DBTaskUtils.TASK_PROMPT_VARIABLES, true);
                }
            }
            theTask.setProperties(state);

            theTask.getProject().getTaskManager().updateTaskConfiguration(theTask);
        } catch (DBException e) {
            DBWorkbench.getPlatformUI().showError(TaskUIMessages.task_save_error_title, TaskUIMessages.task_save_error_message, e);
            return false;
        }
        return true;
    }

    public void createTaskActions(@NotNull Composite parent) {
        if (!DBWorkbench.getPlatform().getWorkspace().hasRealmPermission(RMConstants.PERMISSION_DATABASE_DEVELOPER)) {
            return;
        }

        ((GridLayout) parent.getLayout()).numColumns++;
        ToolBar toolBar = new ToolBar(parent, SWT.FLAT | SWT.HORIZONTAL);
        toolBar.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_END));
        createTaskViewButton(toolBar);
        createVariablesButton(toolBar);
        createActionButtons(toolBar);
    }

    private static void createTaskViewButton(@NotNull ToolBar parent) {
        IViewDescriptor descriptor = PlatformUI.getWorkbench().getViewRegistry().find(TASKS_VIEW_ID);
        if (descriptor == null) {
            return;
        }

        Image viewImage = descriptor.getImageDescriptor().createImage();
        ToolItem taskViewButton = UIUtils.createToolItem(
            parent,
            TaskUIMessages.task_config_wizard_link_open_tasks_view,
            viewImage,
            SelectionListener.widgetSelectedAdapter(e -> {
                try {
                    UIUtils.getActiveWorkbenchWindow().getActivePage().showView(descriptor.getId());
                } catch (PartInitException e1) {
                    DBWorkbench.getPlatformUI().showError(
                        TaskUIMessages.task_open_view_error_title, TaskUIMessages.task_open_view_error_message, e1);
                }
            })
        );
        taskViewButton.addDisposeListener(e -> viewImage.dispose());
    }

    private void createVariablesButton(@NotNull ToolBar parent) {
        if (true) {
            // Disabled, for some reason. See blame to figure out why
            return;
        }
        UIUtils.createToolItem(
            parent,
            null,
            UIIcon.SQL_VARIABLE,
            SelectionListener.widgetSelectedAdapter(e -> configureVariables())
        );
    }

    private void createActionButtons(@NotNull ToolBar parent) {
        if (actionsConfigurator == null) {
            IObjectPropertyConfigurator<?, ?> configurator = null;

            UIPropertyConfiguratorDescriptor descriptor = UIPropertyConfiguratorRegistry.getInstance()
                .getDescriptor(TaskConfigurationWIzardActionConfigurator.class.getName());
            if (descriptor != null) {
                try {
                    configurator = descriptor.createConfigurator();
                } catch (DBException e) {
                    log.debug("Error creating actions configurator", e);
                }
            }

            if (configurator instanceof TaskConfigurationWIzardActionConfigurator<?> configurator1) {
                @SuppressWarnings("unchecked")
                var actionsConfigurator = (TaskConfigurationWIzardActionConfigurator<SETTINGS>) configurator1;
                this.actionsConfigurator = actionsConfigurator;
            }
        }

        if (actionsConfigurator != null) {
            actionsConfigurator.createControl(parent, this, this::updateTaskButtons);
        }
    }

    public void createVariablesEditButton(Composite parent) {
        Composite group = UIUtils.createTitledComposite(
            parent,
            TaskUIMessages.task_config_wizard_button_variables,
            1,
            GridData.HORIZONTAL_ALIGN_BEGINNING | GridData.VERTICAL_ALIGN_BEGINNING
        );
        UIUtils.createDialogButton(
            group,
            TaskUIMessages.task_config_wizard_button_variables_configure,
            SelectionListener.widgetSelectedAdapter(e -> configureVariables()));
        final Button promptTaskVariablesCheckbox = UIUtils.createCheckbox(
            group,
            TaskUIMessages.task_config_wizard_button_variables_prompt,
            TaskUIMessages.task_config_wizard_button_variables_prompt_tip,
            currentTask != null && CommonUtils.toBoolean(currentTask.getProperties().get(DBTaskUtils.TASK_PROMPT_VARIABLES)),
            1
        );
        promptTaskVariablesCheckbox.addSelectionListener(SelectionListener.widgetSelectedAdapter(e ->
            promptVariables = promptTaskVariablesCheckbox.getSelection()));
        promptTaskVariablesCheckbox.notifyListeners(SWT.Selection, new Event());
    }

    private void configureVariables() {
        Map<String, Object> variables = getTaskVariables();
        EditTaskVariablesDialog dialog = new EditTaskVariablesDialog(getContainer().getShell(), Map.of(currentTask, variables));
        if (dialog.open() == IDialogConstants.OK_ID) {
            this.variables = dialog.getVariables(currentTask);
        }
    }

    protected Map<String, Object> getTaskVariables() {
        if (variables == null) {
            if (currentTask != null) {
                variables = DBTaskUtils.getVariables(currentTask);
            } else {
                variables = new LinkedHashMap<>();
            }
        }
        return variables;
    }

    public DBTTaskContext getTaskContext() {
        if (taskContext == null) {
            if (currentTask != null) {
                taskContext = DBTaskUtils.loadTaskContext(currentTask.getProperties());
            }
        }
        return taskContext;
    }

    protected void saveTaskContext(DBCExecutionContext executionContext) {
        taskContext = DBTaskUtils.extractContext(executionContext);
    }

    void enableTaskButtons(boolean enable) {
        if (actionsConfigurator != null) {
            actionsConfigurator.enableActions(enable);
        }
        if (enable) {
            updateTaskButtons();
        }
    }

    public void updateTaskButtons() {
        if (actionsConfigurator != null) {
            actionsConfigurator.updateActions();
        }
    }

    @Override
    public IWizardPage getStartingPage() {
        IWizardPage startingPage = super.getStartingPage();
        if (getContainer().isEditMode()) {
            // Start from second page for task editor
            return getNextPage(startingPage);
        }
        return startingPage;
    }

    public void onWizardActivation() {

    }

    @NotNull
    public TaskConfigurationWizardDialog createWizardDialog(
        @NotNull IWorkbenchWindow window,
        @NotNull IStructuredSelection selection,
        @NotNull Map<String, Object> options
    ) {
        return new TaskConfigurationWizardDialog(window, this, selection, options);
    }
}
