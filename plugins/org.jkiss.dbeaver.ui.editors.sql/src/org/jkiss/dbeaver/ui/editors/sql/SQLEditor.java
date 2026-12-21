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
package org.jkiss.dbeaver.ui.editors.sql;

import org.eclipse.core.commands.ExecutionEvent;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.commands.IExecutionListener;
import org.eclipse.core.commands.IExecutionListenerWithChecks;
import org.eclipse.core.commands.NotEnabledException;
import org.eclipse.core.commands.NotHandledException;
import org.eclipse.core.commands.common.NotDefinedException;
import org.eclipse.core.filesystem.EFS;
import org.eclipse.core.filesystem.IFileStore;
import org.eclipse.core.resources.*;
import org.eclipse.core.runtime.*;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.action.*;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.preference.IPreferenceStore;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.text.*;
import org.eclipse.jface.text.source.ISourceViewer;
import org.eclipse.jface.text.source.SourceViewer;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.*;
import org.eclipse.swt.events.*;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.*;
import org.eclipse.ui.actions.CompoundContributionItem;
import org.eclipse.ui.commands.ICommandService;
import org.eclipse.ui.handlers.HandlerUtil;
import org.eclipse.ui.ide.FileStoreEditorInput;
import org.eclipse.ui.internal.WorkbenchMessages;
import org.eclipse.ui.menus.IMenuService;
import org.eclipse.ui.part.FileEditorInput;
import org.eclipse.ui.progress.UIJob;
import org.eclipse.ui.texteditor.*;
import org.eclipse.ui.texteditor.rulers.IColumnSupport;
import org.eclipse.ui.texteditor.rulers.RulerColumnDescriptor;
import org.eclipse.ui.texteditor.rulers.RulerColumnRegistry;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.ModelPreferences.SeparateConnectionBehavior;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.app.DBPPlatformDesktop;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.app.DBPWorkspaceDesktop;
import org.jkiss.dbeaver.model.data.resultset.DBCSmartTransactionManager;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.exec.output.DBCOutputSeverity;
import org.jkiss.dbeaver.model.exec.output.DBCOutputWriter;
import org.jkiss.dbeaver.model.exec.output.DBCServerOutputReader;
import org.jkiss.dbeaver.model.exec.plan.DBCPlan;
import org.jkiss.dbeaver.model.exec.plan.DBCQueryPlanner;
import org.jkiss.dbeaver.model.exec.plan.DBCQueryPlannerConfiguration;
import org.jkiss.dbeaver.model.impl.DefaultServerOutputReader;
import org.jkiss.dbeaver.model.impl.sql.BasicSQLDialect;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.navigator.NavigatorResources;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.qm.QMTransactionState;
import org.jkiss.dbeaver.model.qm.QMUtils;
import org.jkiss.dbeaver.model.rm.RMConstants;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressListener;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableWithProgress;
import org.jkiss.dbeaver.model.sql.*;
import org.jkiss.dbeaver.model.sql.semantics.SQLObjectOperationRecognizer;
import org.jkiss.dbeaver.model.struct.DBSInstance;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectState;
import org.jkiss.dbeaver.registry.ApplicationPolicyProvider;
import org.jkiss.dbeaver.registry.confirmation.ConfirmationConstants;
import org.jkiss.dbeaver.runtime.DBInterruptedException;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.jobs.DataSourceMonitorJob;
import org.jkiss.dbeaver.runtime.ui.DBPPlatformUI;
import org.jkiss.dbeaver.runtime.ui.UIServiceConnections;
import org.jkiss.dbeaver.runtime.ui.UIServiceSystemAgent;
import org.jkiss.dbeaver.ui.*;
import org.jkiss.dbeaver.ui.actions.datasource.DataSourceToolbarUtils;
import org.jkiss.dbeaver.ui.contentassist.ContentAssistUtils.ProposalActivationKey;
import org.jkiss.dbeaver.ui.controls.*;
import org.jkiss.dbeaver.ui.controls.resultset.*;
import org.jkiss.dbeaver.ui.css.CSSUtils;
import org.jkiss.dbeaver.ui.dialogs.ConfirmationDialog;
import org.jkiss.dbeaver.ui.dialogs.EnterNameDialog;
import org.jkiss.dbeaver.ui.editors.*;
import org.jkiss.dbeaver.ui.editors.sql.addins.SQLEditorAddIn;
import org.jkiss.dbeaver.ui.editors.sql.addins.SQLEditorAddInDescriptor;
import org.jkiss.dbeaver.ui.editors.sql.addins.SQLEditorAddInsRegistry;
import org.jkiss.dbeaver.ui.editors.sql.commands.MultipleResultsPerTabMenuContribution;
import org.jkiss.dbeaver.ui.editors.sql.execute.SQLQueryJob;
import org.jkiss.dbeaver.ui.editors.sql.handlers.SQLEditorHandlerDetachResultsPanel;
import org.jkiss.dbeaver.ui.editors.sql.handlers.SQLEditorHandlerPlaceExtraPanels;
import org.jkiss.dbeaver.ui.editors.sql.handlers.SQLEditorVariablesResolver;
import org.jkiss.dbeaver.ui.editors.sql.handlers.SQLNavigatorContext;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorActivator;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;
import org.jkiss.dbeaver.ui.editors.sql.log.SQLLogPanel;
import org.jkiss.dbeaver.ui.editors.sql.plan.ExplainPlanViewer;
import org.jkiss.dbeaver.ui.editors.sql.registry.SQLPresentationDescriptor;
import org.jkiss.dbeaver.ui.editors.sql.registry.SQLPresentationPanelDescriptor;
import org.jkiss.dbeaver.ui.editors.sql.registry.SQLPresentationRegistry;
import org.jkiss.dbeaver.ui.editors.sql.scripts.ScriptsHandlerImpl;
import org.jkiss.dbeaver.ui.editors.sql.suggestion.SQLSuggestionTextPainter;
import org.jkiss.dbeaver.ui.editors.sql.syntax.SQLEditorCompletionContext;
import org.jkiss.dbeaver.ui.editors.sql.variables.AssignVariableAction;
import org.jkiss.dbeaver.ui.editors.sql.variables.SQLVariablesPanel;
import org.jkiss.dbeaver.ui.editors.text.DynamicFindReplaceTarget;
import org.jkiss.dbeaver.ui.editors.text.ScriptPositionColumn;
import org.jkiss.dbeaver.ui.navigator.INavigatorModelView;
import org.jkiss.dbeaver.utils.*;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;
import org.jkiss.utils.IOUtils;
import org.jkiss.utils.StringUtils;

import java.io.*;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SQL Executor
 */
public class SQLEditor extends SQLEditorBase implements
    IDataSourceContainerUpdate,
    DBPEventListener,
    ISaveablePart2,
    DBPDataSourceTask,
    DBPDataSourceAcquirer,
    IResultSetProvider,
    DBCSmartTransactionManager,
    IStatefulEditor
{
    private static final IStatus CANCEL_LARGE_SCRIPT_OPEN_STATUS = new Status(
        IStatus.CANCEL,
        SQLEditorActivator.PLUGIN_ID,
        IStatus.CANCEL,
        SQLEditorMessages.sql_editor_large_file_open_cancelled,
        null
    );

    private static final long SCRIPT_UI_UPDATE_PERIOD = 100;
    private static final int MAX_QUERY_PREVIEW_LENGTH = 8192;
    static final String NOTIFICATION_SQL_METADATA_REFRESH = "sql.metadata.refresh";

    private static final String PANEL_ITEM_PREFIX = "SQLPanelToggle:";
    private static final String EMBEDDED_BINDING_PREFIX = "-- CONNECTION: ";
    private static final Pattern EMBEDDED_BINDING_PREFIX_PATTERN = Pattern.compile("--\\s*CONNECTION:\\s*(.+)", Pattern.CASE_INSENSITIVE);

    static final Image IMG_DATA_GRID = DBeaverIcons.getImage(UIIcon.SQL_PAGE_DATA_GRID);
    static final Image IMG_DATA_GRID_LOCKED = DBeaverIcons.getImage(UIIcon.SQL_PAGE_DATA_GRID_LOCKED);
    private static final Image IMG_EXPLAIN_PLAN = DBeaverIcons.getImage(UIIcon.SQL_PAGE_EXPLAIN_PLAN);
    private static final Image IMG_LOG = DBeaverIcons.getImage(UIIcon.SQL_PAGE_LOG);
    private static final Image IMG_VARIABLES = DBeaverIcons.getImage(UIIcon.SQL_VARIABLE);
    private static final Image IMG_OUTPUT = DBeaverIcons.getImage(UIIcon.SQL_PAGE_OUTPUT);
    private static final Image IMG_OUTPUT_ALERT = DBeaverIcons.getImage(UIIcon.SQL_PAGE_OUTPUT_ALERT);

    private static final String SIDE_TOP_TOOLBAR_CONTRIBUTION_ID = "toolbar:org.jkiss.dbeaver.ui.editors.sql.toolbar.side.top";
    private static final String SIDE_BOTTOM_TOOLBAR_CONTRIBUTION_ID = "toolbar:org.jkiss.dbeaver.ui.editors.sql.toolbar.side.bottom";

    private static final String MULTIPLE_RESULTS_PER_TAB_PROPERTY = "org.jkiss.dbeaver.ui.editors.sql.multipleResultsPerTab.isEnabled";

    private static final QualifiedName MULTIPLE_RESULTS_PER_TAB_PROP_NAME = new QualifiedName(
        SQLEditorActivator.PLUGIN_ID, MULTIPLE_RESULTS_PER_TAB_PROPERTY
    );

    public static final String VIEW_PART_PROP_NAME = "org.jkiss.dbeaver.ui.editors.sql.SQLEditor";
    private static final String FOCUS_TRACKING_KEY = "org.jkiss.dbeaver.ui.editors.sql.focusTracking";

    public static final String DEFAULT_TITLE_PATTERN = "<${" + SQLPreferenceConstants.VAR_CONNECTION_NAME + "}> ${"
        + SQLPreferenceConstants.VAR_FILE_NAME + "}";
    public static final String DEFAULT_SCRIPT_FILE_NAME = "Script";

    private static final EditorPartContextualProperty multipleResultsPerTabProperty = EditorPartContextualProperty.setup(
        MULTIPLE_RESULTS_PER_TAB_PROPERTY, MULTIPLE_RESULTS_PER_TAB_PROP_NAME,
        SQLPreferenceConstants.MULTIPLE_RESULTS_PER_TAB, CommonUtils.toString(false)
    );

    private static volatile TransactionStatusUpdateJob transactionStatusUpdateJob;

    static final String STATS_CATEGORY_TRANSACTION_TIMEOUT = "TransactionTimeout";
    private ResultSetOrientation resultSetOrientation = ResultSetOrientation.HORIZONTAL;
    private SashForm resultsSash;
    private Composite sqlEditorPanel;
    @Nullable
    private Composite presentationStack;
    private SashForm sqlExtraPanelSash;
    private CTabFolder sqlExtraPanelFolder;
    private ToolBarManager sqlExtraPanelToolbar;

    private CTabFolder resultTabs;
    private TabFolderReorder resultTabsReorder;
    @Nullable
    private SQLResultsDetachedWindow detachedResultsWindow;
    @Nullable
    private Control lastFocusedControl;

    private SQLLogPanel logViewer;
    private SQLEditorOutputViewer outputViewer;
    private SQLVariablesPanel variablesViewer;

    @Nullable
    private QueryProcessor curQueryProcessor;
    final List<QueryProcessor> queryProcessors = new ArrayList<>();

    private DBPDataSourceContainer dataSourceContainer;
    private DBPDataSource curDataSource;
    private volatile DBCExecutionContext isolatedExecutionContext;
    private volatile DBCExecutionContext lastExecutionContext;
    private volatile DBPContextProvider executionContextProvider;
    private SQLScriptContext globalScriptContext;
    private volatile boolean syntaxLoaded = false;
    private final FindReplaceTarget findReplaceTarget = new FindReplaceTarget();
    private final List<SQLQuery> runningQueries = new ArrayList<>();
    private QueryResultsContainer curResultsContainer;
    private DBPImage baseEditorIcon;
    private Image editorImage;
    private Image tmpImage;
    private ToolBarManager topBarMan;
    private ToolBarManager bottomBarMan;
    private VerticalFolder presentationSwitchFolder;
    @Nullable
    private SashFormLayoutSwitch resultPositionSwitch;
    private VerticalButton switchPresentationSQLButton;
    private VerticalButton[] switchPresentationExtraButtons;

    private ExtraPresentationManager extraPresentationManager;
    private final DynamicSelectionProvider dynamicSelectionProvider = new DynamicSelectionProvider();
    private final List<SQLEditorListener> listeners = new ArrayList<>();
    private final List<ServerOutputInfo> serverOutputs = new ArrayList<>();
    private ScriptAutoSaveJob scriptAutoSavejob;
    private final IExecutionListener saveCommandListener = new SaveCommandListener();
    private boolean isSaveCommandTarget;
    private boolean isResultSetAutoFocusEnabled = true;
    private boolean isShowScriptRulerOnExecution = true;
    private Boolean isDisableFetchResultSet = null;
    private boolean datasourceChanged;
    @Nullable
    private IMemento pendingWrapRestore;
    private boolean wrapOnRestore;
    private volatile boolean isPartControlInitialized = false;

    private final ArrayList<SQLEditorAddIn> addIns = new ArrayList<>();

    private SQLSuggestionTextPainter suggestionTextPainter;

    public SQLSuggestionTextPainter getSuggestionTextPainter() {
        return suggestionTextPainter;
    }

    public void removeResults(QueryResultsContainer resultsContainer, boolean removeProcessor) {
        if (resultsContainer == curResultsContainer) {
            curResultsContainer = null;
        }

        if (removeProcessor) {
            QueryProcessor queryProcessor = resultsContainer.getQueryProcessor();
            queryProcessors.remove(queryProcessor);
            if (curQueryProcessor == queryProcessor) {
                if (queryProcessors.isEmpty()) {
                    curQueryProcessor = null;
                    curResultsContainer = null;
                } else {
                    curQueryProcessor = queryProcessors.getFirst();
                    curResultsContainer = curQueryProcessor.getFirstResults();
                }
            }
        }
    }

    private static class ServerOutputInfo {
        private final DBCServerOutputReader outputReader;
        private final DBCExecutionContext executionContext;
        private final DBCExecutionResult result;

        ServerOutputInfo(DBCServerOutputReader outputReader, DBCExecutionContext executionContext, DBCExecutionResult result) {
            this.outputReader = outputReader;
            this.executionContext = executionContext;
            this.result = result;
        }
    }

    final DisposeListener resultTabDisposeListener = new DisposeListener() {
        @Override
        public void widgetDisposed(DisposeEvent e) {
            Object data = e.widget.getData();
            if (data instanceof QueryResultsContainer queryResultsContainer) {
                QueryProcessor processor = queryResultsContainer.queryProcessor;
                List<QueryResultsContainer> containers = processor.getResultContainers();
                for (int index = containers.indexOf(data) + 1; index < containers.size(); index++) {
                    QueryResultsContainer container = containers.get(index);
                    // Make sure that resultSetNumber equals to current loop index.
                    // This must be true for every container of this query processor
                    if (container.resultSetNumber == index) {
                        container.resultSetNumber--;
                    }
                }
            }
            if (resultTabs.getItemCount() == 0) {
                if (!isHideQueryText() && resultsSash.getMaximizedControl() != sqlEditorPanel) {
                    // Hide results
                    resultsSash.setMaximizedControl(sqlEditorPanel);
                }
            }
        }
    };

    public SQLEditor() {
    }

    @Override
    public String toString() {
        return "SQLEditor " + getEditorInput();
    }

    @Nullable
    Composite getPresentationStack() {
        return presentationStack;
    }

    VerticalFolder getPresentationSwitchFolder() {
        return presentationSwitchFolder;
    }

    public void setResultSetAutoFocusEnabled(boolean value) {
        isResultSetAutoFocusEnabled = value;
    }

    public boolean getShowScriptRulerOnExecution() {
        return isShowScriptRulerOnExecution;
    }

    public void setShowScriptRulerOnExecution(boolean value) {
        isShowScriptRulerOnExecution = value;
    }

    public Boolean getDisableFetchResultSet() {
        return isDisableFetchResultSet;
    }

    public void setDisableFetchResultSet(Boolean disableFetchResultSet) {
        isDisableFetchResultSet = disableFetchResultSet;
    }

    @Override
    protected String[] getKeyBindingContexts() {
        return new String[] {
            TEXT_EDITOR_CONTEXT,
            SQLEditorContributions.SQL_EDITOR_CONTEXT,
            SQLEditorContributions.SQL_EDITOR_SCRIPT_CONTEXT,
            IResultSetController.RESULTS_CONTEXT_ID,
            SQLEditorContributions.SQL_EDITOR_CONTROL_CONTEXT
        };
    }

    @Nullable
    @Override
    public DBPDataSource getDataSource() {
        DBPDataSourceContainer container = getDataSourceContainer();
        return container == null ? null : container.getDataSource();
    }

    @Nullable
    @Override
    public DBCExecutionContext getExecutionContext() {
        if (isolatedExecutionContext != null) {
            return isolatedExecutionContext;
        }
        if (executionContextProvider != null) {
            return executionContextProvider.getExecutionContext();
        }
        if (dataSourceContainer != null && !shouldUseSeparateConnection(dataSourceContainer)) {
            return DBUtils.getDefaultContext(getDataSource(), false);
        }
        return null;
    }

    protected boolean shouldUseSeparateConnection(@NotNull DBPDataSourceContainer container) {
        return SQLEditorUtils.isOpenSeparateConnection(container);
    }

    @Nullable
    @Override
    protected DBPDataSourceContainer getDataSourceContainerForSyntaxRuleReloading() {
        return dataSourceContainer;
    }

    public SQLScriptContext getGlobalScriptContext() {
        return globalScriptContext;
    }

    @Nullable
    public DBPProject getProject() {
        IFile file = EditorUtils.getFileFromInput(getEditorInput());
        return file == null ?
            DBWorkbench.getPlatform().getWorkspace().getActiveProject()
            : DBPPlatformDesktop.getInstance().getWorkspace().getProject(file.getProject());
    }

    private boolean isProjectResourceEditable() {
        if (getEditorInput() instanceof IFileEditorInput) {
            DBPProject project = this.getProject();
            return project == null || project.hasRealmPermission(RMConstants.PERMISSION_PROJECT_RESOURCE_EDIT);
        }
        return true;
    }

    @Override
    protected boolean isReadOnly() {
        return super.isReadOnly() || !this.isProjectResourceEditable();
    }

    @Override
    public boolean isEditable() {
        return super.isEditable() && this.isProjectResourceEditable();
    }

    @Nullable
    @Override
    public int[] getCurrentLines() {
        synchronized (runningQueries) {
            IDocument document = getDocument();
            if (document == null || runningQueries.isEmpty()) {
                return null;
            }
            List<Integer> lines = new ArrayList<>(runningQueries.size() * 2);
            for (SQLQuery statementInfo : runningQueries) {
                try {
                    int firstLine = document.getLineOfOffset(statementInfo.getOffset());
                    int lastLine = document.getLineOfOffset(statementInfo.getOffset() + statementInfo.getLength());
                    for (int k = firstLine; k <= lastLine; k++) {
                        lines.add(k);
                    }
                } catch (BadLocationException e) {
                    // ignore - this may happen if SQL was edited after execution start
                }
            }
            if (lines.isEmpty()) {
                return null;
            }
            int[] results = new int[lines.size()];
            for (int i = 0; i < lines.size(); i++) {
                results[i] = lines.get(i);
            }
            return results;
        }
    }

    @Nullable
    @Override
    public DBPDataSourceContainer getDataSourceContainer() {
        return dataSourceContainer;
    }

    @Override
    public boolean setDataSourceContainer(@Nullable DBPDataSourceContainer container) {
        if (container == dataSourceContainer) {
            return false;
        }
        if (!datasourceChanged && curDataSource != null) {
            datasourceChanged = true;
        }

        // Release ds container
        releaseContainer();
        closeAllJobs();

        dataSourceContainer = container;
        if (dataSourceContainer != null) {
            dataSourceContainer.getPreferenceStore().addPropertyChangeListener(this);
            dataSourceContainer.getRegistry().addDataSourceListener(this);
        }
        IEditorInput input = getEditorInput();
        if (input != null) {
            DBPDataSourceContainer savedContainer = EditorUtils.getInputDataSource(input);
            if (savedContainer != container) {
                // Container was changed. Reset context provider and update input settings
                DBCExecutionContext newExecutionContext = DBUtils.getDefaultContext(container, false);
                EditorUtils.setInputDataSource(input, new SQLNavigatorContext(container, newExecutionContext));
                this.executionContextProvider = null;
            } else {
                DBCExecutionContext iec = EditorUtils.getInputExecutionContext(input);
                if (iec != null) {
                    this.executionContextProvider = () -> iec;
                }
            }

            IFile file = EditorUtils.getFileFromInput(input);
            if (file != null && dataSourceContainer != null) {
                NavigatorResources.refreshNavigatorResource(dataSourceContainer.getProject(), file, container);
            } else {
                // FIXME: this is a hack. We can't fire event on resource change so editor's state won't be updated in UI.
                // FIXME: To update main toolbar and other controls we hade and show this editor
                IWorkbenchPage page = getSite().getPage();
                if (page != null) {
                    for (IEditorReference er : page.getEditorReferences()) {
                        if (er.getEditor(false) == this) {
                            page.hideEditor(er);
                            page.showEditor(er);
                            break;
                        }
                    }
                }
                //page.activate(this);
            }
        }

        boolean connect = container != null && container.getPreferenceStore().getBoolean(SQLPreferenceConstants.EDITOR_CONNECT_ON_ACTIVATE);
        checkConnected(connect, status -> UIUtils.asyncExec(() -> {
            if (!status.isOK()) {
                DBWorkbench.getPlatformUI().showError(
                    SQLEditorMessages.sql_editor_connect_error_title,
                    NLS.bind(SQLEditorMessages.sql_editor_connect_error_message, container.getName()), status);
            }
            //            setFocus();
        }));
        setPartName(getEditorName());

        fireDataSourceChange();

        if (dataSourceContainer != null) {
            dataSourceContainer.acquire(this);
        }

        if (SQLEditorBase.isWriteEmbeddedBinding()) {
            // Patch connection reference
            UIUtils.syncExec(this::embedDataSourceAssociation);
        }

        return true;
    }

    private boolean updateDataSourceContainer() {
        DBPDataSourceContainer inputDataSource =
            SQLEditorUtils.isAttachScriptsToConnections()
                ? defineContainer()
                : null;
        return setDataSourceContainer(inputDataSource);
    }

    private enum DataSourceBindingOperation {
        USE_AND_REMEMBER(true, true),
        USE_NOW(true, false),
        CANCEL_AND_REMEMBER(false, true),
        CANCEL_NOW(false, false);

        public final boolean use;
        public final boolean saveChoice;

        DataSourceBindingOperation(boolean use, boolean saveChoice) {
            this.use = use;
            this.saveChoice = saveChoice;
        }
    }

    @NotNull
    private DataSourceBindingOperation decideOnDataSourceBindingOperation(@NotNull DataSourceBindingInfo bindingInfo) {
        DataSourceBindingOperation result;
        if (SQLEditorBase.isConfirmReadEmbeddedBinding()) {
            DBPPlatformUI.UserChoiceResponse confirmReadResponse = DBWorkbench.getPlatformUI().showUserChoice(
                SQLEditorMessages.sql_editor_confirm_binding_read_confirmation_title,
                SQLEditorMessages.sql_editor_confirm_binding_read_confirmation_question + "\n\n" + bindingInfo.specText(),
                List.of(
                    SQLEditorMessages.sql_editor_confirm_binding_read_confirmation_yes,
                    SQLEditorMessages.sql_editor_confirm_binding_read_confirmation_no
                ),
                List.of(SQLEditorMessages.sql_editor_confirm_binding_read_confirmation_remember), 1, 1
            );
            boolean useBindingInfo = confirmReadResponse.choiceIndex == 0;
            boolean dontAskAnymore = confirmReadResponse.forAllChoiceIndex != null && confirmReadResponse.forAllChoiceIndex.equals(0);
            if (useBindingInfo) {
                if (dontAskAnymore) {
                    DBPPlatformUI.UserChoiceResponse ensureResponse = DBWorkbench.getPlatformUI().showUserChoice(
                        SQLEditorMessages.sql_editor_confirm_binding_read_ensure_title,
                        SQLEditorMessages.sql_editor_confirm_binding_read_ensure_question,
                        List.of(
                            SQLEditorMessages.sql_editor_confirm_binding_read_ensure_yes,
                            SQLEditorMessages.sql_editor_confirm_binding_read_ensure_just_now,
                            SQLEditorMessages.sql_editor_confirm_binding_read_ensure_cancel
                        ),
                        Collections.emptyList(), 2, 2
                    );
                    result = switch (ensureResponse.choiceIndex) {
                        case 0 -> DataSourceBindingOperation.USE_AND_REMEMBER;
                        case 1 -> DataSourceBindingOperation.USE_NOW;
                        case 2 -> DataSourceBindingOperation.CANCEL_NOW;
                        default -> throw new UnsupportedOperationException("Unexpected operation index " + ensureResponse.choiceIndex);
                    };
                } else {
                    result = DataSourceBindingOperation.USE_NOW;
                }
            } else {
                result = dontAskAnymore ? DataSourceBindingOperation.CANCEL_AND_REMEMBER : DataSourceBindingOperation.CANCEL_NOW;
            }
        } else {
            result = DataSourceBindingOperation.USE_NOW;
        }
        return result;
    }

    @Nullable
    private DBPDataSourceContainer defineContainer() {
        // obtain what is already associated
        DBPDataSourceContainer inputDataSource = EditorUtils.getInputDataSource(getEditorInput());
        if (inputDataSource == null) {
            // No datasource. Try to get one from active part
            IWorkbenchPart activePart = getSite().getWorkbenchWindow().getActivePage().getActivePart();
            if (activePart != this && activePart instanceof DBPDataSourceContainerProvider dsp) {
                inputDataSource = dsp.getDataSourceContainer();
            }
        }
        if (SQLEditorBase.isReadEmbeddedBinding()) {
            // Try to get datasource from contents (always, no matter what )
            DataSourceBindingInfo bindingInfo = getDataSourceFromContent();
            // if embedded one should be created or is different from the already associated, we are going to change it
            if (bindingInfo != null && (
                !bindingInfo.dataSourceSupplier().foundExisting() || bindingInfo.dataSourceSupplier().supplier().get() != inputDataSource
            )) {
                // Ask for confirmation due to security reasons like potential RCE (dbeaver/pro#9973)
                DataSourceBindingOperation op = this.decideOnDataSourceBindingOperation(bindingInfo);
                if (op.use) {
                    inputDataSource = bindingInfo.dataSourceSupplier().supplier().get();
                }
                if (op.saveChoice) {
                    DBPPreferenceStore prefStore = DBWorkbench.getPlatform().getPreferenceStore();
                    prefStore.setValue(SQLPreferenceConstants.SCRIPT_BIND_EMBEDDED_READ, op.use);
                    prefStore.setValue(SQLPreferenceConstants.SCRIPT_BIND_EMBEDDED_READ_CONFIRM, false);
                }
            }
        }
        return inputDataSource;
    }

    private void updateExecutionContext(Runnable onSuccess) {
        if (dataSourceContainer == null) {
            releaseExecutionContext();
        } else {
            // Get/open context
            final DBPDataSource dataSource = dataSourceContainer.getDataSource();
            if (dataSource == null) {
                releaseExecutionContext();
            } else if (curDataSource != dataSource) {
                // Datasource was changed or instance was changed (PG)
                releaseExecutionContext();
                curDataSource = dataSource;
                if (executionContextProvider == null) {
                    DBPDataSourceContainer container = dataSource.getContainer();
                    if (shouldUseSeparateConnection(container)) {
                        initSeparateConnection(dataSource, onSuccess, true);
                    } else {
                        if (onSuccess != null) {
                            onSuccess.run();
                        }
                    }
                }
            }
        }
        UIUtils.asyncExec(() -> fireDataSourceChanged(null));
    }

    @Nullable
    DBCExecutionContext awaitExecutionContext(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (!UIUtils.isUIThread()) {
            // The reconnect notification may still be queued on the UI thread. Schedule the context job before joining it.
            UIUtils.syncExec(() -> updateExecutionContext(null));
            try {
                Job.getJobManager().join(this, monitor.getNestedMonitor());
            } catch (InterruptedException | OperationCanceledException e) {
                throw new DBInterruptedException("Waiting for SQL editor connection was canceled", e);
            }
        }
        return getExecutionContext();
    }

    private void initSeparateConnection(@NotNull DBPDataSource dataSource, @Nullable Runnable onSuccess, boolean readDefaultsFromInstance) {
        final OpenContextJob job = new OpenContextJob(dataSource, onSuccess, readDefaultsFromInstance);
        job.schedule();
    }

    @NotNull
    protected DBSInstance resolveIsolatedContextInstance(@NotNull DBPDataSource dataSource) throws DBException {
        DBSInstance dsInstance = dataSource.getDefaultInstance();
        String[] contextDefaults = isRestoreActiveSchemaFromScript() ?
            EditorUtils.getInputContextDefaults(dataSource.getContainer(), getEditorInput()) : null;
        if (!ArrayUtils.isEmpty(contextDefaults) && contextDefaults[0] != null) {
            DBSInstance selectedInstance = DBUtils.findObject(dataSource.getAvailableInstances(), contextDefaults[0]);
            if (selectedInstance != null) {
                dsInstance = selectedInstance;
            }
        }
        return dsInstance;
    }

    private void releaseExecutionContext() {
        if (isolatedExecutionContext != null && isolatedExecutionContext.isConnected()) {
            // Close context in separate job (otherwise it can block UI)
            new CloseContextJob(isolatedExecutionContext).schedule();
        }
        isolatedExecutionContext = null;
        curDataSource = null;
    }

    private void releaseContainer() {
        releaseExecutionContext();

        if (dataSourceContainer != null) {
            dataSourceContainer.getPreferenceStore().removePropertyChangeListener(this);
            dataSourceContainer.getRegistry().removeDataSourceListener(this);
            dataSourceContainer.release(this);
            dataSourceContainer = null;
        }
    }

    private record DataSourceBindingInfo(
        @NotNull String specText,
        @NotNull DataSourceUtils.BySpecInfo dataSourceSupplier
    ) {
    }

    @Nullable
    private DataSourceBindingInfo getDataSourceFromContent() {

        DBPProject project = getProject();
        IDocument document = getDocument();
        if (project == null || document == null || document.getNumberOfLines() == 0) {
            return null;
        }

        try {
            IRegion region = document.getLineInformation(0);
            String line = document.get(region.getOffset(), region.getLength());
            Matcher matcher = EMBEDDED_BINDING_PREFIX_PATTERN.matcher(line);
            if (matcher.matches()) {
                String connSpec = matcher.group(1).trim();
                if (!CommonUtils.isEmpty(connSpec)) {
                    final DataSourceUtils.BySpecInfo dataSourceSupplier = DataSourceUtils.getDataSourceSupplierBySpec(
                        project,
                        connSpec,
                        null,
                        true,
                        false
                    );
                    if (dataSourceSupplier != null) {
                        return new DataSourceBindingInfo(connSpec, dataSourceSupplier);
                    }
                }
            }

        } catch (Throwable e) {
            log.debug("Error extracting datasource info from script's content", e);
        }

        return null;
    }

    private void embedDataSourceAssociation() {
        DataSourceBindingInfo existingInfo = this.getDataSourceFromContent();
        if (existingInfo != null &&
            existingInfo.dataSourceSupplier().foundExisting() &&
            existingInfo.dataSourceSupplier().supplier().get() == dataSourceContainer) {
            return;
        }
        IDocument document = getDocument();
        if (document == null) {
            log.error("Document is null");
            return;
        }

        try {
            int totalLines = document.getNumberOfLines();
            IRegion region = null;
            if (totalLines > 0) {
                region = document.getLineInformation(0);
                String line = document.get(region.getOffset(), region.getLength());
                Matcher matcher = EMBEDDED_BINDING_PREFIX_PATTERN.matcher(line);
                if (!matcher.matches()) {
                    // Update existing association
                    region = null;
                }
            }

            if (dataSourceContainer == null) {
                if (region == null) {
                    return;
                }
                // Remove connection association
                document.replace(region.getOffset(), region.getLength(), "");
            } else {
                SQLScriptBindingType bindingType = SQLScriptBindingType.valueOf(DBWorkbench.getPlatform().getPreferenceStore()
                    .getString(SQLPreferenceConstants.SCRIPT_BIND_COMMENT_TYPE));

                StringBuilder assocSpecLine = new StringBuilder(EMBEDDED_BINDING_PREFIX);
                bindingType.appendSpec(dataSourceContainer, assocSpecLine);
                assocSpecLine.append(GeneralUtils.getDefaultLineSeparator());

                if (region != null) {
                    // Remove connection association
                    document.replace(region.getOffset(), region.getLength(), assocSpecLine.toString());
                } else {
                    document.replace(0, 0, assocSpecLine.toString());
                }
            }
        } catch (Throwable e) {
            log.debug("Error extracting datasource info from script's content", e);
        }

        UIUtils.asyncExec(() -> {
            TextViewer textViewer = getTextViewer();
            if (textViewer != null) {
                textViewer.refresh();
            }
        });
    }

    public void addListener(SQLEditorListener listener) {
        synchronized (listeners) {
            listeners.add(listener);
        }
    }

    public void removeListener(SQLEditorListener listener) {
        synchronized (listeners) {
            listeners.remove(listener);
        }
    }

    @Override
    public boolean isActiveTask() {
        return getTotalQueryRunning() > 0;
    }

    @NotNull
    @Override
    public SQLDialect getSQLDialect() {
        DBPDataSource dataSource = getDataSource();
        if (dataSource != null) {
            return dataSource.getSQLDialect();
        }
        if (dataSourceContainer == null) {
            return BasicSQLDialect.INSTANCE;
        }
        SQLDialectMetadata scriptDialect = dataSourceContainer.getScriptDialect();
        try {
            return scriptDialect.createInstance();
        } catch (DBException e) {
            log.warn(String.format("Can't create sql dialect for %s:%s", scriptDialect.getId(), scriptDialect.getLabel()));
        }
        return BasicSQLDialect.INSTANCE;
    }

    @Override
    public boolean isSmartAutoCommit() {
        DBPDataSourceContainer container = this.getDataSourceContainer();
        if (container == null) {
            DBPDataSource dataSource = getDataSource();
            if (dataSource != null) {
                container = dataSource.getContainer();
            }
        }
        if (container != null) {
            DBPPreferenceStore preferenceStore = container.getPreferenceStore();
            // First check current data source settings
            if (preferenceStore.contains(ModelPreferences.TRANSACTIONS_SMART_COMMIT)) {
                return preferenceStore.getBoolean(ModelPreferences.TRANSACTIONS_SMART_COMMIT);
            } else {
                return container.getConnectionConfiguration().getConnectionType().isSmartCommit();
            }
        }
        return DBWorkbench.getPlatform().getPreferenceStore().getBoolean(ModelPreferences.TRANSACTIONS_SMART_COMMIT);
    }

    @Override
    public boolean isFoldingEnabled() {
        return SQLEditorUtils.isSQLSyntaxParserEnabled(getEditorInput())
            && getActivePreferenceStore().getBoolean(SQLPreferenceConstants.FOLDING_ENABLED);
    }

    @Override
    public void setSmartAutoCommit(boolean smartAutoCommit) {
        getActivePreferenceStore().setValue(ModelPreferences.TRANSACTIONS_SMART_COMMIT, smartAutoCommit);
        try {
            getActivePreferenceStore().save();
        } catch (IOException e) {
            log.error("Error saving smart auto-commit option", e);
        }
    }

    public void refreshActions() {
        // Redraw toolbar to refresh action sets
        this.updateMultipleResultsPerTabToolItem();
        if (topBarMan != null && topBarMan.getControl() instanceof ToolBar topBar) {
            //CSSUtils.refreshConnectionTypeToolbar(topBar);
        }
        if (bottomBarMan != null && bottomBarMan.getControl() instanceof ToolBar bottomBar) {
            //CSSUtils.refreshConnectionTypeToolbar(bottomBar);
        }
        MultipleResultsPerTabMenuContribution.syncWithEditor(this);
    }

    private class OpenContextJob extends AbstractJob {
        private final DBPDataSource dataSource;
        private final Runnable onSuccess;
        private Throwable error;
        private final boolean readDefaultsFromInstance;

        OpenContextJob(DBPDataSource dataSource, Runnable onSuccess, boolean readDefaultsFromInstance) {
            super("Open connection to " + dataSource.getContainer().getName());
            this.dataSource = dataSource;
            this.onSuccess = onSuccess;
            this.readDefaultsFromInstance = readDefaultsFromInstance;
            setUser(true);
        }

        @Override
        public boolean belongsTo(@Nullable Object family) {
            if (family == this || family == SQLEditor.this || family == dataSourceContainer) {
                return true;
            }
            return super.belongsTo(family);
        }

        @NotNull
        @Override
        protected IStatus run(@NotNull DBRProgressMonitor monitor) {
            monitor.beginTask("Open SQLEditor isolated connection", 1);
            try {
                DBSInstance instance = resolveIsolatedContextInstance(dataSource);
                String title = "SQLEditor <" + getEditorInput().getName() + ">";
                monitor.subTask("Open context " + title);
                DBCExecutionContext newContext = instance.openIsolatedContext(monitor, title, instance.getDefaultContext(monitor, false));
                // Set context defaults
                String[] contextDefaultNames = null;
                if (readDefaultsFromInstance && datasourceChanged) {
                    DBCExecutionContext defaultContext = DBUtils.getDefaultContext(instance, false);
                    if (defaultContext != null) {
                        DBCExecutionContextDefaults<?, ?> contextDefaultsDB = defaultContext.getContextDefaults();
                        if (contextDefaultsDB != null) {
                            contextDefaultNames = new String[2];
                            contextDefaultNames[0] = contextDefaultsDB.getDefaultCatalog() != null ?
                                contextDefaultsDB.getDefaultCatalog().getName() : null;
                            contextDefaultNames[1] = contextDefaultsDB.getDefaultSchema() != null ?
                                contextDefaultsDB.getDefaultSchema().getName() : null;
                        }
                    }
                }
                if (contextDefaultNames == null) {
                    contextDefaultNames = isRestoreActiveSchemaFromScript() && instance.getDataSource() != null ?
                        EditorUtils.getInputContextDefaults(instance.getDataSource().getContainer(), getEditorInput()) : null;
                }
                if (contextDefaultNames != null && contextDefaultNames.length > 1 &&
                    (!CommonUtils.isEmpty(contextDefaultNames[0]) || !CommonUtils.isEmpty(contextDefaultNames[1]))) {
                    try {
                        DBExecUtils.setExecutionContextDefaults(
                            monitor,
                            newContext.getDataSource(),
                            newContext,
                            contextDefaultNames[0],
                            null,
                            contextDefaultNames[1]
                        );
                    } catch (DBException e) {
                        DBWorkbench.getPlatformUI()
                            .showError(
                                SQLEditorMessages.sql_editor_connection_default_title,
                                SQLEditorMessages.sql_editor_connection_default_error, e);
                    }
                }
                try {
                    DBExecUtils.commitContextTransaction(monitor, newContext);
                } catch (DBCException e) {
                    log.warn("Error committing changes context defaults for new connection", e);
                }
                SQLEditor.this.isolatedExecutionContext = newContext;
                // Needed to update main toolbar
                // FIXME: silly workaround. Command state update doesn't happen in some cases
                // FIXME: but it works after short pause. Seems to be a bug in E4 command framework
                new AbstractJob("Notify context change") {
                    @NotNull
                    @Override
                    protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                        DBUtils.fireObjectSelect(instance, true, newContext);
                        return Status.OK_STATUS;
                    }
                }.schedule(200);
            } catch (DBException e) {
                error = e;
            } finally {
                monitor.done();
            }
            updateContext();
            return Status.OK_STATUS;
        }

        private void updateContext() {
            if (error != null) {
                releaseExecutionContext();
                DBWorkbench.getPlatformUI().showError(
                    SQLEditorMessages.sql_editor_context_open_title, SQLEditorMessages.sql_editor_context_open_error, error);
            } else {
                if (onSuccess != null) {
                    onSuccess.run();
                }
                fireDataSourceChange();
            }
        }
    }

    protected boolean isRestoreActiveSchemaFromScript() {
        SeparateConnectionBehavior behavior = SeparateConnectionBehavior.parse(
            getActivePreferenceStore().getString(SQLPreferenceConstants.EDITOR_SEPARATE_CONNECTION)
        );
        boolean isSeparateConnection = switch (behavior) {
            case ALWAYS -> true;
            case NEVER -> false;
            default -> this.getDataSourceContainer() == null
                || !this.getDataSourceContainer().isForceUseSingleConnection();
        };
        return getActivePreferenceStore().getBoolean(SQLPreferenceConstants.AUTO_SAVE_ACTIVE_SCHEMA) && isSeparateConnection;
    }

    private static class CloseContextJob extends AbstractJob {
        private final DBCExecutionContext context;

        CloseContextJob(DBCExecutionContext context) {
            super("Close context " + context.getContextName());
            this.context = context;
            setUser(true);
        }

        @NotNull
        @Override
        protected IStatus run(@NotNull DBRProgressMonitor monitor) {
            monitor.beginTask("Close SQLEditor isolated connection", 1);
            try {
                if (QMUtils.isTransactionActive(context)) {
                    UIServiceConnections serviceConnections = DBWorkbench.getService(UIServiceConnections.class);
                    if (serviceConnections != null) {
                        serviceConnections.closeActiveTransaction(monitor, context, false);
                    }
                }

                monitor.subTask("Close context " + context.getContextName());
                DBUtils.closeSafely(context);

            } finally {
                monitor.done();
            }
            return Status.OK_STATUS;
        }
    }

    @Override
    public boolean isDirty() {
        for (QueryProcessor queryProcessor : queryProcessors) {
            if (queryProcessor.isDirty() || queryProcessor.getRunningJobs() > 0) {
                return true;
            }
        }
        if (QMUtils.isTransactionActive(isolatedExecutionContext)) {
            return true;
        }
        if (isNonPersistentEditor()) {
            Boolean state = ConfirmationDialog.getPersistedState(
                SQLPreferenceConstants.CONFIRM_SAVE_SQL_CONSOLE,
                ConfirmationDialog.QUESTION
            );
            if (state == Boolean.FALSE) {
                // If the user chose not to save SQL consoles, then it's never considered dirty
                return false;
            }
        }
        if (extraPresentationManager.activePresentation instanceof ISaveablePart sp && sp.isDirty()) {
            return true;
        }
        return super.isDirty();
    }

    @Nullable
    public SQLEditorPresentation getActivePresentation() {
        return extraPresentationManager.activePresentation;
    }

    @Nullable
    public SQLPresentationDescriptor getActivePresentationDescriptor() {
        return extraPresentationManager.activePresentationDescriptor;
    }

    @Nullable
    @Override
    public IResultSetController getResultSetController() {
        if (resultTabs != null && !resultTabs.isDisposed()) {
            CTabItem activeResultsTab = getActiveResultsTab();
            if (activeResultsTab != null && UIUtils.isUIThread()) {
                Object tabControl = activeResultsTab.getData();
                if (tabControl instanceof QueryResultsContainer qrc) {
                    return qrc.viewer;
                } else if (tabControl instanceof SingleTabQueryProcessor stqp) {
                    return stqp.getFirstResults().viewer;
                }
            }
        }
        return null;
    }

    @NotNull
    public List<IResultSetContainer> getResultSetContainers() {
        List<IResultSetContainer> result = new ArrayList<>();
        for (QueryProcessor processor : queryProcessors) {
            result.addAll(processor.getResultContainers());
        }
        return List.copyOf(result);
    }

    @Nullable
    @Override
    public <T> T getAdapter(Class<T> required) {
        if (required == INavigatorModelView.class) {
            return null;
        }
        if (required == IResultSetController.class || required == ResultSetViewer.class) {
            return required.cast(getResultSetController());
        }

        if (resultTabs != null && !resultTabs.isDisposed()) {
            if (required == IFindReplaceTarget.class) {
                return required.cast(findReplaceTarget);
            }
            CTabItem activeResultsTab = getActiveResultsTab();
            if (activeResultsTab != null && UIUtils.isUIThread()) {
                Object tabControl = activeResultsTab.getData();
                if (tabControl instanceof QueryResultsContainer qrc) {
                    tabControl = qrc.viewer;
                }
                if (tabControl instanceof SingleTabQueryProcessor stqp) {
                    tabControl = stqp.getFirstResults().viewer;
                }
                if (tabControl instanceof IAdaptable adaptable) {
                    T adapter = adaptable.getAdapter(required);
                    if (adapter != null) {
                        return adapter;
                    }
                }
            }
        }

        return super.getAdapter(required);
    }

    /**
     * Check whether datasource is connected.
     * <p>
     * If {@code connect} is {@code true}, the connection will be asynchronously
     * established if it is not connected yet.
     *
     * @param connect  whether to connect if not connected.
     * @param onFinish callback to be executed after connection attempt is finished.
     * @return true if datasource is already connected; false otherwise.
     */
    public boolean checkConnected(boolean connect, @Nullable DBRProgressListener onFinish) {
        // Connect to datasource
        final DBPDataSourceContainer dataSourceContainer = getDataSourceContainer();
        if (dataSourceContainer == null) {
            return false;
        }
        if (dataSourceContainer.isConnected()) {
            return true;
        }
        if (connect) {
            UIServiceConnections serviceConnections = DBWorkbench.getService(UIServiceConnections.class);
            if (serviceConnections != null) {
                // Start connect visualizer
                ConnectVisualizer connectVisualizer = new ConnectVisualizer();
                serviceConnections.connectDataSource(
                    dataSourceContainer, status -> {
                        // We must reload syntax to refresh context
                        UIUtils.asyncExec(this::reloadSyntaxRules);
                        if (onFinish != null) {
                            onFinish.onTaskFinished(status);
                        }
                        connectVisualizer.stop();
                    }
                );
            }
        }
        return false;
    }

    @Override
    public void restoreState(@Nullable IMemento memento) {
        super.restoreState(memento);
        wrapOnRestore = memento != null && containsSavedState(memento) && getInitialWordWrapStatus();
        pendingWrapRestore = wrapOnRestore ? memento : null;
    }

    @Override
    public void setWordWrap(boolean enable) {
        if (pendingWrapRestore != null) {
            // Keep the latest request until layout gives SWT a usable wrap width.
            wrapOnRestore = enable;
            if (enable) {
                return;
            }
        }
        super.setWordWrap(enable);
    }

    @Override
    protected void doRestoreState(@NotNull IMemento memento) {
        if (pendingWrapRestore != memento) {
            super.doRestoreState(memento);
            return;
        }
        restoreWrappedState(getSourceViewer().getTextWidget(), getEditorInput(), memento);
    }

    private void restoreWrappedState(@NotNull StyledText text, @NotNull IEditorInput input, @NotNull IMemento memento) {
        if (text.isDisposed() || pendingWrapRestore != memento) {
            return;
        }
        if (wrapOnRestore && text.getClientArea().width <= text.getLeftMargin() + text.getRightMargin()) {
            // Let the workbench finish layout before computing the saved caret and scroll positions.
            UIUtils.executeOnResize(text, () -> UIUtils.asyncExec(() -> restoreWrappedState(text, input, memento)));
            return;
        }
        pendingWrapRestore = null;
        setWordWrap(wrapOnRestore);
        if (getEditorInput() == input) {
            super.doRestoreState(memento);
        }
    }

    @Override
    public void createPartControl(@NotNull Composite parent) {
        setRangeIndicator(new DefaultRangeIndicator());

        // divides editor area and results/panels area
        resultsSash = new ResultsSashForm(parent, resultSetOrientation.getSashOrientation() | SWT.SMOOTH);
        resultsSash.setSashWidth(8);
        CSSUtils.markConnectionTypeColor(resultsSash);
        // Editor controls are disposed before dispose() is called. Return detached results while
        // the sash is still alive, so they are released together with the rest of the editor.
        resultsSash.addDisposeListener(e -> attachResultsPanel());

        UIUtils.setHelp(resultsSash, IHelpContextIds.CTX_SQL_EDITOR);

        Composite editorContainer;
        sqlEditorPanel = UIUtils.createPlaceholder(resultsSash, 3, 0);
        if (!isHideQueryText()) {
            resultsSash.setMaximizedControl(sqlEditorPanel);
        }
        CSSUtils.markConnectionTypeColor(sqlEditorPanel);

        // Create left vertical toolbar
        createControlsBar(sqlEditorPanel);

        sqlExtraPanelSash = new SashForm(sqlEditorPanel, SWT.HORIZONTAL);
        GridData gd = new GridData(GridData.FILL_BOTH);
        gd.verticalIndent = 5;
        sqlExtraPanelSash.setLayoutData(gd);

        // Create editor presentations sash
        StackLayout presentationStackLayout = null;
        if (!extraPresentationManager.presentations.isEmpty()) {
            presentationStack = new Composite(sqlExtraPanelSash, SWT.NONE);
            presentationStack.setLayoutData(new GridData(GridData.FILL_BOTH));
            presentationStackLayout = new StackLayout();
            presentationStack.setLayout(presentationStackLayout);
            editorContainer = presentationStack;
        } else {
            editorContainer = sqlExtraPanelSash;
        }

        super.createPartControl(editorContainer);
        getEditorControlWrapper().setLayoutData(new GridData(GridData.FILL_BOTH));

        sqlExtraPanelFolder = new CTabFolder(sqlExtraPanelSash, SWT.TOP | SWT.CLOSE | SWT.FLAT);
        sqlExtraPanelFolder.setSelection(0);
        sqlExtraPanelFolder.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
            CTabItem item = sqlExtraPanelFolder.getSelection();
            if (item != null) {
                IActionContributor ac = (IActionContributor) item.getData("actionContributor");
                updateExtraViewToolbar(ac);
            }
        }));
        MenuManager extraTabsMenu = new MenuManager();
        extraTabsMenu.setRemoveAllWhenShown(true);
        extraTabsMenu.addMenuListener(this::addExtraPanelsPlacementActions);
        sqlExtraPanelFolder.setMenu(extraTabsMenu.createContextMenu(sqlExtraPanelFolder));

        sqlExtraPanelToolbar = new ToolBarManager();
        sqlExtraPanelToolbar.createControl(sqlExtraPanelFolder);
        sqlExtraPanelFolder.setTopRight(sqlExtraPanelToolbar.getControl());

        restoreSashRatio(sqlExtraPanelSash, SQLPreferenceConstants.EXTRA_PANEL_RATIO);
        sqlExtraPanelSash.setMaximizedControl(sqlExtraPanelSash.getChildren()[0]);
        this.addSashRatioSaveListener(sqlExtraPanelSash, SQLPreferenceConstants.EXTRA_PANEL_RATIO);

        // Create right vertical toolbar
        createPresentationSwitchBar(sqlEditorPanel);

        if (presentationStackLayout != null) {
            presentationStackLayout.topControl = presentationStack.getChildren()[0];
        }

        getSite().setSelectionProvider(dynamicSelectionProvider);

        DBPProject project = getProject();
        if (project != null && project.isRegistryLoaded()) {
            createResultTabs();
        } else {
            UIExecutionQueue.queueExec(this::createResultTabs);
        }

        setAction(ITextEditorActionConstants.SHOW_INFORMATION, null);

        SourceViewer viewer = getViewer();
        if (viewer != null) {
            StyledText textWidget = viewer.getTextWidget();
            if (textWidget != null) {
                textWidget.addModifyListener(this::onTextChange);
                textWidget.addFocusListener(FocusListener.focusGainedAdapter(focusEvent -> refreshActions()));
            }
        }
        suggestionTextPainter = new SQLSuggestionTextPainter(getViewer());
        suggestionTextPainter.enable();

        StyledText textWidget = getViewer().getTextWidget();
        textWidget.addVerifyKeyListener(e -> {
            ProposalActivationKey activationKey = ProposalActivationKey.fromPreferences(getActivePreferenceStore());
            boolean acceptsSuggestion = e.keyCode == SWT.ARROW_RIGHT
                || e.keyCode == SWT.TAB && activationKey.acceptsTab()
                || (e.keyCode == SWT.CR || e.keyCode == SWT.KEYPAD_CR) && activationKey.acceptsEnter();
            if (acceptsSuggestion && suggestionTextPainter.hasContentToShow()) {
                e.doit = false;
                suggestionTextPainter.applyHint();
            }
        });
        textWidget.addVerifyKeyListener(e -> {
            if (e.keyCode == SWT.ESC && suggestionTextPainter.hasContentToShow()) {
                e.doit = false;
                suggestionTextPainter.removeHint();
            }
        });
        textWidget.addCaretListener(event -> {
            if (suggestionTextPainter.hasContentToShow()) {
                int caretOffset = event.caretOffset;
                int suggestionOffset = suggestionTextPainter.getCurrentPosition();
                if (caretOffset != suggestionOffset) {
                    suggestionTextPainter.removeHint();
                }
            }
        });

        // Start output reader
        new ServerOutputReader().schedule();

        updateExecutionContext(null);

        // Update controls
        UIExecutionQueue.queueExec(this::onDataSourceChange);

        Consumer<String> fontUpdater = s -> {
            final Font font = BaseThemeSettings.instance.partTitleFont;
            if (resultTabs != null) {
                resultTabs.setFont(font);
            }
            if (presentationSwitchFolder != null) {
                for (VerticalButton button : presentationSwitchFolder.getItems()) {
                    button.setFont(font);
                }
            }
            if (resultPositionSwitch != null) {
                resultPositionSwitch.setFont(font);
            }
        };
        BaseThemeSettings.instance.addPropertyListener(
            UIFonts.Eclipse.PART_TITLE_FONT,
            fontUpdater,
            parent
        );
        fontUpdater.accept(null);

        if (transactionStatusUpdateJob == null) {
            synchronized (this) {
                if (transactionStatusUpdateJob == null) {
                    transactionStatusUpdateJob = new TransactionStatusUpdateJob();
                    transactionStatusUpdateJob.schedule();
                }
            }
        }

        this.isPartControlInitialized = true;

        // Context listener
        EditorUtils.trackControlContext(getSite(), textWidget, SQLEditorContributions.SQL_EDITOR_CONTROL_CONTEXT);
        trackEditorFocus();
    }

    protected boolean isHideQueryText() {
        return false;
    }

    protected boolean canProcessQueries() {
        if (ApplicationPolicyProvider.getInstance().isPolicyEnabled(ApplicationPolicyProvider.POLICY_SQL_EXECUTION)) {
            UIUtils.showMessageBox(
                getSite().getShell(),
                SQLEditorMessages.dialog_policy_sql_execution_title,
                SQLEditorMessages.dialog_policy_sql_execution_msg,
                SWT.ICON_WARNING
            );
            return false;
        }
        return true;
    }

    private void onTextChange(ModifyEvent e) {
        if (getActivePreferenceStore().getBoolean(SQLPreferenceConstants.AUTO_SAVE_ON_CHANGE)) {
            doScriptAutoSave();
        }
        if (suggestionTextPainter != null) {
            suggestionTextPainter.removeHint();
        }
    }

    private void createControlsBar(Composite sqlEditorPanel) {
        Composite leftToolPanel = new Composite(sqlEditorPanel, SWT.NONE);
        GridLayout panelsLayout = new GridLayout(1, true);
        panelsLayout.marginHeight = 2;
        panelsLayout.marginWidth = 1;
        panelsLayout.marginTop = 1;
        panelsLayout.marginBottom = 7;
        panelsLayout.verticalSpacing = 1;
        leftToolPanel.setLayout(panelsLayout);
        leftToolPanel.setLayoutData(new GridData(GridData.FILL_VERTICAL));

        ToolBar topBar = new ToolBar(leftToolPanel, SWT.VERTICAL | SWT.FLAT);
        topBar.setData(VIEW_PART_PROP_NAME, this);
        topBarMan = new ToolBarManager(topBar) {
            @Override
            public void update(boolean force) {
                super.update(force);
                updateMultipleResultsPerTabToolItem();
            }
        };

        final IMenuService menuService = getSite().getService(IMenuService.class);
        if (menuService != null) {
            menuService.populateContributionManager(topBarMan, SIDE_TOP_TOOLBAR_CONTRIBUTION_ID);
        }
        topBar.setLayoutData(new GridData(SWT.CENTER, SWT.TOP, true, false));
        CSSUtils.markConnectionTypeColor(topBar);
        topBarMan.update(true);
        topBar.pack();

        UIUtils.createEmptyLabel(leftToolPanel, 1, 1).setLayoutData(new GridData(SWT.CENTER, SWT.FILL, true, true));

        bottomBarMan = new ToolBarManager(SWT.VERTICAL | SWT.FLAT);
        bottomBarMan.add(ActionUtils.makeActionContribution(new ShowPreferencesAction(), false));
        if (menuService != null) {
            menuService.populateContributionManager(bottomBarMan, SIDE_BOTTOM_TOOLBAR_CONTRIBUTION_ID);
        }

        ToolBar bottomBar = bottomBarMan.createControl(leftToolPanel);
        bottomBar.setLayoutData(new GridData(SWT.CENTER, SWT.BOTTOM, true, false));
        CSSUtils.markConnectionTypeColor(bottomBar);

        bottomBar.pack();
        bottomBarMan.update(true);
    }

    private void createPresentationSwitchBar(Composite sqlEditorPanel) {
        final Set<SQLPresentationDescriptor> presentations = extraPresentationManager.presentations.keySet();

        if (presentations.isEmpty()) {
            return;
        }

        presentationSwitchFolder = new VerticalFolder(sqlEditorPanel, SWT.RIGHT);
        CSSUtils.markConnectionTypeColor(presentationSwitchFolder);
        presentationSwitchFolder.setLayoutData(new GridData(GridData.FILL_VERTICAL));

        SelectionListener switchListener = SelectionListener.widgetSelectedAdapter(e -> {
            final VerticalButton button = (VerticalButton) e.item;
            final SQLPresentationDescriptor newPresentation = (SQLPresentationDescriptor) button.getData();
            final SQLPresentationDescriptor curPresentation = getExtraPresentationDescriptor();

            if (curPresentation != null && curPresentation == newPresentation) {
                showExtraPresentation((SQLPresentationDescriptor) null);
            } else {
                showExtraPresentation(newPresentation);
            }
        });

        switchPresentationSQLButton = new VerticalButton(presentationSwitchFolder, SWT.RIGHT | SWT.CHECK);
        switchPresentationSQLButton.setText(SQLEditorMessages.editors_sql_editor_presentation);
        switchPresentationSQLButton.setImage(DBeaverIcons.getImage(DBIcon.TREE_SCRIPT));
        switchPresentationSQLButton.setChecked(true);
        switchPresentationSQLButton.addSelectionListener(switchListener);

        final List<VerticalButton> buttons = new ArrayList<>(presentations.size());
        for (SQLPresentationDescriptor presentation : presentations) {
            final VerticalButton button = extraPresentationManager.createPresentationButton(presentation);
            button.addSelectionListener(switchListener);
            buttons.add(button);
        }
        switchPresentationExtraButtons = buttons.toArray(VerticalButton[]::new);

        // Stretch
        UIUtils.createEmptyLabel(presentationSwitchFolder, 1, 1).setLayoutData(new GridData(GridData.FILL_VERTICAL));
        createResultPositionButtons();
    }

    /**
     * Sets focus in current editor.
     * This function is called on drag-n-drop and some other operations
     */
    @Override
    public boolean validateEditorInputState() {
        boolean res = super.validateEditorInputState();
        if (res) {
            setFocusToTextControl();
        }
        return res;
    }

    @Override
    protected void updateStatusField(String category) {
        if (STATS_CATEGORY_TRANSACTION_TIMEOUT.equals(category)) {
            final IStatusField field = getStatusField(category);

            if (field != null) {
                String status;

                try {
                    status = getTransactionStatusText();
                } catch (DBCException ignored) {
                    status = null;
                }

                if (CommonUtils.isNotEmpty(status)) {
                    field.setText(status);
                    field.setImage(DBeaverIcons.getImage(DBIcon.SMALL_WARNING));
                } else {
                    field.setText(null);
                    field.setImage(null);
                }
            }

            return;
        }

        super.updateStatusField(category);
    }

    private void updateMultipleResultsPerTabToolItem() {
        ToolItem toolItem = getViewToolItem(SQLEditorCommands.CMD_MULTIPLE_RESULTS_PER_TAB);
        if (toolItem != null) {
            boolean multipleResultsPerTab = this.isMultipleResultsPerTabEnabled();
            toolItem.setImage(multipleResultsPerTab
                ? MultipleResultsPerTabMenuContribution.FALSE_IMAGE
                : MultipleResultsPerTabMenuContribution.TRUE_IMAGE
            );
            toolItem.setSelection(multipleResultsPerTab);
        }
    }

    private boolean useTabPerQuery(boolean singleQuery) {
        return singleQuery || !isMultipleResultsPerTabEnabled();
    }

    public boolean isMultipleResultsPerTabEnabled() {
        return CommonUtils.toBoolean(multipleResultsPerTabProperty.getPropertyValue(this).value, false);
    }

    /**
     * Changes mode of showing result for script execution - multiple results per tab or one tab per result.
     */
    public void toggleMultipleResultsPerTab() {
        boolean wasEnabled = isMultipleResultsPerTabEnabled();
        multipleResultsPerTabProperty.setPropertyValue(this, Boolean.toString(!wasEnabled));
    }

    private void createResultTabs() {
        resultTabs = new CTabFolder(resultsSash, SWT.TOP | SWT.FLAT) {
            // prevent eclipse from overriding this CTabFolder's css class
            @Override
            public void setBackground(Color color) {
                if (resultTabs != null && !resultTabs.isDisposed()) {
                    UIUtils.asyncExec(() -> CSSUtils.markConnectionTypeColor(resultTabs));
                } else {
                    super.setBackground(color);
                }
            }
        };
        CSSUtils.markConnectionTypeColor(resultTabs);
        resultTabsReorder = new TabFolderReorder(resultTabs);
        resultTabs.setLayoutData(new GridData(GridData.FILL_BOTH));
        resultTabs.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                if (extraPresentationManager.activePresentationPanel != null) {
                    extraPresentationManager.activePresentationPanel.deactivatePanel();
                    extraPresentationManager.activePresentationPanel = null;
                }
                Object data = e.item.getData();
                if (data instanceof QueryResultsContainer qrc) {
                    setActiveResultsContainer(qrc);
                } else if (data instanceof SingleTabQueryProcessor stqp) {
                    setActiveResultsContainer(stqp.getFirstResults());
                } else if (data instanceof SQLEditorPresentationPanel pp) {
                    extraPresentationManager.activePresentationPanel = pp;
                    extraPresentationManager.activePresentationPanel.activatePanel();
                } else if (data instanceof ExplainPlanViewer epv) {
                    SQLQuery planQuery = epv.getQuery();
                    if (planQuery != null) {
                        getSelectionProvider().setSelection(new TextSelection(planQuery.getOffset(), 0));
                    }
                }
            }));
        this.addSashRatioSaveListener(resultsSash, SQLPreferenceConstants.RESULTS_PANEL_RATIO);
        this.resultTabs.addListener(TabFolderReorder.ITEM_MOVE_EVENT, event -> {
            CTabItem item = (CTabItem) event.item;
            if (item.getData() instanceof MultiTabsQueryResultsContainer qrc) {
                qrc.setResultsTab(item);
            }
            if (item.getData() instanceof SingleTabQueryProcessor stqp) {
                stqp.setResultsTab(item);
            }
        });
        restoreSashRatio(resultsSash, SQLPreferenceConstants.RESULTS_PANEL_RATIO);

        TextViewer textViewer = getTextViewer();
        if (textViewer != null) {
            textViewer.getTextWidget().addTraverseListener(e -> {
                if (e.detail == SWT.TRAVERSE_TAB_NEXT && e.stateMask == SWT.MOD1) {
                    ResultSetViewer viewer = getActiveResultSetViewer();
                    if (viewer != null && viewer.getActivePresentation().getControl().isVisible()) {
                        viewer.getActivePresentation().getControl().setFocus();
                        e.detail = SWT.TRAVERSE_NONE;
                    }
                }
            });
        }
        resultTabs.setFont(JFaceResources.getFont(UIFonts.Eclipse.PART_TITLE_FONT));

        resultTabs.addMouseListener(MouseListener.mouseUpAdapter(e -> {
            if (e.button == 2) {
                CTabItem item = resultTabs.getItem(new Point(e.x, e.y));
                if (item != null && item.getShowClose()) {
                    item.dispose();
                }
            }
        }));
        resultTabs.addListener(SWT.MouseDoubleClick, event -> {
            if (event.button != 1) {
                return;
            }
            CTabItem selectedItem = resultTabs.getItem(new Point(event.getBounds().x, event.getBounds().y));
            if (selectedItem != null && selectedItem == resultTabs.getSelection()) {
                toggleEditorMaximize();
            }
        });

        // Extra views
        createExtraViewControls();

        if (isHideQueryText()) {
            resultsSash.setMaximizedControl(resultTabs);
        } else {
            resultsSash.setMaximizedControl(sqlEditorPanel);
        }

        {
            final CTabItem[] contextMenuTab = new CTabItem[1];
            resultTabs.addListener(SWT.MenuDetect, event -> {
                if (event.detail == SWT.MENU_KEYBOARD) {
                    // Shift+F10 / keyboard menu: act on the currently selected tab
                    contextMenuTab[0] = null;
                } else {
                    Point pt = resultTabs.toControl(event.x, event.y);
                    contextMenuTab[0] = resultTabs.getItem(pt);
                }
            });

            MenuManager menuMgr = new MenuManager();
            Menu menu = menuMgr.createContextMenu(resultTabs);
            menuMgr.addMenuListener(manager -> {
                CTabItem target = contextMenuTab[0];
                final CTabItem activeTab = (target != null && !target.isDisposed())
                    ? target
                    : getActiveResultsTab();
                boolean activeTabHasSingleResult = activeTab != null && activeTab.getData() instanceof QueryResultsContainer;
                boolean activeTabHasMultipleResults = activeTab != null && activeTab.getData() instanceof SingleTabQueryProcessor;
                if (activeTabHasSingleResult || activeTabHasMultipleResults) {
                    int pinnedTabsCount = 0;
                    int resultTabsCount = 0;

                    for (CTabItem item : resultTabs.getItems()) {
                        if (item.getData() instanceof QueryProcessingComponent) {
                            resultTabsCount++;
                            if (item.getData() instanceof QueryResultsContainer && ((QueryResultsContainer) item.getData()).isPinned()) {
                                pinnedTabsCount++;
                            }
                        }
                    }

                    if (activeTab.getShowClose()) {
                        manager.add(new Action(ActionUtils.findCommandName(SQLEditorCommands.CMD_SQL_EDITOR_CLOSE_TAB)) {
                            @Override
                            public void run() {
                                if (!activeTab.isDisposed() && activeTab.getShowClose()) {
                                    activeTab.dispose();
                                }
                            }
                        });

                        if (resultTabsCount - pinnedTabsCount > 1) {
                            manager.add(new Action(SQLEditorMessages.action_result_tabs_close_all_tabs) {
                                @Override
                                public void run() {
                                    closeExtraResultTabs(null, false, false);
                                }
                            });

                            if (activeTabHasSingleResult) {
                                manager.add(new Action(SQLEditorMessages.action_result_tabs_close_query_tabs) {
                                    @Override
                                    public void run() {
                                        final QueryProcessor processor = ((QueryResultsContainer) activeTab.getData()).queryProcessor;
                                        final List<CTabItem> tabs = new ArrayList<>();
                                        for (QueryResultsContainer container : processor.getResultContainers()) {
                                            if (!container.isPinned() && container.queryProcessor == processor) {
                                                tabs.add(container.getResultsTab());
                                            }
                                        }
                                        for (CTabItem tab : tabs) {
                                            tab.dispose();
                                        }
                                    }
                                });
                            }

                            manager.add(new Action(SQLEditorMessages.action_result_tabs_close_other_tabs) {
                                @Override
                                public void run() {
                                    final List<CTabItem> tabs = new ArrayList<>();
                                    for (CTabItem tab : resultTabs.getItems()) {
                                        if (tab.getShowClose() && tab != activeTab && !isPinned(tab)) {
                                            tabs.add(tab);
                                        }
                                    }
                                    for (CTabItem tab : tabs) {
                                        tab.dispose();
                                    }
                                    if (activeTabHasSingleResult) {
                                        setActiveResultsContainer((QueryResultsContainer) activeTab.getData());
                                    }
                                    if (activeTabHasMultipleResults) {
                                        setActiveResultsContainer(((SingleTabQueryProcessor) activeTab.getData()).getFirstResults());
                                    }
                                }
                            });

                            if (resultTabs.indexOf(activeTab) - pinnedTabsCount > 0) {
                                manager.add(new Action(SQLEditorMessages.action_result_tabs_close_tabs_to_the_left) {
                                    @Override
                                    public void run() {
                                        final List<CTabItem> tabs = new ArrayList<>();
                                        for (int i = 0, last = resultTabs.indexOf(activeTab); i < last; i++) {
                                            CTabItem tab = resultTabs.getItem(i);
                                            if (!isPinned(tab)) {
                                                tabs.add(tab);
                                            }
                                        }
                                        for (CTabItem tab : tabs) {
                                            tab.dispose();
                                        }
                                    }
                                });
                            }

                            if (resultTabs.indexOf(activeTab) < resultTabsCount - pinnedTabsCount - 1) {
                                manager.add(new Action(SQLEditorMessages.action_result_tabs_close_tabs_to_the_right) {
                                    @Override
                                    public void run() {
                                        final List<CTabItem> tabs = new ArrayList<>();
                                        for (int i = resultTabs.indexOf(activeTab) + 1; i < resultTabs.getItemCount(); i++) {
                                            CTabItem tab = resultTabs.getItem(i);
                                            if (!isPinned(tab)) {
                                                tabs.add(tab);
                                            }
                                        }
                                        for (CTabItem tab : tabs) {
                                            tab.dispose();
                                        }
                                    }
                                });
                            }
                        }
                    }

                    final QueryResultsContainer container = activeTabHasSingleResult ? (QueryResultsContainer) activeTab.getData() : null;
                    if (container != null && container.hasData()) {
                        final boolean isPinned = container.isPinned();

                        manager.add(new Separator());
                        manager.add(new Action(isPinned
                            ? SQLEditorMessages.action_result_tabs_unpin_tab
                            : SQLEditorMessages.action_result_tabs_pin_tab) {
                            @Override
                            public void run() {
                                toggleTabPinned(activeTab);
                            }
                        });

                        if (isPinned && pinnedTabsCount > 1) {
                            manager.add(new Action(SQLEditorMessages.action_result_tabs_unpin_all_tabs) {
                                @Override
                                public void run() {
                                    for (CTabItem item : resultTabs.getItems()) {
                                        if (item.getData() instanceof QueryResultsContainer) {
                                            if (((QueryResultsContainer) item.getData()).isPinned()) {
                                                ((QueryResultsContainer) item.getData()).setPinned(false);
                                            }
                                        }
                                    }
                                }
                            });
                        }

                        manager.add(new Action(SQLEditorMessages.action_result_tabs_set_name) {
                            @Override
                            public void run() {
                                EnterNameDialog dialog = new EnterNameDialog(
                                    resultTabs.getShell(),
                                    SQLEditorMessages.action_result_tabs_set_name_title,
                                    activeTab.getText()
                                );
                                if (dialog.open() == IDialogConstants.OK_ID) {
                                    container.setTabName(dialog.getResult());
                                }
                            }
                        });

                        if (!container.isStatistics()) {
                            manager.add(new Action(SQLEditorMessages.action_result_tabs_detach_tab) {
                                @Override
                                public void run() {
                                    container.detach();
                                }
                            });
                        }

                        if (container.getQuery() != null) {
                            manager.add(new Separator());
                            AssignVariableAction action = new AssignVariableAction(SQLEditor.this, container.getQuery().getText());
                            action.setEditable(false);
                            manager.add(action);
                        }
                    }
                }
                manager.add(new Separator());
                addExtraPanelsPlacementActions(manager);
                manager.add(new Separator());
                manager.add(ActionUtils.makeCommandContribution(getSite(), SQLEditorCommands.CMD_SQL_EDITOR_MAXIMIZE_PANEL));
                if (!isHideQueryText()) {
                    manager.add(new Action(isResultsPanelDetached()
                        ? SQLEditorMessages.action_result_tabs_attach_panel
                        : SQLEditorMessages.action_result_tabs_detach_panel
                    ) {
                        @Override
                        public void run() {
                            toggleResultsPanelDetached();
                        }
                    });
                }
            });
            menuMgr.setRemoveAllWhenShown(true);
            resultTabs.setMenu(menu);
        }
    }

    private void addSashRatioSaveListener(SashForm sash, String prefId) {
        Control control = sash.getChildren()[0];
        control.addListener(SWT.Resize, event -> {
            if (!control.isDisposed()) {
                int[] weights = sash.getWeights();
                IPreferenceStore prefs = getPreferenceStore();
                if (prefs != null && weights.length == 2) {
                    prefs.setValue(prefId, weights[0] + "-" + weights[1]);
                }
            }
        });
    }

    private void restoreSashRatio(SashForm sash, String prefId) {
        String resultsPanelRatio = getPreferenceStore().getString(prefId);
        if (!CommonUtils.isEmpty(resultsPanelRatio)) {
            String[] weightsStr = resultsPanelRatio.split("-");
            if (weightsStr.length > 1) {
                int[] weights = {
                    CommonUtils.toInt(weightsStr[0]),
                    CommonUtils.toInt(weightsStr[1]),
                };
                // If weight of one of controls less than 5% of weight of another - restore default wqeights
                if (weights[1] < weights[0] / 15 || weights[0] < weights[1] / 15) {
                    log.debug("Restore default sash weights");
                } else {
                    sash.setWeights(weights);
                }
            }
        }
    }

    void setActiveResultsContainer(QueryResultsContainer data) {
        curResultsContainer = data;
        curQueryProcessor = curResultsContainer.queryProcessor;
    }

    private boolean isPinned(CTabItem tabItem) {
        if (tabItem.getData() instanceof QueryResultsContainer) {
            return ((QueryResultsContainer) tabItem.getData()).isPinned();
        }
        return false;
    }

    /////////////////////////////////////////////////////////////
    // Panels

    public void setExtraPanelsLocation(@Nullable String location) {
        if (!SQLPreferenceConstants.LOCATION_RIGHT.equals(location)
            && !SQLPreferenceConstants.LOCATION_RESULTS.equals(location)) {
            return;
        }
        if (resultTabs == null) {
            // Deferred result-tab creation will use the requested location.
            getPreferenceStore().setValue(SQLPreferenceConstants.EXTRA_PANEL_LOCATION, location);
            SQLEditorHandlerPlaceExtraPanels.refreshCommandState(getSite());
            return;
        }
        if (isExtraPanelsLocation(location)) {
            // Another editor may have changed the shared default without moving these controls.
            getPreferenceStore().setValue(SQLPreferenceConstants.EXTRA_PANEL_LOCATION, location);
            return;
        }
        CTabItem selectedTab = getFolderForExtraPanels().getSelection();
        CTabItem outTab = getExtraViewTab(outputViewer);
        CTabItem logTab = getExtraViewTab(logViewer);
        CTabItem varTab = getExtraViewTab(variablesViewer);
        if (outTab != null) {
            outTab.dispose();
        }
        if (logTab != null) {
            logTab.dispose();
        }
        if (varTab != null) {
            varTab.dispose();
        }

        IPreferenceStore preferenceStore = getPreferenceStore();
        preferenceStore.setValue(SQLPreferenceConstants.EXTRA_PANEL_LOCATION, location);

        createExtraViewControls();
        if (SQLPreferenceConstants.LOCATION_RIGHT.equals(location)
            && (outTab != null || logTab != null || varTab != null)
            && resultTabs.getItemCount() == 0
            && (resultsSash.getMaximizedControl() == null || resultsSash.getMaximizedControl() == resultTabs)) {
            // The results area is now empty; keep the SQL editor visible instead.
            resultsSash.setMaximizedControl(sqlEditorPanel);
        }
        if (SQLPreferenceConstants.LOCATION_RESULTS.equals(location)
            && (outTab != null || logTab != null || varTab != null)) {
            // Reveal hidden results without creating an empty query result tab.
            showResultsPanel(false);
        }

        if (outTab != null) {
            showOutputPanel(true);
        }
        if (logTab != null) {
            showExecutionLogPanel(true);
        }
        if (varTab != null) {
            showVariablesPanel(true);
        }
        CTabItem restoredSelection = selectedTab == outTab && outTab != null ? getExtraViewTab(outputViewer)
            : selectedTab == logTab && logTab != null ? getExtraViewTab(logViewer)
            : selectedTab == varTab && varTab != null ? getExtraViewTab(variablesViewer)
            : selectedTab;
        if (restoredSelection != null && !restoredSelection.isDisposed()) {
            restoredSelection.getParent().setSelection(restoredSelection);
            if (restoredSelection.getParent() == sqlExtraPanelFolder) {
                updateExtraViewToolbar((IActionContributor) restoredSelection.getData("actionContributor"));
            }
        }
        SQLEditorHandlerPlaceExtraPanels.refreshCommandState(getSite());
    }

    public String getExtraPanelsLocation() {
        return getPreferenceStore().getString(SQLPreferenceConstants.EXTRA_PANEL_LOCATION);
    }

    public boolean isExtraPanelsLocation(@NotNull String location) {
        return SQLPreferenceConstants.LOCATION_RESULTS.equals(location)
            == (resultTabs == null
                ? SQLPreferenceConstants.LOCATION_RESULTS.equals(getExtraPanelsLocation())
                : getFolderForExtraPanels() == resultTabs);
    }

    private void addExtraPanelsPlacementActions(@NotNull IMenuManager manager) {
        addExtraPanelsPlacementAction(manager, SQLPreferenceConstants.LOCATION_RIGHT,
            SQLEditorMessages.action_result_tabs_place_beside_code);
        addExtraPanelsPlacementAction(manager, SQLPreferenceConstants.LOCATION_RESULTS,
            SQLEditorMessages.action_result_tabs_place_with_results);
    }

    private void addExtraPanelsPlacementAction(@NotNull IMenuManager manager, @NotNull String location, @NotNull String label) {
        Action action = new Action(label, Action.AS_RADIO_BUTTON) {
            @Override
            public void run() {
                setExtraPanelsLocation(location);
            }
        };
        action.setChecked(isExtraPanelsLocation(location));
        action.setImageDescriptor(SQLEditorHandlerPlaceExtraPanels.getPlacementIcon(location));
        manager.add(action);
    }

    private void createExtraViewControls() {
        if (logViewer != null) {
            logViewer.dispose();
            logViewer = null;
        }
        if (variablesViewer != null) {
            variablesViewer.dispose();
            variablesViewer = null;
        }
        if (outputViewer != null) {
            outputViewer.dispose();
            outputViewer = null;
        }
        if (sqlExtraPanelFolder != null) {
            for (CTabItem ti : sqlExtraPanelFolder.getItems()) {
                ti.dispose();
            }
        }

        //planView = new ExplainPlanViewer(this, resultTabs);
        CTabFolder folder = getFolderForExtraPanels();

        logViewer = new SQLLogPanel(folder, this);
        variablesViewer = new SQLVariablesPanel(folder, this);
        outputViewer = new SQLEditorOutputViewer(getSite(), folder, SWT.LEFT);
        outputViewer.setExecutionContext(isolatedExecutionContext);

        if (getFolderForExtraPanels() != sqlExtraPanelFolder) {
            sqlExtraPanelSash.setMaximizedControl(sqlExtraPanelSash.getChildren()[0]);
        }
    }

    public CTabFolder getResultTabsContainer() {
        return resultTabs;
    }

    private CTabFolder getFolderForExtraPanels() {
        if (outputViewer != null && !outputViewer.isDisposed()) {
            return (CTabFolder) outputViewer.getParent();
        }
        CTabFolder folder = this.sqlExtraPanelFolder;
        String epLocation = getExtraPanelsLocation();
        if (SQLPreferenceConstants.LOCATION_RESULTS.equals(epLocation)) {
            folder = resultTabs;
        }
        return folder;
    }

    private CTabItem getExtraViewTab(Control control) {
        CTabFolder tabFolder = this.getFolderForExtraPanels();
        for (CTabItem item : tabFolder.getItems()) {
            if (item.getData() == control) {
                return item;
            }
        }
        return null;
    }

    private void showExtraView(
        @NotNull final String commandId,
        @NotNull String name,
        @NotNull String toolTip,
        @NotNull Image image,
        @NotNull Control view,
        @Nullable IActionContributor actionContributor,
        @Nullable Boolean show // true - show, false - hide, null - toggle
    ) {
        ToolItem viewItem = getViewToolItem(commandId);
        if (viewItem == null) {
            log.warn("Tool item for command " + commandId + " not found");
            return;
        }
        CTabFolder tabFolder = this.getFolderForExtraPanels();
        CTabItem curItem = getExtraViewTab(view);
        if (curItem != null) {
            if (show == null || !show) {
                // Close tab if it is already open
                viewItem.setSelection(false);
                curItem.dispose();
            }
            return;
        }
        if (show != null && !show) {
            return;
        }

        boolean isTabsToTheRight = tabFolder == sqlExtraPanelFolder;

        if (isTabsToTheRight) {
            if (sqlExtraPanelSash.getMaximizedControl() != null) {
                sqlExtraPanelSash.setMaximizedControl(null);
            }
        } else {
            sqlExtraPanelSash.setMaximizedControl(sqlExtraPanelSash.getChildren()[0]);
            // Show results
            showResultsPanel(true);
        }

        if (view == outputViewer) {
            updateOutputViewerIcon(false);
            outputViewer.resetNewOutput();
        }
        // Create new tab
        viewItem.setSelection(true);

        CTabItem item = new CTabItem(tabFolder, SWT.CLOSE);
        item.setControl(view);
        item.setText(name);
        item.setToolTipText(toolTip);
        item.setImage(image);
        item.setData(view);
        item.setData("actionContributor", actionContributor);
        // De-select tool item on tab close
        item.addDisposeListener(e -> {
            if (!viewItem.isDisposed()) {
                viewItem.setSelection(false);
            }
            if (tabFolder.getItemCount() == 0) {
                sqlExtraPanelSash.setMaximizedControl(sqlExtraPanelSash.getChildren()[0]);
            }
            updateResultPositionButtons();
        });
        tabFolder.setSelection(item);
        updateResultPositionButtons();

        if (isTabsToTheRight) {
            updateExtraViewToolbar(actionContributor);
        }
    }

    private void updateExtraViewToolbar(IActionContributor actionContributor) {
        // Update toolbar
        sqlExtraPanelToolbar.removeAll();
        if (actionContributor != null) {
            actionContributor.contributeActions(sqlExtraPanelToolbar);
        }
        sqlExtraPanelToolbar.update(true);
    }

    @Nullable
    private ToolItem getViewToolItem(@NotNull String commandId) {
        ToolItem viewItem = topBarMan == null ? null : UIUtils.findToolItemByCommandId(topBarMan, commandId);
        if (viewItem == null) {
            viewItem = bottomBarMan == null ? null : UIUtils.findToolItemByCommandId(bottomBarMan, commandId);
        }
        return viewItem;
    }

    private CTabItem getActiveResultsTab() {
        if (resultTabs == null || resultTabs.isDisposed()) {
            return null;
        }
        CTabItem sel = resultTabs.getSelection();
        if (sel == null || sel.isDisposed()) {
            return null;
        }
        return sel;
    }

    public void closeActiveTab() {
        CTabItem tabItem = getActiveResultsTab();
        if (tabItem != null && tabItem.getShowClose()) {
            tabItem.dispose();
        }
    }

    /**
     * Toggle isPinned value of active tab container,
     * then move tab to left of all unpinned tabs if pinning,
     * or move tab to right of all pinned tabs if unpinning
     */
    public void toggleActiveTabPinned() {
        CTabItem activeTab = getActiveResultsTab();
        if (activeTab != null) {
            toggleTabPinned(activeTab);
        }
    }

    private void toggleTabPinned(@NotNull CTabItem tabItem) {
        if (!(tabItem.getData() instanceof QueryResultsContainer container)) {
            return;
        }

        if (!container.hasData()) {
            return;
        }

        boolean isPinned = container.isPinned();

        container.setPinned(!isPinned);

        CTabItem currTabItem = tabItem;
        CTabItem nextTabItem;

        if (isPinned) {
            for (int i = resultTabs.indexOf(tabItem) + 1; i < resultTabs.getItemCount(); i++) {
                nextTabItem = resultTabs.getItem(i);
                if (nextTabItem.getShowClose()) {
                    break;
                }
                resultTabsReorder.swapTabs(currTabItem, nextTabItem);
                currTabItem = nextTabItem;
            }
        } else {
            for (int i = resultTabs.indexOf(tabItem) - 1; i >= 0; i--) {
                nextTabItem = resultTabs.getItem(i);
                if (!nextTabItem.getShowClose()) {
                    break;
                }
                resultTabsReorder.swapTabs(currTabItem, nextTabItem);
                currTabItem = nextTabItem;
            }
        }
    }

    /**
     * Return true if there is an active tab, and its container is pinned
     */
    public boolean isActiveTabPinned() {
        CTabItem tabItem = getActiveResultsTab();
        return tabItem != null && ((QueryResultsContainer) tabItem.getData()).isPinned();
    }

    public void showOutputPanel(@Nullable Boolean show) {
        showExtraView(
            SQLEditorCommands.CMD_SQL_SHOW_OUTPUT,
            SQLEditorMessages.editors_sql_output,
            SQLEditorMessages.editors_sql_output_tip,
            IMG_OUTPUT,
            outputViewer,
            manager -> manager.add(new OutputAutoShowToggleAction()),
            show
        );
    }

    public void showExecutionLogPanel(@Nullable Boolean show) {
        showExtraView(
            SQLEditorCommands.CMD_SQL_SHOW_LOG,
            SQLEditorMessages.editors_sql_execution_log,
            SQLEditorMessages.editors_sql_execution_log_tip,
            IMG_LOG,
            logViewer,
            null,
            show
        );
    }

    public void showVariablesPanel(@Nullable Boolean show) {
        showExtraView(
            SQLEditorCommands.CMD_SQL_SHOW_VARIABLES,
            SQLEditorMessages.editors_sql_variables,
            SQLEditorMessages.editors_sql_variables_tip,
            IMG_VARIABLES,
            variablesViewer,
            null,
            show
        );
        UIUtils.asyncExec(() -> variablesViewer.refreshVariables());
    }

    public <T> T getExtraPresentationPanel(Class<T> panelClass) {
        for (CTabItem tabItem : resultTabs.getItems()) {
            if (tabItem.getData() instanceof SQLEditorPresentationPanel && tabItem.getData().getClass() == panelClass) {
                return panelClass.cast(tabItem.getData());
            }
        }
        return null;
    }

    public boolean showPresentationPanel(SQLEditorPresentationPanel panel) {
        for (CTabItem item : resultTabs.getItems()) {
            if (item.getData() == panel) {
                setResultTabSelection(item);
                return true;
            }
        }
        return false;
    }

    private void setResultTabSelection(@Nullable CTabItem item) {
        if (item != null) {
            if (isResultSetAutoFocusEnabled || !(item.getData() instanceof QueryProcessingComponent) || resultTabs.getItemCount() == 1) {
                resultTabs.setSelection(item);
            }
        }
        updateResultPositionButtons();
    }

    @Nullable
    public SQLEditorPresentationPanel showPresentationPanel(@NotNull String panelID) {
        for (IContributionItem contributionItem : topBarMan.getItems()) {
            if (contributionItem instanceof ActionContributionItem) {
                IAction action = ((ActionContributionItem) contributionItem).getAction();
                if (action instanceof PresentationPanelToggleAction
                    && ((PresentationPanelToggleAction) action).panel.getId().equals(panelID)
                ) {
                    action.run();
                    return extraPresentationManager.activePresentationPanel;
                }
            }
        }
        for (IContributionItem contributionItem : bottomBarMan.getItems()) {
            if (contributionItem instanceof ActionContributionItem) {
                IAction action = ((ActionContributionItem) contributionItem).getAction();
                if (action instanceof PresentationPanelToggleAction
                    && ((PresentationPanelToggleAction) action).panel.getId().equals(panelID)
                ) {
                    action.run();
                    return extraPresentationManager.activePresentationPanel;
                }
            }
        }
        return null;
    }

    public boolean hasMaximizedControl() {
        return resultsSash.getMaximizedControl() != null;
    }

    @Nullable
    public SQLPresentationDescriptor getExtraPresentationDescriptor() {
        return extraPresentationManager.activePresentationDescriptor;
    }

    public void showExtraPresentation(@NotNull String presentationId) {
        final SQLPresentationDescriptor presentation = SQLPresentationRegistry.getInstance().getPresentation(presentationId);

        if (presentation != null) {
            showExtraPresentation(presentation);
        }
    }

    public void showExtraPresentation(@Nullable SQLPresentationDescriptor presentation) {
        if (extraPresentationManager.activePresentationDescriptor == presentation || presentationStack == null) {
            return;
        }

        if (presentation != null && !presentation.isEnabled(getSite())) {
            return;
        }

        StackLayout stackLayout = (StackLayout) presentationStack.getLayout();

        try {
            if (!extraPresentationManager.setActivePresentation(presentation)) {
                return;
            }
        } catch (DBException e) {
            log.error("Error creating presentation", e);
        }

        resultsSash.setRedraw(false);

        try {
            if (extraPresentationManager.activePresentation == null) {
                stackLayout.topControl = presentationStack.getChildren()[0];
            } else {
                stackLayout.topControl = extraPresentationManager.getActivePresentationControl();
            }
            // Eclipse keeps its listeners on the provider registered when the editor was created.
            getSite().setSelectionProvider(dynamicSelectionProvider);
            dynamicSelectionProvider.setProvider(dynamicSelectionProvider.getProvider());

            // Show presentation panels
            boolean sideBarChanged = false;

            {
                // Remove all presentation panel toggles
                for (Control vb : presentationSwitchFolder.getChildren()) {
                    if (vb.getData() instanceof SQLPresentationPanelDescriptor) { // || vb instanceof Label
                        vb.dispose();
                        sideBarChanged = true;
                    }
                }
                // Close all panels
                for (CTabItem tabItem : resultTabs.getItems()) {
                    if (tabItem.getData() instanceof SQLEditorPresentationPanel) {
                        tabItem.dispose();
                    }
                }
                extraPresentationManager.activePresentationPanel = null;
            }

            if (extraPresentationManager.activePresentation != null) {
                // Check and add presentation panel toggles
                final List<SQLPresentationPanelDescriptor> panels = extraPresentationManager.activePresentationDescriptor.getPanels();
                if (!panels.isEmpty()) {
                    removeResultPositionButtons();
                    sideBarChanged = true;
                }
                for (SQLPresentationPanelDescriptor panelDescriptor : panels) {
                    PresentationPanelToggleAction toggleAction = new PresentationPanelToggleAction(panelDescriptor);
                    VerticalButton panelButton = new VerticalButton(presentationSwitchFolder, SWT.RIGHT);
                    panelButton.setLayoutData(new GridData(GridData.VERTICAL_ALIGN_END));
                    panelButton.setAction(toggleAction, true);
                    panelButton.setData(panelDescriptor);
                    if (panelDescriptor.isAutoActivate()) {
                        //panelButton.setChecked(true);
                        toggleAction.run();
                    }
                }
                if (!panels.isEmpty()) {
                    createResultPositionButtons();
                }
            }

            switchPresentationSQLButton.setChecked(presentation == null);

            for (VerticalButton button : switchPresentationExtraButtons) {
                button.setChecked(presentation != null && button.getData() == presentation);
            }

            presentationSwitchFolder.layout(true);
            presentationSwitchFolder.redraw();

            if (sideBarChanged) {
                topBarMan.update(true);
                bottomBarMan.update(true);
                topBarMan.getControl().getParent().layout(true);
                bottomBarMan.getControl().getParent().layout(true);
            }

            presentationStack.layout(true, true);

            UIUtils.asyncExec(() -> {
                if (extraPresentationManager.activePresentation == null) {
                    setFocusToTextControl();
                } else {
                    extraPresentationManager.getActivePresentationControl().setFocus();
                }
            });

        } finally {
            resultsSash.setRedraw(true);
        }
    }

    private void createResultPositionButtons() {
        resultPositionSwitch = new SashFormLayoutSwitch(
            presentationSwitchFolder,
            SWT.RIGHT,
            resultsSash,
            () -> resultTabs != null && !resultTabs.isDisposed() && resultTabs.getItemCount() > 0
        );
        resultPositionSwitch.setCommand(getSite(), SQLEditorCommands.CMD_TOGGLE_RESULTS_LAYOUT);
        CSSUtils.markConnectionTypeColor(resultPositionSwitch);
    }

    private void removeResultPositionButtons() {
        UIUtils.dispose(resultPositionSwitch);
        resultPositionSwitch = null;
    }

    private void updateResultPositionButtons() {
        if (resultPositionSwitch != null) {
            resultPositionSwitch.refresh();
        }
    }

    /**
     * @param switchFocus whether to focus the results when showing the panel
     * @param createQueryProcessor retained for compatibility; query processors are only created when executing queries
     */
    public void toggleResultPanel(boolean switchFocus, boolean createQueryProcessor) {
        if (isHideQueryText()) {
            return;
        }
        UIUtils.syncExec(() -> {
            if (resultsSash.getMaximizedControl() == null) {
                resultsSash.setMaximizedControl(sqlEditorPanel);
                switchFocus(false);
            } else {
                // Show both editor and results
                resultsSash.setMaximizedControl(null);

                if (switchFocus) {
                    switchFocus(true);
                }
            }
        });
    }

    /**
     * Toggles editor/results maximization
     */
    public void toggleEditorMaximize() {
        setEditorMaximized(resultsSash.getMaximizedControl() != resultTabs);
    }

    public void setEditorMaximized(boolean maximized) {
        if (isHideQueryText()) {
            return;
        }
        resultsSash.setMaximizedControl(maximized ? resultTabs : null);
        switchFocus(maximized);
    }

    /**
     * @return true if the results panel is shown in a separate window
     */
    public boolean isResultsPanelDetached() {
        return detachedResultsWindow != null;
    }

    /**
     * Moves the results panel between the editor and a separate window.
     */
    public void toggleResultsPanelDetached() {
        if (isResultsPanelDetached()) {
            attachResultsPanel();
        } else {
            detachResultsPanel();
        }
    }

    /**
     * Moves the results panel into a separate window. Subsequent query executions show their results there.
     */
    public void detachResultsPanel() {
        if (isResultsPanelDetached() || isHideQueryText() || resultTabs == null || resultTabs.isDisposed()) {
            return;
        }
        SQLResultsDetachedWindow window = new SQLResultsDetachedWindow(this, resultTabs, this::onResultsPanelAttached);
        // Keeps focus tracking (see rememberFocusedControl) working for controls in the separate window
        window.getShell().setData(FOCUS_TRACKING_KEY, this);
        if (!window.open()) {
            return;
        }
        detachedResultsWindow = window;
        resultsSash.setMaximizedControl(sqlEditorPanel);
        resultsSash.layout(true);
        updateResultPositionButtons();
        SQLEditorHandlerDetachResultsPanel.refreshCommandState(getSite());
    }

    /**
     * Returns the results panel from the separate window back into the editor.
     */
    public void attachResultsPanel() {
        if (detachedResultsWindow != null) {
            detachedResultsWindow.close();
        }
    }

    private void onResultsPanelAttached() {
        detachedResultsWindow = null;
        if (resultsSash == null || resultsSash.isDisposed() || resultTabs == null || resultTabs.isDisposed()) {
            return;
        }
        SQLEditorHandlerDetachResultsPanel.refreshCommandState(getSite());
        if (resultTabs.getParent() == resultsSash) {
            restoreSashRatio(resultsSash, SQLPreferenceConstants.RESULTS_PANEL_RATIO);
            resultsSash.setMaximizedControl(resultTabs.getItemCount() > 0 ? null : sqlEditorPanel);
        }
        resultsSash.layout(true, true);
        updateResultPositionButtons();
    }

    private void switchFocus(boolean results) {
        if (results && detachedResultsWindow != null) {
            detachedResultsWindow.setFocus();
        }
        if (results) {
            ResultSetViewer activeRS = getActiveResultSetViewer();
            if (activeRS != null && activeRS.getActivePresentation() != null) {
                activeRS.getActivePresentation().getControl().setFocus();
            } else {
                CTabItem activeTab = resultTabs.getSelection();
                if (activeTab != null && activeTab.getControl() != null) {
                    activeTab.getControl().setFocus();
                }
            }
        } else {
            if (detachedResultsWindow != null) {
                getSite().getShell().forceActive();
            }
            getEditorControlWrapper().setFocus();
        }
    }

    public void toggleActivePanel() {
        if (resultsSash.getMaximizedControl() == null || isResultsPanelDetached()) {
            switchFocus(!UIUtils.hasFocus(resultTabs));
        }
    }

    private void updateResultSetOrientation() {
        ResultSetOrientation previousOrientation = resultSetOrientation;
        try {
            resultSetOrientation = ResultSetOrientation.valueOf(DBWorkbench.getPlatform().getPreferenceStore()
                .getString(SQLPreferenceConstants.RESULT_SET_ORIENTATION));
        } catch (IllegalArgumentException e) {
            resultSetOrientation = ResultSetOrientation.HORIZONTAL;
        }
        if (resultsSash != null) {
            resultsSash.setOrientation(resultSetOrientation.getSashOrientation());
            updateResultPositionButtons();
            if (previousOrientation != resultSetOrientation) {
                SQLEditorHandlerPlaceExtraPanels.refreshCommandState(getSite());
            }
        }
    }

    private class PresentationPanelToggleAction extends Action {
        private final SQLPresentationPanelDescriptor panel;

        public PresentationPanelToggleAction(SQLPresentationPanelDescriptor panel) {
            super(panel.getLabel(), Action.AS_CHECK_BOX);
            setId(PANEL_ITEM_PREFIX + panel.getId());
            if (panel.getIcon() != null) {
                setImageDescriptor(DBeaverIcons.getImageDescriptor(panel.getIcon()));
            }
            if (panel.getDescription() != null) {
                setToolTipText(panel.getDescription());
            }
            this.panel = panel;
        }

        @Override
        public void run() {
            setChecked(!isChecked());
            SQLEditorPresentationPanel panelInstance = extraPresentationManager.panels.get(panel);
            if (panelInstance != null && !isChecked()) {
                // Hide panel
                for (CTabItem tabItem : resultTabs.getItems()) {
                    if (tabItem.getData() == panelInstance) {
                        tabItem.dispose();
                        return;
                    }
                }
            }
            if (panelInstance == null) {
                Control panelControl;
                try {
                    panelInstance = panel.createPanel();
                    panelControl = panelInstance.createPanel(resultTabs, SQLEditor.this, extraPresentationManager.activePresentation);
                } catch (DBException e) {
                    DBWorkbench.getPlatformUI().showError(
                        SQLEditorMessages.sql_editor_panel_open_error_title,
                        NLS.bind(SQLEditorMessages.sql_editor_panel_open_error_message, panel.getLabel()), e);
                    return;
                }
                extraPresentationManager.panels.put(panel, panelInstance);
                CTabItem tabItem = new CTabItem(resultTabs, SWT.CLOSE);
                tabItem.setControl(panelControl);
                tabItem.setText(panel.getLabel());
                tabItem.setToolTipText(panel.getDescription());
                tabItem.setImage(DBeaverIcons.getImage(panel.getIcon()));
                tabItem.setData(panelInstance);

                // De-select tool item on tab close
                tabItem.addDisposeListener(e -> {
                    PresentationPanelToggleAction.this.setChecked(false);
                    panelControl.dispose();
                    extraPresentationManager.panels.remove(panel);
                    extraPresentationManager.activePresentationPanel = null;
                    resultTabDisposeListener.widgetDisposed(e);
                });
                extraPresentationManager.activePresentationPanel = panelInstance;
                setResultTabSelection(tabItem);
            } else {
                for (CTabItem tabItem : resultTabs.getItems()) {
                    if (tabItem.getData() == panelInstance) {
                        setResultTabSelection(tabItem);
                        break;
                    }
                }
            }
            if (!isHideQueryText() && resultsSash.getMaximizedControl() == sqlEditorPanel) {
                UIUtils.asyncExec(() -> resultsSash.setMaximizedControl(null));
            }
        }
    }

    /////////////////////////////////////////////////////////////
    // Initialization

    @Override
    public void init(@NotNull IEditorSite site, @NotNull IEditorInput editorInput)
    throws PartInitException {
        // AbstractTextEditor.init sets the site before doSetInput checks the initial file load.
        super.init(site, editorInput);

        ICommandService commandService = site.getService(ICommandService.class);
        if (commandService != null) {
            commandService.addExecutionListener(saveCommandListener);
        }

        updateResultSetOrientation();

        SQLScriptContext parentContext = null;
        {
            DatabaseEditorContext parentEditorContext = EditorUtils.getEditorContext(editorInput);
            if (parentEditorContext instanceof SQLNavigatorContext nc) {
                parentContext = nc.getScriptContext();
                if (nc.isReuseExecutionContext()) {
                    DBCExecutionContext iec = nc.getExecutionContext();
                    this.executionContextProvider = () -> iec;
                }
            }
        }
        this.globalScriptContext = new SQLScriptContext(
            parentContext,
            this,
            null,
            new OutputLogWriter(),
            new SQLEditorParametersProvider(site)
        ) {
            @Override
            public Path getSourceFile() {
                return EditorUtils.getPathFromInput(getEditorInput());
            }
        };
        DBCExecutionContext inputExecutionContext = this.globalScriptContext.getExecutionContext();
        if (inputExecutionContext != null) {
            dataSourceContainer = inputExecutionContext.getDataSource().getContainer();
        }

        this.globalScriptContext.addListener(new DBCScriptContextListener() {
            @Override
            public void variableChanged(ContextAction action, DBCScriptContext.VariableInfo variable) {
                saveContextVariables();
            }

            @Override
            public void parameterChanged(ContextAction action, String name, Object value) {
                saveContextVariables();
            }

            private void saveContextVariables() {
                new AbstractJob("Save variables") {
                    @NotNull
                    @Override
                    protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                        DBPDataSourceContainer ds = getDataSourceContainer();
                        if (ds != null) {
                            globalScriptContext.saveVariables(ds.getDriver(), null);
                        }
                        return Status.OK_STATUS;
                    }
                }.schedule(200);
            }

        });

        // Initialize the add-ins and keep references for further cleanup on editor dispose
        for (SQLEditorAddInDescriptor addInDesc : SQLEditorAddInsRegistry.getInstance().getAddIns()) {
            try {
                SQLEditorAddIn addIn = addInDesc.createInstance();
                addIn.init(this);
                addIns.add(addIn);
            } catch (Throwable ex) {
                log.error("Error during SQL editor add-in initialization", ex); //$NON-NLS-1$
            }
        }

        extraPresentationManager = new ExtraPresentationManager(this);
    }

    /**
     * Obtain the add-in instance by its concrete type
     */
    @Nullable
    public <T extends SQLEditorAddIn> T findAddIn(@NotNull Class<T> addInClass) {
        for (SQLEditorAddIn addIn : addIns) { // we are ok with brute-force until there are not many of add-ins
            if (addInClass.isInstance(addIn)) {
                @SuppressWarnings("unchecked")
                T concreteAddIn = (T) addIn;
                return concreteAddIn;
            }
        }
        return null;
    }

    @Override
    protected void doSetInput(@NotNull IEditorInput editorInput) throws CoreException {
        // Only guard initial loading. Other reload scenarios (Save As, moved or renamed files, and external refreshes)
        // need coordinated document-provider and text-buffer lifecycle handling
        // to avoid unwanted rereading the file or leaving a stale input (see TextFileDocumentProvider), which is out of scope for now.
        if (this.getEditorInput() == null
            && !SQLScriptMemoryEstimate.confirmLargeScriptOpen(this.getSite().getShell(), editorInput)) {
            // Keep the refusal outside the catch(Throwable) below: it is not a load error.
            throw new CoreException(CANCEL_LARGE_SCRIPT_OPEN_STATUS);
        }
        checkInputFileExistence(editorInput);
        try {
            super.doSetInput(editorInput);
        } catch (Throwable e) {
            // Something bad may happen. E.g. OutOfMemory error in case of too big input file.
            StringWriter out = new StringWriter();
            e.printStackTrace(new PrintWriter(out, true));
            editorInput = new StringEditorInput(
                "Error",
                CommonUtils.truncateString(out.toString(), 10000),
                true,
                GeneralUtils.UTF8_ENCODING
            );
            try {
                super.doSetInput(editorInput);
            } catch (Throwable ex) {
                // Throw original error
                throw e;
            }
            log.error("Error loading input SQL file", e);
        }
        syntaxLoaded = false;
        IEditorInput finalEditorInput = editorInput;
        Runnable inputinitializer = new Runnable() {
            @Override
            public void run() {
                if (SQLEditor.this.isPartControlInitialized || finalEditorInput instanceof IncludedScriptFileEditorInput) {
                    accomplishEditorInputInitialization(finalEditorInput);
                } else {
                    UIExecutionQueue.queueExec(this);
                }
            }
        };

        if (editorInput instanceof IncludedScriptFileEditorInput) {
            inputinitializer.run();
        } else {
            UIExecutionQueue.queueExec(inputinitializer);
        }

        setPartName(getEditorName());
        if (isDetectTitleImageFromInput()) {
            baseEditorIcon = isNonPersistentEditor() ? UIIcon.SQL_CONSOLE : DBIcon.TREE_SCRIPT;
            setTitleImage(DBeaverIcons.getImage(baseEditorIcon));
        } else {
            baseEditorIcon = new DBIconBinary(null, getTitleImage());
        }
        editorImage = getTitleImage();
    }

    private void accomplishEditorInputInitialization(@NotNull IEditorInput editorInput) {
        DBPDataSourceContainer oldDataSource = SQLEditor.this.getDataSourceContainer();
        DBPDataSourceContainer newDataSource = EditorUtils.getInputDataSource(SQLEditor.this.getEditorInput());

        if (oldDataSource != newDataSource) {
            SQLEditor.this.dataSourceContainer = null;
            SQLEditor.this.updateDataSourceContainer();
        } else {
            SQLEditor.this.reloadSyntaxRules();
        }

        DBPDataSourceContainer dataSource = EditorUtils.getInputDataSource(editorInput);
        SQLEditorFeatures.SQL_EDITOR_OPEN.use(
            Map.of("driver", dataSource == null ? "" : dataSource.getDriver().getPreconfiguredId())
        );

        // toolbar refresh triggered on active part change or current datasource change, but:
        // - initialization accomplishment should occur after part's UI initialization which may include part activation,
        //      meaning that active part change sometimes happens before this code;
        // - when editorInput's datasource is already specified and updateDataSourceContainer() just actualizes editor's internal state,
        //      datasource change event also won't come.
        // So we need to update toolbar state explicitly after the whole editor is finally initialized for sure.
        DataSourceToolbarUtils.refreshSelectorToolbar(getSite().getWorkbenchWindow());
    }

    private void checkInputFileExistence(IEditorInput editorInput) {
        // Check for file existence
        try {
            if (editorInput instanceof IFileEditorInput) {
                final IFile file = ((IFileEditorInput) editorInput).getFile();
                if (!file.exists()) {
                    file.refreshLocal(IResource.DEPTH_ONE, new NullProgressMonitor());
                }
                if (!file.exists()) {
                    file.create(new ByteArrayInputStream(new byte[] {}), true, new NullProgressMonitor());
                }
            }
        } catch (Exception e) {
            log.error("Error checking SQL file", e);
        }
    }

    protected boolean isDetectTitleImageFromInput() {
        return true;
    }

    @Override
    public String getTitleToolTip() {
        if (!DBWorkbench.getPlatform().getApplication().isStandalone()) {
            // For Eclipse plugins return just title because it is used in main window title.
            return getTitle();
        }
        DBPDataSourceContainer dataSourceContainer = getDataSourceContainer();
        if (dataSourceContainer == null) {
            return super.getTitleToolTip();
        }
        final IEditorInput editorInput = getEditorInput();
        String scriptPath;
        switch (editorInput) {
            case IFileEditorInput fei -> scriptPath = fei.getFile().getFullPath().toString();
            case IPathEditorInput pei -> scriptPath = pei.getPath().toString();
            case IURIEditorInput iei -> {
                final URI uri = iei.getURI();
                if ("file".equals(uri.getScheme())) {
                    scriptPath = new File(uri).getAbsolutePath();
                } else {
                    scriptPath = uri.toString();
                }
            }
            case INonPersistentEditorInput npi -> scriptPath = "SQL Console";
            case null, default -> {
                scriptPath = editorInput.getName();
                if (CommonUtils.isEmpty(scriptPath)) {
                    scriptPath = "<not a file>";
                }
            }
        }

        StringBuilder tip = new StringBuilder();
        tip
            .append(NLS.bind(SQLEditorMessages.sql_editor_title_tooltip_path, scriptPath))
            .append("\n").append(NLS.bind(SQLEditorMessages.sql_editor_title_tooltip_connection, dataSourceContainer.getName()))
            .append("\n").append(NLS.bind(SQLEditorMessages.sql_editor_title_tooltip_type, dataSourceContainer.getDriver().getFullName()))
            .append("\n")
            .append(NLS.bind(SQLEditorMessages.sql_editor_title_tooltip_url, dataSourceContainer.getConnectionConfiguration().getUrl()));

        SQLEditorVariablesResolver scriptNameResolver = new SQLEditorVariablesResolver(
            dataSourceContainer,
            dataSourceContainer.getConnectionConfiguration(),
            getExecutionContext(),
            scriptPath,
            null,
            getProject()
        );
        if (scriptNameResolver.get(SQLPreferenceConstants.VAR_ACTIVE_DATABASE) != null) {
            tip.append("\n").append(NLS.bind(
                SQLEditorMessages.sql_editor_title_tooltip_database,
                scriptNameResolver.get(SQLPreferenceConstants.VAR_ACTIVE_DATABASE)
            ));
        }
        if (scriptNameResolver.get(SQLPreferenceConstants.VAR_ACTIVE_SCHEMA) != null) {
            tip.append("\n").append(NLS.bind(
                SQLEditorMessages.sql_editor_title_tooltip_schema,
                scriptNameResolver.get(SQLPreferenceConstants.VAR_ACTIVE_SCHEMA)
            ));
        }
        EditorUtils.appendProjectToolTip(tip, getProject());

        if (dataSourceContainer.getConnectionError() != null) {
            tip.append("\n\nConnection error:\n").append(dataSourceContainer.getConnectionError());
        }
        return tip.toString();
    }

    protected String getEditorName() {
        final IFile file = EditorUtils.getFileFromInput(getEditorInput());
        String scriptName;
        if (file != null) {
            scriptName = file.getFullPath().removeFileExtension().lastSegment();
        } else {
            File localFile = EditorUtils.getLocalFileFromInput(getEditorInput());
            if (localFile != null) {
                scriptName = localFile.getName();
            } else {
                scriptName = getEditorInput().getName();
            }
        }


        DBPPreferenceStore preferenceStore = getActivePreferenceStore();
        String pattern = preferenceStore.getString(SQLPreferenceConstants.SCRIPT_TITLE_PATTERN);
        return GeneralUtils.replaceVariables(pattern, new SQLEditorVariablesResolver(
            dataSourceContainer,
            null,
            getExecutionContext(),
            scriptName,
            file,
            getProject()
        ));
    }

    private void trackEditorFocus() {
        resultsSash.setData(FOCUS_TRACKING_KEY, this);
        resultsSash.addDisposeListener(event -> lastFocusedControl = null);

        Display display = resultsSash.getDisplay();
        if (display.getData(FOCUS_TRACKING_KEY) == null) {
            // Share one filter for the display's lifetime. Focus events don't bubble up from child controls.
            display.addFilter(SWT.FocusIn, SQLEditor::rememberFocusedControl);
            display.setData(FOCUS_TRACKING_KEY, Boolean.TRUE);
        }
    }

    private static void rememberFocusedControl(@NotNull Event event) {
        if (event.widget instanceof Control control && !control.isDisposed()) {
            for (Control ancestor = control; ancestor != null; ancestor = ancestor.getParent()) {
                if (ancestor.getData(FOCUS_TRACKING_KEY) instanceof SQLEditor editor) {
                    editor.lastFocusedControl = control;
                    return;
                }
            }
        }
    }

    @Nullable
    private Control getActiveQueryResultControl() {
        CTabItem tab = getActiveResultsTab();
        if (tab != null && (tab.getData() instanceof QueryResultsContainer || tab.getData() instanceof SingleTabQueryProcessor)) {
            return tab.getControl();
        }
        return null;
    }

    @Nullable
    private Control getRestorableResultFocusControl() {
        Control control = lastFocusedControl;
        if (control == null || control.isDisposed() || !control.isVisible() || !control.isEnabled()) {
            return null;
        }
        Control resultControl = getActiveQueryResultControl();
        return resultControl != null && UIUtils.isParent(resultControl, control) ? control : null;
    }

    @Override
    public void setFocus() {
        Control control = getRestorableResultFocusControl();
        if (control == null || !control.setFocus()) {
            focusQueryEditor();
        } else {
            topBarMan.update(true);
        }
    }

    @Override
    public void selectAndReveal(int offset, int length) {
        super.selectAndReveal(offset, length);
        // Eclipse search can activate this editor before revealing a text match, restoring result focus first.
        if (getRestorableResultFocusControl() != null && getSite().getPage().getActivePart() == this) {
            focusQueryEditor();
        }
    }

    void focusQueryEditor() {
        lastFocusedControl = null;
        super.setFocus();
        topBarMan.update(true);
    }

    public void loadQueryPlan() {
        DBCQueryPlanner planner = GeneralUtils.adapt(getDataSource(), DBCQueryPlanner.class);
        ExplainPlanViewer planView = getPlanView(null, planner);

        if (planView != null) {
            showResultsPanel(false);
            if (!planView.loadQueryPlan(planner, planView)) {
                closeActiveTab();
            }
        }

    }

    public void explainQueryPlan() {
        if (!canProcessQueries()) {
            return;
        }

        // Notify listeners
        synchronized (listeners) {
            for (SQLEditorListener listener : listeners) {
                listener.beforeQueryPlanExplain();
            }
        }

        final SQLScriptElement scriptElement = extractActiveQuery();
        if (scriptElement == null) {
            setStatus(SQLEditorMessages.editors_sql_status_empty_query_string, DBPMessageType.ERROR);
            return;
        }
        if (!(scriptElement instanceof SQLQuery)) {
            setStatus("Can't explain plan for command", DBPMessageType.ERROR);
            return;
        }
        explainQueryPlan((SQLQuery) scriptElement);
    }

    private void explainQueryPlan(@NotNull SQLQuery sqlQuery) {
        DBCQueryPlanner planner = GeneralUtils.adapt(getDataSource(), DBCQueryPlanner.class);
        if (planner == null) {
            return;
        }
        switch (planner.getPlanStyle()) {
            case QUERY -> {
                explainPlanFromQuery(planner, sqlQuery);
                showResultsPanel(false);
            }
            case OUTPUT -> {
                explainPlanFromQuery(planner, sqlQuery);
                showResultsPanel(false);
                showOutputPanel(true);
            }
            case PLAN -> {
                RuntimeUtils.scheduleJob("Explain query plan", monitor -> {
                    DBCQueryPlannerConfiguration configuration = ExplainPlanViewer.makeExplainPlanConfiguration(monitor, planner);
                    if (configuration == null) {
                        return;
                    }
                    UIUtils.syncExec(() -> {
                        ExplainPlanViewer planView = getPlanView(sqlQuery, planner);
                        if (planView == null) {
                            return;
                        }
                        planView.explainQueryPlan(sqlQuery, planner, configuration);
                        showResultsPanel(false);
                    });
                });
            }
        }
    }

    private void showResultsPanel(boolean createQueryProcessor) {
        if (resultsSash.getMaximizedControl() == sqlEditorPanel) {
            toggleResultPanel(false, createQueryProcessor);
        }
    }

    @Nullable
    private ExplainPlanViewer getPlanView(@NotNull SQLQuery sqlQuery, @Nullable DBCQueryPlanner planner) {

        // 1. Determine whether planner supports plan extraction

        if (planner == null) {
            DBWorkbench.getPlatformUI().showError(
                SQLEditorMessages.editors_sql_error_execution_plan_title, SQLEditorMessages.sql_editor_execution_plan_unsupported);
            return null;
        }
        // Transform query parameters
        if (sqlQuery != null) {
            if (!transformQueryWithParameters(sqlQuery)) {
                return null;
            }
        }

        ExplainPlanViewer planView = null;

        if (sqlQuery != null) {
            for (CTabItem item : resultTabs.getItems()) {
                if (item.getData() instanceof ExplainPlanViewer pv) {
                    if (pv.getQuery() != null && pv.getQuery().equals(sqlQuery)) {
                        setResultTabSelection(item);
                        planView = pv;
                        break;
                    }
                }
            }
        }

        if (planView == null) {
            int maxPlanNumber = 0;
            for (CTabItem item : resultTabs.getItems()) {
                if (item.getData() instanceof ExplainPlanViewer) {
                    maxPlanNumber = Math.max(maxPlanNumber, ((ExplainPlanViewer) item.getData()).getPlanNumber());
                }
            }
            maxPlanNumber++;

            planView = new ExplainPlanViewer(this, this, resultTabs, maxPlanNumber);
            final CTabItem item = new CTabItem(resultTabs, SWT.CLOSE);
            item.setControl(planView.getControl());
            item.setText(SQLEditorMessages.editors_sql_error_execution_plan_title + " - " + maxPlanNumber);
            if (sqlQuery != null) {
                // Prepare query for tooltip
                String preparedText = sqlQuery.getText().replaceAll("[\n\r\t]{3,}", "");
                if (preparedText.length() > 300) {
                    item.setToolTipText(preparedText.substring(0, 300) + "...");
                } else {
                    item.setToolTipText(preparedText);
                }
            }
            item.setImage(IMG_EXPLAIN_PLAN);
            item.setData(planView);
            item.addDisposeListener(resultTabDisposeListener);
            UIUtils.disposeControlOnItemDispose(item);
            setResultTabSelection(item);
        }
        return planView;
    }

    private void explainPlanFromQuery(@NotNull DBCQueryPlanner planner, @NotNull SQLQuery sqlQuery) {
        final String[] planQueryString = new String[1];
        DBRRunnableWithProgress queryObtainTask = monitor -> {
            DBCQueryPlannerConfiguration configuration = ExplainPlanViewer.makeExplainPlanConfiguration(monitor, planner);
            if (configuration == null) {
                return;
            }
            try (DBCSession session = getExecutionContext().openSession(monitor, DBCExecutionPurpose.UTIL, "Prepare plan query")) {
                DBCPlan plan = planner.planQueryExecution(session, sqlQuery.getText(), configuration);
                planQueryString[0] = plan.getPlanQueryString();
            } catch (Exception e) {
                DBWorkbench.getPlatformUI().showError(
                    SQLEditorMessages.sql_editor_explain_error_title, SQLEditorMessages.editors_sql_error_execution_plan_message, e);
            }
        };
        if (RuntimeUtils.runTask(queryObtainTask, "Retrieve plan query", 5000) && !CommonUtils.isEmpty(planQueryString[0])) {
            SQLQuery planQuery = new SQLQuery(getDataSource(), planQueryString[0]);
            processQueries(Collections.singletonList(planQuery), false, true, false, true, null, null);
        }
    }

    public void processSQL(boolean newTab, boolean script) {
        processSQL(newTab, script, null, null);
    }

    public boolean processSQL(boolean newTab, boolean script, SQLQueryTransformer transformer, @Nullable SQLQueryListener queryListener) {
        return processSQL(newTab, script, false, transformer, queryListener);
    }

    public boolean processSQL(boolean newTab, boolean script, boolean executeFromPosition) {
        return processSQL(newTab, script, executeFromPosition, null, null);
    }

    public boolean processSQL(
        boolean newTab, boolean script, boolean executeFromPosition, SQLQueryTransformer transformer,
        @Nullable SQLQueryListener queryListener
    ) {
        IDocument document = getDocument();
        if (document == null) {
            setStatus(SQLEditorMessages.editors_sql_status_cant_obtain_document, DBPMessageType.ERROR);
            return false;
        }

        // Notify listeners
        synchronized (listeners) {
            for (SQLEditorListener listener : listeners) {
                listener.beforeQueryExecute(script, newTab);
            }
        }

        List<SQLScriptElement> elements;
        ITextSelection selection = (ITextSelection) getSelectionProvider().getSelection();
        // if we select several queries and press Run, they're intentionally goes into one SQLQuery
        // it's a workaround for cases where we can't correctly parse whole query
        // like in package declarations with multiple statements in body
        if (script) {
            if (executeFromPosition) {
                // Get all queries from the current position
                elements = extractScriptQueries(selection.getOffset(), document.getLength(), true, false, true);
                // Replace first query with query under cursor for case if the cursor is in the middle of the query
                elements.removeFirst();
                elements.addFirst(extractActiveQuery());
            } else {
                // Execute all SQL statements consequently
                if (selection != null && selection.getLength() > 1) {
                    elements = extractScriptQueries(selection.getOffset(), selection.getLength(), true, false, true);
                } else {
                    elements = extractScriptQueries(0, document.getLength(), true, false, true);
                }
            }
        } else {
            // Execute statement under cursor or selected text (if selection present)
            SQLScriptElement sqlQuery = extractActiveQuery();
            if (sqlQuery == null) {
                ResultSetViewer activeViewer = getActiveResultSetViewer();
                if (activeViewer != null) {
                    activeViewer.setStatus(SQLEditorMessages.editors_sql_status_empty_query_string, DBPMessageType.ERROR);
                }
                return false;
            } else {
                elements = Collections.singletonList(sqlQuery);
            }
        }
        try {
            if (transformer != null) {
                DBPDataSource dataSource = getDataSource();
                if (dataSource != null) {
                    List<SQLScriptElement> xQueries = new ArrayList<>(elements.size());
                    for (SQLScriptElement element : elements) {
                        if (element instanceof SQLQuery) {
                            SQLQuery query = transformer.transformQuery(dataSource, getSyntaxManager(), (SQLQuery) element);
                            if (!CommonUtils.isEmpty(query.getParameters())) {
                                query.setParameters(parseQueryParameters(query));
                            }
                            xQueries.add(query);
                        } else {
                            xQueries.add(element);
                        }
                    }
                    elements = xQueries;
                }
            }
        } catch (DBException e) {
            DBWorkbench.getPlatformUI().showError(
                SQLEditorMessages.sql_editor_bad_query_title, SQLEditorMessages.editors_sql_error_cant_execute_query_title, e);
            return false;
        }
        if (!CommonUtils.isEmpty(elements)) {
            return processQueries(elements, script, newTab, false, true, queryListener, null);
        } else {
            return false;
        }
    }

    public void exportDataFromQuery(@Nullable SQLScriptContext sqlScriptContext) {
        List<SQLScriptElement> elements = getSelectedQueries();

        if (!elements.isEmpty()) {
            processQueries(elements, false, false, true, true, null, sqlScriptContext);
        } else {
            DBWorkbench.getPlatformUI().showError(
                SQLEditorMessages.sql_editor_extract_data_title,
                SQLEditorMessages.sql_editor_extract_data_message
            );
        }
    }

    @NotNull
    public List<SQLScriptElement> getSelectedQueries() {
        List<SQLScriptElement> elements = new ArrayList<>();
        ITextSelection selection = (ITextSelection) getSelectionProvider().getSelection();

        if (selection.getLength() > 1) {
            elements.addAll(extractScriptQueries(selection.getOffset(), selection.getLength(), true, false, true));
        } else {
            SQLScriptElement query = extractActiveQuery();
            if (query != null) {
                elements.add(query);
            }
        }

        return elements;
    }

    public boolean processQueries(
        @NotNull final List<SQLScriptElement> queries,
        final boolean forceScript,
        boolean newTab,
        final boolean export,
        final boolean checkSession,
        @Nullable final SQLQueryListener queryListener,
        @Nullable final SQLScriptContext context
    ) {
        if (queries.isEmpty()) {
            // Nothing to process
            return false;
        }
        if (!canProcessQueries()) {
            return false;
        }

        final DBPDataSourceContainer container = getDataSourceContainer();
        if (checkSession) {
            try {
                boolean finalNewTab = newTab;
                final boolean wasDisconnected = container != null && !container.isConnected();
                DBRProgressListener connectListener = status -> {
                    if (!status.isOK() || container == null || !container.isConnected()) {
                        DBWorkbench.getPlatformUI().showError(
                            SQLEditorMessages.editors_sql_error_cant_obtain_session,
                            null,
                            status
                        );
                        return;
                    }
                    updateExecutionContext(() -> UIUtils.syncExec(() -> {
                        // Driver-specific parameter parsers were unavailable before connecting.
                        if (wasDisconnected && getDataSource() != null) {
                            for (SQLScriptElement query : queries) {
                                if (query instanceof SQLQuery sqlQuery) {
                                    sqlQuery.setParameters(parseQueryParameters(sqlQuery));
                                }
                            }
                        }
                        processQueries(queries, forceScript, finalNewTab, export, false, queryListener, context);
                    }));
                };
                if (!checkSession(connectListener)) {
                    return false;
                }
            } catch (DBException ex) {
                ResultSetViewer viewer = getActiveResultSetViewer();
                if (viewer != null) {
                    viewer.setStatus(ex.getMessage(), DBPMessageType.ERROR);
                }
                DBWorkbench.getPlatformUI().showError(
                    SQLEditorMessages.editors_sql_error_cant_obtain_session,
                    ex.getMessage()
                );
                return false;
            }
        }
        if (dataSourceContainer == null) {
            return false;
        }
        if (!dataSourceContainer.hasModifyPermission(DBPDataSourcePermission.PERMISSION_EXECUTE_SCRIPTS)) {
            DBWorkbench.getPlatformUI().showError(
                SQLEditorMessages.editors_sql_error_cant_execute_query_title,
                SQLEditorMessages.editors_sql_error_cant_execute_permissions_query_message
            );
            return false;
        }

        Map<SQLQuery, List<SQLObjectOperation>> objectOperationCache = new IdentityHashMap<>();
        if (dataSourceContainer.isConnectionReadOnly() &&
            queries.stream().anyMatch(q -> q instanceof SQLQuery sqlQuery &&
                (sqlQuery.isMutatingStatement() || isDDL(sqlQuery, objectOperationCache)))
        ) {
            DBWorkbench.getPlatformUI().showError(
                SQLEditorMessages.editors_sql_error_cant_execute_query_title,
                SQLEditorMessages.editors_sql_error_cant_execute_readonly_query_message
            );
            return false;
        }

        SQLScriptContext scriptContext = context;
        if (scriptContext == null) {
            scriptContext = createScriptContext();
        }

        if (stopDangerousQueriesExecutionConfirmation(
            getSite().getShell(), queries, query -> recognizeObjectOperation(query, objectOperationCache)
        )) {
            return false;
        }

        boolean isSingleQuery = queries.size() == 1;
        boolean isSingleQueryNotScript = isSingleQuery && !forceScript;
        if (!isHideQueryText() && resultsSash.getMaximizedControl() == sqlEditorPanel) {
            resultsSash.setMaximizedControl(null);
        }

        // Save editor
        if (getActivePreferenceStore().getBoolean(SQLPreferenceConstants.AUTO_SAVE_ON_EXECUTE) && isDirty()) {
            doSave(new NullProgressMonitor());
        }

        // Clear server console output
        if (getActivePreferenceStore().getBoolean(SQLPreferenceConstants.CLEAR_OUTPUT_BEFORE_EXECUTE)) {
            outputViewer.clearOutput();
        }

        boolean replaceCurrentTab = getActivePreferenceStore().getBoolean(SQLPreferenceConstants.RESULT_SET_REPLACE_CURRENT_TAB);

        if (!export && curQueryProcessor != null) {
            // We only need to prompt user to close extra (unpinned) tabs if:
            // 1. The user is not executing query in a new tab
            // 2. The user is executing script that may open several result sets
            //    and replace current tab on single query execution option is not set
            if (isResultSetAutoFocusEnabled && !newTab && (!isSingleQueryNotScript || (isSingleQueryNotScript && !replaceCurrentTab))) {
                int tabsClosed = closeExtraResultTabs(null, true, false);
                if (tabsClosed == IDialogConstants.CANCEL_ID) {
                    return false;
                } else if (tabsClosed == IDialogConstants.NO_ID) {
                    newTab = true;
                }
            }

            // Create new query processor if:
            // 1. New tab is explicitly requested
            // 1. Or all tabs are closed and no query processors are present
            // 2. Or current query processor has pinned tabs
            // 3. Or current query processor has running jobs
            // 4. Or current query processor is multi-tabbed and user wants single-tabbed or vice versa
            var noQueryProcessors = queryProcessors.isEmpty();
            var hasRunningJobs = !noQueryProcessors && curQueryProcessor.getRunningJobs() > 0;
            var hasPinnedTabs = !noQueryProcessors && curQueryProcessor.hasPinnedTabs();
            var needAnotherQueryProcessor = !noQueryProcessors && useTabPerQuery(isSingleQueryNotScript)
                && !(curQueryProcessor instanceof MultiTabsQueryProcessor);

            if (newTab || noQueryProcessors || hasRunningJobs || hasPinnedTabs || needAnotherQueryProcessor) {
                boolean foundSuitableTab = false;
                boolean anyNotPinnedTab = false;

                // Try to find suitable query processor among exiting ones if:
                // 1. New tab is not required
                // 2. The user is executing only single query
                if (!newTab && isSingleQueryNotScript) {
                    for (QueryProcessor processor : queryProcessors) {
                        if (!processor.hasPinnedTabs() && processor.getRunningJobs() == 0) {
                            foundSuitableTab = true;
                            curQueryProcessor = processor;
                            break;
                        }
                        anyNotPinnedTab = anyNotPinnedTab || !processor.hasPinnedTabs();
                    }
                }
                // Just create a new query processor
                if (!foundSuitableTab && (newTab || !anyNotPinnedTab)) {
                    // If we already have useless multi-tabbed processor, but we want single-tabbed, then get rid of the useless one  
                    if (needAnotherQueryProcessor
                        && curQueryProcessor.getResultContainers().size() == 1
                        && !curQueryProcessor.getFirstResults().viewer.hasData()
                    ) {
                        curQueryProcessor.getFirstResults().dispose();
                    }
                    createQueryProcessor(true, isSingleQueryNotScript, false);
                }
            }

            // Close all extra tabs of this query processor
            // if the user is executing only single query
            if (!newTab && isSingleQueryNotScript && curQueryProcessor.getResultContainers().size() > 1) {
                closeExtraResultTabs(curQueryProcessor, false, true);
            }

            CTabItem tabItem = curQueryProcessor.getFirstResults().getResultsTab();

            if (tabItem != null) {
                // Do not switch tab if Output tab is active
                CTabItem selectedTab = resultTabs.getSelection();
                if (selectedTab == null || selectedTab.getData() != outputViewer) {
                    setResultTabSelection(tabItem);
                }
            }
        }

        if (curQueryProcessor == null || (newTab
            && useTabPerQuery(isSingleQueryNotScript) == (curQueryProcessor instanceof SingleTabQueryProcessor))) {
            createQueryProcessor(true, isSingleQueryNotScript, true);
        }

        return curQueryProcessor.processQueries(
            scriptContext,
            queries,
            forceScript,
            false,
            export,
            !export && getActivePreferenceStore().getBoolean(SQLPreferenceConstants.RESULT_SET_CLOSE_ON_ERROR),
            queryListener
        );
    }

    public boolean isActiveQueryRunning() {
        return curQueryProcessor != null && curQueryProcessor.getRunningJobs() > 0;
    }

    public void cancelActiveQuery() {
        if (curQueryProcessor != null && isActiveQueryRunning()) {
            curQueryProcessor.cancelJob();
        }
    }

    @NotNull
    private SQLScriptContext createScriptContext() {
        java.nio.file.Path localFile = EditorUtils.getPathFromInput(getEditorInput());
        return new SQLScriptContext(
            globalScriptContext,
            SQLEditor.this,
            localFile,
            new OutputLogWriter(),
            new SQLEditorParametersProvider(getSite())
        );
    }

    /** Apply the SQL editor's statement safeguards to a single query outside an editor tab. */
    public static boolean confirmDangerousQuery(@NotNull Shell shell, @NotNull SQLSyntaxManager syntax, @NotNull SQLQuery query) {
        return !stopDangerousQueriesExecutionConfirmation(
            shell, List.of(query), q -> recognizeObjectOperations(q.getDataSource(), syntax, q).stream().findFirst().orElse(null)
        );
    }

    private static boolean stopDangerousQueriesExecutionConfirmation(
        @NotNull Shell shell,
        @NotNull List<SQLScriptElement> queries,
        @NotNull Function<SQLQuery, SQLObjectOperation> recognizeOperation
    ) {
        boolean isStopDropQueriesConfirmed = showDangerousQueriesStopExecutionConfirmation(
            getDropQueries(queries, recognizeOperation),
            (query, type) -> createDropQueryConfirmationDialog(shell, query, type)
        );
        return isStopDropQueriesConfirmed ||
            showDangerousQueriesStopExecutionConfirmation(
                getDangerousUpdateDeleteQueries(queries),
                (query, type) -> createDangerousUpdateDeleteQueryConfirmationDialog(shell, query, type)
            );
    }

    @NotNull
    private static List<SQLQuery> getDropQueries(
        @NotNull List<SQLScriptElement> queries,
        @NotNull Function<SQLQuery, SQLObjectOperation> recognizeOperation
    ) {
        return queries
            .stream()
            .filter(q -> q instanceof SQLQuery)
            .map(q -> (SQLQuery) q)
            .filter(query -> query.mayBeDDLStatement() &&
                (query.isDropDangerous() ||
                    isDropOperation(recognizeOperation.apply(query))))
            .toList();
    }

    private static boolean isDropOperation(@Nullable SQLObjectOperation operation) {
        return operation != null && operation.operation() == SQLObjectOperation.Operation.DROP;
    }

    private boolean isDDL(
        @NotNull SQLQuery query,
        @NotNull Map<SQLQuery, List<SQLObjectOperation>> objectOperationCache
    ) {
        return query.mayBeDDLStatement() && recognizeObjectOperation(query, objectOperationCache) != null;
    }

    @Nullable
    private SQLObjectOperation recognizeObjectOperation(@NotNull SQLQuery query) {
        return recognizeObjectOperations(query).stream().findFirst().orElse(null);
    }

    @NotNull
    private List<SQLObjectOperation> recognizeObjectOperations(@NotNull SQLQuery query) {
        return recognizeObjectOperations(getDataSource(), getSyntaxManager(), query);
    }

    @NotNull
    private static List<SQLObjectOperation> recognizeObjectOperations(
        @Nullable DBPDataSource dataSource,
        @NotNull SQLSyntaxManager syntaxManager,
        @NotNull SQLQuery query
    ) {
        List<SQLObjectOperation> operations = SQLObjectOperationRecognizer.recognizeAll(
            dataSource,
            syntaxManager.getDialect(),
            syntaxManager,
            query
        );
        if (!operations.isEmpty()) {
            return operations;
        }
        SQLObjectOperation operation = query.getObjectOperation();
        return operation == null ? List.of() : List.of(operation);
    }

    @Nullable
    private SQLObjectOperation recognizeObjectOperation(
        @NotNull SQLQuery query,
        @NotNull Map<SQLQuery, List<SQLObjectOperation>> objectOperationCache
    ) {
        return objectOperationCache.computeIfAbsent(query, this::recognizeObjectOperations)
            .stream()
            .findFirst()
            .orElse(null);
    }

    @NotNull
    private static List<SQLQuery> getDangerousUpdateDeleteQueries(@NotNull List<SQLScriptElement> queries) {
        return queries
            .stream()
            .filter(q -> q instanceof SQLQuery)
            .map(q -> (SQLQuery) q)
            .filter(SQLQuery::isDeleteUpdateDangerous)
            .toList();
    }

    private static boolean showDangerousQueriesStopExecutionConfirmation(
        @NotNull List<SQLQuery> dangerousQueries,
        @NotNull BiFunction<SQLQuery, Integer, Integer> dialogCreator
    ) {
        if (dangerousQueries.isEmpty()) {
            return false;
        }
        if (dangerousQueries.size() == 1) {
            return dialogCreator.apply(dangerousQueries.getFirst(), ConfirmationDialog.CONFIRM) != IDialogConstants.OK_ID;
        }
        for (SQLQuery query : dangerousQueries) {
            int dialogResult = dialogCreator.apply(query, ConfirmationDialog.CONFIRM_WITH_YES_TO_ALL);
            if (dialogResult == IDialogConstants.YES_TO_ALL_ID) {
                return false;
            } else if (dialogResult != IDialogConstants.OK_ID) {
                return true;
            }
        }
        return false;
    }

    private static int createDropQueryConfirmationDialog(@NotNull Shell shell, @NotNull SQLQuery dropQuery, int dialogType) {
        return ConfirmationDialog.confirmAction(
            shell,
            ConfirmationDialog.WARNING,
            ConfirmationConstants.CONFIRM_DROP_SQL_ID,
            dialogType,
            StringUtils.truncateText(dropQuery.getText(), MAX_QUERY_PREVIEW_LENGTH)
        );
    }

    private static int createDangerousUpdateDeleteQueryConfirmationDialog(
        @NotNull Shell shell,
        @NotNull SQLQuery dangerousQuery,
        int dialogType
    ) {
        String targetName = "multiple rows";
        if (dangerousQuery.getEntityMetadata(false) != null) {
            targetName = dangerousQuery.getEntityMetadata(false).getEntityName();
        }
        return ConfirmationDialog.confirmAction(
            shell,
            ConfirmationDialog.WARNING,
            ConfirmationConstants.CONFIRM_DANGER_SQL_ID,
            dialogType,
            dangerousQuery.getType().name(),
            targetName
        );
    }

    private void setStatus(String status, DBPMessageType messageType) {
        ResultSetViewer resultsView = getActiveResultSetViewer();
        if (resultsView != null) {
            resultsView.setStatus(status, messageType);
        }
    }

    private int closeExtraResultTabs(@Nullable QueryProcessor queryProcessor, boolean confirmClose, boolean keepFirstTab) {
        List<CTabItem> tabsToClose = new ArrayList<>();
        QueryProcessor processor = null;
        for (CTabItem item : resultTabs.getItems()) {
            if (item.getData() instanceof QueryResultsContainer) {
                processor = ((QueryResultsContainer) item.getData()).queryProcessor;
            } else if (item.getData() instanceof QueryProcessor) {
                processor = (QueryProcessor) item.getData();
            }
            if (item.getData() instanceof QueryProcessingComponent && item.getShowClose() && !isPinned(item)) {
                if (queryProcessor != null && queryProcessor != processor) {
                    continue;
                }
                if (queryProcessor != null && queryProcessor.resultContainers.size() < 2 && keepFirstTab) {
                    // Do not remove first tab for this processor
                    continue;
                }
                tabsToClose.add(item);
            } else if (item.getData() instanceof ExplainPlanViewer) {
                tabsToClose.add(item);
            }
        }
        if (tabsToClose.size() > 1 || (tabsToClose.size() == 1 && keepFirstTab)) {
            int confirmResult = IDialogConstants.YES_ID;
            if (confirmClose) {
                confirmResult = ConfirmationDialog.confirmAction(
                    getSite().getShell(),
                    ConfirmationDialog.WARNING,
                    SQLPreferenceConstants.CONFIRM_RESULT_TABS_CLOSE,
                    ConfirmationDialog.QUESTION_WITH_CANCEL,
                    tabsToClose.size()
                );
                if (confirmResult == IDialogConstants.CANCEL_ID || confirmResult < 0) {
                    return IDialogConstants.CANCEL_ID;
                }
            }
            if (confirmResult == IDialogConstants.YES_ID) {
                for (int i = 0; i < tabsToClose.size(); i++) {
                    if (i == 0 && tabsToClose.getFirst().getData() instanceof SingleTabQueryProcessor sqp && keepFirstTab) {
                        // to avoid concurrent modification exception
                        List<QueryResultsContainer> results = new ArrayList<>(sqp.getResultContainers());
                        results.stream().skip(1).forEach(QueryResultsContainer::dispose);
                    } else {
                        if (i == 0 && keepFirstTab) {
                            continue;
                        }
                        tabsToClose.get(i).dispose();
                    }
                }
            }
            return confirmResult;
        } else if (tabsToClose.size() == 1) {
            if (tabsToClose.getFirst().getData() instanceof SingleTabQueryProcessor sqp) {
                // to avoid concurrent modification exception
                List<QueryResultsContainer> results = new ArrayList<>(sqp.getResultContainers());
                results.forEach(QueryResultsContainer::dispose);
                tabsToClose.getFirst().dispose();
            }
        }
        // No need to close anything
        return IDialogConstants.IGNORE_ID;
    }

    public boolean transformQueryWithParameters(SQLQuery query) {
        return createScriptContext().fillQueryParameters(query, () -> null, false);
    }

    public void checkSessionAndConnect(DBRProgressListener onFinish) throws DBException {
        if (getDataSourceContainer() != null
            && getDataSourceContainer().isConnected()
            && getExecutionContext() != null
        ) {
            if (onFinish != null) {
                onFinish.onTaskFinished(Status.OK_STATUS);
            }
        } else {
            checkSession(status -> {
                if (status.isOK() && getExecutionContext() == null) {
                    status = GeneralUtils.makeErrorStatus("Failed to create execution context after session check");
                }

                if (onFinish != null) {
                    onFinish.onTaskFinished(status);
                }
            });
        }
    }

    private boolean checkSession(DBRProgressListener onFinish) throws DBException {
        DBPDataSourceContainer ds = getDataSourceContainer();
        if (ds == null) {
            throw new DBException("No active connection");
        }
        if (!ds.isConnected()) {
            boolean doConnect = ds.getPreferenceStore().getBoolean(SQLPreferenceConstants.EDITOR_CONNECT_ON_EXECUTE);
            if (doConnect) {
                return checkConnected(true, onFinish);
            } else {
                throw new DBException("Disconnected from database");
            }
        }
        DBPDataSource dataSource = ds.getDataSource();
        if (dataSource != null && executionContextProvider == null && shouldUseSeparateConnection(ds)
            && isolatedExecutionContext == null) {
            initSeparateConnection(dataSource, () -> onFinish.onTaskFinished(Status.OK_STATUS), false);
            return isolatedExecutionContext != null;
        }
        return true;
    }

    /**
     * Handles datasource change action in UI
     */
    private void fireDataSourceChange() {
        updateExecutionContext(null);
        UIUtils.syncExec(this::onDataSourceChange);
    }

    protected void onDataSourceChange() {
        this.onDataSourceChange(true);
    }

    protected void onDataSourceChange(boolean contextChanged) {
        if (contextChanged) {
            reloadSyntaxRules();
        }
        if (resultsSash == null || resultsSash.isDisposed()) {
            return;
        }

        DBPDataSourceContainer dsContainer = getDataSourceContainer();
        DatabaseEditorUtils.setPartBackground(this, resultsSash);
        if (sqlEditorPanel != null) {
            DatabaseEditorUtils.setPartBackground(this, sqlEditorPanel);
        }
        if (resultTabs != null) {
            DatabaseEditorUtils.setPartBackground(this, resultTabs);
        }
        // Native toolbar items must be restyled after the datasource marker is set.
        if (topBarMan != null && topBarMan.getControl() instanceof ToolBar topBar) {
            CSSUtils.applyStyles(topBar);
        }
        if (bottomBarMan != null && bottomBarMan.getControl() instanceof ToolBar bottomBar) {
            CSSUtils.applyStyles(bottomBar);
        }

        // Repaint the workbench editor tab folder so the custom tab renderer
        // picks up the new connection color immediately after a connection change
        if (resultsSash != null && !resultsSash.isDisposed()) {
            for (Composite c = resultsSash; c != null; c = c.getParent()) {
                if (!c.isDisposed() && c.getParent() instanceof CTabFolder tabFolder) {
                    tabFolder.redraw();
                    break;
                }
            }
        }

        DBCExecutionContext executionContext = getExecutionContext();
        if (executionContext != null) {
            EditorUtils.setInputDataSource(getEditorInput(), new SQLNavigatorContext(executionContext));
        }
        refreshActions();

        refreshEditorIconAndTitle();

        SQLEditorPropertyTester.firePropertyChange(SQLEditorPropertyTester.PROP_CAN_EXECUTE_NATIVE);

        firePropertyChange(IWorkbenchPartConstants.PROP_TITLE);

        if (getSite() != null) {
            IWorkbenchWindow window = getSite().getWorkbenchWindow();
            IWorkbenchPage page = window.getActivePage();
            if (page != null && page.getActiveEditor() == this) {
                UIExecutionQueue.queueExec(() -> DataSourceToolbarUtils.refreshSelectorToolbar(window));
            }
        }

        if (syntaxLoaded && lastExecutionContext == executionContext) {
            return;
        }

        if (curResultsContainer != null) {
            ResultSetViewer rsv = curResultsContainer.getResultSetController();
            if (rsv != null) {
                if (executionContext == null) {
                    rsv.setStatus(ModelMessages.error_not_connected_to_database);
                } else {
                    rsv.setStatus(
                        SQLEditorMessages.editors_sql_staus_connected_to + executionContext.getDataSource().getContainer().getName()
                            + "'"); //$NON-NLS-2$
                }
            }
        }

        if (lastExecutionContext == null || executionContext == null
            || lastExecutionContext.getDataSource() != executionContext.getDataSource()) {
            // Update command states
            SQLEditorPropertyTester.firePropertyChange(SQLEditorPropertyTester.PROP_CAN_EXECUTE);
            SQLEditorPropertyTester.firePropertyChange(SQLEditorPropertyTester.PROP_CAN_EXPLAIN);
        }

        if (!isHideQueryText()) {
            if (dsContainer == null) {
                resultsSash.setMaximizedControl(sqlEditorPanel);
            } else {
                if (curQueryProcessor != null && curQueryProcessor.getFirstResults().hasData()) {
                    resultsSash.setMaximizedControl(null);
                }
            }
        }

        lastExecutionContext = executionContext;
        syntaxLoaded = true;

        loadActivePreferenceSettings();

        if (dsContainer != null) {
            globalScriptContext.loadVariables(dsContainer.getDriver(), null);
        } else {
            globalScriptContext.clearVariables();
        }

        if (outputViewer != null && executionContext != null) {
            outputViewer.setExecutionContext(executionContext);
        }
    }

    /**
     * Build and update icon and title
     */
    public void refreshEditorIconAndTitle() {
        if (tmpImage != null) {
            tmpImage.dispose();
            tmpImage = null;
        }
        DBPDataSourceContainer dsContainer = getDataSourceContainer();
        setPartName(getEditorName());

        DBPImage bottomLeft;
        DBPImage bottomRight;

        if (getExecutionContext() == null) {
            if (dsContainer instanceof DBPStatefulObject && ((DBPStatefulObject) dsContainer).getObjectState() == DBSObjectState.INVALID) {
                bottomRight = DBIcon.OVER_ERROR;
            } else {
                bottomRight = null;
            }
        } else {
            bottomRight = DBIcon.OVER_SUCCESS;
        }

        if (SQLEditorUtils.isSQLSyntaxParserApplied(getEditorInput())) {
            bottomLeft = null;
        } else {
            bottomLeft = DBIcon.OVER_RED_LAMP;
        }

        if (baseEditorIcon == null) {
            baseEditorIcon = new DBIconBinary(null, getTitleImage());
        }
        if (bottomLeft != null || bottomRight != null) {
            DBPImage image = new DBIconComposite(baseEditorIcon, false, null, null, bottomLeft, bottomRight);
            editorImage = DBeaverIcons.getImage(image, false);
            tmpImage = editorImage;
        } else {
            editorImage = DBeaverIcons.getImage(baseEditorIcon);
        }
        setTitleImage(editorImage);
    }

    @Override
    public void beforeConnect() {
    }

    @Override
    public void beforeDisconnect() {
        closeAllJobs();
    }

    @Override
    public void dispose() {
        IWorkbenchPartSite site = getSite();
        ICommandService commandService = site == null ? null : site.getService(ICommandService.class);
        if (commandService != null) {
            commandService.removeExecutionListener(saveCommandListener);
        }
        // Normally done by the results sash dispose listener already
        attachResultsPanel();

        if (extraPresentationManager != null) {
            extraPresentationManager.dispose();
        }

        // Release ds container
        releaseContainer();
        closeAllJobs();

        final IEditorInput editorInput = getEditorInput();
        IFile sqlFile = EditorUtils.getFileFromInput(editorInput);

        logViewer = null;
        outputViewer = null;

        queryProcessors.clear();
        curResultsContainer = null;
        curQueryProcessor = null;

        { // Clean up the add-ins in reverse order
            ListIterator<SQLEditorAddIn> addInsIterator = addIns.listIterator(addIns.size());
            while (addInsIterator.hasPrevious()) {
                SQLEditorAddIn addIn = addInsIterator.previous();
                try {
                    addIn.cleanup(this);
                } catch (Throwable ex) {
                    log.error("Error during SQL editor add-in cleanup", ex); //$NON-NLS-1$
                }
            }
        }

        super.dispose();

        if (sqlFile != null && !PlatformUI.getWorkbench().isClosing() && !DBWorkbench.isDistributed()) {
            deleteFileIfEmpty(sqlFile);
        }

        UIUtils.dispose(tmpImage);
        tmpImage = null;
        baseEditorIcon = null;
        editorImage = null;
    }

    @Override
    public void editorContextMenuAboutToShow(@NotNull IMenuManager menu) {
        super.editorContextMenuAboutToShow(menu);

        if (!extraPresentationManager.presentations.isEmpty()) {
            for (Map.Entry<SQLPresentationDescriptor, SQLEditorPresentation> entry : extraPresentationManager.presentations.entrySet()) {
                SQLPresentationDescriptor pd = entry.getKey();
                if (pd == extraPresentationManager.activePresentationDescriptor) {
                    continue;
                }
                menu.insertAfter(GROUP_SQL_EXTRAS, new Action(pd.getDescription(), DBeaverIcons.getImageDescriptor(pd.getIcon())) {
                    @Override
                    public void run() {
                        showExtraPresentation(pd);
                    }
                });
            }
            menu.insertAfter(GROUP_SQL_EXTRAS, new Separator("presentations"));
        }
    }

    private void deleteFileIfEmpty(IFile sqlFile) {
        if (sqlFile == null || !sqlFile.exists()) {
            return;
        }
        SQLPreferenceConstants.EmptyScriptCloseBehavior emptyScriptCloseBehavior
            = SQLPreferenceConstants.EmptyScriptCloseBehavior.getByName(
            getActivePreferenceStore().getString(SQLPreferenceConstants.SCRIPT_DELETE_EMPTY));
        if (emptyScriptCloseBehavior == SQLPreferenceConstants.EmptyScriptCloseBehavior.NOTHING) {
            return;
        }

        if (!sqlFile.exists() || ResourceUtils.getFileLength(sqlFile) != 0) {
            // Not empty
            return;
        }
        try {
            IProgressMonitor monitor = new NullProgressMonitor();
            if (emptyScriptCloseBehavior == SQLPreferenceConstants.EmptyScriptCloseBehavior.DELETE_NEW) {
                IFileState[] fileHistory = sqlFile.getHistory(monitor);
                if (!ArrayUtils.isEmpty(fileHistory)) {
                    for (IFileState historyItem : fileHistory) {
                        try (InputStream contents = historyItem.getContents()) {
                            int cValue = contents.read();
                            if (cValue != -1) {
                                // At least once there was some content saved
                                return;
                            }
                        }
                    }
                }
            }
            // This file is empty and never (at least during this session) had any contents.
            // Drop it.
            if (sqlFile.exists()) {
                log.debug("Delete empty SQL script '" + sqlFile.getFullPath().toOSString() + "'");
                sqlFile.delete(true, monitor);
            }
        } catch (Exception e) {
            log.error("Error deleting empty script file", e); //$NON-NLS-1$
        }
    }

    private void closeAllJobs() {
        for (QueryProcessor queryProcessor : queryProcessors) {
            queryProcessor.closeJob();
        }
    }

    private int getTotalQueryRunning() {
        int jobsRunning = 0;
        for (QueryProcessor queryProcessor : queryProcessors) {
            jobsRunning += queryProcessor.getRunningJobs();
        }
        return jobsRunning;
    }

    @Override
    public void handleDataSourceEvent(@NotNull final DBPEvent event) {
        final boolean dsEvent = event.getObject() == getDataSourceContainer();
        final boolean objectEvent = event.getObject() != null && event.getObject().getDataSource() == getDataSource();
        final boolean registryEvent = getDataSourceContainer() != null && event.getData() == getDataSourceContainer().getRegistry();
        if (dsEvent || objectEvent || registryEvent) {
            UIUtils.asyncExec(
                () -> {
                    switch (event.getAction()) {
                        case OBJECT_REMOVE:
                            if (dsEvent) {
                                setDataSourceContainer(null);
                            }
                            break;
                        case OBJECT_UPDATE:
                        case OBJECT_SELECT:
                            if (objectEvent) {
                                setPartName(getEditorName());
                                // Active schema was changed? Update title and tooltip
                                firePropertyChange(IWorkbenchPartConstants.PROP_TITLE);
                            }
                            break;
                        case BEFORE_CONNECT:
                        case AFTER_CONNECT:
                            break;
                        default:
                            break;
                    }
                    updateExecutionContext(null);
                    boolean contextChanged = isContextChanged(event);
                    onDataSourceChange(contextChanged);
                }
            );
        }
    }

    private boolean isContextChanged(DBPEvent event) {
        DBPEvent.Action eventAction = event.getAction();
        DBSObject eventObject = event.getObject();
        boolean isEditorContext = eventObject == this.getDataSourceContainer() || event.getData() == this.getExecutionContext();
        boolean contextChanged = event.getData() == DBPEvent.METADATA_REFRESH ||
            isEditorContext && eventAction.equals(DBPEvent.Action.OBJECT_UPDATE);
        if (!contextChanged && isEditorContext && eventAction.equals(DBPEvent.Action.OBJECT_SELECT) && event.getEnabled()) {
            DBCExecutionContext execContext = this.getExecutionContext();
            if (execContext != null) {
                DBCExecutionContextDefaults<?, ?> ctxDefault = execContext.getContextDefaults();
                if (ctxDefault != null && eventObject != null) {
                    boolean defaultChanged = eventObject == ctxDefault.getDefaultCatalog() || eventObject == ctxDefault.getDefaultSchema();
                    if (lastExecutionContext != isolatedExecutionContext || defaultChanged) {
                        contextChanged = true;
                    }
                }
            }
        }
        return contextChanged;
    }

    @Override
    public void doSave(IProgressMonitor monitor) {
        if (isNonPersistentEditor()) {
            int decision = ConfirmationDialog.confirmAction(
                getSite().getShell(),
                ConfirmationDialog.INFORMATION,
                SQLPreferenceConstants.CONFIRM_SAVE_SQL_CONSOLE,
                ConfirmationDialog.QUESTION
            );
            if (decision == IDialogConstants.YES_ID) {
                saveAsNewScript();
            }
            return;
        }

        if (!EditorUtils.isInAutoSaveJob()) {
            monitor.beginTask("Save data changes...", 1);
            try {
                monitor.subTask("Save '" + getPartName() + "' changes...");
                SaveJob saveJob = new SaveJob();
                saveJob.schedule();

                // Wait until job finished
                UIUtils.waitJobCompletion(saveJob, monitor);
                if (!saveJob.success) {
                    monitor.setCanceled(true);
                    return;
                }
            } finally {
                monitor.done();
            }
        }

        if (extraPresentationManager.activePresentation instanceof ISaveablePart) {
            ((ISaveablePart) extraPresentationManager.activePresentation).doSave(monitor);
        }
        // Format only the save requested by the Save command, once, and only if the script text was changed
        boolean formatOnSave = isSaveCommandTarget;
        isSaveCommandTarget = false;
        if (formatOnSave && isScriptDirty() && getActivePreferenceStore().getBoolean(SQLPreferenceConstants.FORMAT_ON_SAVE)) {
            formatScript();
        }
        super.doSave(monitor);

        updateDataSourceContainer();
    }

    private boolean isScriptDirty() {
        IDocumentProvider provider = getDocumentProvider();
        return provider != null && provider.canSaveDocument(getEditorInput());
    }

    /**
     * Formats the whole script with the SQL formatter. The source viewer keeps the selection
     * and the caret, and formatting is a single undo step. If the formatter fails, the error
     * is logged and the script is saved as it is.
     */
    private void formatScript() {
        ISourceViewer viewer = getSourceViewer();
        if (viewer == null || viewer.getDocument() == null) {
            return;
        }
        ITextOperationTarget target = viewer.getTextOperationTarget();
        if (target == null || !target.canDoOperation(ISourceViewer.FORMAT)) {
            return;
        }
        // Neither a selection nor "Format active query only" applies here, the whole script is formatted
        setFormatWholeScript(true);
        try {
            target.doOperation(ISourceViewer.FORMAT);
        } catch (RuntimeException e) {
            // A formatter failure must not prevent the script from being saved
            log.error("Error formatting the script on save", e);
        } finally {
            setFormatWholeScript(false);
        }
    }

    @Override
    public boolean isSaveAsAllowed() {
        return true;
    }

    @Override
    public void doSaveAs() {
        saveToExternalFile();
    }

    private synchronized void doScriptAutoSave() {
        if (scriptAutoSavejob == null) {
            scriptAutoSavejob = new ScriptAutoSaveJob();
        } else {
            scriptAutoSavejob.cancel();
        }
        scriptAutoSavejob.schedule(1000);
    }

    @Override
    public int promptToSaveOnClose() {
        int jobsRunning = getTotalQueryRunning();
        if (jobsRunning > 0) {
            log.warn("There are " + jobsRunning + " SQL job(s) still running in the editor");

            if (ConfirmationDialog.confirmAction(
                null,
                ConfirmationDialog.WARNING,
                SQLPreferenceConstants.CONFIRM_RUNNING_QUERY_CLOSE,
                ConfirmationDialog.QUESTION,
                jobsRunning
            ) != IDialogConstants.YES_ID) {
                return ISaveablePart2.CANCEL;
            }
        }

        for (QueryProcessor queryProcessor : queryProcessors) {
            for (QueryResultsContainer resultsProvider : queryProcessor.getResultContainers()) {
                ResultSetViewer rsv = resultsProvider.getResultSetController();
                if (rsv != null && rsv.isDirty()) {
                    return rsv.promptToSaveOnClose();
                }
            }
        }

        // Cancel running jobs (if any) and close results tabs
        for (QueryProcessor queryProcessor : queryProcessors) {
            queryProcessor.cancelJob();
            // FIXME: it is a hack (to avoid asking "Save script?" because editor is marked as dirty while queries are running)
            // FIXME: make it better
            // heavy abstractions leakage
            queryProcessor.getCurJobRunning().updateAndGet(i -> 0);
        }

        // End transaction
        if (isolatedExecutionContext != null) {
            UIServiceConnections serviceConnections = DBWorkbench.getService(UIServiceConnections.class);
            if (serviceConnections != null && !serviceConnections.checkAndCloseActiveTransaction(
                new DBCExecutionContext[] {isolatedExecutionContext})
            ) {
                return ISaveablePart2.CANCEL;
            }
        }

        // That's fine
        if (isNonPersistentEditor()) {
            return ISaveablePart2.NO;
        }

        updateDirtyFlag();

        IFile fileFromInput = EditorUtils.getFileFromInput(this.getEditorInput());
        if (getActivePreferenceStore().getBoolean(SQLPreferenceConstants.AUTO_SAVE_ON_CLOSE)
            && (fileFromInput == null || fileFromInput.isSynchronized(0))
        ) {
            return ISaveablePart2.YES;
        }

        if (super.isDirty() || (extraPresentationManager.activePresentation instanceof ISaveablePart
            && ((ISaveablePart) extraPresentationManager.activePresentation).isDirty())) {
            return ISaveablePart2.DEFAULT;
        }
        return ISaveablePart2.YES;
    }

    @Override
    protected void handleExceptionOnSave(CoreException exception, IProgressMonitor progressMonitor) {
        IDocumentProvider provider= getDocumentProvider();
        if (provider instanceof IDocumentProviderExtension5 providerExt
            && providerExt.isNotSynchronizedException(getEditorInput(), exception)
        ){
            String[] buttons = new String[]{
                SQLEditorMessages.update_conflict_message_overwrite,
                SQLEditorMessages.update_conflict_message_revert,
                WorkbenchMessages.SaveableHelper_Cancel
            };
            MessageDialog dialog = new MessageDialog(
                UIUtils.getActiveShell(),
                WorkbenchMessages.Save_Resource,
                null,
                NLS.bind(SQLEditorMessages.update_conflict_message, this.getEditorInput().getName()),
                MessageDialog.NONE,
                0,
                buttons
            ) {
                @Override
                protected int getShellStyle() {
                    return SWT.CLOSE | SWT.TITLE | SWT.BORDER | SWT.APPLICATION_MODAL | SWT.SHEET | getDefaultOrientation();
                }
            };
            int response = dialog.open();
            if (response == 0) { // overwrite
                performSave(true, progressMonitor);
            } else if (response == 1) { // revert
                doRevertToSaved();
            } else if (progressMonitor != null) { //cancel
                progressMonitor.setCanceled(true);
            }
        } else {
            super.handleExceptionOnSave(exception, progressMonitor);
        }
    }

    protected void afterSaveToFile(Path saveFile) {
        try {
            IFileStore fileStore = EFS.getStore(saveFile.toFile().toURI());
            IEditorInput input = new FileStoreEditorInput(fileStore);

            EditorUtils.setInputDataSource(input, new SQLNavigatorContext(getDataSourceContainer(), getExecutionContext()));
            setInput(input);
        } catch (CoreException e) {
            DBWorkbench.getPlatformUI().showError(
                SQLEditorMessages.sql_editor_file_save_title, SQLEditorMessages.sql_editor_external_file_open_error, e);
        }
    }

    public boolean supportsRename() {
        return true;
    }

    @Override
    public void saveToExternalFile() {
        saveToExternalFile(getScriptDirectory());
    }

    public void saveAsNewScript() {
        final SQLNavigatorContext context = new SQLNavigatorContext(getDataSourceContainer(), getExecutionContext());
        final IDocument document = getDocument();

        if (document == null) {
            return;
        }

        try {
            final IFile script = SQLEditorUtils.createNewScript(getProject(), null, context);
            final byte[] contents = document.get().getBytes(ResourcesPlugin.getEncoding());
            script.setContents(new ByteArrayInputStream(contents), IResource.FORCE, new NullProgressMonitor());

            final FileEditorInput input = new FileEditorInput(script);
            EditorUtils.setInputDataSource(input, context);
            setInput(input);
        } catch (Exception e) {
            DBWorkbench.getPlatformUI().showError(SQLEditorMessages.sql_editor_file_save_title, SQLEditorMessages.sql_editor_file_save_error, e);
        }
    }

    @Nullable
    private String getScriptDirectory() {
        final File inputFile = EditorUtils.getLocalFileFromInput(getEditorInput());
        if (inputFile != null) {
            return inputFile.getParent();
        }
        final DBPWorkspaceDesktop workspace = DBPPlatformDesktop.getInstance().getWorkspace();
        DBPProject activeProject = workspace.getActiveProject();
        final IFolder root = activeProject == null ? null :
            workspace.getResourceDefaultRoot(activeProject, ScriptsHandlerImpl.class, false);
        if (root != null) {
            URI locationURI = root.getLocationURI();
            if (IOUtils.isLocalURI(locationURI)) {
                return new File(locationURI).toString();
            }
        }
        return null;
    }

    @Nullable
    private ResultSetViewer getActiveResultSetViewer() {
        if (curResultsContainer != null) {
            return curResultsContainer.getResultSetController();
        }
        return null;
    }

    void showScriptPositionRuler(boolean show) {
        IColumnSupport columnSupport = getAdapter(IColumnSupport.class);
        if (columnSupport != null) {
            RulerColumnDescriptor positionColumn = RulerColumnRegistry.getDefault().getColumnDescriptor(ScriptPositionColumn.ID);
            columnSupport.setColumnVisible(positionColumn, show);
        }
    }

    private void showStatementInEditor(final SQLQuery query, boolean select) {
        UIUtils.runUIJob("Select SQL query in editor", monitor -> {
            if (isDisposed()) {
                return;
            }
            if (select) {
                selectAndReveal(query.getOffset(), query.getLength());
                setStatus(query.getText(), DBPMessageType.INFORMATION);
            } else {
                getSourceViewer().revealRange(query.getOffset(), query.getLength());
            }
        });
    }

    @Override
    public void reloadSyntaxRules() {
        super.reloadSyntaxRules();
        if (outputViewer != null) {
            outputViewer.refreshStyles();
        }
    }

    private QueryProcessor createQueryProcessor(boolean setSelection, boolean singleQuery, boolean makeDefault) {
        final QueryProcessor queryProcessor = useTabPerQuery(singleQuery)
            ? new MultiTabsQueryProcessor(this, singleQuery, makeDefault)
            : new SingleTabQueryProcessor(this, makeDefault);
        curQueryProcessor = queryProcessor;
        curResultsContainer = queryProcessor.getFirstResults();
        if (setSelection) {
            CTabItem tabItem = curResultsContainer.getResultsTab();
            if (tabItem != null) {
                setResultTabSelection(tabItem);
            }
        }

        return queryProcessor;
    }

    @Override
    public void preferenceChange(PreferenceChangeEvent event) {
        switch (event.getProperty()) {
            case ModelPreferences.SCRIPT_STATEMENT_DELIMITER:
            case ModelPreferences.SCRIPT_IGNORE_NATIVE_DELIMITER:
            case ModelPreferences.SCRIPT_STATEMENT_DELIMITER_BLANK:
            case ModelPreferences.SQL_PARAMETERS_ENABLED:
            case ModelPreferences.SQL_ANONYMOUS_PARAMETERS_MARK:
            case ModelPreferences.SQL_ANONYMOUS_PARAMETERS_ENABLED:
            case ModelPreferences.SQL_VARIABLES_ENABLED:
            case ModelPreferences.SQL_NAMED_PARAMETERS_PREFIX:
            case ModelPreferences.SQL_CONTROL_COMMAND_PREFIX:
                reloadSyntaxRules();
                return;
            case SQLPreferenceConstants.RESULT_SET_ORIENTATION:
                updateResultSetOrientation();
                return;
            case SQLPreferenceConstants.EDITOR_SEPARATE_CONNECTION: {
                // Save current datasource (we want to keep it here)
                DBPDataSource dataSource = curDataSource;
                releaseExecutionContext();
                // Restore cur data source (as it is reset in releaseExecutionContext)
                curDataSource = dataSource;
                if (dataSource != null && shouldUseSeparateConnection(dataSource.getContainer())) {
                    initSeparateConnection(dataSource, null, false);
                }
                return;
            }
            case SQLPreferenceConstants.SCRIPT_TITLE_PATTERN:
                setPartName(getEditorName());
                return;
            case SQLPreferenceConstants.MULTIPLE_RESULTS_PER_TAB: {
                updateMultipleResultsPerTabToolItem();
                return;
            }
        }

        EditorPartContextualProperty contextualPropInfo = event.getProperty() == null
            ? null
            : EditorPartContextualProperty.findInfo(event.getProperty());
        boolean triggersDataSourceChanged = contextualPropInfo == null || contextualPropInfo.triggersDataSourceChangedEvent;

        UIUtils.asyncExec(() -> {
            if (topBarMan != null) {
                topBarMan.update(true);
            }
        });
        this.setCompletionContext(new SQLEditorCompletionContext(this));

        if (triggersDataSourceChanged) {
            fireDataSourceChanged(event);
        }

        super.preferenceChange(event);
    }

    private void fireDataSourceChanged(PreferenceChangeEvent event) {
        // Notify listeners
        synchronized (listeners) {
            for (SQLEditorListener listener : listeners) {
                try {
                    listener.onDataSourceChanged(event);
                } catch (Throwable ex) {
                    log.debug(ex);
                }
            }
        }
    }

    /**
     * Sash between the SQL editor and the results panel.
     * <p>
     * While the results panel is shown in a separate window the sash contains only the editor panel.
     * Requests to show (or maximize) the results panel then keep the editor panel maximized
     * and bring the results window to front instead, so the existing show/hide logic keeps working.
     */
    private final class ResultsSashForm extends SashForm {
        ResultsSashForm(@NotNull Composite parent, int style) {
            super(parent, style);
        }

        @Override
        public void setMaximizedControl(@Nullable Control control) {
            SQLResultsDetachedWindow window = detachedResultsWindow;
            if (window != null && control != sqlEditorPanel) {
                super.setMaximizedControl(sqlEditorPanel);
                window.reveal();
                return;
            }
            super.setMaximizedControl(control);
        }
    }

    public enum ResultSetOrientation {
        HORIZONTAL(
            SWT.VERTICAL,
            SQLEditorMessages.sql_editor_result_set_orientation_horizontal,
            SQLEditorMessages.sql_editor_result_set_orientation_horizontal_tip,
            true
        ),
        VERTICAL(
            SWT.HORIZONTAL,
            SQLEditorMessages.sql_editor_result_set_orientation_vertical,
            SQLEditorMessages.sql_editor_result_set_orientation_vertical_tip,
            true
        ),
        DETACHED(
            SWT.VERTICAL,
            SQLEditorMessages.sql_editor_result_set_orientation_detached,
            SQLEditorMessages.sql_editor_result_set_orientation_detached_tip,
            false
        );

        private final int sashOrientation;
        private final String label;
        private final String description;
        private final boolean supported;

        ResultSetOrientation(int sashOrientation, String label, String description, boolean supported) {
            this.sashOrientation = sashOrientation;
            this.label = label;
            this.description = description;
            this.supported = supported;
        }

        public int getSashOrientation() {
            return sashOrientation;
        }

        public String getLabel() {
            return label;
        }

        public String getDescription() {
            return description;
        }

        public boolean isSupported() {
            return supported;
        }
    }

    public static class ResultSetOrientationMenuContributor extends CompoundContributionItem {
        @Override
        protected IContributionItem[] getContributionItems() {
            IEditorPart activeEditor = UIUtils.getActiveWorkbenchWindow().getActivePage().getActiveEditor();
            if (!(activeEditor instanceof SQLEditorBase)) {
                return new IContributionItem[0];
            }
            final DBPPreferenceStore preferenceStore = DBWorkbench.getPlatform().getPreferenceStore();
            String curPresentation = preferenceStore.getString(SQLPreferenceConstants.RESULT_SET_ORIENTATION);
            ResultSetOrientation[] orientations = ResultSetOrientation.values();
            List<IContributionItem> items = new ArrayList<>(orientations.length);
            for (final ResultSetOrientation orientation : orientations) {
                Action action = new Action(orientation.getLabel(), Action.AS_RADIO_BUTTON) {
                    @Override
                    public void run() {
                        preferenceStore.setValue(SQLPreferenceConstants.RESULT_SET_ORIENTATION, orientation.name());
                        PrefUtils.savePreferenceStore(preferenceStore);
                    }
                };
                action.setDescription(orientation.getDescription());
                if (!orientation.isSupported()) {
                    action.setEnabled(false);
                }
                if (orientation.name().equals(curPresentation)) {
                    action.setChecked(true);
                }
                items.add(new ActionContributionItem(action));
            }
            return items.toArray(new IContributionItem[0]);
        }
    }

    interface QueryProcessingComponent {
    }

    int obtainDesiredTabIndex(boolean makeDefault) {
        int tabCount = resultTabs.getItemCount();
        int tabIndex = 0;
        if (!makeDefault) {
            for (int i = tabCount; i > 0; i--) {
                if (resultTabs.getItem(i - 1).getData() instanceof QueryProcessingComponent) {
                    tabIndex = i;
                    break;
                }
            }
        }
        return tabIndex;
    }

    @NotNull
    protected QueryResultsDecorator createQueryResultsDecorator(boolean singleQuery) {
        return new QueryResultsDecorator() {
            @Override
            public long getDecoratorFeatures() {
                long features = super.getDecoratorFeatures();
                if (!singleQuery) {
                    features |= FEATURE_DECORATE_ON_DEMAND;
                }
                return features;
            }

            @Override
            public String getEmptyDataDescription() {
                String execQuery = ActionUtils.findCommandDescription(SQLEditorCommands.CMD_EXECUTE_STATEMENT, getSite(), true);
                String execScript = ActionUtils.findCommandDescription(SQLEditorCommands.CMD_EXECUTE_SCRIPT, getSite(), true);
                return NLS.bind(SQLEditorMessages.sql_editor_resultset_filter_panel_control_execute_to_see_result, execQuery, execScript);
            }
        };
    }

    int getMaxResultsTabIndex() {
        int maxIndex = 0;
        for (CTabItem tab : resultTabs.getItems()) {
            if (tab.getData() instanceof QueryResultsContainer qrc) {
                maxIndex = Math.max(maxIndex, qrc.getResultSetIndex());
            }
            if (tab.getData() instanceof SingleTabQueryProcessor stqp) {
                List<QueryResultsContainer> results = stqp.getResultContainers();
                maxIndex = Math.max(maxIndex, results.getLast().getResultSetIndex());
            }
        }
        return maxIndex;
    }

    String getResultsTabName(int resultSetNumber, int queryIndex, String name) {
        String tabName = name;
        if (CommonUtils.isEmpty(tabName)) {
            tabName = SQLEditorMessages.editors_sql_data_grid;
        }
        tabName += " " + (queryIndex + 1);
        if (resultSetNumber > 0) {
            tabName += " (" + (resultSetNumber + 1) + ")";
        }
        return tabName;
    }

    public static class SQLEditorQueryListener implements SQLQueryListener {
        private final QueryProcessor queryProcessor;
        private boolean scriptMode;
        private long lastUIUpdateTime;
        private final ITextSelection originalSelection;
        private int topOffset, visibleLength;
        private final boolean closeTabOnError;
        private boolean resultsMaximizedBeforeScript;
        private boolean metadataChanged;
        private SQLMetadataRefreshTransactionCoordinator.Handling metadataRefreshHandling;
        private SQLQueryListener extListener;

        SQLEditorQueryListener(QueryProcessor queryProcessor, boolean closeTabOnError) {
            this.originalSelection = (ITextSelection) queryProcessor.getOwner().getSelectionProvider().getSelection();
            this.queryProcessor = queryProcessor;
            this.closeTabOnError = closeTabOnError;
        }

        @NotNull
        private SQLEditor getOwner() {
            return queryProcessor.getOwner();
        }

        public void setExtListener(SQLQueryListener extListener) {
            this.extListener = extListener;
        }

        @Override
        public void onStartScript() {
            try {
                lastUIUpdateTime = -1;
                scriptMode = true;
                UIUtils.asyncExec(() -> {
                    SQLEditor owner = queryProcessor.getOwner();
                    if (owner.isDisposed()) {
                        return;
                    }
                    resultsMaximizedBeforeScript = owner.resultsSash.getMaximizedControl() == owner.resultTabs;
                    if (owner.getActivePreferenceStore().getBoolean(SQLPreferenceConstants.MAXIMIZE_EDITOR_ON_SCRIPT_EXECUTE)
                        && owner.isResultSetAutoFocusEnabled
                        && !owner.isHideQueryText()
                    ) {
                        owner.resultsSash.setMaximizedControl(owner.sqlEditorPanel);
                    }
                    owner.clearProblems(null);
                });
            } finally {
                if (extListener != null) {
                    extListener.onStartScript();
                }
            }
        }

        @Override
        public void onStartQuery(@NotNull DBCSession session, @NotNull final SQLQuery query) {
            try {
                SQLEditor owner = queryProcessor.getOwner();
                boolean isInExecute = owner.getTotalQueryRunning() > 0;
                if (!isInExecute) {
                    UIUtils.asyncExec(() -> {
                        owner.setTitleImage(DBeaverIcons.getImage(UIIcon.SQL_SCRIPT_EXECUTE));
                        owner.updateDirtyFlag();
                        if (!scriptMode) {
                            owner.clearProblems(query);
                        }
                    });
                }
                queryProcessor.getCurJobRunning().incrementAndGet();
                synchronized (owner.runningQueries) {
                    owner.runningQueries.add(query);
                }
                if (lastUIUpdateTime < 0 || System.currentTimeMillis() - lastUIUpdateTime > SCRIPT_UI_UPDATE_PERIOD) {
                    UIUtils.asyncExec(() -> {
                        TextViewer textViewer = owner.getTextViewer();
                        if (textViewer != null) {
                            topOffset = textViewer.getTopIndexStartOffset();
                            visibleLength = textViewer.getBottomIndexEndOffset() - topOffset;
                        }
                    });
                    if (scriptMode) {
                        owner.showStatementInEditor(query, false);
                    }
                    lastUIUpdateTime = System.currentTimeMillis();
                }
            } finally {
                if (extListener != null) {
                    extListener.onStartQuery(session, query);
                }
            }
        }

        @Override
        public void onEndQuery(@NotNull DBCSession session, @NotNull SQLQueryResult result, @NotNull DBCStatistics statistics) {
            try {
                SQLEditor owner = getOwner();
                try {
                    SQLPreferenceConstants.MetadataRefreshBehavior refreshBehavior = SQLPreferenceConstants.MetadataRefreshBehavior.parse(
                        owner.getActivePreferenceStore().getString(SQLPreferenceConstants.SHOW_METADATA_REFRESH_NOTIFICATION)
                    );
                    if (!result.hasError() && refreshBehavior != SQLPreferenceConstants.MetadataRefreshBehavior.NEVER) {
                        SQLQuery query = result.getStatement();
                        List<SQLObjectOperation> objectOperations = query.mayBeDDLStatement()
                            ? owner.recognizeObjectOperations(query)
                            : List.of();
                        if (query.getType() == SQLQueryType.DDL || !objectOperations.isEmpty()) {
                            metadataChanged = true;
                            if (metadataRefreshHandling == null || !metadataRefreshHandling.acceptsTargets()) {
                                metadataRefreshHandling = SQLMetadataRefreshTransactionCoordinator.begin(
                                    owner,
                                    session.getExecutionContext(),
                                    session
                                );
                            }
                            for (SQLObjectOperation objectOperation : objectOperations) {
                                rememberMetadataRefreshTarget(
                                    session.getProgressMonitor(),
                                    session.getExecutionContext(),
                                    objectOperation
                                );
                            }
                        }
                    }
                } finally {
                    synchronized (owner.runningQueries) {
                        owner.runningQueries.remove(result.getStatement());
                    }
                    queryProcessor.getCurJobRunning().updateAndGet(i -> i > 0 ? i - 1 : i);
                    if (owner.getTotalQueryRunning() <= 0) {
                        UIUtils.asyncExec(() -> {
                            if (owner.isDisposed()) {
                                return;
                            }
                            owner.setTitleImage(owner.editorImage);
                            owner.updateDirtyFlag();
                        });
                    }

                    if (!owner.isDisposed()) {
                        UIUtils.runUIJob("Process SQL query result", monitor -> {
                            if (owner.isDisposed()) {
                                return;
                            }
                            // Finish query
                            processQueryResult(monitor, result, statistics);
                            // Update dirty flag
                            owner.updateDirtyFlag();
                            owner.refreshActions();
                        });
                    }
                }
            } finally {
                if (extListener != null) {
                    extListener.onEndQuery(session, result, statistics);
                }
            }
        }

        private void refreshContextDefaults(DBCSession session) {
            final DBCExecutionContext executionContext = getOwner().getExecutionContext();
            if (executionContext != null && session != null) {
                // Refresh active object
                if (getOwner().getActivePreferenceStore().getBoolean(SQLPreferenceConstants.REFRESH_DEFAULTS_AFTER_EXECUTE)) {
                    DBCExecutionContextDefaults<?, ?> contextDefaults = executionContext.getContextDefaults();
                    if (contextDefaults != null) {
                        try {
                            DBUtils.refreshContextDefaultsAndReflect(
                                session.getProgressMonitor(),
                                contextDefaults,
                                executionContext
                            );
                        } catch (Exception e) {
                            log.debug("Error refreshing context defaults", e);
                        }
                    }
                }
            }
        }

        private void rememberMetadataRefreshTarget(
            @NotNull DBRProgressMonitor monitor,
            @NotNull DBCExecutionContext executionContext,
            @Nullable SQLObjectOperation objectOperation
        ) {
            if (objectOperation == null) {
                return;
            }
            SQLMetadataRefreshTargetResolver.RefreshTarget target =
                SQLMetadataRefreshTargetResolver.createTarget(monitor, executionContext, objectOperation);
            metadataRefreshHandling.add(target);
        }

        private void processQueryResult(
            @NotNull DBRProgressMonitor monitor,
            @NotNull SQLQueryResult result,
            @NotNull DBCStatistics statistics
        ) {
            SQLEditor owner = getOwner();
            if (!scriptMode) {
                owner.runPostExecuteActions(result);
            }
            SQLQuery query = result.getStatement();
            Throwable error = result.getError();
            ISelectionProvider selectionProvider = owner.getSelectionProvider();
            if (selectionProvider == null) {
                // Disposed?
                return;
            }
            if (error != null) {
                owner.setStatus(GeneralUtils.getFirstMessage(error), DBPMessageType.ERROR);
                SQLQuery originalQuery = owner.curResultsContainer.getQuery() instanceof SQLQuery sqlQuery ? sqlQuery
                    : null; // SQLQueryResult stores modified query
                if (!owner.visualizeQueryErrors(monitor, query, error, originalQuery)) {
                    int errorQueryOffset = query.getOffset();
                    int errorQueryLength = query.getLength();
                    if (errorQueryOffset >= 0 && errorQueryLength > 0) {
                        if (!owner.addProblem(GeneralUtils.getFirstMessage(error), new Position(errorQueryOffset, errorQueryLength))) {
                            if (scriptMode) {
                                selectionProvider.setSelection(new TextSelection(errorQueryOffset, errorQueryLength));
                            } else {
                                selectionProvider.setSelection(originalSelection);
                            }
                        }
                        owner.setLastQueryErrorPosition(errorQueryOffset);
                    }
                }
            }
            owner.notifyOnQueryResultListeners(owner.curResultsContainer, result);
            // Get results window (it is possible that it was closed till that moment
            {
                for (QueryResultsContainer cr : queryProcessor.resultContainers) {
                    cr.viewer.updateFiltersText(false);
                }
                if (!result.hasError() && !queryProcessor.resultContainers.isEmpty()) {
                    CTabItem active = owner.getActiveResultsTab();
                    if (active != null) {
                        owner.setResultTabSelection(active);
                    } else {
                        owner.setResultTabSelection(queryProcessor.resultContainers.getFirst().getResultsTab());
                    }
                }
                // Set tab names by query results names
                if (scriptMode || !queryProcessor.getResultContainers().isEmpty()) {

                    int queryIndex = owner.queryProcessors.indexOf(queryProcessor);
                    int resultsIndex = 0;
                    for (QueryResultsContainer results : queryProcessor.resultContainers) {
                        if (results.getQuery() != query) {
                            // This happens when query results is statistics tab
                            // in that case we need to update tab selection and
                            // select new statistics tab
                            // see #16605
                            // But we need to avoid the result tab with the select statement
                            // because the statistics window can not be in focus in this case

                            results.handleExecuteResult(result);

                            if (owner.getActivePreferenceStore().getBoolean(SQLPreferenceConstants.SET_SELECTION_TO_STATISTICS_TAB) &&
                                query.getType() != SQLQueryType.SELECT
                            ) {
                                owner.setResultTabSelection(results.getResultsTab());
                            }
                            continue;
                        }
                        if (resultsIndex < result.getExecuteResults().size()) {
                            SQLQueryResult.ExecuteResult executeResult = result.getExecuteResults(resultsIndex, true);
                            String resultSetName = results.getTabName();
                            if (CommonUtils.isEmpty(resultSetName)) {
                                resultSetName = owner.getResultsTabName(results.resultSetNumber, queryIndex, executeResult.getResultSetName());
                                results.updateResultsName(resultSetName, null);
                                // Selecting every script result activates its deferred filters and toolbars.
                                if (!scriptMode) {
                                    owner.setResultTabSelection(results.getResultsTab());
                                }
                            }
                            ResultSetViewer resultSetViewer = results.getResultSetController();
                            if (resultSetViewer != null) {
                                resultSetViewer.getModel().setStatistics(statistics);
                            }
                            results.handleExecuteResult(result);
                        }
                        resultsIndex++;
                    }

                    if (!owner.getActivePreferenceStore().getBoolean(SQLPreferenceConstants.MAXIMIZE_EDITOR_ON_SCRIPT_EXECUTE)) {
                        if (owner.resultsSash.getMaximizedControl() == owner.sqlEditorPanel) {
                            owner.toggleResultPanel(false, false);
                        }
                    }

                } else {
                    owner.dumpQueryServerOutput(result);
                }
            }
            // Close tab on error
            if (closeTabOnError && error != null) {
                CTabItem tabItem = queryProcessor.getFirstResults().getResultsTab();
                if (tabItem != null && tabItem.getShowClose()) {
                    tabItem.dispose();
                }
            }
            // Beep
            if (owner.getDataSourceContainer() != null && !scriptMode
                && owner.getActivePreferenceStore().getBoolean(SQLPreferenceConstants.BEEP_ON_QUERY_END)) {
                Display.getCurrent().beep();
            }
            // Notify agent
            UIServiceSystemAgent serviceSystemAgent = DBWorkbench.getService(UIServiceSystemAgent.class);
            if (serviceSystemAgent != null && result.getQueryTime() > serviceSystemAgent.getLongOperationTimeout() * 1000) {
                serviceSystemAgent.notifyAgent(
                    "Query completed [" + owner.getEditorInput().getName() + "]" + GeneralUtils.getDefaultLineSeparator() +
                        CommonUtils.truncateString(query.getText(), 200), !result.hasError() ? IStatus.INFO : IStatus.ERROR);
            }
        }

        @Override
        public void onEndScript(@NotNull final DBCStatistics statistics, final boolean hasErrors) {
            try {
                SQLEditor owner = getOwner();
                if (owner.isDisposed()) {
                    return;
                }
                owner.runPostExecuteActions(null);
                UIUtils.asyncExec(() -> {
                    if (owner.isDisposed()) {
                        // Editor closed
                        return;
                    }
                    if (!owner.isHideQueryText()) {
                        if (owner.resultsSash.getMaximizedControl() == owner.sqlEditorPanel) {
                            owner.resultsSash.setMaximizedControl(resultsMaximizedBeforeScript ? owner.resultTabs : null);
                        }
                        if (!hasErrors) {
                            owner.getSelectionProvider().setSelection(originalSelection);
                        }
                    }
                    QueryResultsContainer results = queryProcessor.getFirstResults();
                    ResultSetViewer viewer = results.getResultSetController();
                    if (viewer != null) {
                        viewer.getModel().setStatistics(statistics);
                        if (!hasErrors) {
                            viewer.updateStatusMessage();
                        }
                    }
                });
            } finally {
                if (extListener != null) {
                    extListener.onEndScript(statistics, hasErrors);
                }
            }

        }

        @Override
        public void onEndSqlJob(@NotNull DBCSession session, @NotNull SqlJobResult result) {
            if (result == SqlJobResult.SUCCESS || result == SqlJobResult.PARTIAL_SUCCESS) {
                refreshContextDefaults(session);
                if (metadataChanged && metadataRefreshHandling != null) {
                    metadataRefreshHandling.finish();
                }
            }
            if (extListener != null) {
                extListener.onEndSqlJob(session, result);
            }
        }

        public void redrawEditor() {
            getOwner().showResultsPanel(false);
        }
    }

    @Override
    public void updateDirtyFlag() {
        firePropertyChange(IWorkbenchPartConstants.PROP_DIRTY);
    }

    private class FindReplaceTarget extends DynamicFindReplaceTarget {
        private IFindReplaceTarget previousTarget = null;

        @Override
        public IFindReplaceTarget getTarget() {
            //getTarget determines current composite used for find/replace
            //We should update it, when we focus on the other panels or output view
            ResultSetViewer rsv = getActiveResultSetViewer();
            TextViewer textViewer = getTextViewer();
            final SQLEditorOutputConsoleViewer outputViewer = SQLEditor.this.outputViewer.getViewer();
            boolean focusInEditor = textViewer != null && textViewer.getTextWidget() != null && textViewer.getTextWidget().isFocusControl();
            if (!focusInEditor) {
                if (rsv == null && !outputViewer.getText().isFocusControl() && previousTarget != null) {
                    focusInEditor = textViewer != null && previousTarget.equals(textViewer.getFindReplaceTarget());
                }
            }
            if (!focusInEditor) {
                //Focus is on presentation we need to find a class for it
                if (rsv != null && rsv.getActivePresentation().getControl().isFocusControl()) {
                    previousTarget = rsv.getAdapter(IFindReplaceTarget.class);
                } else if (outputViewer.getControl().isFocusControl()) {
                    //Output viewer is just StyledText we use StyledTextFindReplace
                    previousTarget = new StyledTextFindReplaceTarget(outputViewer.getText());
                }
            } else {
                previousTarget = textViewer.getFindReplaceTarget();
            }
            return previousTarget;
        }
    }

    private class DynamicSelectionProvider extends CompositeSelectionProvider {
        private boolean lastFocusInEditor = true;

        @Nullable
        @Override
        public ISelectionProvider getProvider() {
            if (extraPresentationManager.activePresentation != null) {
                ISelectionProvider selectionProvider = extraPresentationManager.activePresentation.getSelectionProvider();
                if (selectionProvider != null) {
                    return selectionProvider;
                }
            }
            ResultSetViewer rsv = getActiveResultSetViewer();
            TextViewer textViewer = getTextViewer();
            boolean focusInEditor = textViewer != null && textViewer.getTextWidget().isFocusControl();
            if (!focusInEditor) {
                if (rsv != null && rsv.getActivePresentation().getControl() != null && rsv.getActivePresentation().getControl()
                    .isFocusControl()) {
                    focusInEditor = false;
                } else {
                    focusInEditor = lastFocusInEditor;
                }
            }
            lastFocusInEditor = focusInEditor;
            if (!focusInEditor && rsv != null) {
                return rsv;
            } else if (textViewer != null) {
                return textViewer.getSelectionProvider();
            } else {
                return null;
            }
        }
    }

    void dumpQueryServerOutput(@Nullable DBCExecutionResult result) {
        final DBCExecutionContext executionContext = getExecutionContext();
        if (executionContext != null) {
            final DBPDataSource dataSource = executionContext.getDataSource();
            // Dump server output
            DBCServerOutputReader outputReader = DBUtils.getAdapter(DBCServerOutputReader.class, dataSource);
            if (outputReader == null && result != null) {
                outputReader = new DefaultServerOutputReader();
            }
            if (outputReader != null && outputReader.isServerOutputEnabled()) {
                synchronized (serverOutputs) {
                    serverOutputs.add(new ServerOutputInfo(outputReader, executionContext, result));
                }
            }
        }
    }

    private void runPostExecuteActions(@Nullable SQLQueryResult result) {
        showResultsPanel(true);
    }

    private void updateOutputViewerIcon(boolean alert) {
        Image image = alert ? IMG_OUTPUT_ALERT : IMG_OUTPUT;
        CTabItem outputItem = UIUtils.getTabItem(resultTabs, outputViewer);
        if (outputItem != null && outputItem != resultTabs.getSelection()) {
            outputItem.setImage(image);
        } else {
            ToolItem viewItem = getViewToolItem(SQLEditorCommands.CMD_SQL_SHOW_OUTPUT);
            if (viewItem != null) {
                viewItem.setImage(image);
            }
            // TODO: make icon update. Can't call setImage because this will break contract f VerticalButton
/*
            VerticalButton viewItem = getViewToolItem(SQLEditorCommands.CMD_SQL_SHOW_OUTPUT);
            if (viewItem != null) {
                viewItem.setImage(image);
            }
*/
        }
    }

    /**
     * Tracks Save and Save All commands, so the script is formatted only on saves started by the user.
     * Other saves (on query execution, on editor close, on disconnect) call doSave directly.
     * Save marks only the active editor and Save All only the editors of its window: other editors
     * may save on their own while the command is running. The mark is used by one save at most.
     */
    private class SaveCommandListener implements IExecutionListenerWithChecks {
        @Override
        public void preExecute(@NotNull String commandId, @NotNull ExecutionEvent event) {
            if (IWorkbenchCommandConstants.FILE_SAVE_ALL.equals(commandId)) {
                IWorkbenchWindow window = HandlerUtil.getActiveWorkbenchWindow(event);
                isSaveCommandTarget = window == null || window == getSite().getWorkbenchWindow();
            } else if (IWorkbenchCommandConstants.FILE_SAVE.equals(commandId)) {
                IEditorPart activeEditor = HandlerUtil.getActiveEditor(event);
                if (activeEditor == null) {
                    activeEditor = getSite().getPage().getActiveEditor();
                }
                isSaveCommandTarget = activeEditor == SQLEditor.this;
            }
        }

        @Override
        public void postExecuteSuccess(@NotNull String commandId, @Nullable Object returnValue) {
            finishCommand(commandId);
        }

        @Override
        public void postExecuteFailure(@NotNull String commandId, @NotNull ExecutionException exception) {
            finishCommand(commandId);
        }

        @Override
        public void notHandled(@NotNull String commandId, @NotNull NotHandledException exception) {
            finishCommand(commandId);
        }

        @Override
        public void notDefined(@NotNull String commandId, @NotNull NotDefinedException exception) {
            finishCommand(commandId);
        }

        @Override
        public void notEnabled(@NotNull String commandId, @NotNull NotEnabledException exception) {
            finishCommand(commandId);
        }

        private void finishCommand(@NotNull String commandId) {
            if (isSaveCommand(commandId)) {
                isSaveCommandTarget = false;
            }
        }

        private boolean isSaveCommand(@NotNull String commandId) {
            return IWorkbenchCommandConstants.FILE_SAVE.equals(commandId) || IWorkbenchCommandConstants.FILE_SAVE_ALL.equals(commandId);
        }
    }

    private class ScriptAutoSaveJob extends AbstractJob {
        ScriptAutoSaveJob() {
            super("Save '" + getPartName() + "' script");
            setSystem(true);
        }

        @NotNull
        @Override
        protected IStatus run(@NotNull DBRProgressMonitor monitor) {
            if (EditorUtils.isInAutoSaveJob()) {
                return Status.CANCEL_STATUS;
            }
            monitor.beginTask("Auto-save SQL script", 1);
            try {
                UIUtils.asyncExec(() ->
                    SQLEditor.this.doTextEditorSave(monitor));
            } catch (Throwable e) {
                log.debug(e);
            } finally {
                monitor.done();
            }
            return Status.OK_STATUS;
        }
    }

    private class SaveJob extends AbstractJob {
        private transient Boolean success = null;

        SaveJob() {
            super("Save '" + getPartName() + "' data changes...");
            setUser(true);
        }

        @NotNull
        @Override
        protected IStatus run(@NotNull DBRProgressMonitor monitor) {
            monitor.beginTask("Save query processors", queryProcessors.size());
            try {
                for (QueryProcessor queryProcessor : queryProcessors) {
                    for (QueryResultsContainer resultsProvider : queryProcessor.getResultContainers()) {
                        ResultSetViewer rsv = resultsProvider.getResultSetController();
                        if (rsv != null && rsv.isDirty()) {
                            rsv.doSave(monitor);
                        }
                    }
                    monitor.worked(1);
                }
                success = true;
                return Status.OK_STATUS;
            } catch (Throwable e) {
                success = false;
                log.error(e);
                return GeneralUtils.makeExceptionStatus(e);
            } finally {
                if (success == null) {
                    success = true;
                }
                monitor.done();
            }
        }
    }

    private class OutputLogWriter implements DBCOutputWriter {
        @Override
        public void println(@Nullable DBCOutputSeverity severity, @Nullable String message) {
            UIUtils.syncExec(() -> {
                if (!outputViewer.isDisposed()) {
                    outputViewer.println(severity, message);
                    outputViewer.getViewer().scrollToEnd();
                    if (!outputViewer.isVisible()) {
                        updateOutputViewerIcon(true);
                    }
                }
            });
        }

        @Override
        public void flush() {
            outputViewer.flush();
        }
    }

    private class ServerOutputReader extends AbstractJob {

        ServerOutputReader() {
            super("Dump server output");
            setSystem(true);
        }

        @NotNull
        @Override
        protected IStatus run(@NotNull DBRProgressMonitor monitor) {
            if (!DBWorkbench.getPlatform().isShuttingDown() && resultsSash != null && !resultsSash.isDisposed()) {
                try {
                    dumpOutput(monitor);
                } catch (Exception e) {
                    log.debug(e);
                }
                schedule(200);
            }

            return Status.OK_STATUS;
        }

        private void dumpOutput(DBRProgressMonitor monitor) {
            SQLEditorOutputViewer currentOutputViewer = outputViewer;
            if (currentOutputViewer == null || currentOutputViewer.isDisposed()) {
                return;
            }

            List<ServerOutputInfo> outputs;
            synchronized (serverOutputs) {
                outputs = new ArrayList<>(serverOutputs);
                serverOutputs.clear();
            }

            List<PrintWriter> addInWriters = addIns.stream()
                .map(SQLEditorAddIn::getServerOutputConsumer)
                .filter(Objects::nonNull)
                .toList();

            final DBCOutputWriter outputWriter = new DBCOutputWriter() {
                @Override
                public void println(@Nullable DBCOutputSeverity severity, @Nullable String message) {
                    currentOutputViewer.println(severity, message);

                    if (message != null) {
                        for (PrintWriter writer : addInWriters) {
                            writer.println(message);
                        }
                    }
                }

                @Override
                public void flush() {
                    currentOutputViewer.flush();

                    for (PrintWriter writer : addInWriters) {
                        writer.flush();
                    }
                }
            };

            if (!outputs.isEmpty()) {
                for (ServerOutputInfo info : outputs) {
                    if (monitor.isCanceled()) {
                        break;
                    }
                    try {
                        info.outputReader.readServerOutput(monitor, info.executionContext, info.result, null, outputWriter);
                    } catch (Exception e) {
                        log.error(e);
                    }
                }
            }

            if (!monitor.isCanceled()) {
                // Check running queries for async output
                DBCServerOutputReader outputReader = null;
                final DBCExecutionContext executionContext = getExecutionContext();
                if (executionContext != null) {
                    final DBPDataSource dataSource = executionContext.getDataSource();
                    // Dump server output
                    outputReader = DBUtils.getAdapter(DBCServerOutputReader.class, dataSource);
                }
                if (outputReader != null && outputReader.isAsyncOutputReadSupported()) {
                    for (QueryProcessor qp : queryProcessors) {
                        SQLQueryJob queryJob = qp.getCurJob();
                        if (queryJob != null) {
                            DBCStatement statement = queryJob.getCurrentStatement();
                            try {
                                if (statement != null && !statement.isStatementClosed()) {
                                    outputReader.readServerOutput(monitor, executionContext, null, statement, outputWriter);
                                }
                            } catch (DBCException e) {
                                log.error(e);
                            }
                        }
                    }
                }
            }

            outputWriter.flush();
            if (currentOutputViewer == null || currentOutputViewer.isDisposed() || !currentOutputViewer.isHasNewOutput()) {
                return;
            }
            currentOutputViewer.resetNewOutput();
            // Show output log view if needed
            UIUtils.asyncExec(() -> {
                currentOutputViewer.getViewer().scrollToEnd();
                if (getActivePreferenceStore().getBoolean(SQLPreferenceConstants.OUTPUT_PANEL_AUTO_SHOW)) {
                    ToolItem toolItem = getViewToolItem(SQLEditorCommands.CMD_SQL_SHOW_OUTPUT);
                    if (toolItem != null && !toolItem.getSelection()) {
                        showOutputPanel(true);
                    }
                }
/*
                if (outputViewer!=null) {
                    if (outputViewer.getControl()!=null) {
                        if (!outputViewer.isDisposed()) {
                            outputViewer.scrollToEnd();
                            updateOutputViewerIcon(true);
                        }
                    }
                }
*/
            });
        }
    }

    private class OutputAutoShowToggleAction extends Action {
        OutputAutoShowToggleAction() {
            super(SQLEditorMessages.pref_page_sql_editor_label_auto_open_output_view, AS_CHECK_BOX);
            setImageDescriptor(DBeaverIcons.getImageDescriptor(UIIcon.SHOW_ALL_DETAILS));
            setChecked(getActivePreferenceStore().getBoolean(SQLPreferenceConstants.OUTPUT_PANEL_AUTO_SHOW));
        }

        @Override
        public void run() {
            getActivePreferenceStore().setValue(SQLPreferenceConstants.OUTPUT_PANEL_AUTO_SHOW, isChecked());
            try {
                getActivePreferenceStore().save();
            } catch (IOException e) {
                log.error(e);
            }
        }

    }

    void notifyOnDataListeners(@NotNull QueryResultsContainer container) {
        // Notify listeners
        synchronized (listeners) {
            SQLScriptElement query = container.getQuery();
            String queryText = query == null ? "" : query.getOriginalText();
            for (SQLEditorListener listener : listeners) {
                try {
                    listener.onDataReceived(
                        getContextPrefStore(container),
                        container.getResultSetController().getModel(),
                        queryText
                    );
                } catch (Throwable ex) {
                    log.error(ex);
                }
            }
        }
    }


    private void notifyOnQueryResultListeners(@NotNull QueryResultsContainer container, @NotNull SQLQueryResult result) {
        // Notify listeners
        synchronized (listeners) {
            for (SQLEditorListener listener : listeners) {
                try {
                    listener.onQueryResult(getContextPrefStore(container), result);
                } catch (Throwable ex) {
                    log.error(ex);
                }
            }
        }
    }

    @NotNull
    private DBPPreferenceStore getContextPrefStore(@NotNull QueryResultsContainer container) {
        DBCExecutionContext context = container.getExecutionContext();
        return context != null
            ? context.getDataSource().getContainer().getPreferenceStore()
            : DBWorkbench.getPlatform().getPreferenceStore();
    }

    @Nullable
    private String getTransactionStatusText() throws DBCException {
        if (dataSourceContainer == null) {
            return null;
        }

        final long lastUserActivityTime = DataSourceMonitorJob.getLastUserActivityTime();
        if (lastUserActivityTime < 0) {
            return null;
        }

        final long currentTime = System.currentTimeMillis();
        final long elapsedSeconds = (currentTime - lastUserActivityTime) / 1000;
        if (elapsedSeconds < 60) {
            return null;
        }

        final DBCExecutionContext executionContext = getExecutionContext();
        final DBCTransactionManager txnManager = DBUtils.getTransactionManager(executionContext);
        final QMTransactionState txnState = QMUtils.getTransactionState(executionContext);

        final boolean isTransactionInProgress = txnManager != null
            && txnManager.isSupportsTransactions()
            && !txnManager.isAutoCommit()
            && txnState.getUpdateCount() > 0;

        final long disconnectTimeoutSeconds = DataSourceMonitorJob.getDisconnectTimeoutSeconds(dataSourceContainer);
        final long rollbackTimeoutSeconds = DataSourceMonitorJob.getTransactionTimeoutSeconds(dataSourceContainer);

        if ((isTransactionInProgress && rollbackTimeoutSeconds > 0) &&
            (rollbackTimeoutSeconds > elapsedSeconds) &&
            (disconnectTimeoutSeconds <= 0 || rollbackTimeoutSeconds < disconnectTimeoutSeconds) &&
            !DBExecUtils.isExecutionInProgress(dataSourceContainer.getDataSource())
        ) {
            return NLS.bind(
                SQLEditorMessages.sql_editor_status_bar_rollback_label,
                DurationFormatter.format(Duration.ofSeconds(rollbackTimeoutSeconds - elapsedSeconds), DurationFormat.MEDIUM)
            );
        } else if (disconnectTimeoutSeconds > 0 && disconnectTimeoutSeconds > elapsedSeconds) {
            return NLS.bind(
                SQLEditorMessages.sql_editor_status_bar_disconnect_label,
                DurationFormatter.format(Duration.ofSeconds(disconnectTimeoutSeconds - elapsedSeconds), DurationFormat.MEDIUM)
            );
        } else {
            return null;
        }
    }

    private static final class TransactionStatusUpdateJob extends AbstractJob {
        private static final int UPDATE_DELAY_MS = 1000;

        public TransactionStatusUpdateJob() {
            super("Update active transaction status");
            setUser(false);
            setSystem(true);
        }

        @NotNull
        @Override
        protected IStatus run(@NotNull DBRProgressMonitor monitor) {
            if (monitor.isCanceled() || DBWorkbench.getPlatform().isShuttingDown()) {
                return Status.CANCEL_STATUS;
            }
            IWorkbenchWindow window = UIUtils.findActiveWorkbenchWindow();
            if (window != null) {
                IWorkbenchPage page = window.getActivePage();
                if (page != null && page.getActiveEditor() instanceof SQLEditor editor) {
                    UIUtils.syncExec(() -> editor.updateStatusField(STATS_CATEGORY_TRANSACTION_TIMEOUT));
                }
            }
            schedule(UPDATE_DELAY_MS);
            return Status.OK_STATUS;
        }
    }

    private class ConnectVisualizer extends UIJob {
        private boolean stopped = false;
        private int tickCount;
        private Cursor oldCursor;

        protected ConnectVisualizer() {
            super("Connect visualizer");
            setSystem(true);
            setUser(false);
            StyledText editorControl = getEditorControl();
            if (editorControl != null) {
                oldCursor = editorControl.getCursor();
                editorControl.setCursor(editorControl.getDisplay().getSystemCursor(SWT.CURSOR_APPSTARTING));
            }
            schedule();
        }

        public void stop() {
            stopped = true;
        }

        @Override
        public IStatus runInUIThread(IProgressMonitor monitor) {
            tickCount++;
            StyledText editorControl = getEditorControl();
            if (editorControl == null || editorControl.isDisposed()) {
                stopped = true;
            }

            if (!stopped) {
                if (!UIUtils.isShellBlocked(editorControl.getShell())) {
                    setTitleImage(DBeaverIcons.getImage(UIIcon.LOADING.get(tickCount % UIIcon.LOADING.size())));
                }
                schedule(100);
            } else {
                if (oldCursor != null) {
                    if (editorControl != null && !editorControl.isDisposed()) {
                        editorControl.setCursor(oldCursor);
                    }
                }
                refreshEditorIconAndTitle();
            }
            return Status.OK_STATUS;
        }
    }

    public static void updateLocalCommandsState() {
        // small delay is ok because command's updateElement(..) notification come in series for all the contribution instances
        //     through the UI thread anyway, so they'll be effectively aggregated, and the UIJob will then update all of them contextfully
        if (updateLocalCommandsStateJob.getState() != Job.RUNNING) {
            updateLocalCommandsStateJob.cancel();
        }
        updateLocalCommandsStateJob.schedule(100);
    }

    @NotNull
    private static final AbstractUIJob updateLocalCommandsStateJob = new AbstractUIJob("SQL Editor local commands state update") {
        {
            setSystem(true);
        }

        @NotNull
        @Override
        protected IStatus runInUIThread(@NotNull DBRProgressMonitor monitor) {
            for (IWorkbenchWindow window : PlatformUI.getWorkbench().getWorkbenchWindows()) {
                for (IWorkbenchPage page : window.getPages()) {
                    for (IEditorReference editorRef : page.getEditorReferences()) {
                        IEditorPart editor = editorRef.getEditor(false);
                        if (editor instanceof SQLEditor sqlEditor) {
                            sqlEditor.updateMultipleResultsPerTabToolItem();
                        }
                    }
                }

                IWorkbenchPage activePage = window.getActivePage();
                if (activePage != null && activePage.getActiveEditor() instanceof SQLEditor activeEditor) {
                    MultipleResultsPerTabMenuContribution.syncWithEditor(activeEditor);
                }
            }

            return Status.OK_STATUS;
        }
    };

    @Override
    public boolean shouldSaveOnDisconnect() {
        return getActivePreferenceStore().getBoolean(SQLPreferenceConstants.AUTO_SAVE_ON_CLOSE);
    }
}
