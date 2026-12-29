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
package org.jkiss.dbeaver.ui.controls.resultset;

import org.eclipse.core.runtime.IAdaptable;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.action.*;
import org.eclipse.jface.dialogs.DialogSettings;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.resource.JFaceResources;
import org.eclipse.jface.text.IFindReplaceTarget;
import org.eclipse.jface.util.IPropertyChangeListener;
import org.eclipse.jface.viewers.*;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.custom.CTabFolder;
import org.eclipse.swt.custom.CTabFolder2Adapter;
import org.eclipse.swt.custom.CTabFolderEvent;
import org.eclipse.swt.custom.CTabItem;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.events.*;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.*;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.*;
import org.eclipse.ui.actions.CompoundContributionItem;
import org.eclipse.ui.internal.IWorkbenchGraphicConstants;
import org.eclipse.ui.internal.WorkbenchImages;
import org.eclipse.ui.menus.CommandContributionItem;
import org.eclipse.ui.menus.CommandContributionItemParameter;
import org.eclipse.ui.menus.IMenuService;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.*;
import org.jkiss.dbeaver.model.data.hints.DBDCellHintProvider;
import org.jkiss.dbeaver.model.data.hints.DBDValueHint;
import org.jkiss.dbeaver.model.data.hints.DBDValueHintContext;
import org.jkiss.dbeaver.model.data.hints.DBDValueHintProvider;
import org.jkiss.dbeaver.model.data.order.OrderingPolicy;
import org.jkiss.dbeaver.model.data.order.OrderingStrategy;
import org.jkiss.dbeaver.model.data.order.OrderingUtils;
import org.jkiss.dbeaver.model.data.resultset.DBDDataUpdateListener;
import org.jkiss.dbeaver.model.data.resultset.ResultSetPresentationLayout;
import org.jkiss.dbeaver.model.data.resultset.ResultSetPresentationLayout.Edge;
import org.jkiss.dbeaver.model.data.resultset.ResultSetSaveSettings;
import org.jkiss.dbeaver.model.edit.DBEPersistAction;
import org.jkiss.dbeaver.model.exec.*;
import org.jkiss.dbeaver.model.impl.local.StatResultSet;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceListener;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.model.qm.QMQueryFilter;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableWithProgress;
import org.jkiss.dbeaver.model.runtime.VoidProgressMonitor;
import org.jkiss.dbeaver.model.runtime.load.DatabaseLoadService;
import org.jkiss.dbeaver.model.runtime.load.ILoadService;
import org.jkiss.dbeaver.model.sql.*;
import org.jkiss.dbeaver.model.sql.parser.SQLSemanticProcessor;
import org.jkiss.dbeaver.model.struct.*;
import org.jkiss.dbeaver.model.virtual.*;
import org.jkiss.dbeaver.registry.ApplicationPolicyProvider;
import org.jkiss.dbeaver.registry.configurator.UIPropertyConfiguratorDescriptor;
import org.jkiss.dbeaver.registry.configurator.UIPropertyConfiguratorRegistry;
import org.jkiss.dbeaver.registry.data.hints.ValueHintProviderDescriptor;
import org.jkiss.dbeaver.registry.data.hints.ValueHintRegistry;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.DBeaverNotifications;
import org.jkiss.dbeaver.runtime.jobs.DataSourceJob;
import org.jkiss.dbeaver.tools.transfer.ui.internal.DTUIMessages;
import org.jkiss.dbeaver.ui.*;
import org.jkiss.dbeaver.ui.controls.*;
import org.jkiss.dbeaver.ui.controls.autorefresh.AutoRefreshControl;
import org.jkiss.dbeaver.ui.controls.resultset.actions.*;
import org.jkiss.dbeaver.ui.controls.resultset.colors.CustomizeColorsAction;
import org.jkiss.dbeaver.ui.controls.resultset.colors.GroupRowStripingAction;
import org.jkiss.dbeaver.ui.controls.resultset.colors.ResetAllColorAction;
import org.jkiss.dbeaver.ui.controls.resultset.colors.ResetRowColorAction;
import org.jkiss.dbeaver.ui.controls.resultset.handler.*;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.controls.resultset.panel.ResultSetPanelDescriptor;
import org.jkiss.dbeaver.ui.controls.resultset.panel.valueviewer.ValueViewerPanel;
import org.jkiss.dbeaver.ui.controls.resultset.valuefilter.FilterValueEditPopup;
import org.jkiss.dbeaver.ui.controls.resultset.view.EmptyPresentation;
import org.jkiss.dbeaver.ui.controls.resultset.view.ErrorPresentation;
import org.jkiss.dbeaver.ui.controls.resultset.view.StatisticsPresentation;
import org.jkiss.dbeaver.ui.controls.resultset.virtual.*;
import org.jkiss.dbeaver.ui.css.CSSUtils;
import org.jkiss.dbeaver.ui.data.IValueController;
import org.jkiss.dbeaver.ui.dialogs.ConfirmationDialog;
import org.jkiss.dbeaver.ui.editors.data.internal.DataEditorsMessages;
import org.jkiss.dbeaver.ui.editors.data.preferences.PrefPageResultSetMain;
import org.jkiss.dbeaver.ui.editors.data.preferences.PrefPageResultSetPresentation;
import org.jkiss.dbeaver.ui.editors.text.DynamicFindReplaceTarget;
import org.jkiss.dbeaver.ui.navigator.NavigatorCommands;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.dbeaver.utils.PrefUtils;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.lang.reflect.InvocationTargetException;
import java.text.DecimalFormat;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

/**
 * ResultSetViewer
 */
public class ResultSetViewer extends Viewer
    implements DBPContextProvider, IResultSetController, ISaveablePart2, DBPAdaptable, DBPEventListener
{
    private static final Log log = Log.getLog(ResultSetViewer.class);

    private static final String TOOLBAR_GROUP_NAVIGATION = "navigation";
    private static final String TOOLBAR_GROUP_PRESENTATIONS = "presentations";
    private static final String TOOLBAR_GROUP_ADDITIONS = IWorkbenchActionConstants.MB_ADDITIONS;

    private static final String SETTINGS_SECTION_PRESENTATIONS = "presentations";
    private static final String OPEN_PRESENTATION_MARK = "  ✓";

    private static final String TOOLBAR_EDIT_CONTRIBUTION_ID = "toolbar:org.jkiss.dbeaver.ui.controls.resultset.status.editCmds";
    private static final String TOOLBAR_NAVIGATION_CONTRIBUTION_ID = "toolbar:org.jkiss.dbeaver.ui.controls.resultset.status.navCmds";
    private static final String TOOLBAR_EXPORT_CONTRIBUTION_ID = "toolbar:org.jkiss.dbeaver.ui.controls.resultset.status.exportCmd";
    private static final String TOOLBAR_CONTRIBUTION_ID = "toolbar:org.jkiss.dbeaver.ui.controls.resultset.status";
    private static final String TOOLBAR_CONFIGURATION_VISIBLE_PROPERTY = "org.jkiss.dbeaver.ui.toolbar.configuration.visible";

    private static final String CONFIRM_SERVER_SIDE_ORDERING_UNAVAILABLE = "org.jkiss.dbeaver.sql.resultset.serverSideOrderingUnavailable";

    private static final int MIN_PANEL_TOOLBAR_HEIGHT = 28;
    private static final int THEME_UPDATE_DELAY_MS = 250;
    static final int PANEL_MARGIN = 4;
    private static final int VERTICAL_BUTTON_SPACING = 2;

    public static final String EMPTY_TRANSFORMER_NAME = "Default";
    public static final String CONTROL_ID = ResultSetViewer.class.getSimpleName();
    public static final String DEFAULT_QUERY_TEXT = "SQL";
    public static final String CUSTOM_FILTER_VALUE_STRING = "..";

    private static final DecimalFormat ROW_COUNT_FORMAT = new DecimalFormat("###,###,###,###,###,##0");
    private static final DateTimeFormatter EXECUTION_TIME_FORMATTER = DateTimeFormatter.ofPattern("MMM dd, HH:mm:ss");

    private static final IResultSetListener[] EMPTY_LISTENERS = new IResultSetListener[0];
    private static final String CSS_CLASS_RESULT_SET_VIEWER = "ResultSetViewer";
    private static final String CSS_CLASS_FETCH_SIZE = "resultSetFetchSize";

    // Cached policy value (policy check is expensive)
    public static final boolean DATA_EDIT_DISABLED = ApplicationPolicyProvider.getInstance().isPolicyEnabled(
        ApplicationPolicyProvider.POLICY_DATA_EDIT);

    private IResultSetFilterManager filterManager;
    @NotNull
    private final IWorkbenchPartSite site;
    private final Composite mainPanel;
    private final Composite viewerPanel;
    private final IResultSetDecorator decorator;
    private final boolean embedded;
    private boolean compact;
    @Nullable
    private Composite filtersPanelComposite;
    @Nullable
    private ResultSetFilterPanel filtersPanel;
    @Nullable
    private FilterSettingsDialog filterSettingsDialog;
    private final SashForm viewerSash;

    private final VerticalFolder panelSwitchFolder;
    @Nullable
    private SashFormLayoutSwitch panelLayoutSwitch;
    private CTabFolder panelFolder;

    @Nullable
    private final VerticalFolder presentationSwitchFolder;
    private final Composite presentationPanel;

    private final List<ToolBarManager> toolbarList = new ArrayList<>();
    private Composite statusBar;
    private StatusLabel statusLabel;
    private ActiveStatusMessage rowCountLabel;
    private Text selectionStatLabel;
    private Text resultSetSize;

    private final DynamicFindReplaceTarget findReplaceTarget;

    // Presentation
    private final ResultSetPresentationManager presentationManager;
    private final AtomicBoolean pendingEditRefresh = new AtomicBoolean();
    @Nullable
    private ResultSetPresentationManager.Pane panelOwner;
    private IResultSetPresentation activePresentation;
    private ResultSetPresentationDescriptor activePresentationDescriptor;
    private List<ResultSetPresentationDescriptor> availablePresentations;
    private final List<ResultSetPanelDescriptor> availablePanels = new ArrayList<>();

    private final Map<ResultSetPresentationDescriptor, PresentationSettings> presentationSettings = new HashMap<>();
    private final Map<String, PanelInfo> activePanels = new HashMap<>();

    @NotNull
    private final IResultSetContainer container;

    @NotNull
    private final ResultSetDataReceiver dataReceiver;

    @NotNull
    private final DBPPreferenceListener dataPropertyListener;

    // Current row/col number
    @Nullable
    private ResultSetRow curRow;
    // Mode
    private boolean recordMode;
    private int[] selectedRecords = new int[0];

    private Integer segmentFetchSize;

    private final List<IResultSetListener> listeners = new ArrayList<>();

    private final List<ResultSetJobAbstract> dataPumpJobQueue = new ArrayList<>();
    private final AtomicBoolean dataPumpRunning = new AtomicBoolean();

    private final ResultSetModel model = new ResultSetModel();
    private HistoryStateItem curState = null;
    private final List<HistoryStateItem> stateHistory = new ArrayList<>();
    private int historyPosition = -1;
    private final ResultSetUndoRedoManager undoRedoManager = new ResultSetUndoRedoManager(this);

    private final AutoRefreshControl autoRefreshControl;
    private boolean actionsDisabled;
    private volatile boolean isUIUpdateRunning;

    private VerticalButton recordModeButton;

    // Theme listener
    private IPropertyChangeListener themeChangeListener;
    private final AbstractJob themeUpdateJob;
    private volatile long lastThemeUpdateTime;

    private volatile boolean nextSegmentReadingBlocked;

    private volatile boolean isWindowVisible = true;
    private volatile boolean needToRetryTaskOnWindowDeiconified = false;
    private Runnable onSuccess;
    // Accessed only on the UI thread.
    private boolean refreshAfterSavePending;

    public ResultSetViewer(@NotNull Composite parent, @NotNull IWorkbenchPartSite site, @NotNull IResultSetContainer container) {
        this(parent, site, container, null);
    }

    /** An embedded result can share the host's header with its filter. */
    public ResultSetViewer(
        @NotNull Composite parent,
        @NotNull IWorkbenchPartSite site,
        @NotNull IResultSetContainer container,
        @Nullable Composite filterParent
    ) {
        this.site = site;
        this.recordMode = false;
        this.container = container;
        this.decorator = container.createResultSetDecorator();
        this.embedded = filterParent != null;
        this.dataReceiver = new ResultSetDataReceiver(this);
        this.dataPropertyListener = event -> {
            DBPDataSourceContainer dataSourceContainer = null;
            if (event.getSource() instanceof DBPDataSourceContainerProvider) {
                dataSourceContainer = ((DBPDataSourceContainerProvider) event.getSource()).getDataSourceContainer();
            }
            handleDataPropertyChange(dataSourceContainer, event.getProperty(), event.getOldValue(), event.getNewValue());
        };

        this.filterManager = GeneralUtils.adapt(this, IResultSetFilterManager.class);
        if (this.filterManager == null) {
            this.filterManager = new SimpleFilterManager();
        }

        if (!embedded) {
            loadPresentationSettings();
        }

        boolean supportsPanels = supportsDecoratorFeature(IResultSetDecorator.FEATURE_PANELS);

        if (parent instanceof CTabFolder) {
            // Match the theme's Composite page rules instead of showing the tab strip background.
            this.mainPanel = new Composite(parent, SWT.NONE);
            CSSUtils.markConnectionTypeColor(mainPanel);
        } else {
            this.mainPanel = new ConComposite(parent);
        }
        int columns = supportsPanels ? 3 : 2;
        GridLayoutFactory.fillDefaults().numColumns(columns).spacing(0, 0).applyTo(mainPanel);
        if (filterParent != null) {
            GridLayoutFactory.fillDefaults().applyTo(filterParent);
        }

        this.autoRefreshControl = new AutoRefreshControl(
            this.mainPanel, ResultSetViewer.class.getSimpleName(), monitor -> refreshData(null));
        this.autoRefreshControl.setHintSupplier(() -> {
            DBCExecutionContext executionContext = getExecutionContext();
            if (executionContext != null) {
                DBCTransactionManager txnManager = DBUtils.getTransactionManager(executionContext);
                if (txnManager != null) {
                    try {
                        if (txnManager.isAutoCommit()) {
                            return ResultSetMessages.controls_resultset_viewer_frequent_refresh_hint;
                        } else {
                            return ResultSetMessages.controls_resultset_viewer_switch_autocommit_hint;
                        }
                    } catch (DBCException e) {
                        log.debug(e);
                    }
                }
            }
            return null;
        });

        if (supportsDecoratorFeature(IResultSetDecorator.FEATURE_FILTERS)) {
            var gd = new GridData(GridData.FILL_HORIZONTAL);
            gd.horizontalSpan = embedded ? 1 : columns;

            var composite = createFilterPanel(filterParent == null ? mainPanel : filterParent);
            composite.setLayoutData(gd);
            updateFilterPanelVisibility();
        }

        if (supportsDecoratorFeature(IResultSetDecorator.FEATURE_PRESENTATIONS)) {
            this.presentationSwitchFolder = createSwitchFolder(SWT.LEFT, ResultSetPreferences.RESULT_SET_TOOLBAR);
            presentationSwitchFolder.setPreferencePage(PrefPageResultSetPresentation.PAGE_ID);
            presentationSwitchFolder.setButtonMenu((button, manager) -> {
                if (button.getData() instanceof ResultSetPresentationDescriptor pd && hasPresentationActions(pd)) {
                    var header = ActionUtils.makeContribution(pd.getLabel());
                    header.getAction().setImageDescriptor(DBeaverIcons.getImageDescriptor(pd.getIcon()));
                    manager.add(header);
                    manager.add(new Separator());
                    fillPresentationMenu(manager, pd);
                }
            });
        } else {
            this.presentationSwitchFolder = null;
        }

        this.viewerPanel = UIUtils.createPlaceholder(mainPanel, 1);
        this.viewerPanel.setLayoutData(new GridData(GridData.FILL_BOTH));
        this.viewerPanel.setData(CONTROL_ID, this);
        UIUtils.setHelp(this.viewerPanel, IHelpContextIds.CTX_RESULT_SET_VIEWER);
        this.viewerPanel.setRedraw(false);
        CSSUtils.setCSSClass(this.viewerPanel, CSS_CLASS_RESULT_SET_VIEWER);

        this.panelSwitchFolder = supportsPanels ? createSwitchFolder(SWT.RIGHT, null) : null;

        try {
            this.findReplaceTarget = new DynamicFindReplaceTarget();

            this.viewerSash = new SashForm(this.viewerPanel, SWT.HORIZONTAL | SWT.SMOOTH);
            this.viewerSash.setSashWidth(10);
            this.viewerSash.setLayoutData(new GridData(GridData.FILL_BOTH));
            CSSUtils.markConnectionTypeColor(this.viewerSash);

            this.presentationPanel = UIUtils.createPlaceholder(this.viewerSash, 1);
            this.presentationPanel.setLayoutData(new GridData(GridData.FILL_BOTH));
            // Keep split layouts local to each embedded result.
            IDialogSettings settings = embedded ? new DialogSettings(SETTINGS_SECTION_PRESENTATIONS)
                : ResultSetUtils.getViewerSettings(SETTINGS_SECTION_PRESENTATIONS);
            this.presentationManager = new ResultSetPresentationManager(this, presentationPanel, settings);

            if (supportsPanels) {
                this.panelFolder = new CTabFolder(this.viewerSash, SWT.FLAT | SWT.TOP);
                CSSUtils.markConnectionTypeColor(panelFolder);
                new TabFolderReorder(panelFolder);
                this.panelFolder.marginWidth = 0;
                this.panelFolder.marginHeight = 0;
                this.panelFolder.setMinimizeVisible(true);
                this.panelFolder.setMRUVisible(true);
                this.panelFolder.setLayoutData(new GridData(GridData.FILL_BOTH));
                this.panelFolder.addListener(SWT.MouseDoubleClick, event -> {
                    if (event.button != 1) {
                        return;
                    }
                    CTabItem selectedItem = panelFolder.getItem(new Point(event.getBounds().x, event.getBounds().y));
                    if (selectedItem != null && selectedItem == panelFolder.getSelection()) {
                        togglePanelsMaximize();
                    }
                });

                this.panelFolder.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                        CTabItem activeTab = panelFolder.getSelection();
                        if (activeTab != null) {
                            setActivePanel((String) activeTab.getData());
                        }
                    }));
                this.panelFolder.addListener(SWT.Resize, event -> {
                    if (!viewerSash.isDisposed() && !isUIUpdateRunning) {
                        int[] weights = viewerSash.getWeights();
                        if (weights.length == 2) {
                            getPresentationSettings().panelRatio = weights[1];
                        }
                    }
                });
                this.panelFolder.addCTabFolder2Listener(new CTabFolder2Adapter() {
                    @Override
                    public void close(CTabFolderEvent event) {
                        CTabItem item = (CTabItem) event.item;
                        String panelId = (String) item.getData();
                        removePanel(panelId);
                    }

                    @Override
                    public void minimize(CTabFolderEvent event) {
                        showPanels(false, true, true);
                    }

                    @Override
                    public void maximize(CTabFolderEvent event) {

                    }
                });
                MenuManager panelsMenuManager = new MenuManager();
                panelsMenuManager.setRemoveAllWhenShown(true);
                panelsMenuManager.addMenuListener(manager -> {
                    for (IContributionItem menuItem : fillPanelsMenu()) {
                        panelsMenuManager.add(menuItem);
                    }
                });
                Menu panelsMenu = panelsMenuManager.createContextMenu(this.panelFolder);
                this.panelFolder.setMenu(panelsMenu);
                this.panelFolder.addDisposeListener(e -> panelsMenuManager.dispose());
            }

            showEmptyPresentation();

            if (supportsStatusBar()) {
                GridData gd = new GridData(GridData.FILL_HORIZONTAL);
                gd.horizontalSpan = columns;
                if (panelSwitchFolder != null) {
                    // Extend the sidebar so layout buttons sit alongside the status bar.
                    ((GridData) panelSwitchFolder.getLayoutData()).verticalSpan = 2;
                    gd.horizontalSpan--;
                }

                Composite composite = createStatusBar();
                composite.setLayoutData(gd);
            }

            // Keep the registration registry: the container's project can change before disposal.
            DBPProject project = container.getProject();
            DBPDataSourceRegistry registry = project == null ? null : project.getDataSourceRegistry();
            if (registry != null) {
                registry.addDataSourceListener(this);
            }
            this.viewerPanel.addDisposeListener(e -> {
                if (registry != null) {
                    registry.removeDataSourceListener(this);
                }
                dispose();
            });

            changeMode(false);
            if (embedded) {
                setCompact(true);
                // The notebook builds the buttons while the viewer is hidden. Invalidate their
                // canvases once SWT has shown and laid out the result.
                if (presentationSwitchFolder != null) {
                    mainPanel.addListener(SWT.Show, event -> UIUtils.asyncExec(() -> {
                        if (!presentationSwitchFolder.isDisposed()) {
                            presentationSwitchFolder.redraw();
                        }
                    }));
                }
            }
        } finally {
            this.viewerPanel.setRedraw(true);
        }

        updateFiltersText();

        addListener(new ResultSetStatListener(this));

        themeUpdateJob = new AbstractJob("Update theme") {
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                if (!getControl().isDisposed()) {
                    UIUtils.syncExec(() -> {
                        if (!getControl().isDisposed()) {
                            applyCurrentPresentationThemeSettings();
                        }
                        lastThemeUpdateTime = 0;
                    });
                }
                return Status.OK_STATUS;
            }
        };
        themeUpdateJob.setSystem(true);
        themeUpdateJob.setUser(false);
        applyCurrentPresentationThemeSettings();

        themeChangeListener = e -> scheduleThemeUpdate();
        PlatformUI.getWorkbench().getThemeManager().addPropertyChangeListener(themeChangeListener);

        DBWorkbench.getPlatform().getPreferenceStore().addPropertyChangeListener(dataPropertyListener);
        DBWorkbench.getPlatform().getDataSourceProviderRegistry().getGlobalDataSourcePreferenceStore().addPropertyChangeListener(dataPropertyListener);
        Shell shell = mainPanel.getShell();
        ShellAdapter shellListener = new ShellAdapter() {
            @Override
            public void shellIconified(ShellEvent e) {
                isWindowVisible = false;
            }

            @Override
            public void shellDeiconified(ShellEvent e) {
                isWindowVisible = true;
                if (needToRetryTaskOnWindowDeiconified) {
                    refreshData(onSuccess);
                }
                scheduleRefreshAfterSave();
            }
        };
        shell.addShellListener(shellListener);

        // Showing a tab/editor changes an ancestor's visibility, not necessarily mainPanel's.
        // SWT.Show can arrive before the control is visible, so retry on the next UI turn.
        Listener visibilityListener = event -> scheduleRefreshAfterSave();
        List<Control> visibilityControls = new ArrayList<>();
        for (Control control = mainPanel; control != null; control = control.getParent()) {
            control.addListener(SWT.Show, visibilityListener);
            visibilityControls.add(control);
        }
        mainPanel.addListener(SWT.Activate, visibilityListener);
        viewerPanel.addDisposeListener(event -> {
            for (Control control : visibilityControls) {
                if (!control.isDisposed()) {
                    control.removeListener(SWT.Show, visibilityListener);
                }
            }
            if (!mainPanel.isDisposed()) {
                mainPanel.removeListener(SWT.Activate, visibilityListener);
            }
            if (!shell.isDisposed()) {
                shell.removeShellListener(shellListener);
            }
        });
    }

    @NotNull
    @Override
    public List<ResultSetRow> getSelectedRows() {
        return getSelection().getSelectedRows();
    }

    @Nullable
    @Override
    public Object getCellValue(
        @NotNull DBDAttributeBinding attribute,
        @NotNull DBDValueRow row,
        @Nullable int[] rowIndexes,
        @Nullable ResultSetValuePath valuePath,
        boolean retrieveDeepestCollectionElement
    ) throws DBException {
        return model.getCellValue(attribute, row, rowIndexes, valuePath, retrieveDeepestCollectionElement);
    }

    @Nullable
    @Override
    public Object getCellValue(@NotNull DBDAttributeBinding attribute, @NotNull DBDValueRow row) throws DBException {
        return model.getCellValue(attribute, row);
    }


    private void applyCurrentPresentationThemeSettings() {
        if (panelFolder != null) {
            panelFolder.setFont(JFaceResources.getFont(UIFonts.Eclipse.PART_TITLE_FONT));
        }

        if (statusBar != null) {
            UIUtils.applyMainFont(statusBar);
            updateToolbar();
        }

        UIUtils.applyMainFont(presentationSwitchFolder);
        UIUtils.applyMainFont(panelSwitchFolder);

        for (var presentation : presentationManager.instances()) {
            if (presentation instanceof AbstractPresentation abstractPresentation) {
                abstractPresentation.applyThemeSettings(UIUtils.getCurrentTheme());
            }
        }
    }

    @NotNull
    private VerticalFolder createSwitchFolder(int side, @Nullable String preferenceKey) {
        VerticalFolder folder = new VerticalFolder(mainPanel, side, preferenceKey);
        GridLayout layout = (GridLayout) folder.getLayout();
        layout.marginWidth = PANEL_MARGIN;
        layout.verticalSpacing = VERTICAL_BUTTON_SPACING;
        folder.setLayoutData(new GridData(GridData.FILL_VERTICAL));
        CSSUtils.markConnectionTypeColor(folder);
        return folder;
    }

    private void scheduleThemeUpdate() {
        if (lastThemeUpdateTime == 0) {
            lastThemeUpdateTime = System.currentTimeMillis();
            themeUpdateJob.schedule(THEME_UPDATE_DELAY_MS);
        }
    }

    private void handleDataPropertyChange(
        @Nullable DBPDataSourceContainer dataSource,
        @NotNull String property,
        @Nullable Object oldValue,
        @Nullable Object newValue
    ) {
        if (ResultSetPreferences.RESULT_SET_COLORIZE_DATA_TYPES.equals(property)) {
            scheduleThemeUpdate();
        } else if (ResultSetPreferences.RESULT_SET_SHOW_FILTER_PANEL.equals(property)) {
            updateFilterPanelVisibility();
        } else if (ResultSetPreferences.RS_EDIT_UNDO_LEVEL.equals(property)) {
            undoRedoManager.updateLimit();
        }
    }

    @Override
    @NotNull
    public IResultSetContainer getContainer() {
        return container;
    }

    @NotNull
    @Override
    public IResultSetDecorator getDecorator() {
        return decorator;
    }

    AutoRefreshControl getAutoRefresh() {
        return autoRefreshControl;
    }

    ////////////////////////////////////////////////////////////
    // Filters

    private boolean supportsDecoratorFeature(long feature) {
        return CommonUtils.isBitSet(decorator.getDecoratorFeatures(), feature);
    }

    private boolean supportsPanels() {
        return supportsDecoratorFeature(IResultSetDecorator.FEATURE_PANELS) && panelOwner != null;
    }

    public boolean supportsStatusBar() {
        return supportsDecoratorFeature(IResultSetDecorator.FEATURE_STATUS_BAR);
    }

    public boolean supportsDataFilter() {
        DBSDataContainer dataContainer = getDataContainer();
        return dataContainer != null && dataContainer.isFeatureSupported(DBSDataContainer.FEATURE_DATA_FILTER);
    }

    public boolean supportsNavigation() {
        return activePresentationDescriptor != null && activePresentationDescriptor.supportsNavigation();
    }

    public boolean supportsEdit() {
        return activePresentationDescriptor != null && activePresentationDescriptor.supportsEdit();
    }

    public void resetDataFilter(boolean refresh) {
        setDataFilter(model.createDataFilter(), refresh);
    }

    /**
     * Creates a new data filter, keeping all visual state (visibility, etc.) from a previous one.
     */
    public void clearDataFilter(boolean refresh) {
        DBDDataFilter newFilter = model.createDataFilter();
        DBDDataFilter curFilter = model.getDataFilter();

        Map<String, Map<String, Object>> states = new HashMap<>();

        for (DBDAttributeConstraint constraint : curFilter.getConstraints()) {
            Map<String, Object> state = saveConstraintVisualState(constraint);
            if (!state.isEmpty()) {
                states.put(constraint.getFullAttributeName(), state);
            }
        }

        for (DBDAttributeConstraint constraint : newFilter.getConstraints()) {
            Map<String, Object> state = states.get(constraint.getFullAttributeName());
            if (state != null) {
                restoreConstraintVisualState(constraint, state);
            }
        }

        setDataFilter(newFilter, refresh);
    }

    private Map<String, Object> saveConstraintVisualState(DBDAttributeConstraint constraint) {
        Map<String, Object> state = new Hashtable<>();
        state.put("visible", constraint.isVisible());
        if (!ArrayUtils.isEmpty(constraint.getOptions())) {
            state.put("options", constraint.getOptions());
        }
        return state;
    }

    private void restoreConstraintVisualState(DBDAttributeConstraint constraint, Map<String, Object> state) {
        constraint.setVisible((boolean) state.get("visible"));
        if (state.containsKey("options")) {
            constraint.setOptions((Object[]) state.get("options"));
        }
    }

    public void showFilterSettingsDialog() {
        if (filterSettingsDialog != null) {
            Shell shell = filterSettingsDialog.getShell();
            if (shell != null && !shell.isDisposed()) {
                shell.forceActive();
            }
            return;
        }
        FilterSettingsDialog dialog = new FilterSettingsDialog(this);
        filterSettingsDialog = dialog;
        try {
            dialog.open();
        } finally {
            if (filterSettingsDialog == dialog) {
                filterSettingsDialog = null;
            }
        }
    }

    public void saveDataFilter() {
        DBCExecutionContext context = getExecutionContext();
        DBSDataContainer dataContainer = getDataContainer();
        if (context == null || dataContainer == null) {
            log.error("Can't save data filter with null context");
            return;
        }
        DataFilterRegistry.getInstance().saveDataFilter(dataContainer, model.getDataFilter());

        if (filtersPanel != null) {
            DBeaverNotifications.showNotification(
                DBeaverNotifications.NT_GENERIC,
                ResultSetMessages.controls_resultset_filter_saved_message,
                filtersPanel.getFilterText(),
                DBPMessageType.INFORMATION, null);
        }
    }

    public boolean hasSavedDataFilter() {
        DBSDataContainer dataContainer = getDataContainer();
        return dataContainer instanceof DBSEntity && DataFilterRegistry.getInstance().hasDataFilter(dataContainer);
    }

    public void resetSavedDataFilter() {
        DBCExecutionContext context = getExecutionContext();
        DBSDataContainer dataContainer = getDataContainer();
        if (context == null || dataContainer == null) {
            log.error("Can't reset saved data filter with null context");
            return;
        }
        DataFilterRegistry.getInstance().removeDataFilter(dataContainer);

        if (filtersPanel != null) {
            DBeaverNotifications.showNotification(
                DBeaverNotifications.NT_GENERIC,
                ResultSetMessages.controls_resultset_filter_saved_filter_reset_message,
                filtersPanel.getFilterText(),
                DBPMessageType.INFORMATION, null);
        }
    }

    public void switchFilterFocus() {
        if (filtersPanel == null) {
            return;
        }
        boolean filterFocused = filtersPanel.getEditControl().isFocusControl();
        if (filterFocused) {
            if (activePresentation != null) {
                activePresentation.getControl().setFocus();
            }
        } else {
            filtersPanel.getEditControl().setFocus();
        }
    }

    private void updateFiltersText()
    {
        updateFiltersText(true);
    }

    public void updateFiltersText(boolean resetFilterValue)
    {
        boolean readyToRun = getExecutionContext() != null && container.isReadyToRun() && !model.isUpdateInProgress();
        getAutoRefresh().enableControls(readyToRun);

        if (filtersPanel == null || this.viewerPanel.isDisposed()) {
            return;
        }
        if (resultSetSize != null && !resultSetSize.isDisposed()) {
            resultSetSize.setEnabled(getDataContainer() != null);
        }

        this.viewerPanel.setRedraw(false);
        try {
            DBCExecutionContext context = getExecutionContext();
            if (context != null) {
                if (!(activePresentation instanceof StatisticsPresentation)) {
                    try {
                        StringBuilder where = new StringBuilder();
                        SQLUtils.appendConditionString(
                            model.getDataFilter(),
                            context.getDataSource(),
                            null,
                            where,
                            true,
                            SQLSemanticProcessor.isForceFilterSubQuery(context.getDataSource())
                        );
                        if (resetFilterValue) {
                            String whereCondition = where.toString().trim();
                            filtersPanel.setFilterValue(whereCondition);
                            if (!whereCondition.isEmpty()) {
                                filtersPanel.addFiltersHistory(whereCondition);
                            }
                        }
                    } catch (DBException e) {
                        log.error("Can't generate filter condition", e);
                    }
                }
            }
            boolean enableFilters = readyToRun && supportsDataFilter();
            filtersPanel.enableFilters(enableFilters);
            //presentationSwitchToolbar.setEnabled(enableFilters);
        } finally {
            this.viewerPanel.setRedraw(true);
        }
    }

    @Override
    public DBDDataFilter getDataFilter() {
        return model.getDataFilter();
    }

    public void setDataFilter(@NotNull final DBDDataFilter dataFilter, boolean refreshData)
    {
        //if (!model.getDataFilter().equals(dataFilter))
        {
            //model.setDataFilter(dataFilter);
            if (refreshData) {
                refreshWithFilter(dataFilter);
            } else {
                fireResultSetRefresh();
                model.setDataFilter(dataFilter);
                refreshPresentations(true, false, true);
                updateFiltersText();
            }
        }
    }

    @Override
    public void setSegmentFetchSize(Integer segmentFetchSize) {
        this.segmentFetchSize = segmentFetchSize;
    }

    ////////////////////////////////////////////////////////////
    // Misc

    @NotNull
    public DBPPreferenceStore getPreferenceStore() {
        DBCExecutionContext context = getExecutionContext();
        if (context != null) {
            return context.getDataSource().getContainer().getPreferenceStore();
        }
        return DBWorkbench.getPlatform().getPreferenceStore();
    }

    @NotNull
    @Override
    public Color getDefaultBackground() {
        return UIStyles.isDarkHighContrastTheme() ? UIStyles.getDefaultWidgetBackground() : UIStyles.getDefaultTextBackground();
    }

    @NotNull
    @Override
    public Color getDefaultForeground() {
        return UIStyles.isDarkHighContrastTheme() ? UIStyles.COLOR_WHITE : UIStyles.getDefaultTextForeground();
    }

    public void persistConfig() {
        DBCExecutionContext context = getExecutionContext();
        if (context != null) {
            context.getDataSource().getContainer().persistConfiguration();
        }
    }

    ////////////////////////////////////////////////////////////
    // Presentation & panels

    @NotNull
    public List<ResultSetPresentationDescriptor> getAvailablePresentations() {
        return availablePresentations != null ? availablePresentations : Collections.emptyList();
    }

    @Override
    @NotNull
    public IResultSetPresentation getActivePresentation() {
        return activePresentation;
    }

    @Override
    public void showEmptyPresentation() {
        presentationManager.showSpecial(new EmptyPresentation());
        updatePresentationInToolbar();
    }

    private void showErrorPresentation(String sqlText, String message, Throwable error) {
        presentationManager.showSpecial(new ErrorPresentation(sqlText, GeneralUtils.makeErrorStatus(message, error), container));
        updatePresentationInToolbar();
        fireQueryExecuted(sqlText, null, error.getMessage());
    }

    void updatePresentation(@NotNull final DBCResultSet resultSet, boolean metadataChanged) {
        if (getControl().isDisposed()) {
            return;
        }
        boolean changed = false;
        try {
            isUIUpdateRunning = true;
            if (resultSet instanceof StatResultSet) {
                // Statistics - let's use special presentation for it
                if (statusBar != null) {
                    UIUtils.setControlVisible(statusBar.getParent(), false);
                }
                availablePresentations = Collections.emptyList();
                presentationManager.showSpecial(new StatisticsPresentation());
                updateFilterPanelVisibility();
                changed = true;
            } else {
                // Regular results
                if (statusBar != null) {
                    UIUtils.setControlVisible(statusBar.getParent(), !compact);
                }
                IResultSetContext context = new ResultSetContextImpl(this, resultSet);
                final List<ResultSetPresentationDescriptor> newPresentations;

                // Check for preferred presentation
                String preferredPresentationId = getDecorator().getPreferredPresentation();
                if (CommonUtils.isEmpty(preferredPresentationId)) {
                    newPresentations = ResultSetPresentationRegistry.getInstance().getAvailablePresentations(resultSet, context);
                } else {
                    ResultSetPresentationDescriptor preferredPresentation =
                        ResultSetPresentationRegistry.getInstance().getPresentation(preferredPresentationId);
                    if (preferredPresentation != null) {
                        newPresentations = Collections.singletonList(preferredPresentation);
                    } else {
                        log.debug("Presentation '" + preferredPresentationId + "' not found");
                        newPresentations = Collections.emptyList();
                    }
                }
                changed = CommonUtils.isEmpty(this.availablePresentations) || !newPresentations.equals(this.availablePresentations);
                this.availablePresentations = newPresentations;
                if (!this.availablePresentations.isEmpty()) {
                    if (activePresentationDescriptor != null && !changed && (!metadataChanged || presentationManager.canReuseAll())) {
                        updateFilterPanelVisibility();
                        fireResultSetModelPrepared();
                        return;
                    }
                    String defaultId = embedded ? null
                        : getPreferenceStore().getString(ResultSetPreferences.RESULT_SET_PRESENTATION);
                    var fallback = newPresentations.stream()
                        .filter(pd -> pd.getId().equals(defaultId))
                        .findFirst().orElse(newPresentations.getFirst());
                    if (activePresentationDescriptor != null && newPresentations.contains(activePresentationDescriptor) &&
                        (!metadataChanged || activePresentationDescriptor.getPresentationType().isPersistent())) {
                        fallback = activePresentationDescriptor;
                    }
                    boolean allowSplit = presentationSwitchFolder != null && CommonUtils.isEmpty(preferredPresentationId);
                    presentationManager.restore(fallback, allowSplit, metadataChanged);
                    changed = true;
                } else {
                    log.debug("No presentations for result set [" + resultSet.getClass().getSimpleName() + "]");
                    showEmptyPresentation();
                }
                updateFilterPanelVisibility();
                fireResultSetModelPrepared();
            }
        } finally {
            if (changed && presentationSwitchFolder != null) {
                updatePresentationInToolbar();
            }
            isUIUpdateRunning = false;
        }

    }

    private void updatePresentationInToolbar() {
        if (presentationSwitchFolder == null) {
            return;
        }
        mainPanel.setRedraw(false);
        try {
            boolean pVisible = activePresentationDescriptor != null;
            ((GridData) presentationSwitchFolder.getLayoutData()).exclude = !pVisible;
            presentationSwitchFolder.setVisible(pVisible);
            if (!pVisible) {
                presentationSwitchFolder.setEnabled(false);
            } else {
                presentationSwitchFolder.setEnabled(true);
                for (Control item : presentationSwitchFolder.getChildren()) {
                    item.dispose();
                }
                for (ResultSetPresentationDescriptor pd : availablePresentations) {
                    VerticalButton item = new VerticalButton(presentationSwitchFolder, SWT.LEFT | SWT.CHECK);
                    item.setImage(DBeaverIcons.getImage(pd.getIcon()));
                    item.setText(pd.getLabel());
                    item.setToolTipText(NLS.bind(ResultSetMessages.presentation_layout_hint, pd.getLabel()));
                    setAccessibleName(item, pd.getLabel());
                    item.setData(pd);
                    item.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> selectOnlyPresentation(pd)));
                }
                presentationSwitchFolder.addVerticalGap();
                recordModeButton = new VerticalButton(presentationSwitchFolder, SWT.LEFT | SWT.CHECK);
                var recordAction = new ToggleModeAction(this);
                String tooltip = recordAction.getToolTipText();
                if (CommonUtils.isEmpty(tooltip)) {
                    recordAction.setToolTipText(recordAction.getText());
                } else if (!tooltip.contains(recordAction.getText())) {
                    recordAction.setToolTipText(recordAction.getText() + "\n" + tooltip);
                }
                recordModeButton.setAction(recordAction, true);
                setAccessibleName(recordModeButton, recordAction.getText());
                updatePresentationButtons();
            }
            mainPanel.layout(true, true);
        } catch (Exception e) {
            log.debug("Error updating presentation toolbar", e);
        } finally {
            // Enable redraw
            mainPanel.setRedraw(true);
        }
    }

    private static void setAccessibleName(@NotNull VerticalButton button, @NotNull String name) {
        button.getAccessible().addAccessibleListener(new AccessibleAdapter() {
            @Override
            public void getName(@NotNull AccessibleEvent event) {
                event.result = name;
            }
        });
    }

    private void updatePresentationButtons() {
        if (presentationSwitchFolder == null || recordModeButton == null || recordModeButton.isDisposed()) {
            return;
        }
        for (VerticalButton button : presentationSwitchFolder.getItems()) {
            if (button.getData() instanceof ResultSetPresentationDescriptor descriptor) {
                boolean open = presentationManager.isOpen(descriptor);
                if (button.isChecked() != open) {
                    button.setChecked(open);
                    button.redraw();
                }
                button.setVisible(open || !recordMode || descriptor.supportsRecordMode());
            }
        }
        boolean recordSupported = presentationManager.supportsRecordMode();
        if (recordModeButton.getEnabled() != recordSupported) {
            recordModeButton.setEnabled(recordSupported);
            recordModeButton.redraw();
        }
    }

    void activatePresentation(@NotNull ResultSetPresentationManager.Pane pane) {
        final boolean changed = activePresentation != pane.presentation();
        activePresentation = pane.presentation();
        activePresentationDescriptor = pane.descriptor();
        var owner = presentationManager.panelOwner(pane, panelOwner);
        boolean keepDirtyPanel = owner != panelOwner && panelOwner != null && presentationManager.isOpen(panelOwner.descriptor()) &&
            activePanels.values().stream().anyMatch(info -> info.panel.isDirty());
        if (!keepDirtyPanel && (owner != panelOwner || activePresentationDescriptor == null)) {
            bindPanels(owner);
        }
        updatePresentationButtons();
        if (changed) {
            findReplaceTarget.setTarget(activePresentation instanceof IAdaptable adaptable
                ? adaptable.getAdapter(IFindReplaceTarget.class) : null);
            for (ToolBarManager tb : toolbarList) {
                tb.update(true);
            }
            if (filtersPanel != null) {
                filtersPanel.resultsetPresentationChanged(activePresentation);
            }
            if (!isUIUpdateRunning && activePresentationDescriptor != null) {
                if (activePresentation instanceof AbstractPresentation base) {
                    base.onPresentationFocus();
                }
                updateStatusMessage();
                fireResultSetSelectionChange(new SelectionChangedEvent(this, getSelection()));
            }
            updateToolbar();
        }
        mainPanel.layout(true, true);
    }

    private void bindPanels(@Nullable ResultSetPresentationManager.Pane owner) {
        if (panelFolder != null) {
            CTabItem curItem = panelFolder.getSelection();
            for (CTabItem panelItem : panelFolder.getItems()) {
                if (panelItem != curItem) {
                    panelItem.dispose();
                }
            }
            if (curItem != null) {
                curItem.dispose();
            }
        }

        panelOwner = owner;
        availablePanels.clear();
        activePanels.clear();

        IResultSetContext context = new ResultSetContextImpl(this, null);
        if (owner != null && owner.descriptor() != null) {
            var descriptor = owner.descriptor();
            availablePanels.addAll(ResultSetPresentationRegistry.getInstance().getSupportedPanels(
                context, getDataSource(), descriptor.getId(), descriptor.getPresentationType()));
        } else if (activePresentation instanceof StatisticsPresentation) {
            // Stats presentation
            availablePanels.addAll(ResultSetPresentationRegistry.getInstance().getSupportedPanels(
                context, getDataSource(), null, IResultSetPresentation.PresentationType.COLUMNS));
        }

        // Clear panels toolbar
        if (panelSwitchFolder != null) {
            UIUtils.disposeChildControls(panelSwitchFolder);
        }
        panelLayoutSwitch = null;

        // Activate panels
        if (supportsPanels()) {
            boolean panelsVisible = false;
            boolean verticalLayout = false;
            int[] panelWeights = new int[]{700, 300};

            if (activePresentationDescriptor != null) {
                PresentationSettings settings = getPresentationSettings();
                panelsVisible = settings.panelsVisible;
                verticalLayout = settings.verticalLayout;
                if (settings.panelRatio > 0) {
                    panelWeights = new int[] {1000 - settings.panelRatio, settings.panelRatio};
                }
                // Create embedded panels on demand so their first value comes from the current selection.
                if (!embedded || panelsVisible) {
                    activateDefaultPanels(settings);
                }
            }
            viewerSash.setOrientation(verticalLayout ? SWT.VERTICAL : SWT.HORIZONTAL);
            viewerSash.setWeights(panelWeights);

            showPanels(panelsVisible, false, false);

            if (!availablePanels.isEmpty()) {
                VerticalButton panelsButton = new VerticalButton(panelSwitchFolder, SWT.RIGHT | SWT.CHECK);
                {
                    panelsButton.setText(ResultSetMessages.controls_resultset_config_panels);
                    panelsButton.setImage(DBeaverIcons.getImage(UIIcon.PANEL_CUSTOMIZE));
                    panelsButton.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                            showPanels(!isPanelsVisible(), true, true);
                            panelsButton.setChecked(isPanelsVisible());
                            updatePanelsButtons();
                        }));
                    String toolTip = ActionUtils.findCommandDescription(IResultSetCommands.CMD_TOGGLE_PANELS, getSite(), false);
                    if (!CommonUtils.isEmpty(toolTip)) {
                        panelsButton.setToolTipText(toolTip);
                    }
                    panelsButton.setChecked(panelsVisible);
                }

                // Add all panels
                for (final ResultSetPanelDescriptor panel : availablePanels) {
                    VerticalButton panelButton = new VerticalButton(panelSwitchFolder, SWT.RIGHT | SWT.CHECK);
                    GridData gd = new GridData(GridData.VERTICAL_ALIGN_BEGINNING);
                    gd.verticalIndent = 2;
                    panelButton.setLayoutData(gd);
                    panelButton.setData(panel);
                    panelButton.setImage(DBeaverIcons.getImage(panel.getIcon()));
                    panelButton.setToolTipText(panel.getLabel());
                    String toolTip = ActionUtils.findCommandDescription(
                        ResultSetHandlerTogglePanel.CMD_TOGGLE_PANEL, getSite(), true,
                        ResultSetHandlerTogglePanel.PARAM_PANEL_ID, panel.getId());
                    if (!CommonUtils.isEmpty(toolTip)) {
                        panelButton.setToolTipText(panel.getLabel() + " (" + toolTip + ")");
                    }

                    panelButton.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                            boolean isPanelVisible = isPanelsVisible() && isPanelVisible(panel.getId());
                            ResultSetHandlerTogglePanel.showResultsPanel(ResultSetViewer.this, panel.getId(), isPanelVisible);
                            panelButton.setChecked(!isPanelVisible);
                            panelsButton.setChecked(isPanelsVisible());
                            if (panelSwitchFolder != null) {
                                panelSwitchFolder.redraw();
                            }
                        }));
                    panelButton.setChecked(panelsVisible && isPanelVisible(panel.getId()));
                }

                UIUtils.createEmptyLabel(panelSwitchFolder, 1, 1).setLayoutData(new GridData(GridData.FILL_VERTICAL));
                panelLayoutSwitch = new SashFormLayoutSwitch(
                    panelSwitchFolder, SWT.RIGHT, viewerSash, () -> !activePanels.isEmpty());
                panelLayoutSwitch.setCommand(site, IResultSetCommands.CMD_TOGGLE_LAYOUT);
                // Keep commands scoped to this viewer when several result sets are displayed together.
                panelLayoutSwitch.addSelectionListener(
                    SelectionListener.widgetSelectedAdapter(event -> activePresentation.getControl().setFocus()));
                CSSUtils.markConnectionTypeColor(panelLayoutSwitch);
            }
        } else {
            if (viewerSash != null && viewerSash.getWeights().length > 1) {
                viewerSash.setMaximizedControl(viewerSash.getChildren()[0]);
            }
        }
    }

    private void trackPresentationStatistics(@NotNull ResultSetPresentationDescriptor descriptor) {
        DBPDataSource dataSource = getDataSource();
        if (dataSource != null) {
            DataEditorFeatures.RESULT_SET_PRESENTATION_SELECTED.use(Map.of(
                "presentationId", descriptor.getId(),
                "driver", dataSource.getContainer().getDriver().getPreconfiguredId()
            ));
        }
    }

    private void updatePanelsButtons() {
        boolean panelsVisible = isPanelsVisible();
        if (panelLayoutSwitch != null) {
            panelLayoutSwitch.refresh();
        }
        for (Control child : panelSwitchFolder.getChildren()) {
            if (child instanceof VerticalButton && child.getData() instanceof ResultSetPanelDescriptor) {
                boolean newChecked = panelsVisible &&
                    isPanelVisible(((ResultSetPanelDescriptor) child.getData()).getId());
                if (((VerticalButton) child).isChecked() != newChecked) {
                    ((VerticalButton) child).setChecked(newChecked);
                    child.redraw();
                }
            }
        }
    }

    /**
     * Switch to the next presentation
     */
    public void switchPresentation() {
        if (availablePresentations.size() < 2) {
            return;
        }
        int index = availablePresentations.indexOf(activePresentationDescriptor);
        for (int i = 1; i < availablePresentations.size(); i++) {
            var next = availablePresentations.get((index + i) % availablePresentations.size());
            if (!recordMode || next.supportsRecordMode()) {
                switchPresentation(next);
                break;
            }
        }
    }

    public boolean switchPresentation(@Nullable ResultSetPresentationDescriptor selectedPresentation) {
        if (selectedPresentation == null || selectedPresentation == activePresentationDescriptor) {
            return false;
        }
        if (presentationManager.isOpen(selectedPresentation)) {
            return presentationManager.focus(selectedPresentation);
        }
        return changePresentationLayout(new ResultSetPresentationLayout(selectedPresentation.getId()), selectedPresentation);
    }

    private void selectOnlyPresentation(@NotNull ResultSetPresentationDescriptor descriptor) {
        var layout = presentationManager.getLayout();
        if (layout != null) {
            changePresentationLayout(layout.selectOnly(descriptor.getId()), descriptor);
        }
    }

    private boolean hasPresentationActions(@NotNull ResultSetPresentationDescriptor descriptor) {
        var layout = presentationManager.getLayout();
        return layout != null && !descriptor.getId().equals(layout.id());
    }

    private void fillPresentationMenu(@NotNull IMenuManager menu, @NotNull ResultSetPresentationDescriptor descriptor) {
        var layout = presentationManager.getLayout();
        if (layout == null) {
            return;
        }
        String id = descriptor.getId();
        boolean open = layout.contains(id);
        for (Edge edge : Edge.values()) {
            String label = switch (edge) {
                case TOP -> open ? ResultSetMessages.presentation_move_up : ResultSetMessages.presentation_open_above;
                case BOTTOM -> open ? ResultSetMessages.presentation_move_down : ResultSetMessages.presentation_open_below;
                case LEFT -> open ? ResultSetMessages.presentation_move_left : ResultSetMessages.presentation_open_left;
                case RIGHT -> open ? ResultSetMessages.presentation_move_right : ResultSetMessages.presentation_open_right;
            };
            DBPImage icon = switch (edge) {
                case TOP -> UIIcon.ARROW_UP;
                case BOTTOM -> UIIcon.ARROW_DOWN;
                case LEFT -> UIIcon.ARROW_LEFT;
                case RIGHT -> UIIcon.ARROW_RIGHT;
            };
            addLayoutItem(menu, label, icon, descriptor, open ? layout.move(id, edge) : layout.open(id, edge));
        }
        menu.add(new Separator());
        String selectLabel = open ? ResultSetMessages.presentation_keep_only : ResultSetMessages.presentation_open_only;
        addLayoutItem(menu, NLS.bind(selectLabel, descriptor.getLabel()), descriptor.getIcon(), descriptor, layout.selectOnly(id));
        if (open) {
            addLayoutItem(menu, IDialogConstants.CLOSE_LABEL, UIIcon.CLOSE, descriptor, layout.close(id));
        }
    }

    private void addLayoutItem(
        @NotNull IMenuManager menu,
        @NotNull String label,
        @NotNull DBPImage icon,
        @NotNull ResultSetPresentationDescriptor descriptor,
        @NotNull ResultSetPresentationLayout next
    ) {
        var item = ActionUtils.makeContribution(label, icon, event -> changePresentationLayout(next, descriptor));
        item.getAction().setEnabled(!next.equals(presentationManager.getLayout()));
        menu.add(item);
    }

    private boolean changePresentationLayout(
        @NotNull ResultSetPresentationLayout next,
        @NotNull ResultSetPresentationDescriptor descriptor
    ) {
        try {
            if (next.equals(presentationManager.getLayout())) {
                return false;
            }
            if (panelOwner != null && !next.contains(panelOwner.descriptor().getId()) && !confirmPanelsReset()) {
                return false;
            }
            final boolean opening = !presentationManager.isOpen(descriptor);
            if (!presentationManager.change(next, descriptor)) {
                return false;
            }
            if (recordMode && !presentationManager.supportsRecordMode()) {
                changeMode(false);
                updatePresentationButtons();
            }
            if (embedded) {
                // The host can measure the new presentation once its content has been populated.
                fireResultSetChange();
            } else if (next.id() != null && activePresentationDescriptor.getPresentationType().isPersistent()) {
                DBWorkbench.getPlatform().getPreferenceStore().setValue(
                    ResultSetPreferences.RESULT_SET_PRESENTATION, activePresentationDescriptor.getId());
            }
            if (opening) {
                trackPresentationStatistics(descriptor);
            }
            savePresentationSettings();
            return true;
        } catch (Throwable e) {
            DBWorkbench.getPlatformUI().showError(
                ResultSetMessages.error_switch_presentation_title,
                ResultSetMessages.error_switch_presentation_message, e);
            return false;
        }
    }

    private void loadPresentationSettings() {
        IDialogSettings pSections = ResultSetUtils.getViewerSettings(SETTINGS_SECTION_PRESENTATIONS);
        for (IDialogSettings pSection : ArrayUtils.safeArray(pSections.getSections())) {
            String pId = pSection.getName();
            ResultSetPresentationDescriptor presentation = ResultSetPresentationRegistry.getInstance().getPresentation(pId);
            if (presentation == null) {
                log.debug("Saved presentation '" + pId + "' not found. ");
                continue;
            }
            PresentationSettings settings = new PresentationSettings();
            String panelIdList = pSection.get("enabledPanelIds");
            if (!CommonUtils.isEmpty(panelIdList)) {
                Collections.addAll(settings.enabledPanelIds, panelIdList.split(","));
            }
            settings.activePanelId = pSection.get("activePanelId");
            settings.panelRatio = pSection.getInt("panelRatio");
            settings.panelsVisible = pSection.get("panelsVisible") == null
                ? presentation.showPanelsByDefault()
                : pSection.getBoolean("panelsVisible");
            settings.verticalLayout = pSection.getBoolean("verticalLayout");
            presentationSettings.put(presentation, settings);
        }
    }

    private PresentationSettings getPresentationSettings() {
        var descriptor = panelOwner == null ? activePresentationDescriptor : panelOwner.descriptor();
        PresentationSettings settings = this.presentationSettings.get(descriptor);
        if (settings == null) {
            settings = new PresentationSettings();
            settings.panelsVisible = !embedded && descriptor != null && descriptor.showPanelsByDefault();
            this.presentationSettings.put(descriptor, settings);
        }
        return settings;
    }

    private void savePresentationSettings() {
        if (!embedded && supportsDecoratorFeature(IResultSetDecorator.FEATURE_PANELS)) {
            IDialogSettings presentationSections = ResultSetUtils.getViewerSettings(SETTINGS_SECTION_PRESENTATIONS);
            for (Map.Entry<ResultSetPresentationDescriptor, PresentationSettings> entry : presentationSettings.entrySet()) {
                ResultSetPresentationDescriptor descriptor = entry.getKey();
                if (descriptor == null || !descriptor.supportsPanels()) {
                    continue;
                }
                PresentationSettings settings = entry.getValue();
                IDialogSettings section = UIUtils.getSettingsSection(presentationSections, descriptor.getId());

                section.put("enabledPanelIds", CommonUtils.joinStrings(",", settings.enabledPanelIds));
                section.put("activePanelId", settings.activePanelId);
                section.put("panelRatio", settings.panelRatio);
                section.put("panelsVisible", settings.panelsVisible);
                section.put("verticalLayout", settings.verticalLayout);
            }
        }
    }

    @Override
    public IResultSetPanel getVisiblePanel() {
        PanelInfo panelInfo = isPanelsVisible() ? activePanels.get(getPresentationSettings().activePanelId) : null;
        return panelInfo == null ? null : panelInfo.panel;
    }

    @Nullable
    ResultSetFilterPanel getFiltersPanel() {
        return filtersPanel;
    }

    @Override
    public IResultSetPanel[] getActivePanels() {
        return activePanels.values().stream().map(pi -> pi.panel).toArray(IResultSetPanel[]::new);
    }

    @Override
    public boolean activatePanel(String id, boolean setActive, boolean showPanels) {
        if (!supportsPanels()) {
            return false;
        }
        if (showPanels && !isPanelsVisible()) {
            showPanels(true, false, false);
        }

        PresentationSettings presentationSettings = getPresentationSettings();

        PanelInfo panelInfo = activePanels.get(id);
        if (panelInfo != null) {
            CTabItem panelTab = getPanelTab(id);
            if (panelTab != null) {
                if (setActive) {
                    panelFolder.setSelection(panelTab);
                    presentationSettings.activePanelId = id;
                    if (showPanels) {
                        panelInfo.panel.setFocus();
                    }
                    //panelTab.getControl().setFocus();
                }
                return true;
            } else {
                log.debug("Panel '" + id + "' tab not found");
            }
        }
        // Create panel
        ResultSetPanelDescriptor panelDescriptor = getPanelDescriptor(id);
        if (panelDescriptor == null) {
            log.debug("Panel '" + id + "' not found");
            return false;
        }
        IResultSetPanel panel;
        try {
            panel = panelDescriptor.createInstance();
        } catch (DBException e) {
            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_show_panel_title,
                NLS.bind(ResultSetMessages.error_create_panel, id), e);
            return false;
        }
        panelInfo = new PanelInfo(panelDescriptor, panel);

        activePanels.put(id, panelInfo);

        // Create control and tab item
        panelFolder.setRedraw(false);
        try {
            Composite panelComposite = UIUtils.createComposite(panelFolder, 1);
            ((GridLayout) panelComposite.getLayout()).verticalSpacing = 0;

            // Toolbar
            GridLayout layout = new GridLayout(2, false);
            layout.marginWidth = 0;
            layout.marginHeight = 0;
            layout.verticalSpacing = 0;
            Composite trControl = new ConComposite(panelComposite, SWT.NONE) {
                @NotNull
                @Override
                public Point computeSize(int widthHint, int heightHint, boolean changed) {
                    Point size = super.computeSize(widthHint, heightHint, changed);
                    // SWT gives toolbars with drop-down actions more height than simple toolbars.
                    if (heightHint == SWT.DEFAULT) {
                        size.y = Math.max(size.y, MIN_PANEL_TOOLBAR_HEIGHT);
                    }
                    return size;
                }
            };
            trControl.setLayout(layout);
            trControl.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
            if (panel.needsSeparator()) {
                UIUtils.createLabelSeparator(panelComposite, SWT.HORIZONTAL);
            }

            // Content placeholder
            Composite panelPH = new Composite(panelComposite, SWT.NONE);
            panelPH.setLayoutData(new GridData(GridData.FILL_BOTH));
            panelPH.setLayout(new FillLayout());

            panel.createContents(panelOwner.presentation(), panelPH);

            boolean firstPanel = panelFolder.getItemCount() == 0;
            CTabItem panelTab = new CTabItem(panelFolder, SWT.CLOSE);
            panelTab.setData(id);
            panelTab.setText(panelDescriptor.getLabel());
            panelTab.setImage(DBeaverIcons.getImage(panelDescriptor.getIcon()));
            panelTab.setToolTipText(panelDescriptor.getDescription());
            panelTab.setControl(panelComposite);
            UIUtils.disposeControlOnItemDispose(panelTab);

            if (setActive || firstPanel) {
                panelFolder.setSelection(panelTab);
            }
            if (showPanels) {
                panel.setFocus();
            }

            {
                panelInfo.actionToolBar = new ToolBarManager(SWT.HORIZONTAL | SWT.RIGHT | SWT.FLAT);
                panel.contributeActions(panelInfo.actionToolBar);
                ToolBar toolBar = panelInfo.actionToolBar.createControl(trControl);
                toolBar.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, true));
            }
            {
                ToolBarManager panelToolBar = new ToolBarManager(SWT.HORIZONTAL | SWT.RIGHT | SWT.FLAT);
                addDefaultPanelActions(panelToolBar);
                ToolBar toolBar = panelToolBar.createControl(trControl);
                toolBar.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_END));
            }
            UIUtils.installAndUpdateMainFont(trControl);
        } finally {
            panelFolder.setRedraw(true);
        }

        presentationSettings.enabledPanelIds.add(id);
        if (setActive) {
            setActivePanel(id);
        }
        updatePanelsButtons();
        return true;
    }

    private void activateDefaultPanels(@NotNull PresentationSettings settings) {
        // Cleanup unavailable panels
        settings.enabledPanelIds.removeIf(panelId -> getPanelDescriptor(panelId) == null);

        // Add default panels if needed
        if (settings.enabledPanelIds.isEmpty()) {
            for (ResultSetPanelDescriptor pd : availablePanels) {
                if (pd.isShowByDefault()) {
                    settings.enabledPanelIds.add(pd.getId());
                }
            }
        }
        if (settings.enabledPanelIds.isEmpty() && !availablePanels.isEmpty()) {
            settings.enabledPanelIds.add(availablePanels.getFirst().getId());
        }
        if (!settings.enabledPanelIds.contains(settings.activePanelId)) {
            settings.activePanelId = null;
        }
        if (!settings.enabledPanelIds.isEmpty()) {
            if (settings.activePanelId == null) {
                // Set first panel active
                settings.activePanelId = settings.enabledPanelIds.iterator().next();
            }
            for (String panelId : new ArrayList<>(settings.enabledPanelIds)) {
                if (!CommonUtils.isEmpty(panelId)) {
                    if (!activatePanel(panelId, panelId.equals(settings.activePanelId), false)) {
                        settings.enabledPanelIds.remove(panelId);

                    }
                }
            }
        }
    }

    private void setActivePanel(String panelId) {
        PresentationSettings settings = getPresentationSettings();
        settings.activePanelId = panelId;
        PanelInfo panel = activePanels.get(panelId);
        if (panel != null) {
            panel.panel.activatePanel();
            updatePanelActions();
            savePresentationSettings();
        }
    }

    private void removePanel(String panelId) {
        PanelInfo panel = activePanels.remove(panelId);
        if (panel != null) {
            panel.panel.deactivatePanel();
        }
        getPresentationSettings().enabledPanelIds.remove(panelId);
        if (activePanels.isEmpty()) {
            showPanels(false, true, true);
        }
        updatePanelsButtons();
    }

    private ResultSetPanelDescriptor getPanelDescriptor(String id) {
        for (ResultSetPanelDescriptor panel : availablePanels) {
            if (panel.getId().equals(id)) {
                return panel;
            }
        }
        return null;
    }

    private CTabItem getPanelTab(String panelId) {
        if (panelFolder != null) {
            for (CTabItem tab : panelFolder.getItems()) {
                if (CommonUtils.equalObjects(tab.getData(), panelId)) {
                    return tab;
                }
            }
        }
        return null;
    }

    @Override
    public boolean isPanelsVisible() {
        return viewerSash != null && viewerSash.getMaximizedControl() != presentationPanel;
    }

    public void showPanels(boolean show, boolean showDefaults, boolean saveSettings) {
        if (!supportsPanels() || show == isPanelsVisible()) {
            return;
        }
        CTabItem activePanelTab = panelFolder.getSelection();

        if (!show) {
            boolean panelHadFocus = activePanelTab != null && !activePanelTab.getControl().isDisposed()
                && UIUtils.hasFocus(activePanelTab.getControl());
            viewerSash.setMaximizedControl(viewerSash.getChildren()[0]);
            if (panelHadFocus) {
                // Set focus to presentation
                activePresentation.getControl().setFocus();
            }
        } else {
            if (showDefaults) {
                activateDefaultPanels(getPresentationSettings());
            }
            viewerSash.setMaximizedControl(null);
            updatePanelActions();
            if (showDefaults) {
                updatePanelsContent(false);
            }
            activePresentation.updateValueView();

            // Set focus to panel
            if (showDefaults && activePanelTab != null && !activePanelTab.getControl().isDisposed() &&
                UIUtils.hasFocus(activePresentation.getControl())) {
                activePanelTab.getControl().setFocus();
            }
            // Make sure focus cell is visible
            DBDAttributeBinding currentAttribute = getActivePresentation().getCurrentAttribute();
            if (currentAttribute != null) {
                getActivePresentation().showAttribute(currentAttribute);
            }
        }
        getPresentationSettings().panelsVisible = show;
        if (saveSettings) {
            savePresentationSettings();
        }
        updatePanelsButtons();
    }

    public void togglePanelsFocus() {
        boolean panelsActive = UIUtils.hasFocus(panelFolder);
        if (panelsActive) {
            activePresentation.getControl().setFocus();
        } else if (panelFolder != null) {
            CTabItem activePanelTab = panelFolder.getSelection();
            if (activePanelTab != null && activePanelTab.getControl() != null) {
                activePanelTab.getControl().setFocus();
            }
        }
    }

    public boolean isPanelVisible(String panelId) {
        return getPresentationSettings().enabledPanelIds.contains(panelId);
    }

    public void closePanel(String panelId) {
        CTabItem panelTab = getPanelTab(panelId);
        if (panelTab != null) {
            panelTab.dispose();
            removePanel(panelId);
        }
    }

    public void toggleVerticalLayout() {
        setPanelsVerticalLayout(!getPresentationSettings().verticalLayout);
    }

    private void setPanelsVerticalLayout(boolean verticalLayout) {
        if (!supportsPanels() || getPresentationSettings().verticalLayout == verticalLayout) {
            return;
        }
        getPresentationSettings().verticalLayout = verticalLayout;
        viewerSash.setOrientation(verticalLayout ? SWT.VERTICAL : SWT.HORIZONTAL);
        savePresentationSettings();
        if (panelLayoutSwitch != null) {
            panelLayoutSwitch.refresh();
        }
    }

    public void togglePanelsMaximize() {
        this.viewerSash.setMaximizedControl(this.viewerSash.getMaximizedControl() == panelFolder ? null : panelFolder);
    }

    private List<IContributionItem> fillPanelsMenu() {
        List<IContributionItem> items = new ArrayList<>();

        for (final ResultSetPanelDescriptor panel : availablePanels) {
            CommandContributionItemParameter params = new CommandContributionItemParameter(
                site,
                panel.getId(),
                ResultSetHandlerTogglePanel.CMD_TOGGLE_PANEL,
                CommandContributionItem.STYLE_CHECK
            );
            Map<String, String> parameters = new HashMap<>();
            parameters.put(ResultSetHandlerTogglePanel.PARAM_PANEL_ID, panel.getId());
            params.parameters = parameters;
            items.add(new CommandContributionItem(params));
        }
        items.add(new Separator());
//        if (viewerSash.getMaximizedControl() == null) {
//            items.add(ActionUtils.makeCommandContribution(site, ResultSetHandlerMain.CMD_TOGGLE_LAYOUT));
//        }
        items.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_TOGGLE_MAXIMIZE));
        items.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ACTIVATE_PANELS));

        if ((getDecorator().getDecoratorFeatures() & IResultSetDecorator.FEATURE_PANELS) != 0) {
            items.add(new Separator());
            items.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_TOGGLE_PANELS));
            items.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_TOGGLE_LAYOUT));
        }

        return items;
    }

    private void addDefaultPanelActions(ToolBarManager panelToolBar) {
        panelToolBar.add(new Action(
            ResultSetMessages.result_set_view_menu_text,
            WorkbenchImages.getImageDescriptor(IWorkbenchGraphicConstants.IMG_LCL_VIEW_MENU)) {
            @Override
            public void run() {
                ToolBar tb = panelToolBar.getControl();
                for (ToolItem item : tb.getItems()) {
                    if (item.getData() instanceof ActionContributionItem && ((ActionContributionItem) item.getData()).getAction() == this) {
                        MenuManager panelMenu = new MenuManager();
                        for (IContributionItem menuItem : fillPanelsMenu()) {
                            panelMenu.add(menuItem);
                        }
                        final Menu swtMenu = panelMenu.createContextMenu(panelToolBar.getControl());
                        Rectangle ib = item.getBounds();
                        Point displayAt = item.getParent().toDisplay(ib.x, ib.y + ib.height);
                        swtMenu.setLocation(displayAt);
                        swtMenu.setVisible(true);
                        tb.addDisposeListener(e -> panelMenu.dispose());
                        return;
                    }
                }
            }
        });
    }

    ////////////////////////////////////////////////////////////
    // Actions

    public boolean isActionsDisabled() {
        return actionsDisabled;
    }

    @Override
    public void lockActionsByControl(Control lockedBy) {
        if (checkDoubleLock(lockedBy)) {
            return;
        }
        actionsDisabled = true;
        lockedBy.addDisposeListener(e -> actionsDisabled = false);
    }

    @Override
    public void lockActionsByFocus(final Control lockedBy) {
        lockedBy.addFocusListener(new FocusListener() {
            @Override
            public void focusGained(FocusEvent e) {
                checkDoubleLock(lockedBy);
                actionsDisabled = true;
            }

            @Override
            public void focusLost(FocusEvent e) {
                actionsDisabled = false;
            }
        });
        lockedBy.addDisposeListener(e -> actionsDisabled = false);
    }

    public boolean isPresentationInFocus() {
        Control activeControl = getActivePresentation().getControl();
        return !activeControl.isDisposed() && activeControl.isFocusControl();
    }

    private boolean checkDoubleLock(Control lockedBy) {
        if (actionsDisabled) {
            log.debug("Internal error: actions double-lock by [" + lockedBy + "]");
            return true;
        }
        return false;
    }

    @Nullable
    @Override
    public <T> T getAdapter(@NotNull Class<T> adapter)
    {
        if (UIUtils.isUIThread()) {
            if (UIUtils.hasFocus(filtersPanel)) {
                T result = filtersPanel.getAdapter(adapter);
                if (result != null) {
                    return result;
                }
            } else if (UIUtils.hasFocus(panelFolder)) {
                IResultSetPanel visiblePanel = getVisiblePanel();
                if (visiblePanel instanceof IAdaptable) {
                    T adapted = ((IAdaptable) visiblePanel).getAdapter(adapter);
                    if (adapted != null) {
                        return adapted;
                    }
                }
            }
        }
        if (activePresentation != null) {
            if (adapter.isAssignableFrom(activePresentation.getClass())) {
                return adapter.cast(activePresentation);
            }
            // Try to get it from adapter
            if (activePresentation instanceof IAdaptable) {
                T adapted = ((IAdaptable) activePresentation).getAdapter(adapter);
                if (adapted != null) {
                    return adapted;
                }
            }
        }
        if (adapter == IFindReplaceTarget.class) {
            return adapter.cast(findReplaceTarget);
        }
        if (adapter == IResultSetContext.class) {
            return adapter.cast(new ResultSetContextImpl(this, null));
        }
        return null;
    }

    @Override
    public void addListener(IResultSetListener listener)
    {
        synchronized (listeners) {
            listeners.add(listener);
        }
    }

    @Override
    public void removeListener(IResultSetListener listener)
    {
        synchronized (listeners) {
            listeners.remove(listener);
        }
    }

    @Override
    public void updateDirtyFlag() {
        synchronized (listeners) {
            for (IResultSetListener listener : listeners) {
                listener.handleResultSetChange();
            }
        }
    }

    public void updateEditControls() {
        fireResultSetChange();
        updateToolbar();
        updatePresentationButtons();
        UIUtils.asyncExec(() -> UIStyles.fixToolBarForeground(toolbarList));
    }

    /**
     * It is a hack function. Generally all command associated widgets should be updated automatically by framework.
     * Freaking E4 do not do it. I've spent a couple of days fighting it. Guys, you owe me.
     */
    @Override
    public void updateToolbar() {
        if (statusBar == null || statusBar.isDisposed()) {
            return;
        }
        if (statusBar != null) {
            statusBar.setRedraw(false);
        }
        try {
            for (ToolBarManager tb : toolbarList) {
                UIUtils.updateContributionItems(tb);
            }
            if (statusBar != null) {
                statusBar.layout(true, true);
            }
        } finally {
            if (statusBar != null) {
                statusBar.setRedraw(true);
            }
        }
    }

    @Nullable
    @Override
    public DBDAttributeBinding getDocumentAttribute() {
        return model.getDocumentAttribute();
    }

    @NotNull
    @Override
    public DBDAttributeBinding[] getAttributes() {
        return model.getAttributes();
    }

    @NotNull
    @Override
    public List<DBDAttributeBinding> getVisibleAttributes() throws DBException {
        return model.getVisibleAttributes();
    }

    @NotNull
    @Override
    public List<? extends DBDValueRow> getAllRows() {
        return model.getAllRows();
    }

    @Nullable
    @Override
    public DBDRowIdentifier getDefaultRowIdentifier() {
        return model.getDefaultRowIdentifier();
    }

    @NotNull
    @Override
    public DBDValueHintContext getHintContext() {
        return model.getHintContext();
    }

    @Nullable
    @Override
    public DBSEntity getSingleSource() throws DBException {
        return model.getSingleSource();
    }

    void refreshLoadedPresentations(boolean metadataChanged, int rowCount) {
        Boolean automatic = getDecorator().getAutoRecordMode();
        boolean switchByRowCount = automatic != null ||
            (metadataChanged && getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_SET_AUTO_SWITCH_MODE));
        boolean useRecord = presentationManager.supportsRecordMode() &&
            (switchByRowCount ? rowCount <= 1 && !Boolean.FALSE.equals(automatic) : recordMode);
        if (useRecord != recordMode && (!useRecord || presentationManager.activateForRecordMode())) {
            applyRecordMode(useRecord);
            updateEditControls();
        } else {
            refreshPresentations(true, false, !metadataChanged);
        }
    }

    void refreshPresentations(boolean metadata, boolean append, boolean keepState) {
        pendingEditRefresh.set(false);
        for (var presentation : presentationManager.visibleInstances()) {
            refreshPresentation(presentation, metadata, append, keepState);
        }
    }

    private void refreshPresentation(
        @NotNull IResultSetPresentation presentation,
        boolean metadata,
        boolean append,
        boolean keepState
    ) {
        try {
            presentation.refreshData(metadata, append, keepState);
        } catch (RuntimeException e) {
            if (presentationManager.visibleInstances().size() == 1) {
                throw e;
            }
            log.error("Error refreshing result presentation " + presentation.getClass().getName(), e);
        }
    }

    private void refreshAfterEdit() {
        if (presentationManager.visibleInstances().size() > 1 && pendingEditRefresh.compareAndSet(false, true)) {
            var source = activePresentation;
            UIUtils.asyncExec(() -> {
                if (pendingEditRefresh.getAndSet(false) && !viewerPanel.isDisposed()) {
                    for (var presentation : presentationManager.visibleInstances()) {
                        if (!presentation.isDirty() && (presentation != source || !(source instanceof IResultSetEditor))) {
                            refreshPresentation(presentation, false, false, true);
                        }
                    }
                }
            });
        }
    }

    @Override
    public void redrawData(boolean attributesChanged, boolean rowsChanged) {
        if (viewerPanel.isDisposed()) {
            return;
        }
        if (rowsChanged) {
            int rowCount = model.getRowCount();
            if (curRow == null || curRow.getVisualNumber() >= rowCount) {
                curRow = rowCount == 0 ? null : model.getRow(rowCount - 1);
                selectedRecords = curRow == null ? new int[0] : new int[] { curRow.getVisualNumber() };
            }

            // Set cursor on new row
            if (!recordMode) {
                this.updateFiltersText();
            }
        }
        model.refreshValueHandlersConfiguration();
        refreshPresentations(attributesChanged || (rowsChanged && recordMode), false, true);
        //this.updateStatusMessage();
    }

    @Override
    public boolean updateCellValue(
        @NotNull DBDAttributeBinding attr,
        @NotNull ResultSetRow row,
        @Nullable int[] rowIndexes,
        @Nullable ResultSetValuePath valuePath,
        @Nullable Object value,
        boolean refreshHints
    ) throws DBException {
        boolean updated = undoRedoManager.updateCellValue(attr, row, rowIndexes, valuePath, value);
        if (updated) {
            refreshAfterEdit();
        }
        if (updated && refreshHints) {
            refreshHintCache(
                Collections.singletonList(attr),
                Collections.singletonList(row),
                rowIndexes);
        }
        return updated;
    }

    @Override
    public void resetCellValue(
        @NotNull DBDAttributeBinding attr,
        @NotNull ResultSetRow row,
        @Nullable int[] rowIndexes,
        @Nullable ResultSetValuePath valuePath
    ) {
        if (!undoRedoManager.resetCellValue(attr, row, rowIndexes, valuePath)) {
            return;
        }
        refreshAfterEdit();
        refreshHintCache(
            Collections.singletonList(attr),
            Collections.singletonList(row),
            rowIndexes);
    }

    public boolean canUndoCellEdit() {
        return undoRedoManager.canUndo();
    }

    public boolean canRedoCellEdit() {
        return undoRedoManager.canRedo();
    }

    public void undoCellEdit() {
        undoRedoManager.undo();
    }

    public void redoCellEdit() {
        undoRedoManager.redo();
    }

    @Override
    public void refreshHintCache(
        Collection<DBDAttributeBinding> attrs,
        Collection<DBDValueRow> rows,
        int[] rowIndexes
    ) {
        // Refresh cached hints for changed row

        // Check that we could have hints
        boolean needRefresh = false;
        int hintOptions = DBDValueHintProvider.OPTION_INLINE;
        if (this.isRecordMode()) {
            hintOptions |= DBDValueHintProvider.OPTION_RECORD_MODE;
        }
        for (DBDAttributeBinding attr : attrs) {
            for (DBDValueRow row : rows) {
                // TODO introduce value path here
                Object cellValue = model.getCellValue(attr, row, rowIndexes, null, false);
                List<DBDCellHintProvider> hintProviders = model.getHintContext().getCellHintProviders(attr);
                for (DBDCellHintProvider provider : hintProviders) {
                    DBDValueHint[] hints = provider.getCellHints(
                        model,
                        attr,
                        row,
                        cellValue,
                        EnumSet.of(DBDValueHint.HintType.STRING),
                        hintOptions
                    );
                    if (hints != null) {
                        for (DBDValueHint hint : hints) {
                            if (!CommonUtils.isEmpty(hint.getHintText())) {
                                needRefresh = true;
                                break;
                            }
                        }
                    }
                    if (needRefresh) break;
                }
                if (needRefresh) break;
            }
            if (needRefresh) break;
        }
        if (needRefresh) {
            new AbstractJob("Refresh hint cache") {
                @NotNull
                @Override
                protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                    try {
                        model.getHintContext().cacheRequiredData(
                            monitor,
                            attrs,
                            rows,
                            false);
                        UIUtils.syncExec(() -> redrawData(true, true));
                    } catch (DBException e) {
                        log.debug("Error refreshing hint cache", e);
                    }
                    return Status.OK_STATUS;
                }
            }.schedule();
        }
    }

    private final Job statusBarLayoutJob = new Job("Pending result set view status bar re-layout") {
        @Override
        protected IStatus run(IProgressMonitor monitor) {
            UIUtils.asyncExec(() -> {
                boolean changed = false;
                for (ToolBarManager toolbarManager : toolbarList) {
                    ToolBar toolbar = toolbarManager.getControl();
                    boolean wasCollapsed = toolbar.getLayoutData() != null;
                    toolbar.setLayoutData(toolbar.getItemCount() > 0 ? null : new RowData(0, 0));
                    boolean nowCollapsed = toolbar.getLayoutData() != null;
                    changed |= (wasCollapsed != nowCollapsed);
                }
                if (changed) {
                    ResultSetViewer.this.getControl().layout(true, true);
                }
            });
            return Status.OK_STATUS;
        }
    };

    private final IPropertyChangeListener propertyEvaluationRequestListener = ev -> {
        if (TOOLBAR_CONFIGURATION_VISIBLE_PROPERTY.equals(ev.getProperty())) { //$NON-NLS-1$
            if (!getControl().isDisposed()) {
                statusBarLayoutJob.schedule(30);
            }
        }
    };

    @NotNull
    private Composite createFilterPanel(@NotNull Composite parent) {
        var composite = new ConComposite(parent);
        filtersPanelComposite = composite;
        composite.setLayout(new FillLayout());

        if (supportsDecoratorFeature(IResultSetDecorator.FEATURE_DECORATE_ON_DEMAND)) {
            mainPanel.addListener(SWT.Activate, new Listener() {
                @Override
                public void handleEvent(@NotNull Event event) {
                    createFilterPanel0(composite);
                    updateFiltersText(false);
                    updateFilterPanelVisibility();

                    mainPanel.removeListener(SWT.Activate, this);
                }
            });
        } else {
            createFilterPanel0(composite);
        }

        return composite;
    }

    private void createFilterPanel0(@NotNull Composite parent) {
        filtersPanel = new ResultSetFilterPanel(
            this,
            parent,
            supportsDecoratorFeature(IResultSetDecorator.FEATURE_COMPACT_FILTERS)
        );
    }

    boolean isEmbedded() {
        return embedded;
    }

    /** Measure the whole result with its wrapping toolbar, even when the grid currently fills its space. */
    public int computeEmbeddedHeight(int width, int gridHeight, boolean manual) {
        if (!embedded) {
            return mainPanel.computeSize(width, SWT.DEFAULT).y;
        }
        ((GridData) viewerPanel.getLayoutData()).heightHint = gridHeight;
        updateSidebarHeight(presentationSwitchFolder, manual);
        updateSidebarHeight(panelSwitchFolder, manual);
        if (!compact || statusBar == null || activePresentation instanceof StatisticsPresentation) {
            return mainPanel.computeSize(width, SWT.DEFAULT, true).y;
        }
        // Include the hidden toolbar only in the size calculation, without showing it or moving focus.
        var footer = (GridData) statusBar.getParent().getLayoutData();
        footer.exclude = false;
        try {
            return mainPanel.computeSize(width, SWT.DEFAULT, true).y;
        } finally {
            footer.exclude = true;
        }
    }

    private static void updateSidebarHeight(@Nullable VerticalFolder folder, boolean manual) {
        if (folder == null) {
            return;
        }
        var layout = (GridData) folder.getLayoutData();
        // On manual resize reserve one button's height instead of the full stack.
        layout.heightHint = SWT.DEFAULT;
        if (manual) {
            int minimum = 0;
            for (var button : folder.getItems()) {
                minimum = Math.max(minimum, button.computeSize(SWT.DEFAULT, SWT.DEFAULT).y);
            }
            layout.heightHint = minimum;
        }
    }

    /** Share a fixed result area between the grid and the toolbar as focus changes. */
    public void setCompact(boolean compact) {
        if (!embedded || this.compact == compact) {
            return;
        }
        this.compact = compact;
        if (statusBar != null) {
            UIUtils.setControlVisible(statusBar.getParent(), !compact && !(activePresentation instanceof StatisticsPresentation));
            mainPanel.layout(true, true);
        }
    }

    private void updateFilterPanelVisibility() {
        if (filtersPanelComposite == null || filtersPanelComposite.isDisposed()) {
            return;
        }
        UIUtils.setControlVisible(
            filtersPanelComposite,
            !(getActivePresentation() instanceof StatisticsPresentation) &&
                getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_SET_SHOW_FILTER_PANEL)
        );
        filtersPanelComposite.getParent().layout(true, true);
    }

    @NotNull
    private Composite createStatusBar() {
        var composite = new ConComposite(mainPanel);
        composite.setLayout(GridLayoutFactory.fillDefaults().create());

        if (supportsDecoratorFeature(IResultSetDecorator.FEATURE_DECORATE_ON_DEMAND)) {
            mainPanel.addListener(SWT.Activate, new Listener() {
                @Override
                public void handleEvent(@NotNull Event event) {
                    createStatusBar0(composite);
                    updateStatusMessage();
                    updateEditControls();
                    updateFiltersText(false);

                    if (getActivePresentation() instanceof StatisticsPresentation) {
                        // No status bar in statistics presentation
                        UIUtils.setControlVisible(composite, false);
                    }

                    mainPanel.removeListener(SWT.Activate, this);
                }
            });
        } else {
            createStatusBar0(composite);
        }

        return composite;
    }

    private void createStatusBar0(@NotNull Composite parent) {
        ActionUtils.addPropertyEvaluationRequestListener(propertyEvaluationRequestListener);

        statusBar = new ConComposite(parent, SWT.NONE);
        statusBar.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        RowLayout toolbarsLayout = new RowLayout(SWT.HORIZONTAL);
        //toolbarsLayout.marginTop = 0;
        //toolbarsLayout.marginBottom = 0;
        toolbarsLayout.marginLeft = 0;
        toolbarsLayout.center = true;
        toolbarsLayout.wrap = true;
        toolbarsLayout.pack = true;
        //toolbarsLayout.fill = true;
        statusBar.setLayout(toolbarsLayout);

        {
            ToolBar rsToolbar = new ToolBar(statusBar, SWT.FLAT | SWT.HORIZONTAL | SWT.RIGHT);
            // Refresh
            getAutoRefresh().populateRefreshButton(
                rsToolbar,
                embedded ? null : ActionUtils.findCommandName(IWorkbenchCommandConstants.FILE_REFRESH),
                ResultSetMessages.controls_resultset_viewer_action_refresh + " (" +
                    ActionUtils.findCommandDescription(IWorkbenchCommandConstants.FILE_REFRESH, getSite(), true) + ")",
                UIIcon.REFRESH,
                () -> {
                    if (!isRefreshInProgress()) {
                        refreshData(null);
                    }
                }
            );
            getAutoRefresh().enableControls(false);
        }
        final IMenuService menuService = getSite().getService(IMenuService.class);

        if (supportsDecoratorFeature(IResultSetDecorator.FEATURE_EDIT) && !DATA_EDIT_DISABLED) {
            ToolBarManager editToolBarManager = new ToolBarManager(SWT.FLAT | SWT.HORIZONTAL | SWT.RIGHT);
            menuService.populateContributionManager(editToolBarManager, TOOLBAR_EDIT_CONTRIBUTION_ID);
            ToolBar editorToolBar = editToolBarManager.createControl(statusBar);
            CSSUtils.markConnectionTypeColor(editorToolBar);
            toolbarList.add(editToolBarManager);
        }
        {
            ToolBarManager navToolBarManager = new ToolBarManager(SWT.FLAT | SWT.HORIZONTAL | SWT.RIGHT);
            menuService.populateContributionManager(navToolBarManager, TOOLBAR_NAVIGATION_CONTRIBUTION_ID);
            ToolBar navToolBar = navToolBarManager.createControl(statusBar);
            CSSUtils.markConnectionTypeColor(navToolBar);
            toolbarList.add(navToolBarManager);
        }
        {
            ToolBarManager configToolBarManager = new ToolBarManager(SWT.FLAT | SWT.HORIZONTAL | SWT.RIGHT);
            ToolBar configToolBar = configToolBarManager.createControl(statusBar);
            CSSUtils.markConnectionTypeColor(configToolBar);
            toolbarList.add(configToolBarManager);
        }

        {
            ToolBarManager addToolBarManager = new ToolBarManager(SWT.FLAT | SWT.HORIZONTAL | SWT.RIGHT);
            if (!ApplicationPolicyProvider.getInstance().isPolicyEnabled(ApplicationPolicyProvider.POLICY_DATA_EXPORT)) {
                menuService.populateContributionManager(addToolBarManager, TOOLBAR_EXPORT_CONTRIBUTION_ID);
            }

            addToolBarManager.add(new GroupMarker(TOOLBAR_GROUP_PRESENTATIONS));
            addToolBarManager.add(new Separator(TOOLBAR_GROUP_ADDITIONS));

            menuService.populateContributionManager(addToolBarManager, TOOLBAR_CONTRIBUTION_ID);
            ToolBar addToolBar = addToolBarManager.createControl(statusBar);
            CSSUtils.markConnectionTypeColor(addToolBar);
            toolbarList.add(addToolBarManager);
        }

        {
            // Config toolbar
            ToolBarManager configToolBarManager = new ToolBarManager(SWT.FLAT | SWT.HORIZONTAL | SWT.RIGHT);
            configToolBarManager.add(new ToolbarSeparatorContribution(true));
            configToolBarManager.add(new ConfigAction());
            configToolBarManager.update(true);
            ToolBar configToolBar = configToolBarManager.createControl(statusBar);
            CSSUtils.markConnectionTypeColor(configToolBar);
            toolbarList.add(configToolBarManager);
        }
        {
            final int fontHeight = UIUtils.getFontHeight(statusBar);

            resultSetSize = new Text(statusBar, SWT.BORDER);
            CSSUtils.setCSSClass(resultSetSize, CSS_CLASS_FETCH_SIZE);
            resultSetSize.setLayoutData(new RowData(5 * fontHeight, SWT.DEFAULT));
            resultSetSize.setToolTipText(DataEditorsMessages.resultset_segment_size);
            resultSetSize.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    String realValue = String.valueOf(getSegmentMaxRows());
                    if (!realValue.equals(resultSetSize.getText())) {
                        resultSetSize.setText(realValue);
                    }
                }
            });
            resultSetSize.addModifyListener(e -> {
                DBSDataContainer dataContainer = getDataContainer();
                int fetchSize = CommonUtils.toInt(resultSetSize.getText());
                if (fetchSize > 0 && fetchSize < ResultSetPreferences.MIN_SEGMENT_SIZE) {
                    fetchSize = ResultSetPreferences.MIN_SEGMENT_SIZE;
                }
                if (dataContainer != null && dataContainer.getDataSource() != null) {
                    DBPPreferenceStore store = dataContainer.getDataSource().getContainer().getPreferenceStore();
                    int oldFetchSize = store.getInt(ModelPreferences.RESULT_SET_MAX_ROWS);
                    if (oldFetchSize != fetchSize) {
                        store.setValue(ModelPreferences.RESULT_SET_MAX_ROWS, fetchSize);
                        PrefUtils.savePreferenceStore(store);
                    }
                }
            });
            UIUtils.addDefaultEditActionsSupport(site, resultSetSize);

            rowCountLabel = new ActiveStatusMessage(
                statusBar,
                DBeaverIcons.getImage(UIIcon.COMPILE),
                ResultSetMessages.controls_resultset_viewer_calculate_row_count,
                this
            ) {
                @Override
                protected boolean isActionEnabled() {
                    return hasData();
                }

                @Override
                protected ILoadService<String> createLoadService() {
                    return new DatabaseLoadService<>("Load row count", getExecutionContext()) {
                        @Override
                        public String evaluate(@NotNull DBRProgressMonitor monitor) throws InvocationTargetException {
                            try {
                                long rowCount = readRowCount(monitor);
                                return ROW_COUNT_FORMAT.format(rowCount);
                            } catch (DBException e) {
                                throw new InvocationTargetException(e);
                            }
                        }
                    };
                }
            };

            selectionStatLabel = new Text(statusBar, SWT.READ_ONLY);
            selectionStatLabel.setToolTipText(ResultSetMessages.result_set_viewer_selection_stat_tooltip);
            RowData selectionStatData = new RowData();
            selectionStatData.exclude = true;
            selectionStatLabel.setLayoutData(selectionStatData);
            selectionStatLabel.setVisible(false);

            if (!supportsDecoratorFeature(IResultSetDecorator.FEATURE_COMPACT_STATUS)) {
                statusLabel = new StatusLabel(statusBar, SWT.NONE, this);
                RowData rd = new RowData();
                rd.width = 50 * fontHeight;
                statusLabel.setLayoutData(rd);
            }
        }

        statusBarLayoutJob.schedule(10);
    }

    @Nullable
    public DBPDataSource getDataSource() {
        return getDataContainer() == null ? null : getDataContainer().getDataSource();
    }

    @Nullable
    public DBSDataContainer getDataContainer()
    {
        return curState != null ? curState.dataContainer : container.getDataContainer();
    }

    public void setDataContainer(@NotNull DBSDataContainer targetEntity, @NotNull DBDDataFilter newFilter) {
        fireResultSetRefresh();
        // Workaround for script results
        // In script mode history state isn't updated so we check for it here
        if (curState == null) {
            setNewState(targetEntity, model.getDataFilter());
        }

        // overwrite current model's filters because otherwise they will be aggregated on resultset's metadata update while the former one
        // might have been describing different entity reference and is not adequate for the current targetEntity of intereset
        // The model still has source attributes and may add their constraints. Keep the target filter intact for the data pump.
        model.setDataFilter(new DBDDataFilter(newFilter));

        runDataPump(targetEntity, newFilter, 0, getSegmentMaxRows(), -1, true, false, false, null);
    }

    ////////////////////////////////////////////////////////////
    // Grid/Record mode

    @Override
    public boolean isRecordMode() {
        return recordMode;
    }

    @Override
    public int[] getSelectedRecords() {
        return selectedRecords;
    }

    @Override
    public void setSelectedRecords(int[] indexes) {
        selectedRecords = indexes;
    }

    @Override
    public boolean isAllAttributesReadOnly() {
        DBCExecutionContext executionContext = getExecutionContext();
        if (executionContext != null &&
            (executionContext.getDataSource().getContainer().isConnectionReadOnly() ||
            executionContext.getDataSource().getInfo().isReadOnlyData() ||
            model.isUniqueKeyUndefinedButRequired(executionContext.getDataSource().getContainer())))
        {
            return true;
        }
        if (model.getAttributes().length == 0) {
            return false;
        }
        for (DBDAttributeBinding attr : model.getAttributes()) {
            DBDRowIdentifier rowIdentifier = attr.getRowIdentifier();
            if (rowIdentifier != null && rowIdentifier.isValidIdentifier()) {
                return false;
            }
        }
        return true;
    }

    public void toggleMode()
    {
        changeMode(!recordMode);
        updateEditControls();
    }

    private void changeMode(boolean recordMode)
    {
        if (recordMode && !presentationManager.activateForRecordMode()) {
            return;
        }
        List<ResultSetRow> selectedRows = getSelectedRows();
        if (selectedRows.isEmpty()) {
            if (model.getRowCount() > 0) {
                selectedRows = Collections.singletonList(model.getRow(0));
            }
        }
        this.selectedRecords = new int[selectedRows.size()];
        for (int i = 0; i < selectedRows.size(); i++) {
            this.selectedRecords[i] = selectedRows.get(i).getVisualNumber();
        }
        if (selectedRecords.length > 0 && selectedRecords[0] < model.getRowCount()) {
            curRow = model.getRow(selectedRecords[0]);
        } else {
            curRow = null;
        }

        applyRecordMode(recordMode);
        updateStatusMessage();
    }

    private void applyRecordMode(boolean recordMode) {
        this.recordMode = recordMode;
        presentationManager.updateRecordMode();
        refreshPresentations(true, false, false);
        presentationManager.visibleInstances().forEach(presentation -> presentation.changeMode(recordMode));
        if (recordModeButton != null && !recordModeButton.isDisposed()) {
            recordModeButton.redraw();
        }
        if (recordMode) {
            DBPDataSource dataSource = getDataSource();
            if (dataSource != null) {
                DataEditorFeatures.RESULT_SET_PRESENTATION_RECORD.use(
                    Map.of("driver", dataSource.getContainer().getDriver().getPreconfiguredId())
                );
            }
        }
    }

    ////////////////////////////////////////////////////////////
    // Misc

    private void dispose()
    {
        refreshAfterSavePending = false;
        ActionUtils.removePropertyEvaluationRequestListener(propertyEvaluationRequestListener);

        if (!themeUpdateJob.isCanceled()) {
            themeUpdateJob.cancel();
        }
        if (themeChangeListener != null) {
            PlatformUI.getWorkbench().getThemeManager().removePropertyChangeListener(themeChangeListener);
            themeChangeListener = null;
        }

        DBWorkbench.getPlatform().getDataSourceProviderRegistry().getGlobalDataSourcePreferenceStore().removePropertyChangeListener(dataPropertyListener);
        DBWorkbench.getPlatform().getPreferenceStore().removePropertyChangeListener(dataPropertyListener);

        presentationManager.dispose();
        savePresentationSettings();
        clearData(true);

        for (ToolBarManager tb : toolbarList) {
            try {
                tb.dispose();
            } catch (Throwable e) {
                // ignore
                log.debug("Error disposing toolbar " + tb, e);
            }
        }
        toolbarList.clear();
        autoRefreshControl.enableAutoRefresh(false);
    }

    @Override
    public String getAttributeReadOnlyStatus(@NotNull DBDAttributeBinding attr, boolean checkEntity, boolean checkKey) {
        if (checkEntity) {
            String dataStatus = getReadOnlyStatus();
            if (dataStatus != null) {
                return dataStatus;
            }
        }
        boolean newRow = (curRow != null && curRow.getState() == ResultSetRow.STATE_ADDED);
        if (!newRow) {
            String status = DBExecUtils.getAttributeReadOnlyStatus(attr, checkKey);
            DBDRowIdentifier rowIdentifier = attr.getRowIdentifier();
            DBSObject dataContainer = rowIdentifier == null ? getDataContainer() : rowIdentifier.getEntity();
            DBSEntityAttribute entityAttribute = attr.getEntityAttribute();
            if (rowIdentifier == null && entityAttribute != null) {
                dataContainer = entityAttribute.getParentObject();
            }
            if (dataContainer instanceof DBSDataManipulator dataManipulator &&
                !dataManipulator.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_UPDATE)) {
                return status;
            }
            if (status != null && checkKey) {
                DBCExecutionContext executionContext = getExecutionContext();
                if (executionContext != null) {
                    boolean useAllColumnsAsKey = executionContext
                        .getDataSource()
                        .getContainer()
                        .getPreferenceStore()
                        .getBoolean(ResultSetPreferences.RS_EDIT_USE_ALL_COLUMNS);
                    if (useAllColumnsAsKey) {
                        return null;
                    }
                }
            }
            if (status != null) {
                return status;
            }
        }
        if (DATA_EDIT_DISABLED) {
            return ResultSetMessages.dialog_policy_data_edit_msg;
        }
        return null;
    }

    @NotNull
    private Map<IStatefulControl, Object> savePresentationState() {
        Map<IStatefulControl, Object> states = new IdentityHashMap<>();
        UIUtils.syncExec(() -> {
            for (var presentation : presentationManager.instances()) {
                if (presentation instanceof IStatefulControl control) {
                    states.put(control, control.saveState());
                }
            }
        });
        return states;
    }

    private void restorePresentationState(@NotNull Map<IStatefulControl, Object> states) {
        UIUtils.syncExec(() -> {
            for (var presentation : presentationManager.instances()) {
                if (presentation instanceof IStatefulControl control && states.containsKey(control)) {
                    control.restoreState(states.get(control));
                }
            }
        });
    }

    ///////////////////////////////////////
    // History

    List<HistoryStateItem> getStateHistory() {
        return stateHistory;
    }

    private void setNewState(DBSDataContainer dataContainer, @Nullable DBDDataFilter dataFilter) {
        // Create filter copy to avoid modifications
        dataFilter = new DBDDataFilter(dataFilter == null ? model.getDataFilter() : dataFilter);
        // Search in history
        for (int i = 0; i < stateHistory.size(); i++) {
            HistoryStateItem item = stateHistory.get(i);
            if (item.dataContainer == dataContainer && item.filter != null && item.filter.equalFilters(dataFilter, false)) {
                item.filter = dataFilter; // Update data filter - it may contain some orderings
                curState = item;
                historyPosition = i;
                return;
            }
        }
        // Save current state in history
        while (historyPosition < stateHistory.size() - 1) {
            stateHistory.removeLast();
        }
        curState = new HistoryStateItem(
            dataContainer,
            dataFilter,
            curRow == null ? -1 : curRow.getVisualNumber());
        stateHistory.add(curState);
        historyPosition = stateHistory.size() - 1;
    }

    public void resetHistory() {
        curState = null;
        stateHistory.clear();
        historyPosition = -1;
    }

    ///////////////////////////////////////
    // Misc

    @Nullable
    public ResultSetRow getCurrentRow()
    {
        return curRow;
    }

    @Override
    public void setCurrentRow(@Nullable ResultSetRow newRow) {
        int rowShift = 0;
        if (this.curRow != null && newRow != null) {
            rowShift = newRow.getVisualNumber() - curRow.getVisualNumber();
        }
        this.curRow = newRow;
        if (curState != null && newRow != null) {
            curState.rowNumber = newRow.getVisualNumber();
        }
        if (this.recordMode && rowShift != 0 && selectedRecords.length > 0) {
            if (!ArrayUtils.contains(selectedRecords, curRow.getVisualNumber())) {
                // Shift     selected records
                int firstSelRecord = selectedRecords[0];
                firstSelRecord += rowShift;
                if (firstSelRecord < 0) firstSelRecord = 0;
                if (firstSelRecord > model.getRowCount() - selectedRecords.length) {
                    firstSelRecord = model.getRowCount() - selectedRecords.length;
                }
                for (int i = 0; i < selectedRecords.length; i++) {
                    selectedRecords[i] = firstSelRecord + i;
                }
            }
        } else {
            selectedRecords = new int[0];
        }
    }

    ///////////////////////////////////////
    // Status

    public void setStatus(String status) {
        setStatus(status, DBPMessageType.INFORMATION);
    }

    public void setStatus(@Nullable String status, @NotNull DBPMessageType messageType)
    {
        if (statusLabel != null && !statusLabel.isDisposed() &&
            (statusLabel.getMessageType() != messageType || !CommonUtils.equalObjects(statusLabel.getMessage(), status))
        ) {
            statusLabel.setStatus(status, messageType);
            ((RowData) statusLabel.getLayoutData()).width = statusLabel.computeSize(SWT.DEFAULT, SWT.DEFAULT).x;
            // The status bar may wrap, so its parents must also recompute their preferred size.
            statusLabel.requestLayout();
        }

        if (rowCountLabel != null) {
            rowCountLabel.updateActionState();
        }

        if (resultSetSize != null) {
            DBSDataContainer dataContainer = getDataContainer();
            if (dataContainer != null) {
                resultSetSize.setText(String.valueOf(getSegmentMaxRows()));
            }
        }
    }

    private void setStatusDetails(@NotNull String message) {
        if (statusLabel == null || statusLabel.isDisposed()) {
            return;
        }
        statusLabel.setStatusDetails(message);
    }

    public void updateStatusMessage() {
        updateStatusInfo();
        if (rowCountLabel != null && !rowCountLabel.isDisposed()) {
            // Update row count label
            String rcMessage;
            if (!hasData()) {
                rcMessage = "No Data";
            } else if (!isHasMoreData()) {
                rcMessage = ROW_COUNT_FORMAT.format(model.getRowCount());
            } else {
                if (model.getTotalRowCount() == null) {
                    rcMessage = ROW_COUNT_FORMAT.format(model.getRowCount()) + "+";
                } else {
                    // We know actual row count
                    rcMessage = ROW_COUNT_FORMAT.format(model.getTotalRowCount());
                }
            }
            if (!CommonUtils.equalObjects(rowCountLabel.getMessage(), rcMessage)) {
                rowCountLabel.setMessage(rcMessage);
                rowCountLabel.updateActionState();
                statusBar.layout(true, true);
            }
        }
    }

    private void updateStatusInfo() {
        String statusMessage;
        if (model.getRowCount() == 0) {
            if (model.getVisibleAttributeCount() == 0) {
                statusMessage =
                    ResultSetMessages.controls_resultset_viewer_status_empty + getExecutionTimeMessage(false);
            } else {
                statusMessage =
                    ResultSetMessages.controls_resultset_viewer_status_no_data + getExecutionTimeMessage(false);
            }
        } else {
            if (recordMode) {
                statusMessage = NLS.bind(
                    ResultSetMessages.controls_resultset_viewer_status_row,
                    curRow == null ? 0 : curRow.getVisualNumber() + 1,
                    model.getRowCount()
                ) +
                    (curRow == null ? getExecutionTimeMessage(false) : "");
            } else {
                long rowsFetched, rowsUpdated = -1;
                DBCStatistics stats = getModel().getStatistics();
                if (stats == null || stats.isEmpty()) {
                    rowsFetched = getModel().getRowCount();
                } else {
                    rowsFetched = stats.getRowsFetched();
                    rowsUpdated = stats.getRowsUpdated();
                }
                if (rowsFetched < 0 && rowsUpdated >= 0) {
                    statusMessage = NLS.bind(
                        ResultSetMessages.controls_resultset_viewer_status_rows_updated,
                        ResultSetUtils.formatRowCount(rowsUpdated),
                        getExecutionTimeMessage(false)
                    );
                } else {
                    statusMessage = NLS.bind(
                        ResultSetMessages.controls_resultset_viewer_status_rows_fetched,
                        ResultSetUtils.formatRowCount(rowsFetched),
                        getExecutionTimeMessage(false)
                    );
                }
            }
        }
        boolean hasWarnings = !dataReceiver.getErrorList().isEmpty();
        if (hasWarnings) {
            statusMessage += " - " + dataReceiver.getErrorList().size() + " warning(s)";
        } else if (model.getStatistics() != null) {
            hasWarnings = model.getStatistics().getError() != null;
            if (hasWarnings) {
                statusMessage += " - finished with error";
            }
        }
        if (getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_SET_SHOW_CONNECTION_NAME)) {
            DBSDataContainer dataContainer = getDataContainer();
            if (dataContainer != null) {
                DBPDataSource dataSource = dataContainer.getDataSource();
                if (dataSource != null) {
                    statusMessage += " [" + dataSource.getContainer().getName() + "]";
                }
            }
        }
        setStatus(getBriefStatusMessage(), hasWarnings ? DBPMessageType.WARNING : DBPMessageType.INFORMATION);
        setStatusDetails(statusMessage);
    }

    @NotNull
    private String getBriefStatusMessage() {
        String presentationStatus = activePresentation == null ? null : activePresentation.getStatusMessage();
        if (presentationStatus != null) {
            return presentationStatus;
        }
        DBCStatistics statistics = model.getStatistics();
        if (statistics == null || statistics.isEmpty()) {
            return "";
        }
        return RuntimeUtils.formatExecutionTime(statistics.getTotalTime());
    }

    private String getExecutionTimeMessage(boolean extended)
    {
        DBCStatistics statistics = model.getStatistics();
        if (statistics == null || statistics.isEmpty()) {
            return "";
        }
        long fetchTime = statistics.getFetchTime();
        long totalTime = statistics.getTotalTime();
        Object endTime;
        if (extended) {
            endTime = LocalDateTime
                .ofInstant(Instant.ofEpochMilli(statistics.getEndTime()), TimeZone.getDefault().toZoneId())
                .format(EXECUTION_TIME_FORMATTER);
        } else {
            endTime = LocalDateTime
                .ofInstant(Instant.ofEpochMilli(statistics.getEndTime()), TimeZone.getDefault().toZoneId())
                .truncatedTo(ChronoUnit.SECONDS);
        }
        if (fetchTime <= 0) {
            if (endTime instanceof LocalDateTime) {
                return NLS.bind(
                    ResultSetMessages.controls_resultset_viewer_status_rows_time,
                    RuntimeUtils.formatExecutionTime(totalTime),
                    DateTimeFormatter.ISO_DATE.format(((LocalDateTime) endTime)),
                    DateTimeFormatter.ISO_TIME.format(((LocalDateTime) endTime))
                );
            } else {
                return NLS.bind(
                    ResultSetMessages.controls_resultset_viewer_status_rows_time_long,
                    new Object[]{
                        RuntimeUtils.formatExecutionTime(totalTime), endTime
                    });

            }
        } else {
            if (endTime instanceof LocalDateTime) {
                return NLS.bind(
                    ResultSetMessages.controls_resultset_viewer_status_rows_time_fetch,
                    RuntimeUtils.formatExecutionTime(totalTime),
                    RuntimeUtils.formatExecutionTime(fetchTime),
                    DateTimeFormatter.ISO_DATE.format(((LocalDateTime) endTime)),
                    DateTimeFormatter.ISO_TIME.format(((LocalDateTime) endTime))
                );
            } else {
                return NLS.bind(
                    ResultSetMessages.controls_resultset_viewer_status_rows_time_fetch_long,
                    RuntimeUtils.formatExecutionTime(totalTime),
                    RuntimeUtils.formatExecutionTime(fetchTime),
                    endTime
                );
            }
        }
    }

    ///////////////////////////////////////
    // Ordering

    @Override
    public void toggleSortOrder(@NotNull DBDAttributeBinding columnElement, @Nullable ColumnOrder forceOrder) {
        DBDDataFilter dataFilter = getModel().getDataFilter();
        // if (forceOrder == ColumnOrder.ASC) {
        //     dataFilter.resetOrderBy();
        // }
        DBDAttributeConstraint constraint = dataFilter.getConstraint(columnElement);
        assert constraint != null;
        OrderingStrategy orderingMode = OrderingStrategy.get(this.getPreferenceStore());
        if (CommonUtils.isNotEmpty(model.getDataFilter().getOrder())) {
            orderingMode = OrderingStrategy.SERVER_SIDE;
        }
        if (constraint.getOrderPosition() == 0 && forceOrder != ColumnOrder.NONE) {
            if (orderingMode == OrderingStrategy.SERVER_SIDE && supportsDataFilter()) {
                if (ConfirmationDialog.confirmAction(
                    viewerPanel.getShell(),
                    ConfirmationDialog.WARNING,
                    ResultSetPreferences.CONFIRM_ORDER_RESULTSET,
                    ConfirmationDialog.QUESTION,
                    columnElement.getName()) != IDialogConstants.YES_ID)
                {
                    return;
                }
            }
            constraint.setOrderPosition(dataFilter.getMaxOrderingPosition() + 1);
            constraint.setOrderDescending(forceOrder == ColumnOrder.DESC);
        } else if (forceOrder == ColumnOrder.ASC) {
            constraint.setOrderDescending(false);
        } else if (forceOrder == ColumnOrder.DESC) {
            constraint.setOrderDescending(true);
        } else if (forceOrder == null && constraint.getOrderPosition() > 0 && !constraint.isOrderDescending()) {
            // Toggle to DESC ordering
            constraint.setOrderDescending(true);
        } else {
            // Reset order
            for (DBDAttributeConstraint con2 : dataFilter.getConstraints()) {
                if (con2.getOrderPosition() > constraint.getOrderPosition()) {
                    con2.setOrderPosition(con2.getOrderPosition() - 1);
                }
            }
            constraint.setOrderPosition(0);
            constraint.setOrderDescending(false);
        }
        // Remove custom ordering. We can't use both custom and attribute-based ordering at once
        // Also it is required to implement default grouping ordering (count desc)
        dataFilter.setOrder(null);

        if (!this.checkForChanges()) {
            return;
        }

        boolean serverSideOrdering = switch (orderingMode) {
            case CLIENT_SIDE -> false;
            case SERVER_SIDE -> true;
            default -> isHasMoreData();
        };

        if (serverSideOrdering && getDataSource() != null && !getDataSource().getInfo().supportsResultSetOrdering()) {
            ConfirmationDialog.confirmAction(getControl().getShell(), CONFIRM_SERVER_SIDE_ORDERING_UNAVAILABLE, ConfirmationDialog.WARNING);
            serverSideOrdering = false;
        }

        if (serverSideOrdering) {
            this.refreshData(null);
        } else {
            this.reorderLocally(columnElement);
        }
    }

    private void reorderLocally(DBDAttributeBinding columnElement)
    {
        this.rejectChanges();
        this.getModel().resetOrdering(columnElement);
        refreshPresentations(false, false, true);
        this.updateFiltersText();
    }


    ///////////////////////////////////////
    // Data & metadata

    /**
     * Sets new metadata of result set
     * @param resultSet  resultset
     * @param attributes attributes metadata
     * @param properties optional properties shared by all rows
     */
    void setMetaData(
        @NotNull DBCResultSet resultSet,
        @NotNull DBDAttributeBinding[] attributes,
        @Nullable DBCResultSetProperties properties
    ) {
        fireResultSetRefresh();
        UIUtils.syncExec(undoRedoManager::clear);
        model.setMetaData(resultSet, attributes, properties);
        presentationManager.instances().forEach(IResultSetPresentation::clearMetaData);
    }

    void setData(@NotNull DBRProgressMonitor monitor, List<Object[]> rows, int focusRow)
    {
        if (viewerPanel.isDisposed()) {
            return;
        }
        UIUtils.syncExec(undoRedoManager::clear);
        this.curRow = null;
        this.model.setData(monitor, rows);
        this.curRow = (this.model.getRowCount() > 0 ? this.model.getRow(0) : null);
        if (focusRow > 0 && focusRow < model.getRowCount()) {
            this.curRow = model.getRow(focusRow);
        }
        if (this.selectedRecords.length > 1) {
            this.selectedRecords = Arrays.stream(this.selectedRecords).filter(value -> value < rows.size()).toArray();
            if (this.selectedRecords.length == 0) {
                this.selectedRecords = this.curRow == null ? new int[0] : new int[]{curRow.getVisualNumber()};
            }
        } else {
            this.selectedRecords = this.curRow == null ? new int[0] : new int[]{curRow.getVisualNumber()};
        }
    }

    void appendData(@NotNull DBRProgressMonitor monitor, List<Object[]> rows, boolean resetOldRows) {
        if (resetOldRows) {
            UIUtils.syncExec(undoRedoManager::clear);
        }
        model.appendData(monitor, rows, resetOldRows);

        UIUtils.asyncExec(() -> {
            String message = NLS.bind(ResultSetMessages.controls_resultset_viewer_status_rows_size, model.getRowCount(),
                rows.size()) + getExecutionTimeMessage(false);
            setStatus(getBriefStatusMessage(), DBPMessageType.INFORMATION);
            setStatusDetails(message);
            updateEditControls();
        });
    }

    @Override
    public int promptToSaveOnClose()
    {
        if (!isDirty()) {
            return ISaveablePart2.YES;
        }
        int result = ConfirmationDialog.confirmAction(
            viewerPanel.getShell(),
            ResultSetPreferences.CONFIRM_RS_EDIT_CLOSE,
            ConfirmationDialog.QUESTION_WITH_CANCEL);
        if (result == IDialogConstants.YES_ID) {
            return ISaveablePart2.YES;
        } else if (result == IDialogConstants.NO_ID) {
            rejectChanges();
            return ISaveablePart2.NO;
        } else {
            return ISaveablePart2.CANCEL;
        }
    }

    @Override
    public void doSave(IProgressMonitor monitor)
    {
        doSave(RuntimeUtils.makeMonitor(monitor));
    }

    public void doSave(DBRProgressMonitor monitor)
    {
        applyChanges(monitor, new ResultSetSaveSettings());
    }

    @Override
    public void doSaveAs()
    {
    }

    @Override
    public boolean isDirty()
    {
        return model.isDirty() || presentationManager.instances().stream().anyMatch(IResultSetPresentation::isDirty);
    }

    @Override
    public boolean isSaveAsAllowed()
    {
        return false;
    }

    @Override
    public boolean isSaveOnCloseNeeded()
    {
        return true;
    }

    @Override
    public boolean hasData() {
        return model.hasData();
    }

    @Override
    public boolean isHasMoreData() {
        return getExecutionContext() != null && dataReceiver.isHasMoreData();
    }

    @Override
    public boolean isReadOnly() {
        if (DATA_EDIT_DISABLED) {
            return true;
        }
        if (model.isUpdateInProgress() ||
            !(activePresentation instanceof IResultSetEditor) ||
            !supportsDecoratorFeature(IResultSetDecorator.FEATURE_EDIT)
        ) {
            return true;
        }
        DBCExecutionContext executionContext = getExecutionContext();
        return
            DBExecUtils.isResultSetReadOnly(executionContext) ||
            model.isUniqueKeyUndefinedButRequired(executionContext.getDataSource().getContainer());
    }

    @Nullable
    @Override
    public String getReadOnlyStatus(@Nullable DBPDataSourceContainer dataSourceContainer) {
        return model.getReadOnlyStatus(dataSourceContainer);
    }

    @Nullable
    @Override
    public String getReadOnlyStatus() {
        if (!(activePresentation instanceof IResultSetEditor) || !supportsDecoratorFeature(IResultSetDecorator.FEATURE_EDIT)) {
            return "Active presentation doesn't support data edit";
        }

        DBCExecutionContext executionContext = getExecutionContext();
        return model.getReadOnlyStatus(executionContext == null ?
            null : executionContext.getDataSource().getContainer());
    }

    /**
     * Checks that current state of result set allows to insert new rows
     * @return true if new rows insert is allowed
     */
    public boolean isInsertable()
    {
        return isManipulationSupported(DBSDataManipulator.FEATURE_DATA_INSERT);
    }

    public boolean isDeletable() {
        return isManipulationSupported(DBSDataManipulator.FEATURE_DATA_DELETE);
    }

    private boolean isManipulationSupported(@NotNull String feature) {
        return
            !DATA_EDIT_DISABLED &&
            getReadOnlyStatus() == null &&
            model.getSingleSource() instanceof DBSDataManipulator manipulator &&
            manipulator.isFeatureSupported(feature) &&
            model.getVisibleAttributeCount() > 0;
    }

    public boolean isRefreshInProgress() {
        synchronized (dataPumpJobQueue) {
            return dataPumpRunning.get();
        }
    }

    public void cancelJobs() {
        List<ResultSetJobAbstract> dpjCopy;
        synchronized (dataPumpJobQueue) {
            dpjCopy = new ArrayList<>(this.dataPumpJobQueue);
            this.dataPumpJobQueue.clear();
        }
        for (ResultSetJobAbstract dpj : dpjCopy) {
            if (dpj.isActiveTask()) {
                dpj.cancel();
            }
        }
        DataSourceJob updateJob = model.getUpdateJob();
        if (updateJob != null) {
            updateJob.cancel();
        }
    }

    ///////////////////////////////////////////////////////
    // Context menu & filters

    @NotNull
    IResultSetFilterManager getFilterManager() {
        return filterManager;
    }

    public void showFiltersMenu() {
        DBDAttributeBinding curAttribute = getActivePresentation().getCurrentAttribute();
        if (curAttribute == null) {
            return;
        }
        MenuManager menuManager = new MenuManager();
        fillFiltersMenu(menuManager, curAttribute, getCurrentRow());
        showContextMenuAtCursor(menuManager);
        viewerPanel.addDisposeListener(e -> menuManager.dispose());
    }

    @Override
    public void showColumnMenu(DBDAttributeBinding curAttribute) {
        MenuManager columnMenu = new MenuManager();
        ResultSetRow currentRow = getCurrentRow();

        fillOrderingsMenu(columnMenu, curAttribute);
        fillFiltersMenu(columnMenu, curAttribute, currentRow);

        final Menu contextMenu = columnMenu.createContextMenu(getActivePresentation().getControl());
        contextMenu.setLocation(Display.getCurrent().getCursorLocation());
        contextMenu.addMenuListener(MenuListener.menuHiddenAdapter(menuEvent -> UIUtils.asyncExec(columnMenu::dispose)));
        contextMenu.setVisible(true);
    }

    public void showFiltersDistinctMenu(DBDAttributeBinding curAttribute, boolean atKeyboardCursor) {

        boolean isExpensiveFilter = true;
        {
            DBSEntityReferrer descReferrer = ResultSetUtils.getEnumerableConstraint(curAttribute);
            if (descReferrer instanceof DBSEntityAssociation) {
                // FK to dictionary - simple query
                isExpensiveFilter = false;
            } else {
                // Column enumeration is expensive
            }
        }
        if (isExpensiveFilter) {
            if (curAttribute.getEntityAttribute() == null) {
                // No entity reference - we cannot fetch any filter values for this attribute anyway
            } else {
                if (ConfirmationDialog.confirmAction(
                    viewerPanel.getShell(),
                    ConfirmationDialog.WARNING, ResultSetPreferences.CONFIRM_FILTER_RESULTSET,
                    ConfirmationDialog.CONFIRM,
                    null,
                    curAttribute.getName()) != IDialogConstants.OK_ID)
                {
                    return;
                }
            }
        }

        Collection<ResultSetRow> selectedRows = getSelectedRows();
        ResultSetRow[] rows = selectedRows.toArray(new ResultSetRow[0]);

        FilterValueEditPopup popup = new FilterValueEditPopup(getSite().getShell(), ResultSetViewer.this, curAttribute, rows);

        Point location;
        if (atKeyboardCursor) {
            location = getKeyboardCursorLocation();
        } else {
            location = getSite().getWorkbenchWindow().getWorkbench().getDisplay().getCursorLocation();
        }
        if (location != null) {
            popup.setLocation(location);
        }

        popup.setModeless(true);
        if (popup.open() == IDialogConstants.OK_ID) {
            Object value = popup.getValue();

            DBDDataFilter filter = new DBDDataFilter(model.getDataFilter());
            DBDAttributeConstraint constraint = filter.getConstraint(curAttribute);
            DBCLogicalOperator[] supportedOperators =
                curAttribute.getValueHandler().getSupportedOperators(curAttribute);
            if (constraint != null) {
                if (!ArrayUtils.isEmpty((Object[]) value)) {
                    if (getDataSource() != null && !ArrayUtils.contains(supportedOperators, DBCLogicalOperator.IN)) {
                        constraint.setOperator(DBCLogicalOperator.EQUALS);
                    } else {
                        constraint.setOperator(DBCLogicalOperator.IN);
                    }
                    constraint.setValue(value);
                } else {
                    constraint.setOperator(null);
                    constraint.setValue(null);
                }
                setDataFilter(filter, true);
            }
        }
    }

    public void showReferencesMenu(boolean openInNewWindow) {
        MenuManager[] menuManager = new MenuManager[1];
        try {
            UIUtils.runInProgressService(monitor ->
                menuManager[0] = createRefTablesMenu(monitor, openInNewWindow));
        } catch (InvocationTargetException e) {
            log.error(e.getTargetException());
        } catch (InterruptedException e) {
            // Ignore
        }
        if (menuManager[0] != null) {
            showContextMenuAtCursor(menuManager[0]);
            viewerPanel.addDisposeListener(e -> menuManager[0].dispose());
        }
    }

    private void showContextMenuAtCursor(MenuManager menuManager) {
        Point location = getKeyboardCursorLocation();
        if (location != null) {
            final Menu contextMenu = menuManager.createContextMenu(getActivePresentation().getControl());
            contextMenu.setLocation(location);
            contextMenu.setVisible(true);
        }
    }

    @Nullable
    private Point getKeyboardCursorLocation() {
        Control control = getActivePresentation().getControl();
        Point cursorLocation = getActivePresentation().getCursorLocation();
        if (control == null || cursorLocation == null) {
            return null;
        }
        return control.getDisplay().map(control, null, cursorLocation);
    }

    ////////////////////////////////////////////////////////////
    // Context menus

    @Override
    public void fillContextMenu(
        @NotNull IMenuManager manager,
        @Nullable final DBDAttributeBinding attr,
        @Nullable final ResultSetRow row,
        int[] rowIndexes,
        @Nullable ResultSetValuePath valuePath,
        @NotNull ContextMenuLocation menuLocation
    ) {
        // Custom oldValue items
        final ResultSetValueController valueController;
        if (attr != null && row != null) {
            valueController = new ResultSetValueController(
                this,
                new ResultSetCellLocation(attr, row, rowIndexes, valuePath),
                IValueController.EditType.NONE,
                null);
        } else {
            valueController = null;
        }

        long decoratorFeatures = getDecorator().getDecoratorFeatures();
        {
            {
                if (menuLocation == ContextMenuLocation.DATA) {
                    // Standard items
                    if (attr != null && row != null) {
                        manager.add(ActionUtils.makeCommandContribution(site, IWorkbenchCommandConstants.EDIT_COPY));
                    }

                    if (row != null) {
                        MenuManager extCopyMenu
                            = new MenuManager(ActionUtils.findCommandName(ResultSetHandlerCopySpecial.CMD_COPY_SPECIAL));
                        extCopyMenu.setRemoveAllWhenShown(true);
                        extCopyMenu.addMenuListener(manager1 -> ResultSetHandlerCopyAs.fillCopyAsMenu(ResultSetViewer.this, manager1));

                        manager.add(extCopyMenu);
                    }

                    if (row != null) {
                        manager.add(ActionUtils.makeCommandContribution(site, IWorkbenchCommandConstants.EDIT_PASTE));
                        manager.add(ActionUtils.makeCommandContribution(site, IActionConstants.CMD_PASTE_SPECIAL));
                    }
                }

                if (attr != null && menuLocation == ContextMenuLocation.COLUMN_HEADER) {
                    manager.add(ActionUtils.makeCommandContribution(
                        site,
                        IResultSetCommands.CMD_COPY_COLUMN_NAMES,
                        SWT.PUSH,
                        null,
                        null,
                        null,
                        false,
                        Collections.singletonMap("columns", attr.getName())));
                }
                if (row != null && menuLocation == ContextMenuLocation.ROW_HEADER) {
                    manager.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_COPY_ROW_NAMES));
                }

                manager.add(new Separator());

                // Filters and View
                if ((decoratorFeatures & IResultSetDecorator.FEATURE_FILTERS) != 0) {
                    MenuManager filtersMenu = new MenuManager(
                        ResultSetMessages.controls_resultset_viewer_action_filter,
                        DBeaverIcons.getImageDescriptor(UIIcon.FILTER),
                        MENU_ID_FILTERS); //$NON-NLS-1$
                    filtersMenu.setActionDefinitionId(IResultSetCommands.CMD_FILTER_MENU);
                    filtersMenu.setRemoveAllWhenShown(true);
                    filtersMenu.addMenuListener(manager1 -> fillFiltersMenu(manager1, attr, row));
                    manager.add(filtersMenu);
                }
                {
                    MenuManager orderMenu = new MenuManager(
                        ResultSetMessages.controls_resultset_viewer_action_order,
                        DBeaverIcons.getImageDescriptor(UIIcon.SORT),
                        MENU_ID_ORDER); //$NON-NLS-1$
                    orderMenu.setRemoveAllWhenShown(true);
                    orderMenu.addMenuListener(manager1 -> fillOrderingsMenu(manager1, attr));
                    manager.add(orderMenu);
                }
                {
                    MenuManager navigateMenu = new MenuManager(
                        ResultSetMessages.controls_resultset_viewer_action_navigate,
                        null,
                        "navigate"); //$NON-NLS-1$
                    fillNavigateMenu(navigateMenu);
                    manager.add(navigateMenu);
                }

                final MenuManager editMenu = new MenuManager(
                    ResultSetMessages.controls_resultset_viewer_action_edit,
                    DBeaverIcons.getImageDescriptor(UIIcon.ROW_EDIT),
                    MENU_ID_EDIT
                );

                if (row != null) {
                    fillEditMenu(editMenu, attr, row, valueController);
                }

                {
                    editMenu.add(new Separator());
                    editMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ROW_ADD));
                    editMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ROW_COPY));
                    editMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ROW_DELETE));
                    editMenu.add(new Separator());
                    editMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ROW_COPY_FROM_ABOVE));
                    editMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ROW_COPY_FROM_BELOW));
                }

                manager.add(new Separator());
                manager.add(editMenu);
                manager.add(new Separator());
            }
        }
        manager.add(new GroupMarker(MENU_GROUP_EDIT));

        DBPDataSource dataSource = getDataSource();
        if ((getDecorator().getDecoratorFeatures() & IResultSetDecorator.FEATURE_PANELS) != 0) {
            MenuManager panelsMenu = new MenuManager(
                ResultSetMessages.controls_resultset_viewer_action_panels,
                DBeaverIcons.getImageDescriptor(UIIcon.PANEL_CUSTOMIZE),
                "result_panels"); //$NON-NLS-1$
            manager.add(panelsMenu);
            for (IContributionItem item : fillPanelsMenu()) {
                panelsMenu.add(item);
            }
        }

        if (dataSource != null && attr != null && model.getVisibleAttributeCount() > 0 && !model.isUpdateInProgress()) {
            MenuManager viewMenu = new MenuManager(
                ResultSetMessages.controls_resultset_viewer_action_view_format,
                null,
                MENU_ID_VIEW); //$NON-NLS-1$
            viewMenu.setRemoveAllWhenShown(true);
            viewMenu.addMenuListener(manager1 -> fillColumnViewMenu(manager1, attr, row, valueController));
            manager.add(viewMenu);
        }

        if (activePresentationDescriptor.supportsHints() && row != null && attr != null) {
            // Hints
            MenuManager hintsMenu = new MenuManager(ResultSetMessages.controls_resultset_viewer_action_view_hints);
            hintsMenu.setRemoveAllWhenShown(true);
            hintsMenu.addMenuListener(manager12 -> fillAttributeHintsMenu(manager12, attr, row));
            manager.add(hintsMenu);
        }

        if (dataSource != null && !dataSource.getContainer().getNavigatorSettings().isHideVirtualModel()) {
            MenuManager viewMenu = new MenuManager(
                ResultSetMessages.controls_resultset_viewer_action_logical_structure,
                null,
                MENU_ID_VIRTUAL_MODEL); //$NON-NLS-1$
            viewMenu.setRemoveAllWhenShown(true);
            viewMenu.addMenuListener(manager1 -> fillVirtualModelMenu(manager1, attr));
            manager.add(viewMenu);
        }

        if ((decoratorFeatures & IResultSetDecorator.FEATURE_PANELS) != 0 || (decoratorFeatures & IResultSetDecorator.FEATURE_PRESENTATIONS) != 0) {
            MenuManager layoutMenu = new MenuManager(
                ResultSetMessages.controls_resultset_viewer_action_layout,
                null,
                MENU_ID_LAYOUT); //$NON-NLS-1$
            fillLayoutMenu(layoutMenu, attr);
            manager.add(layoutMenu);
        }

        manager.add(new Separator());

        final DBSDataContainer dataContainer = getDataContainer();

        // Fill general menu
        if (dataContainer != null) {
            if (!ApplicationPolicyProvider.getInstance().isPolicyEnabled(ApplicationPolicyProvider.POLICY_DATA_EXPORT)) {
                manager.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_EXPORT));
            }
            MenuManager openWithMenu = new MenuManager(ActionUtils.findCommandName(ResultSetHandlerOpenWith.CMD_OPEN_WITH));
            openWithMenu.setRemoveAllWhenShown(true);
            openWithMenu.addMenuListener(manager1 -> ResultSetHandlerOpenWith.fillOpenWithMenu(ResultSetViewer.this, manager1));
            manager.add(openWithMenu);

            manager.add(new GroupMarker(NavigatorCommands.GROUP_TOOLS));
            manager.add(new GroupMarker(MENU_GROUP_EXPORT));
        }

        //manager.add(new Separator(IWorkbenchActionConstants.MB_ADDITIONS));

        decorator.fillContributions(manager);

        if (activePresentation != null) {
            activePresentation.fillMenu(manager);
        }

        manager.add(new Separator(MENU_GROUP_ADDITIONS));

        if (dataContainer != null) {
            manager.add(new Separator());
            manager.add(ActionUtils.makeCommandContribution(site, IWorkbenchCommandConstants.FILE_REFRESH));
        }
    }

    private void fillColumnViewMenu(IMenuManager viewMenu, @NotNull DBDAttributeBinding attr, @Nullable ResultSetRow row, ResultSetValueController valueController) {
        final DBPDataSource dataSource = getDataSource();
        if (dataSource == null) {
            return;
        }
        // Display format
        {
            if (activePresentation instanceof IResultSetDisplayFormatProvider displayFormatProvider) {
                DBDDisplayFormat defaultDisplayFormat = displayFormatProvider.getDefaultDisplayFormat();
                MenuManager formatsMenu = new MenuManager(DTUIMessages.value_format_selector_value);
                for (DBDDisplayFormat displayFormat : DBDDisplayFormat.values()) {
                    String formatName = switch (displayFormat) {
                        case UI -> DTUIMessages.value_format_selector_display;
                        case EDIT -> DTUIMessages.value_format_selector_editable;
                        default -> DTUIMessages.value_format_selector_database_native;
                    };
                    Action action = new Action(formatName, Action.AS_RADIO_BUTTON) {
                        @Override
                        public void run() {
                            displayFormatProvider.setDefaultDisplayFormat(displayFormat);
                        }
                    };
                    action.setChecked(displayFormat == defaultDisplayFormat);
                    formatsMenu.add(action);
                }
                viewMenu.add(formatsMenu);
                viewMenu.add(new Separator());
            }
        }
        // Transformers
        {
            List<? extends DBDAttributeTransformerDescriptor> transformers =
                DBWorkbench.getPlatform().getValueHandlerRegistry().findTransformers(
                    dataSource, attr, null);
            if (!CommonUtils.isEmpty(transformers)) {
                MenuManager transformersMenu = new MenuManager(NLS.bind(ResultSetMessages.controls_resultset_viewer_action_view_column_type, attr.getName()));
                transformersMenu.setRemoveAllWhenShown(true);
                transformersMenu.addMenuListener(manager12 -> fillAttributeTransformersMenu(manager12, attr));
                viewMenu.add(transformersMenu);
            }
        }
        if (model.isSingleSource()) {
            viewMenu.add(new TransformerSettingsAction(this));
        }
        viewMenu.add(new TransformComplexTypesToggleAction(this));
        if (attr.getDataKind() == DBPDataKind.BINARY || attr.getDataKind() == DBPDataKind.CONTENT) {
            MenuManager binaryFormatMenu = new MenuManager(ResultSetMessages.controls_resultset_viewer_action_binary_format);
            binaryFormatMenu.setRemoveAllWhenShown(true);
            binaryFormatMenu.addMenuListener(manager12 -> fillBinaryFormatMenu(manager12, attr));
            viewMenu.add(binaryFormatMenu);
        }

        // Row colors
        viewMenu.add(new Separator());
        if (model.getDocumentAttribute() == null) {
            if (valueController != null) {
                String bindingText = attr.getName()
                    + " = "
                    + UITextUtils.getShortText(this.getControl(), CommonUtils.toString(valueController.getValue()), 100);
                String msgSelectRowColor = NLS.bind(ResultSetMessages.actions_name_color_by, bindingText);
                // select row color
                viewMenu.add(ActionUtils.makeCommandContribution(this.getSite(),
                    IResultSetCommands.CMD_SELECT_ROW_COLOR, msgSelectRowColor, null));
                for (DBVColorOverride mapping : getColorOverrides(attr, valueController.getValue())) {
                    viewMenu.add(new ResetRowColorAction(this, mapping, valueController.getValue()));
                }
            }
            viewMenu.add(new CustomizeColorsAction(this, attr, row));
            viewMenu.add(new GroupRowStripingAction(this));
            if (hasColorOverrides()) {
                viewMenu.add(new ResetAllColorAction(this));
            }
        }
        viewMenu.add(new ColorizeDataTypesToggleAction(this));
        viewMenu.add(new Separator());
        viewMenu.add(new DataFormatsPreferencesAction(this));
    }

    private void fillAttributeHintsMenu(IMenuManager menuManager, DBDAttributeBinding attr, ResultSetRow row) {
        // Collect all potentially applicable hints
        List<ValueHintProviderDescriptor> applicableHints = getModel().getHintContext().filterApplicableHintProviderDescriptors(
            ValueHintRegistry.getInstance().getHintDescriptors()
        );

        Object cellValue = getModel().getCellValue(attr, row);
        Map<DBDValueHint, UIPropertyConfiguratorDescriptor> configurators = new LinkedHashMap<>();
        for (DBDValueHintProvider.HintObject ho : DBDValueHintProvider.HintObject.values()) {
            menuManager.add(new Separator());
            // Get filtered hint types
            List<ValueHintProviderDescriptor> allHints = ValueHintRegistry.getInstance().getHintDescriptors(ho).stream()
                .filter(applicableHints::contains).toList();

            fillHintItems(
                ho,
                menuManager,
                attr,
                row,
                allHints,
                cellValue,
                configurators);
        }

        if (!configurators.isEmpty()) {
            menuManager.add(new Separator());
            for (Map.Entry<DBDValueHint, UIPropertyConfiguratorDescriptor> entry : configurators.entrySet()) {
                menuManager.add(new HintConfigurationAction(this, attr, entry.getKey(), entry.getValue()));
            }
        }

        {
            menuManager.add(new Separator());
            MenuManager configLevelMenu = new MenuManager("Configure for");
            configLevelMenu.setRemoveAllWhenShown(true);
            configLevelMenu.addMenuListener(this::fillAttributeHintsConfigLevelMenu);
            menuManager.add(configLevelMenu);
        }
    }

    private void fillAttributeHintsConfigLevelMenu(IMenuManager menuManager) {
        boolean singleSource = getModel().isSingleSource();
        for (DBDValueHintContext.HintConfigurationLevel cl : DBDValueHintContext.HintConfigurationLevel.values()) {
            if (cl == DBDValueHintContext.HintConfigurationLevel.ENTITY && !singleSource) {
                continue;
            }
            menuManager.add(new HintConfigurationLevelAction(this, cl));
        }
    }

    private void fillHintItems(
        DBDValueHintProvider.HintObject ho,
        IMenuManager menuManager,
        DBDAttributeBinding attr,
        ResultSetRow row,
        Collection<ValueHintProviderDescriptor> hdList,
        Object cellValue,
        Map<DBDValueHint, UIPropertyConfiguratorDescriptor> configurators
    ) {
        if (hdList.isEmpty()) {
            return;
        }
        menuManager.add(new EmptyAction(getHintObjectLabel(ho) + " hints"));
        int hintOptions = DBDValueHintProvider.OPTION_APPROXIMATE;
        if (this.isRecordMode()) {
            hintOptions |= DBDValueHintProvider.OPTION_RECORD_MODE;
        }
        for (ValueHintProviderDescriptor hd : hdList) {
            menuManager.add(new HintEnablementAction(this, hd, attr));
            if (hd.getInstance() instanceof DBDCellHintProvider chp) {
                DBDValueHint[] valueHint = chp.getCellHints(
                    getModel(),
                    attr,
                    row,
                    cellValue,
                    EnumSet.of(DBDValueHint.HintType.STRING),
                    hintOptions
                );
                if (valueHint == null) {
                    continue;
                }
                for (DBDValueHint hint : valueHint) {
                    UIPropertyConfiguratorDescriptor configurator = UIPropertyConfiguratorRegistry.getInstance().getDescriptor(hint);
                    if (configurator != null) {
                        configurators.put(hint, configurator);
                    }
                }
            }
        }
    }

    private static @NotNull String getHintObjectLabel(DBDValueHintProvider.HintObject ho) {
        return switch (ho) {
            case CELL -> "Cell";
            case COLUMN -> "Column";
            case ROW -> "Row";
        };
    }

    private void fillVirtualModelMenu(
        @NotNull IMenuManager vmMenu,
        @Nullable DBDAttributeBinding attr
    ) {
        final DBPDataSource dataSource = getDataSource();
        if (dataSource == null) {
            return;
        }
        List<IAction> possibleActions = new ArrayList<>();
        possibleActions.add(new VirtualAttributeAddAction(this));
        if (attr != null) {
            possibleActions.add(new VirtualAttributeEditAction(this, attr));
            possibleActions.add(new VirtualAttributeDeleteAction(this, attr));
        }

        DBPDataSourceInfo dataSourceInfo = dataSource.getInfo();
        boolean supportsVirtualKeys = dataSource.getContainer().getDriver().supportsVirtualKeys();
        if (dataSourceInfo.supportsReferentialIntegrity() || supportsVirtualKeys) {
            possibleActions.add(new VirtualForeignKeyEditAction(this));
            possibleActions.add(new VirtualUniqueKeyEditAction(this, true));
            possibleActions.add(new VirtualUniqueKeyEditAction(this, false));
        }

        for (IAction action : possibleActions) {
            if (action.isEnabled()) {
                vmMenu.add(action);
            }
        }

        vmMenu.add(new Separator());

        vmMenu.add(new VirtualEntityEditAction(this));
    }

    private void fillEditMenu(IMenuManager editMenu, @Nullable DBDAttributeBinding attr, @NotNull ResultSetRow row, ResultSetValueController valueController) {
        if (valueController != null) {
            final Object value = valueController.getValue();

            // Edit items
            if (!valueController.isReadOnly()) {
                editMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ROW_EDIT));
                editMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ROW_EDIT_INLINE));
                if (!DBUtils.isNullValue(value) && attr != null && !attr.isRequired()) {
                    editMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_CELL_SET_NULL));
                }
                if (valueController.getValueHandler() instanceof DBDValueDefaultGenerator) {
                    String commandName = ActionUtils.findCommandName(IResultSetCommands.CMD_CELL_SET_DEFAULT) +
                        " (" + ((DBDValueDefaultGenerator) valueController.getValueHandler()).getDefaultValueLabel() + ")";
                    DBPImage image = DBValueFormatting.getObjectImage(attr);
                    editMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_CELL_SET_DEFAULT, commandName, image));
                }
            }
            if (row.getState() == ResultSetRow.STATE_REMOVED || (row.isChanged(attr))) {
                editMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_CELL_RESET));
            }

            // Menus from value handler
            try {
                valueController.getValueManager().contributeActions(editMenu, valueController, null);
            } catch (Exception e) {
                log.error(e);
            }
        }
    }

    private void fillLayoutMenu(@NotNull IMenuManager layoutMenu, @Nullable DBDAttributeBinding attr) {
        if (presentationManager.supportsRecordMode()) {
            layoutMenu.add(new ToggleModeAction(this));
        }
        if (supportsDecoratorFeature(IResultSetDecorator.FEATURE_PRESENTATIONS)) {
            layoutMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_SWITCH_PRESENTATION));
            layoutMenu.add(new Separator());
            for (ResultSetPresentationDescriptor pd : getAvailablePresentations()) {
                if (!hasPresentationActions(pd)) {
                    continue;
                }
                String label = presentationManager.isOpen(pd) ? pd.getLabel() + OPEN_PRESENTATION_MARK : pd.getLabel();
                MenuManager menu = new MenuManager(label, DBeaverIcons.getImageDescriptor(pd.getIcon()), pd.getId());
                menu.setRemoveAllWhenShown(true);
                menu.addMenuListener(manager -> fillPresentationMenu(manager, pd));
                layoutMenu.add(menu);
            }
        }

        if (attr != null) {
            layoutMenu.add(new Separator());
            layoutMenu.add(new ToggleSelectionStatAction(this, ResultSetPreferences.RESULT_SET_SHOW_SEL_ROWS,
                ResultSetMessages.controls_resultset_viewer_action_show_selected_row_count));
            layoutMenu.add(new ToggleSelectionStatAction(this, ResultSetPreferences.RESULT_SET_SHOW_SEL_COLUMNS,
                ResultSetMessages.controls_resultset_viewer_action_show_selected_column_count));
            layoutMenu.add(new ToggleSelectionStatAction(this, ResultSetPreferences.RESULT_SET_SHOW_SEL_CELLS,
                ResultSetMessages.controls_resultset_viewer_action_show_selected_cell_count));
        }
        if ((getDecorator().getDecoratorFeatures() & IResultSetDecorator.FEATURE_FILTERS) != 0) {
            layoutMenu.add(new Separator());
            layoutMenu.add(new ToggleFilterPanelAction(this));
        }

        layoutMenu.add(new Separator());
        layoutMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ZOOM_IN));
        layoutMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ZOOM_OUT));
    }

    private void fillNavigateMenu(IMenuManager navigateMenu) {
        boolean hasNavTables = false;
        if (ActionUtils.isCommandEnabled(IResultSetCommands.CMD_NAVIGATE_LINK, site)) {
            // Foreign key to some external table
            navigateMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_NAVIGATE_LINK));
            hasNavTables = true;
        }
        if (model.isSingleSource()) {
            // Add menu for referencing tables
            MenuManager refTablesMenu = createRefTablesMenu(null, false);
            if (refTablesMenu != null) {
                navigateMenu.add(refTablesMenu);
                hasNavTables = true;
            }
        }
        if (hasNavTables) {
            navigateMenu.add(new Separator());
        }

        navigateMenu.add(new Separator());
        navigateMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_FOCUS_FILTER));
        navigateMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_GO_TO_ROW));
        navigateMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_GO_TO_COLUMN));
        navigateMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ROW_FIRST));
        navigateMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ROW_PREVIOUS));
        navigateMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ROW_NEXT));
        navigateMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_ROW_LAST));
        navigateMenu.add(new Separator());
        navigateMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_FETCH_PAGE));
        navigateMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_FETCH_ALL));
        if (isHasMoreData() && getDataContainer() != null && getDataContainer().isFeatureSupported(DBSDataContainer.FEATURE_DATA_COUNT)) {
            navigateMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_COUNT));
        }
        navigateMenu.add(new Separator());
        navigateMenu.add(new ToggleRefreshOnScrollingAction(this));
        navigateMenu.add(new Separator());
        navigateMenu.add(ActionUtils.makeCommandContribution(site, IWorkbenchCommandConstants.NAVIGATE_BACKWARD_HISTORY, CommandContributionItem.STYLE_PUSH, UIIcon.RS_BACK));
        navigateMenu.add(ActionUtils.makeCommandContribution(site, IWorkbenchCommandConstants.NAVIGATE_FORWARD_HISTORY, CommandContributionItem.STYLE_PUSH, UIIcon.RS_FORWARD));
    }

    @Nullable
    private MenuManager createRefTablesMenu(@Nullable DBRProgressMonitor monitor, boolean openInNewWindow) {
        DBSEntity singleSource = model.getSingleSource();
        if (singleSource == null) {
            return null;
        }
        String menuName = ActionUtils.findCommandName(IResultSetCommands.CMD_REFERENCES_MENU);

        MenuManager refTablesMenu = new MenuManager(menuName, null, "ref-tables");
        refTablesMenu.setActionDefinitionId(IResultSetCommands.CMD_REFERENCES_MENU);
        refTablesMenu.add(ResultSetReferenceMenu.NOREFS_ACTION);
        if (monitor != null) {
            ResultSetReferenceMenu.fillRefTablesActions(monitor, this, getSelectedRows(), singleSource, refTablesMenu, openInNewWindow);
        } else {
            refTablesMenu.addMenuListener(manager ->
                ResultSetReferenceMenu.fillRefTablesActions(null, this, getSelectedRows(), singleSource, manager, openInNewWindow));
        }

        return refTablesMenu;
    }

    @NotNull
    List<DBVColorOverride> getColorOverrides(@NotNull DBDAttributeBinding binding, @Nullable Object value) {
        final DBSDataContainer dataContainer = getDataContainer();
        if (dataContainer == null) {
            return Collections.emptyList();
        }
        final DBVEntity virtualEntity = DBVUtils.getVirtualEntity(dataContainer, false);
        if (virtualEntity == null) {
            return Collections.emptyList();
        }
        return virtualEntity.getColorOverrides().stream()
            .filter(override -> binding.getName().equals(override.getAttributeName()))
            .filter(override -> override.getOperator() == DBCLogicalOperator.EQUALS)
            .filter(override -> override.getOperator().evaluate(value, override.getAttributeValues()))
            .collect(Collectors.toList());
    }

    public boolean hasColorOverrides() {
        final DBSDataContainer dataContainer = getDataContainer();
        if (dataContainer == null) {
            return false;
        }
        final DBVEntity virtualEntity = DBVUtils.getVirtualEntity(dataContainer, false);
        if (virtualEntity == null) {
            return false;
        }
        return !virtualEntity.getColorOverrides().isEmpty();
    }

    public boolean hasColumnTransformers() {
        final DBSDataContainer dataContainer = getDataContainer();
        if (dataContainer == null) {
            return false;
        }
        final DBVEntity virtualEntity = DBVUtils.getVirtualEntity(dataContainer, false);
        if (virtualEntity == null) {
            return false;
        }
        if (virtualEntity.getTransformSettings() != null && virtualEntity.getTransformSettings().hasValuableData()) {
            return true;
        }
        List<DBVEntityAttribute> vAttrs = virtualEntity.getEntityAttributes();
        if (vAttrs != null) {
            for (DBVEntityAttribute vAttr : vAttrs) {
                if (vAttr.getTransformSettings() != null && vAttr.getTransformSettings().hasValuableData()) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void handleDataSourceEvent(@NotNull DBPEvent event) {
        if (event.getObject() instanceof DBVEntity &&
            event.getObject() == model.getVirtualEntity(false) &&
            event.getData() != null) {

            switch (event.getData()) {
                // Virtual foreign key change - let's refresh
                case DBVEntityForeignKey k -> refreshData(null);

                // Handle updates for virtual constraints: refresh identifiers when a constraint changes
                case DBVEntityConstraint c -> {
                    try {
                        List<DBDAttributeBinding> visibleAttributes = model.getVisibleAttributes();
                        DBDAttributeBinding[] array = visibleAttributes.toArray(new DBDAttributeBinding[0]);
                        DBExecUtils.bindUniqueIdentifiers(array, new VoidProgressMonitor());
                        reloadIdentifierAttributes();
                    } catch (DBException e) {
                        log.error(e);
                    }
                }
                default -> {
                    // do nothing
                }
            }
        }
    }

    public void reloadIdentifierAttributes() throws DBException {
        DBDRowIdentifier rowIdentifier = getVirtualEntityIdentifier();
        if (rowIdentifier == null) {
            rowIdentifier = model.getDefaultRowIdentifier();
        }
        if (rowIdentifier != null) {
            rowIdentifier.reloadAttributes(new VoidProgressMonitor(), model.getAttributes());
        }
    }

    private void fillAttributeTransformersMenu(@NotNull IMenuManager manager, @NotNull DBDAttributeBinding attr) {
        final DBSDataContainer dataContainer = getDataContainer();
        if (dataContainer == null) {
            return;
        }
        final DBPDataSource dataSource = dataContainer.getDataSource();
        if (dataSource == null) {
            return;
        }
        final DBDRegistry registry = DBWorkbench.getPlatform().getValueHandlerRegistry();
        final DBVTransformSettings transformSettings = DBVUtils.getTransformSettings(attr, false);
        DBDAttributeTransformerDescriptor customTransformer = null;
        if (transformSettings != null && transformSettings.getCustomTransformer() != null) {
            customTransformer = registry.getTransformer(transformSettings.getCustomTransformer());
        }
        List<? extends DBDAttributeTransformerDescriptor> customTransformers =
            registry.findTransformers(dataSource, attr, true);
        if (customTransformers != null && !customTransformers.isEmpty()) {
            manager.add(new TransformerAction(
                this,
                attr,
                EMPTY_TRANSFORMER_NAME,
                IAction.AS_RADIO_BUTTON,
                transformSettings == null || CommonUtils.isEmpty(transformSettings.getCustomTransformer()))
            {
                @Override
                public void run() {
                    if (isChecked()) {
                        getTransformSettings().setCustomTransformer(null);
                        saveTransformerSettings();
                    }
                }
            });
            for (final DBDAttributeTransformerDescriptor descriptor : customTransformers) {
                final TransformerAction action = new TransformerAction(
                    this,
                    attr,
                    descriptor.getName(),
                    IAction.AS_RADIO_BUTTON,
                    transformSettings != null && descriptor.getId().equals(transformSettings.getCustomTransformer()))
                {
                    @Override
                    public void run() {
                        try {
                            if (isChecked()) {
                                final DBVTransformSettings settings = getTransformSettings();
                                final String oldCustomTransformer = settings.getCustomTransformer();
                                settings.setCustomTransformer(descriptor.getId());
                                TransformerSettingsDialog settingsDialog = new TransformerSettingsDialog(
                                    ResultSetViewer.this, attr, false);
                                if (settingsDialog.open() == IDialogConstants.OK_ID) {
                                    // If there are no options - save settings without opening dialog
                                    saveTransformerSettings();
                                } else {
                                    settings.setCustomTransformer(oldCustomTransformer);
                                }
                            }
                        } catch (Exception e) {
                            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_transform_title, ResultSetMessages.error_transform_message, e);
                        }
                    }
                };
                manager.add(action);
            }
        }
        if (customTransformer != null && !CommonUtils.isEmpty(customTransformer.getProperties())) {
            manager.add(new TransformerAction(this, attr, "Settings ...", IAction.AS_UNSPECIFIED, false) {
                @Override
                public void run() {
                    TransformerSettingsDialog settingsDialog = new TransformerSettingsDialog(
                        ResultSetViewer.this, attr, false);
                    if (settingsDialog.open() == IDialogConstants.OK_ID) {
                        saveTransformerSettings();
                    }
                }
            });
        }

        List<? extends DBDAttributeTransformerDescriptor> applicableTransformers =
            registry.findTransformers(dataSource, attr, false);
        if (applicableTransformers != null) {
            manager.add(new Separator());

            for (final DBDAttributeTransformerDescriptor descriptor : applicableTransformers) {
                boolean checked;
                if (transformSettings != null) {
                    if (descriptor.isApplicableByDefault()) {
                        checked = !transformSettings.isExcluded(descriptor.getId());
                    } else {
                        checked = transformSettings.isIncluded(descriptor.getId());
                    }
                } else {
                    checked = descriptor.isApplicableByDefault();
                }
                manager.add(new TransformerAction(this, attr, descriptor.getName(), IAction.AS_CHECK_BOX, checked) {
                    @Override
                    public void run() {
                        getTransformSettings().enableTransformer(descriptor, !isChecked());
                        saveTransformerSettings();
                    }
                });
            }
        }
    }

    private void fillBinaryFormatMenu(@NotNull IMenuManager manager, @Nullable DBDAttributeBinding attribute) {
        if (attribute != null) {
            manager.add(new Separator());
            for (DBDBinaryFormatter formatter : DBConstants.BINARY_FORMATS) {
                manager.add(new BinaryFormatAction(this, formatter, attribute));
            }
        }
    }

    private void fillFiltersMenu(
        @NotNull IMenuManager filtersMenu,
        @Nullable DBDAttributeBinding attribute,
        @Nullable ResultSetRow row
    ) {
        filtersMenu.add(ActionUtils.makeCommandContribution(site, IWorkbenchCommandConstants.EDIT_FIND_AND_REPLACE));
        if (attribute != null && supportsDataFilter()) {
            {
                filtersMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_FILTER_MENU_DISTINCT));

                filtersMenu.add(new Separator());

                //filtersMenu.add(new FilterByListAction(operator, type, attribute));
                DBCLogicalOperator[] operators = attribute.getValueHandler().getSupportedOperators(attribute);

                // Operators with single input
                for (FilterByAttributeType type : FilterByAttributeType.values()) {
                    if (type == FilterByAttributeType.NONE) {
                        // Value filters are available only if certain cell is selected
                        continue;
                    }
                    if (type.getValue(this, attribute, DBCLogicalOperator.EQUALS, true) == null) {
                        // Null cell value - no operators can be applied
                        continue;
                    }
                    boolean hasItems = false;
                    for (DBCLogicalOperator operator : operators) {
                        if (operator.getArgumentCount() > 0) {
                            if (!hasItems) {
                                filtersMenu.add(new Separator());
                                filtersMenu.add(new EmptyAction(type.getTitle()));
                            }
                            hasItems = true;
                            filtersMenu.add(new FilterByAttributeAction(this, operator, type, attribute));
                        }
                    }
                }
                filtersMenu.add(new Separator());

                // Operators with multiple inputs
                for (DBCLogicalOperator operator : operators) {
                    if (operator.getArgumentCount() < 0) {
                        filtersMenu.add(new FilterByAttributeAction(this, operator, FilterByAttributeType.INPUT, attribute));
                    }
                }

                // Operators with no inputs
                for (DBCLogicalOperator operator : operators) {
                    if (operator.getArgumentCount() == 0) {
                        filtersMenu.add(new FilterByAttributeAction(this, operator, FilterByAttributeType.NONE, attribute));
                    }
                }
            }

            filtersMenu.add(new Separator());
            DBDAttributeConstraint constraint = model.getDataFilter().getConstraint(attribute);
            if (constraint != null && constraint.hasCondition()) {
                filtersMenu.add(new FilterResetAttributeAction(this, attribute));
            }
        }
        filtersMenu.add(new Separator());
        if (getDataContainer() instanceof DBSEntity) {
            filtersMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_FILTER_SAVE_SETTING));
            filtersMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_FILTER_RESET_SETTING));
        }
        filtersMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_FILTER_CLEAR_SETTING));
        filtersMenu.add(ActionUtils.makeCommandContribution(site, IResultSetCommands.CMD_FILTER_EDIT_SETTINGS));
    }

    private void fillOrderingsMenu(
        @NotNull IMenuManager filtersMenu,
        @Nullable DBDAttributeBinding attribute
    ) {
        if (attribute != null) {
            filtersMenu.add(new Separator());
            filtersMenu.add(new OrderByAttributeAction(this, attribute, ColumnOrder.ASC));
            filtersMenu.add(new OrderByAttributeAction(this, attribute, ColumnOrder.DESC));
            DBDAttributeConstraint constraint = getModel().getDataFilter().getConstraint(attribute);
            if (constraint != null && constraint.getOrderPosition() > 0) {
                filtersMenu.add(new OrderByAttributeAction(this, attribute, ColumnOrder.NONE));
            }
        }
    }

    @Override
    public void navigateAssociation(
        @NotNull DBRProgressMonitor monitor,
        @NotNull ResultSetModel bindingsModel,
        @NotNull DBSEntityAssociation association,
        @NotNull List<? extends DBDValueRow> rows,
        boolean newWindow)
        throws DBException
    {
        if (!confirmProceed()) {
            return;
        }
        if (!newWindow && !confirmPanelsReset()) {
            return;
        }

        if (getExecutionContext() == null) {
            throw new DBException(ModelMessages.error_not_connected_to_database);
        }
        DBDReferenceNavigation navigation = DBDReferenceUtils.resolveAssociationNavigation(monitor, bindingsModel, association, rows);
        if (curState == null) {
            setNewState(container.getDataContainer(), model.getDataFilter());
        }
        curState.filter = new DBDDataFilter(bindingsModel.getDataFilter());
        navigateEntity(monitor, newWindow, navigation.getTargetEntity(), navigation.getTargetFilter());
    }

    /**
     * Navigate reference
     * @param bindingsModel       data bindings providing model. Can be a model from another results viewer.
     */
    @Override
    public void navigateReference(@NotNull DBRProgressMonitor monitor, @NotNull ResultSetModel bindingsModel, @NotNull DBSEntityAssociation association, @NotNull List<? extends DBDValueRow> rows, boolean newWindow)
        throws DBException
    {
        if (!confirmProceed()) {
            return;
        }

        if (getExecutionContext() == null) {
            throw new DBException(ModelMessages.error_not_connected_to_database);
        }

        DBDReferenceNavigation navigation = DBDReferenceUtils.resolveReferenceNavigation(monitor, bindingsModel, association, rows);
        navigateEntity(monitor, newWindow, navigation.getTargetEntity(), navigation.getTargetFilter());
    }

    private void navigateEntity(@NotNull DBRProgressMonitor monitor, boolean newWindow, DBSEntity targetEntity, DBDDataFilter newFilter) {
        if (newWindow) {
            openResultsInNewWindow(monitor, targetEntity, newFilter);
        } else {
            setDataContainer((DBSDataContainer) targetEntity, newFilter);
        }
    }

    private boolean confirmProceed() {
        return new UIConfirmation() { @Override public Boolean runTask() { return checkForChanges(); } }.confirm();
    }

    private boolean confirmPanelsReset() {
        return new UIConfirmation() {
            @Override public Boolean runTask() {
                boolean panelsDirty = false;
                for (IResultSetPanel panel : getActivePanels()) {
                    if (panel.isDirty()) {
                        panelsDirty = true;
                        break;
                    }
                }
                if (panelsDirty) {
                    int result = ConfirmationDialog.confirmAction(
                        viewerPanel.getShell(),
                        ResultSetPreferences.CONFIRM_RS_PANEL_RESET,
                        ConfirmationDialog.CONFIRM);
                    return result != IDialogConstants.CANCEL_ID;
                }
                return true;
            }
        }.confirm();
    }

    private void openResultsInNewWindow(DBRProgressMonitor monitor, DBSEntity targetEntity, final DBDDataFilter newFilter) {
        if (targetEntity instanceof DBSDataContainer) {
            getContainer().openNewContainer(monitor, (DBSDataContainer) targetEntity, newFilter);
        } else {
            UIUtils.showMessageBox(null, ResultSetMessages.error_open_link_title,
                NLS.bind(ResultSetMessages.error_target_not_data_container, DBUtils.getObjectFullName(targetEntity, DBPEvaluationContext.UI)), SWT.ICON_ERROR);
        }
    }

    @Override
    public int getHistoryPosition() {
        return historyPosition;
    }

    @Override
    public int getHistorySize() {
        return stateHistory.size();
    }

    @Override
    public void navigateHistory(int position) {
        if (position < 0 || position >= stateHistory.size()) {
            // out of range
            log.debug("Wrong history position: " + position);
            return;
        }
        HistoryStateItem state = stateHistory.get(position);
        int segmentSize = getSegmentMaxRows();
        if (state.rowNumber >= 0 && state.rowNumber >= segmentSize && segmentSize > 0) {
            segmentSize = (state.rowNumber / segmentSize + 1) * segmentSize;
        }

        runDataPump(state.dataContainer, state.filter, 0, segmentSize, state.rowNumber, true, false, false, null);
    }

    @Override
    public void updatePanelsContent(boolean forceRefresh) {
        updateEditControls();
        IResultSetPanel visiblePanel = getVisiblePanel();
        if (visiblePanel != null) {
            visiblePanel.refresh(forceRefresh);
        }
//        for (IResultSetPanel panel : getActivePanels()) {
//            if (visiblePanel == panel) {
//                panel.refresh(forceRefresh);
//            }
//        }
    }

    void updatePanelsContentAfterSave() {
        if (getVisiblePanel() instanceof ValueViewerPanel valuePanel) {
            updateEditControls();
            valuePanel.refreshAfterSave();
        } else {
            updatePanelsContent(true);
        }
    }

    @Override
    public void updatePanelActions() {
        PanelInfo panelInfo = isPanelsVisible() ? activePanels.get(getPresentationSettings().activePanelId) : null;
        if (panelInfo == null || panelInfo.actionToolBar == null) {
            return;
        }
        ToolBarManager actionToolBar = panelInfo.actionToolBar;
        ToolBar toolBar = actionToolBar.getControl();
        toolBar.setRedraw(false);
        try {
            IResultSetPanel visiblePanel = getVisiblePanel();
            actionToolBar.removeAll();
            if (visiblePanel != null) {
                visiblePanel.contributeActions(actionToolBar);
            }
            actionToolBar.update(true);
        } finally {
            toolBar.setRedraw(true);
        }
    }

    @Override
    public Composite getControl()
    {
        return this.mainPanel;
    }

    public Composite getViewerPanel()
    {
        return this.viewerPanel;
    }

    @NotNull
    @Override
    public IWorkbenchPartSite getSite()
    {
        return site;
    }

    @Override
    @NotNull
    public ResultSetModel getModel()
    {
        return model;
    }

    @Override
    public ResultSetModel getInput()
    {
        return model;
    }

    @Override
    public void setInput(Object input)
    {
        throw new IllegalArgumentException("ResultSet model can't be changed");
    }

    @Override
    @NotNull
    public IResultSetSelection getSelection()
    {
        if (activePresentation instanceof ISelectionProvider provider) {
            ISelection selection = provider.getSelection();
            if (selection instanceof IResultSetSelection resultSetSelection) {
                return resultSetSelection;
            }
            if (!selection.isEmpty()) {
                log.debug("Bad selection type (" + selection + ") in presentation " + activePresentation);
            }
        }
        return new EmptySelection();
    }

    @Override
    public void setSelection(ISelection selection, boolean reveal)
    {
        if (activePresentation instanceof ISelectionProvider) {
            ((ISelectionProvider) activePresentation).setSelection(selection);
        }
    }

    @NotNull
    @Override
    public ResultSetDataReceiver getDataReceiver() {
        return dataReceiver;
    }

    @Nullable
    @Override
    public DBCExecutionContext getExecutionContext() {
        return container.getExecutionContext();
    }

    @Override
    public boolean checkForChanges() {
        if (isDirty()) {
            int checkResult = new UITask<Integer>() {
                @Override
                protected Integer runTask() {
                    return promptToSaveOnClose();
                }
            }.execute();
            switch (checkResult) {
                case ISaveablePart2.CANCEL:
                    UIUtils.asyncExec(() -> updatePanelsContent(true));
                    return false;
                case ISaveablePart2.YES:
                    // Apply changes
                    saveChanges(null, new ResultSetSaveSettings(), success -> {
                        if (success) {
                            UIUtils.asyncExec(() -> refreshData(null));
                        }
                    });
                    return false;
                default:
                    // Just ignore previous RS values
                    return true;
            }
        }
        return true;
    }

    /**
     * Refresh is called to execute new query/browse new data. It is public API function.
     */
    @Override
    public void refresh()
    {
        if (!checkForChanges()) {
            return;
        }
        // Disable auto-refresh
        autoRefreshControl.enableAutoRefresh(false);

        // Pump data
        DBSDataContainer dataContainer = getDataContainer();

        if (dataContainer != null) {
            DBDDataFilter dataFilter = restoreDataFilter(dataContainer);
            int segmentSize = getSegmentMaxRows();
            Runnable finalizer = () -> {
                for (var presentation : presentationManager.visibleInstances()) {
                    if (presentation.getControl() != null && !presentation.getControl().isDisposed()) {
                        presentation.formatData(true);
                    }
                }

                if (dataFilter == null) {
                    // If no user-defined filter is present, apply default ordering
                    applyDefaultOrdering();
                }
            };

            dataReceiver.setNextSegmentRead(false);
            // Trick - in fact it is not a refresh but "execute" action
            runDataPump(dataContainer, dataFilter, 0, segmentSize, 0, true, false, false, finalizer);
        } else {
            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_execute_query_title, ResultSetMessages.error_viewer_detached);
        }
    }

    private void applyDefaultOrdering() {
        final OrderingStrategy strategy = OrderingStrategy.get(this.getPreferenceStore());

        if (strategy == OrderingStrategy.SERVER_SIDE) {
            return;
        }

        DBDRowIdentifier rowIdentifier = model.getDefaultRowIdentifier();
        DBDDataFilter dataFilter = getDataFilter();

        boolean applied = OrderingUtils.addOrderingOnClientSide(
            dataFilter,
            rowIdentifier,
            OrderingPolicy.get(this.getPreferenceStore())
        );

        if (applied) {
            if (rowIdentifier != null) {
                getModel().resetOrdering(rowIdentifier.getAttributes());
            }
            refreshPresentations(false, false, true);
            updateFiltersText();
        }
    }

    @Nullable
    private DBDDataFilter restoreDataFilter(@NotNull DBSDataContainer dataContainer) {
        // Restore data filter
        final DataFilterRegistry.SavedDataFilter savedConfig = DataFilterRegistry.getInstance().getSavedConfig(dataContainer);
        if (savedConfig != null) {
            final DBDDataFilter dataFilter = new DBDDataFilter();
            DBRRunnableWithProgress restoreTask = monitor -> {
                try {
                    savedConfig.restoreDataFilter(monitor, dataContainer, dataFilter);
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            };
            RuntimeUtils.runTask(restoreTask, "Restore data filter", 10000);
            if (dataFilter.hasFilters()) {
                return dataFilter;
            }
        }
        return null;
    }

    public void refreshWithFilter(@Nullable DBDDataFilter filter) {
        if (!checkForChanges()) {
            return;
        }

        DBSDataContainer dataContainer = getDataContainer();
        if (dataContainer != null) {
            if (curState == null && hasData()) {
                // A result loaded outside this viewer's data pump (e.g. by a whole SQL script execution) has no history state yet.
                // Save its current filter before the first filtered read so Back can restore the original result.
                setNewState(dataContainer, model.getDataFilter());
            }
            dataReceiver.setNextSegmentRead(false);
            runDataPump(
                dataContainer,
                filter,
                0,
                getSegmentMaxRows(),
                curRow == null ? -1 : curRow.getRowNumber(),
                true,
                false,
                true,
                null);
        }
    }

    @Override
    public boolean refreshData(@Nullable Runnable onSuccess) {
        if (!verifyQuerySafety() || !checkForChanges() || !isVisible() || !isWindowVisible) {
            needToRetryTaskOnWindowDeiconified = !isWindowVisible;
            this.onSuccess = onSuccess;
            autoRefreshControl.scheduleAutoRefresh(false);
            return false;
        }

        DataEditorFeatures.RESULT_SET_REFRESH.use();

        DBSDataContainer dataContainer = getDataContainer();
        if (dataContainer != null) {
            int segmentSize = getSegmentMaxRows();
            if (curRow != null && curRow.getVisualNumber() >= segmentSize && segmentSize > 0) {
                segmentSize = (curRow.getVisualNumber() / segmentSize + 1) * segmentSize;
            }
            dataReceiver.setNextSegmentRead(false);
            return runDataPump(dataContainer, null, 0, segmentSize, curRow == null ? 0 : curRow.getRowNumber(), false, false, true, onSuccess);
        } else {
            return false;
        }
    }

    private void scheduleRefreshAfterSave() {
        if (refreshAfterSavePending) {
            UIUtils.asyncExec(this::refreshAfterSaveIfVisible);
        }
    }

    private void refreshAfterSaveIfVisible() {
        if (!refreshAfterSavePending || viewerPanel.isDisposed() || !isWindowVisible || !mainPanel.isVisible()) {
            return;
        }
        // Consume before refreshData: its confirmation dialogs may dispatch more visibility events.
        // A declined confirmation or failed reload must not retry the completed save.
        refreshAfterSavePending = false;
        refreshData(null);
    }

    private boolean isVisible() {
        boolean[] panelVisible = new boolean[1];
        UIUtils.syncExec(() -> panelVisible[0] = !mainPanel.isDisposed() && mainPanel.isVisible());
        return panelVisible[0];
    }

    // Refreshes model metadata (virtual objects + colors and other)
    // It is a bit hacky function because we need to bind custom attributes (usually this happens during data read)
    public boolean refreshMetaData() {
        DBPDataSource dataSource = getDataSource();
        DBSDataContainer dataContainer = getDataContainer();
        if (dataSource == null || dataContainer == null) {
            log.error("Can't refresh metadata on disconnected data viewer");
            return false;
        }

        DBDAttributeBinding[] curAttributes = model.getRealAttributes();
        // Add virtual attributes
        DBDAttributeBinding[] newAttributes = DBUtils.injectAndFilterAttributeBindings(dataSource, dataContainer, curAttributes, false);
        if (newAttributes.length > curAttributes.length) {
            // Bind custom attributes
            try (DBCSession session = DBUtils.openMetaSession(new VoidProgressMonitor(), dataContainer, "Bind custom attributes")) {
                int rowCount = model.getRowCount();
                List<Object[]> rows = new ArrayList<>(rowCount);
                for (int i = 0; i < rowCount; i++) {
                    rows.add(model.getRowData(i));
                }
                for (DBDAttributeBinding attr : newAttributes) {
                    if (attr instanceof DBDAttributeBindingCustom) {
                        attr.lateBinding(session, rows);
                    }
                }
            } catch (Exception e) {
                log.error("Error binding custom attributes", e);
            }
        }
        model.updateMetaData(newAttributes);
        model.updateDataFilter();

        redrawData(true, false);
        updatePanelsContent(true);

        return true;
    }


    public void readNextSegment() {
        if (this.model.getQuickFilter() != null) {
            return;
        }
        if (!verifyQuerySafety()) {
            return;
        }
        if (!dataReceiver.isHasMoreData()) {
            return;
        }
        if (nextSegmentReadingBlocked) {
            return;
        }

        DataEditorFeatures.RESULT_SET_SCROLL.use();

        nextSegmentReadingBlocked = true;
        UIUtils.asyncExec(() -> {
            if (isRefreshInProgress() || !checkForChanges()) {
                nextSegmentReadingBlocked = false;
                return;
            }
            DBSDataContainer dataContainer = getDataContainer();
            if (dataContainer != null && !model.isUpdateInProgress()) {
                dataReceiver.setHasMoreData(false);
                dataReceiver.setNextSegmentRead(true);

                runDataPump(
                    dataContainer,
                    model.getDataFilter(),
                    model.getRowCount(),
                    getSegmentMaxRows(),
                    -1,//curRow == null ? -1 : curRow.getRowNumber(), // Do not reposition cursor after next segment read!
                    false,
                    true,
                    true,
                    () -> nextSegmentReadingBlocked = false);
            }
        });
    }

    private boolean verifyQuerySafety() {
        if (container.getDataContainer() == null || !container.getDataContainer().isFeatureSupported(DBSDataContainer.FEATURE_DATA_MODIFIED_ON_REFRESH) ) {
            return true;
        }
        return UIUtils.confirmAction(null, ResultSetMessages.confirm_modifying_query_title, ResultSetMessages.confirm_modifying_query_message, DBIcon.STATUS_WARNING);
    }

    @Override
    public void readAllData() {
        if (!verifyQuerySafety()) {
            return;
        }
        if (!dataReceiver.isHasMoreData()) {
            return;
        }
        if (ConfirmationDialog.confirmAction(
            viewerPanel.getShell(),
            ConfirmationDialog.WARNING, ResultSetPreferences.CONFIRM_RS_FETCH_ALL,
            ConfirmationDialog.QUESTION
        ) != IDialogConstants.YES_ID)
        {
            return;
        }
        if (!checkForChanges()){
            return;
        }

        DBSDataContainer dataContainer = getDataContainer();
        if (dataContainer != null && !model.isUpdateInProgress()) {
            dataReceiver.setHasMoreData(false);
            dataReceiver.setNextSegmentRead(true);

            runDataPump(
                dataContainer,
                model.getDataFilter(),
                model.getRowCount(),
                -1,
                curRow == null ? -1 : curRow.getRowNumber(),
                false,
                true,
                true,
                null);
        }
    }

    public void updateRowCount(boolean showErrors) {
        if (rowCountLabel != null) {
            rowCountLabel.executeAction(showErrors);
        }
    }

    public void setSelectionStatistics(@Nullable String stats) {
        if (selectionStatLabel == null || selectionStatLabel.isDisposed()) {
            return;
        }
        String message = CommonUtils.isEmptyTrimmed(stats) ? "" : stats;
        if (Objects.equals(message, selectionStatLabel.getText())) {
            return;
        }
        selectionStatLabel.setText(message);
        boolean visible = !message.isEmpty();
        ((RowData) selectionStatLabel.getLayoutData()).exclude = !visible;
        selectionStatLabel.setVisible(visible);
        statusBar.layout(true, true);
    }

    /**
     * Reads row count and sets value in status label
     */
    private long readRowCount(@NotNull DBRProgressMonitor monitor) throws DBException {
        final DBCExecutionContext executionContext = getExecutionContext();
        DBSDataContainer dataContainer = getDataContainer();
        if (executionContext == null || dataContainer == null) {
            throw new DBException(ModelMessages.error_not_connected_to_database);
        }

        long[] result = new long[1];
        result[0] = DBUtils.readRowCount(monitor, executionContext, dataContainer, model.getDataFilter(), this);
        model.setTotalRowCount(result[0]);
        return result[0];
    }

    public int getSegmentMaxRows()
    {
        if (getDataContainer() == null) {
            return 0;
        }
        int size;
        if (segmentFetchSize != null && segmentFetchSize > 0) {
            size = segmentFetchSize;
        } else {
            size = getPreferenceStore().getInt(ModelPreferences.RESULT_SET_MAX_ROWS);
        }
        if (size > 0 && size < ResultSetPreferences.MIN_SEGMENT_SIZE) {
            size = ResultSetPreferences.MIN_SEGMENT_SIZE;
        }
        return size;
    }

    @NotNull
    public String getActiveQueryText() {
        String queryText = null;
        DBSDataContainer dataContainer = getDataContainer();
        if (dataContainer != null) {
            if (dataContainer instanceof SQLQueryContainer queryContainer) {
                SQLScriptElement query = queryContainer.getQuery();
                if (query != null) {
                    return query.getText();
                }
            }
            queryText = CommonUtils.notNull(this.getQueryTextFromStats(), dataContainer.getName());
        } else {
            queryText = this.getQueryTextFromStats();
        }
        if (CommonUtils.isEmpty(queryText)) {
            queryText = DEFAULT_QUERY_TEXT;
        }
        return queryText;
    }

    @Nullable
    private String getQueryTextFromStats() {
        DBCStatistics statistics = getModel().getStatistics();
        return statistics == null ? null : statistics.getQueryText();
    }

    private boolean runDataPump(
        @NotNull final DBSDataContainer dataContainer,
        @Nullable final DBDDataFilter dataFilter,
        final int offset,
        final int maxRows,
        final int focusRow,
        final boolean saveHistory, // Save history state (sometimes we don'ty need it)
        final boolean scroll, // Scroll operation
        final boolean refresh, // Refresh. Nothing was changed but refresh from server or scroll happened
        @Nullable final Runnable finalizer)
    {
        if (!scroll) {
            fireResultSetRefresh();
        }
        DBCExecutionContext executionContext = getExecutionContext();
        if (executionContext == null || dataContainer.getDataSource() != executionContext.getDataSource()) {
            // This may happen during cross-database entity navigation
            executionContext = DBUtils.getDefaultContext(dataContainer, false);
        }
        if (executionContext == null) {
            if (finalizer != null) finalizer.run();
            UIUtils.syncExec(() ->
                UIUtils.showMessageBox(viewerPanel.getShell(), ResultSetMessages.error_read_data_title,
                    ResultSetMessages.error_no_active_connection, SWT.ICON_WARNING));
            return false;
        }
        // Cancel any refresh jobs
        autoRefreshControl.cancelRefresh();

        // Read data
        Composite progressControl = viewerPanel;
        if (activePresentation.getControl() instanceof Composite) {
            progressControl = (Composite) activePresentation.getControl();
        }

        ResultSetJobDataRead dataPumpJob = new ResultSetDataPumpJob(
            dataContainer,
            new ResultSetExecutionSource(dataContainer, this, this, dataFilter),
            executionContext,
            progressControl,
            focusRow,
            saveHistory,
            scroll,
            finalizer);
        dataPumpJob.setOffset(offset);
        dataPumpJob.setMaxRows(maxRows);
        dataPumpJob.setRefresh(refresh);

        queueDataPump(dataPumpJob);

        return true;
    }

    /**
     * Adds new data read job in queue.
     * In some cases there may be many frequent data read requests (e.g. when user works
     * with references panel). We need to execute only current one and the last one. All
     * intrmediate data read requests must be ignored.
     */
    void queueDataPump(ResultSetJobAbstract dataPumpJob) {
        synchronized (dataPumpJobQueue) {
            // Clear queue
            dataPumpJobQueue.clear();
            dataPumpJobQueue.add(dataPumpJob);
        }
        new AbstractJob("Initiate data read") {
            {
                setUser(false);
            }
            @NotNull
            @Override
            protected IStatus run(@NotNull DBRProgressMonitor monitor) {
                if (dataPumpRunning.get()) {
                    // Retry later
                    schedule(50);
                } else {
                    synchronized (dataPumpJobQueue) {
                        if (dataPumpRunning.get()) {
                            schedule(50);
                        } else {
                            if (!dataPumpJobQueue.isEmpty()) {
                                ResultSetJobAbstract curJob = dataPumpJobQueue.getFirst();
                                dataPumpJobQueue.remove(curJob);
                                curJob.schedule();
                            }
                        }
                    }
                }
                return Status.OK_STATUS;
            }
        }.schedule();
    }

    void removeDataPump(ResultSetJobAbstract dataPumpJob) {
        synchronized (dataPumpJobQueue) {
            dataPumpJobQueue.remove(dataPumpJob);
            if (!dataPumpRunning.get()) {
                log.debug("Internal error: data read status is empty");
            }
            dataPumpRunning.set(false);
        }
        undoRedoManager.updateActions();
    }

    void releaseDataReadLock() {
        synchronized (dataPumpJobQueue) {
            if (!dataPumpRunning.get()) {
                log.debug("Internal error: data read status is empty");
            }
            dataPumpRunning.set(false);
        }
        undoRedoManager.updateActions();
    }

    boolean acquireDataReadLock() {
        synchronized (dataPumpJobQueue) {
            if (dataPumpRunning.get()) {
                return false;
            }
            dataPumpRunning.set(true);
        }
        undoRedoManager.updateActions();
        return true;
    }

    void clearCellEditHistory() {
        undoRedoManager.clear();
    }

    public void clearData(boolean clearMetaData)
    {
        fireResultSetRefresh();
        undoRedoManager.clear();
        this.model.releaseAllData();
        this.model.clearData();
        this.curRow = null;
        this.selectedRecords = new int[0];
        presentationManager.instances().forEach(IResultSetPresentation::clearMetaData);
        if (clearMetaData) {
            this.model.resetMetaData();
        }
    }

    @Override
    public boolean applyChanges(@Nullable DBRProgressMonitor monitor, @NotNull ResultSetSaveSettings settings)
    {
        DBPDataSource dataSource = getDataSource();
        if (dataSource == null) {
            return false;
        }
        if (getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_SET_CONFIRM_BEFORE_SAVE) ||
            dataSource.getContainer().getConnectionConfiguration().getConnectionType().isConfirmDataChange()
        ) {
            // Show script as confirmation
            ResultSetSaveReport saveReport = generateChangesReport();
            if (saveReport == null) {
                return false;
            }
            settings = UITask.run(() -> {
                SavePreviewDialog spd = new SavePreviewDialog(
                    this,
                    saveReport.isHasReferences() && saveReport.getDeletes() > 0,
                    saveReport);
                if (spd.open() == IDialogConstants.OK_ID) {
                    return spd.getSaveSettings();
                } else {
                    return null;
                }
            });
            if (settings == null) {
                return false;
            }
        }

        return saveChanges(monitor, settings, null);
    }

    /**
     * Saves changes to database
     *
     * @param monitor monitor. If null then save will be executed in async job
     * @param listener finish listener (may be null)
     */
    private boolean saveChanges(
        @Nullable final DBRProgressMonitor monitor,
        @NotNull ResultSetSaveSettings settings,
        @Nullable final DBDDataUpdateListener listener
    ) {
        if (!Boolean.TRUE.equals(UITask.run(() -> presentationManager.applyChanges(true)))) {
            return false;
        }
        try {
            final ResultSetPersister persister = createDataPersister(false);
            final DBDDataUpdateListener applyListener = success -> {
                if (listener != null) {
                    listener.onUpdate(success);
                }
                //fire selection change to update selection statistics in ResultSetStatListener
                fireResultSetSelectionChange(new SelectionChangedEvent(ResultSetViewer.this, getSelection()));
                boolean refreshAll = model.getSingleSource() instanceof DBSDataManipulator manipulator
                    && manipulator.isFeatureSupported(DBSDataManipulator.FEATURE_DATA_REFRESH_AFTER_UPDATE);
                if (success && refreshAll) {
                    // The save has already completed. A failed refresh must not reapply its mutations.
                    UIUtils.asyncExec(() -> {
                        if (!viewerPanel.isDisposed()) {
                            refreshAfterSavePending = true;
                            refreshAfterSaveIfVisible();
                        }
                    });
                } else if (success && getPreferenceStore().getBoolean(ResultSetPreferences.RS_EDIT_REFRESH_AFTER_UPDATE)) {
                    // Refresh updated rows
                    try {
                        persister.refreshInsertedRows();
                    } catch (Throwable e) {
                        log.error("Error refreshing rows after update", e);
                    }
                }
                if (success) {
                    UIUtils.syncExec(undoRedoManager::clear);
                }
                UIUtils.syncExec(() -> autoRefreshControl.scheduleAutoRefresh(!success));
            };


            return executeChanges(monitor, settings, persister, applyListener, false);
        } catch (DBException e) {
            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_apply_changes_title, ResultSetMessages.error_save_changes_message, e);
            return false;
        }
    }

    private boolean executeChanges(
        @Nullable DBRProgressMonitor monitor,
        @NotNull ResultSetSaveSettings settings,
        @NotNull ResultSetPersister persister,
        @Nullable DBDDataUpdateListener applyListener,
        boolean generateScript
    ) throws DBException {
        if (monitor == null) {
            try {
                UIUtils.runInProgressService(monitor1 -> {
                    try {
                        persister.prepareStatements(monitor1, settings);
                    } catch (DBException e) {
                        throw new InvocationTargetException(e);
                    }
                });
            } catch (InvocationTargetException e) {
                throw new DBException("Error preparing update statements", e.getTargetException());
            } catch (InterruptedException e) {
                return false;
            }
        } else {
            persister.prepareStatements(monitor, settings);
        }
        return persister.execute(monitor, generateScript, settings, applyListener);
    }

    @Override
    public void rejectChanges() {
        if (!isDirty()) {
            return;
        }
        UIUtils.syncExec(() -> presentationManager.instances().forEach(IResultSetPresentation::rejectChanges));

        //fire selection change to update selection statistics in ResultSetStatListener
        fireResultSetSelectionChange(new SelectionChangedEvent(ResultSetViewer.this, getSelection()));
        try {
            createDataPersister(true).rejectChanges();
            undoRedoManager.clear();
            if (model.getAllRows().isEmpty()) {
                curRow = null;
                selectedRecords = new int[0];
            }
        } catch (DBException e) {
            log.debug(e);
        }
    }

    @Nullable
    @Override
    public ResultSetSaveReport generateChangesReport() {
        try {
            return createDataPersister(false).generateReport();
        } catch (DBException e) {
            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_report_title, ResultSetMessages.error_report_message, e);
            return null;
        }
    }

    @NotNull
    @Override
    public List<DBEPersistAction> generateChangesScript(@NotNull DBRProgressMonitor monitor, @NotNull ResultSetSaveSettings settings) {
        try {
            ResultSetPersister persister = createDataPersister(false);
            executeChanges(monitor, settings, persister, null, true);
            return persister.getActions();
        } catch (DBException e) {
            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_generate_script_title, ResultSetMessages.error_save_changes_message, e);
            return Collections.emptyList();
        }
    }

    @NotNull
    private ResultSetPersister createDataPersister(boolean skipKeySearch)
        throws DBException
    {
//        if (!skipKeySearch && !model.isSingleSource()) {
//            throw new DBException("Can't save data for result set from multiple sources");
//        }
        boolean needPK = false;
        if (!skipKeySearch) {
            for (ResultSetRow row : model.getAllRows()) {
                if (row.getState() == ResultSetRow.STATE_REMOVED || (row.getState() == ResultSetRow.STATE_NORMAL && row.isChanged())) {
                    needPK = true;
                    break;
                }
            }
        }
        ResultSetPersister persister = new ResultSetPersister(this);
        if (needPK) {
            // If we have deleted or updated rows then check for unique identifier
            persister.checkEntityIdentifiers();
        }
        return persister;
    }

    @NotNull
    public ResultSetRow addNewRow(@NotNull RowPlacement placement, boolean copyCurrent, boolean updatePresentation) {
        if (!isInsertable()) {
            throw new IllegalStateException("Result set does not support row insertion");
        }
        final DBCExecutionContext executionContext = getExecutionContext();
        if (executionContext == null) {
            throw new IllegalStateException("Can't add/copy rows in disconnected results");
        }

        // Add new row
        // Copy cell values in new context
        try (DBCSession session = executionContext.openSession(new VoidProgressMonitor(), DBCExecutionPurpose.UTIL, ResultSetMessages.controls_resultset_viewer_add_new_row_context_name)) {

            final DBDAttributeBinding docAttribute = model.getDocumentAttribute();
            final DBDAttributeBinding[] attributes = model.getAttributes();

            final List<ResultSetRow> selectedRows = getSelectedRows();
            final int[][] partitionedSelectedRows;

            if (selectedRows.isEmpty()) {
                // No rows selected, use zero as the only row number
                partitionedSelectedRows = new int[][]{new int[]{0, 0}};
            } else {
                partitionedSelectedRows = groupConsecutiveRows(
                    selectedRows.stream()
                        .mapToInt(ResultSetRow::getVisualNumber)
                        .toArray()
                );
            }

            int partitionOffset = 0;

            for (final int[] partitionRange : partitionedSelectedRows) {
                final int partitionStart = partitionRange[0];
                final int partitionEnd = partitionRange[1];
                final int partitionLength = partitionEnd - partitionStart + 1;

                int srcRowIndex = partitionOffset + partitionStart;
                int newRowIndex = switch (placement) {
                    case BEFORE_SELECTION -> partitionOffset + partitionStart;
                    case AFTER_SELECTION -> partitionOffset + partitionStart + partitionLength;
                    case AT_END -> model.getRowCount();
                };

                if (newRowIndex > model.getRowCount()) {
                    // May happen if we insert "after" current row and there are no rows at all
                    newRowIndex = model.getRowCount();
                }

                for (int partitionIndex = partitionStart; partitionIndex <= partitionEnd; partitionIndex++) {
                    final Object[] cells;

                    if (docAttribute != null) {
                        cells = new Object[1];

                        if (copyCurrent && srcRowIndex >= 0 && srcRowIndex < model.getRowCount()) {
                            final Object[] origRow = model.getRowData(srcRowIndex);

                            try {
                                cells[0] = docAttribute.getValueHandler().getValueFromObject(session, docAttribute, origRow[0], true, false);
                            } catch (DBCException e) {
                                log.warn(e);
                            }
                        }
                        if (cells[0] == null) {
                            try {
                                cells[0] = docAttribute.getValueHandler().createNewValueObject(session, docAttribute.getAttribute());
                            } catch (DBCException e) {
                                log.warn(e);
                            }
                        }
                    } else {
                        cells = new Object[attributes.length];

                        if (copyCurrent && srcRowIndex >= 0 && srcRowIndex < model.getRowCount()) {
                            final Object[] origRow = model.getRowData(srcRowIndex);

                            for (int index = 0; index < attributes.length; index++) {
                                final DBDAttributeBinding metaAttr = attributes[index];

                                // Skip pseudo and autoincrement attributes
                                if (!metaAttr.isPseudoAttribute() && !metaAttr.isAutoGenerated()) {
                                    final DBSAttributeBase attribute = metaAttr.getAttribute();
                                    try {
                                        cells[index] = metaAttr.getValueHandler().getValueFromObject(session, attribute, origRow[index], true, false);
                                    } catch (DBCException e) {
                                        log.warn(e);
                                    }
                                }
                            }
                        }

                        // Fill leftover cells with null values, if needed
                        for (int index = 0; index < attributes.length; index++) {
                            final DBDAttributeBinding metaAttr = attributes[index];

                            // Skip non-null, pseudo and autoincrement attributes
                            if (cells[index] == null && !metaAttr.isPseudoAttribute() && !metaAttr.isAutoGenerated()) {
                                final DBSAttributeBase attribute = metaAttr.getAttribute();
                                try {
                                    cells[index] = metaAttr.getValueHandler().createNewValueObject(session, attribute);
                                } catch (DBCException e1) {
                                    log.warn(e1);
                                }
                            }
                        }
                    }

                    this.curRow = model.addNewRow(newRowIndex, cells);
                    this.selectedRecords = recordMode ? new int[]{newRowIndex} : selectedRowsIncludingNewRow(newRowIndex);

                    newRowIndex++;
                    srcRowIndex++;

                    if (placement == RowPlacement.BEFORE_SELECTION) {
                        // Need to account currently inserted row
                        srcRowIndex++;
                    }
                }

                partitionOffset += partitionLength;
            }
        }
        if (updatePresentation) {
            redrawData(false, true);
            updateEditControls();

            activePresentation.scrollToRow(IResultSetPresentation.RowPosition.CURRENT);
        }

        return curRow;
    }

    @Override
    public void preserveNewRows(int rowIndex, int rowCount) {
        if (rowCount <= 0) {
            return;
        }
        final DBCExecutionContext executionContext = getExecutionContext();
        if (executionContext == null) {
            throw new IllegalStateException("Can't add rows in disconnected results");
        }

        final DBDAttributeBinding docAttribute = model.getDocumentAttribute();
        final DBDAttributeBinding[] attributes = model.getAttributes();
        final List<Object[]> rows = new ArrayList<>(rowCount);
        try (DBCSession session = executionContext.openSession(
            new VoidProgressMonitor(),
            DBCExecutionPurpose.UTIL,
            ResultSetMessages.controls_resultset_viewer_add_new_row_context_name
        )) {
            for (int row = 0; row < rowCount; row++) {
                final Object[] cells = new Object[docAttribute == null ? attributes.length : 1];
                if (docAttribute != null) {
                    try {
                        cells[0] = docAttribute.getValueHandler().createNewValueObject(session, docAttribute.getAttribute());
                    } catch (DBCException e) {
                        log.warn(e);
                    }
                } else {
                    for (int index = 0; index < attributes.length; index++) {
                        final DBDAttributeBinding metaAttr = attributes[index];
                        if (!metaAttr.isPseudoAttribute() && !metaAttr.isAutoGenerated()) {
                            try {
                                cells[index] = metaAttr.getValueHandler().createNewValueObject(session, metaAttr.getAttribute());
                            } catch (DBCException e) {
                                log.warn(e);
                            }
                        }
                    }
                }
                rows.add(cells);
            }
        }

        List<ResultSetRow> newRows = model.preserveNewRows(rowIndex, rows);
        this.curRow = newRows.getLast();
        if (recordMode) {
            this.selectedRecords = new int[]{this.curRow.getVisualNumber()};
        } else {
            int[] updatedSelection = Arrays.copyOf(this.selectedRecords, this.selectedRecords.length + rowCount);
            for (int i = 0; i < this.selectedRecords.length; i++) {
                if (updatedSelection[i] >= rowIndex) {
                    updatedSelection[i] += rowCount;
                }
            }
            for (int i = 0; i < rowCount; i++) {
                updatedSelection[this.selectedRecords.length + i] = rowIndex + i;
            }
            Arrays.sort(updatedSelection);
            this.selectedRecords = updatedSelection;
        }
    }

    private int[] selectedRowsIncludingNewRow(int newRowIndex) {
        int[] correctedSelectedRowsIndexes = Arrays.copyOf(this.selectedRecords, this.selectedRecords.length);
        for (int i = 0; i < correctedSelectedRowsIndexes.length; i++) {
            if (correctedSelectedRowsIndexes[i] >= newRowIndex) {
                correctedSelectedRowsIndexes[i]++;
            }
        }
        int[] updatedSelectedRows = ArrayUtils.add(correctedSelectedRowsIndexes, newRowIndex);
        Arrays.sort(updatedSelectedRows);
        return updatedSelectedRows;
    }

    @Override
    public void copyRowValues(boolean fromRowAbove, boolean updatePresentation) {
        final DBCExecutionContext context = getExecutionContext();
        if (context == null) {
            throw new IllegalStateException("Can't fill rows in disconnected results");
        }

        final DBDAttributeBinding docAttribute = model.getDocumentAttribute();
        final List<ResultSetRow> selectedRows = getSelectedRows();
        final List<DBDAttributeBinding> selectedAttributes = getSelection().getSelectedAttributes();
        final int[][] partitionedSelectedRows = groupConsecutiveRows(
            selectedRows.stream()
                .mapToInt(ResultSetRow::getVisualNumber)
                .toArray()
        );

        try (DBCSession session = context.openSession(new VoidProgressMonitor(), DBCExecutionPurpose.UTIL, ResultSetMessages.controls_resultset_viewer_add_new_row_context_name)) {
            for (int[] partitionRange : partitionedSelectedRows) {
                final int partitionStart = partitionRange[0];
                final int partitionEnd = partitionRange[1];
                final int sourceRowIndex;

                if (partitionStart == partitionEnd) {
                    // Single row in partition, copy values from row above/below this partition
                    sourceRowIndex = partitionStart + (fromRowAbove ? -1 : 1);
                } else {
                    // Multiple rows in partition, copy values from first/last row of this partition
                    sourceRowIndex = fromRowAbove ? partitionStart : partitionEnd;
                }

                if (sourceRowIndex < 0 || sourceRowIndex >= model.getRowCount()) {
                    break;
                }

                final ResultSetRow sourceRow = model.getRow(sourceRowIndex);

                for (int partitionIndex = partitionStart; partitionIndex <= partitionEnd; partitionIndex++) {
                    if (partitionIndex == sourceRowIndex) {
                        // We don't to override source row
                        continue;
                    }

                    final ResultSetRow targetRow = model.getRow(partitionIndex);

                    if (docAttribute != null) {
                        try {
                            final Object sourceValue = docAttribute.getValueHandler().getValueFromObject(
                                session,
                                docAttribute,
                                model.getCellValue(new ResultSetCellLocation(docAttribute, sourceRow)),
                                true,
                                false
                            );
                            final ResultSetValueController controller = new ResultSetValueController(
                                this,
                                new ResultSetCellLocation(docAttribute, targetRow, null, null),
                                IValueController.EditType.NONE,
                                null
                            );
                            controller.updateValue(sourceValue, false);
                        } catch (DBCException e) {
                            log.error("Can't extract document value", e);
                        }
                    } else {
                        for (final DBDAttributeBinding metaAttr : selectedAttributes) {
                            if (!metaAttr.isPseudoAttribute() && !metaAttr.isAutoGenerated()) {
                                final DBSAttributeBase attribute = metaAttr.getAttribute();
                                try {
                                    final Object sourceValue = metaAttr.getValueHandler().getValueFromObject(
                                        session,
                                        attribute,
                                        model.getCellValue(new ResultSetCellLocation(metaAttr, sourceRow)),
                                        true,
                                        false
                                    );
                                    final ResultSetValueController controller = new ResultSetValueController(
                                        this,
                                        new ResultSetCellLocation(metaAttr, targetRow),
                                        IValueController.EditType.NONE,
                                        null
                                    );
                                    controller.updateValue(sourceValue, false);
                                } catch (DBCException e) {
                                    log.error("Can't extract cell value", e);
                                }
                            }
                        }
                    }
                }
            }
        }
        if (updatePresentation) {
            redrawData(false, true);
            updateEditControls();
        }
    }

    /**
     * Performs grouping of a continuous indexes.
     *
     * <h3>Example</h3>
     *
     * <pre>
     * {1} &rArr; {[1..1)}
     * {1, 2, 3, 4, 5, 6, 7} &rArr; {[1..7)}
     * {1, 2, 4, 6, 7, 8, 9} &rArr; {[1..2), [4..4), [6..9)}
     * </pre>
     *
     * @param indexes the indexes to group
     * @return grouped indexes
     */
    @NotNull
    private static int[][] groupConsecutiveRows(@NotNull int[] indexes) {
        final List<int[]> ranges = new ArrayList<>();
        for (int index = 1, start = 0, length = indexes.length; index <= length; index++) {
            if (index == length || indexes[index - 1] != indexes[index] - 1) {
                ranges.add(new int[]{indexes[start], indexes[index - 1]});
                start = index;
            }
        }
        return ranges.toArray(new int[0][]);
    }

    public void deleteSelectedRows()
    {
        Set<ResultSetRow> rowsToDelete = new LinkedHashSet<>();
        if (recordMode) {
            rowsToDelete.add(curRow);
        } else {
            IResultSetSelection selection = getSelection();
            if (!selection.isEmpty()) {
                rowsToDelete.addAll(selection.getSelectedRows());
            }
        }
        if (rowsToDelete.isEmpty()) {
            return;
        }
        if (!isDeletable() && (!isInsertable() || rowsToDelete.stream().anyMatch(row -> row.getState() != ResultSetRow.STATE_ADDED))) {
            return;
        }

        undoRedoManager.clear();

        int rowsRemoved = 0;
        int lastRowNum = -1;
        for (ResultSetRow row : rowsToDelete) {
            if (model.deleteRow(row)) {
                rowsRemoved++;
            }
            lastRowNum = row.getVisualNumber();
        }
        redrawData(false, rowsRemoved > 0);
        // Move one row down (if we are in grid mode)
        if (!recordMode && lastRowNum < model.getRowCount() - 1 && rowsRemoved == 0) {
            activePresentation.scrollToRow(IResultSetPresentation.RowPosition.NEXT);
        } else {
            activePresentation.scrollToRow(IResultSetPresentation.RowPosition.CURRENT);
        }
    }

    //////////////////////////////////
    // Virtual identifier management

    @Nullable
    public DBDRowIdentifier getVirtualEntityIdentifier()
    {
        if (model.getVisibleAttributeCount() == 0) {
            return null;
        }
        DBDRowIdentifier rowIdentifier = model.getVisibleAttribute(0).getRowIdentifier();
        DBSEntityConstraint identifier = rowIdentifier == null ? null : rowIdentifier.getUniqueKey();
        if (identifier instanceof DBVEntityConstraint) {
            return rowIdentifier;
        } else {
            return null;
        }
    }

    public boolean editEntityIdentifier() {
        EditVirtualEntityDialog dialog = new EditVirtualEntityDialog(
            ResultSetViewer.this, model.getSingleSource(), model.getVirtualEntity(true));
        dialog.setInitPage(EditVirtualEntityDialog.InitPage.UNIQUE_KEY);
        return dialog.open() == IDialogConstants.OK_ID;
    }

    public void clearEntityIdentifier()
    {
        DBVEntity vEntity = model.getVirtualEntity(false);
        if (vEntity != null) {
            DBVEntityConstraint vConstraint = vEntity.getBestIdentifier();
            if (vConstraint != null) {
                vConstraint.setAttributes(Collections.emptyList());
            }

            DBDAttributeBinding firstAttribute = model.getVisibleAttribute(0);
            DBDRowIdentifier rowIdentifier = firstAttribute.getRowIdentifier();
            if (rowIdentifier != null && rowIdentifier.getUniqueKey() == vConstraint) {
                rowIdentifier.clearAttributes();
            }

            persistConfig();
        }
    }

    @NotNull
    private IResultSetListener[] getListenersCopy() {
        IResultSetListener[] listenersCopy;
        synchronized (listeners) {
            if (listeners.isEmpty()) {
                return EMPTY_LISTENERS;
            }
            listenersCopy = listeners.toArray(new IResultSetListener[0]);
        }
        return listenersCopy;
    }

    private void fireResultSetRefresh() {
        UIUtils.syncExec(() -> {
            for (IResultSetListener listener : getListenersCopy()) {
                listener.onResultSetRefresh();
            }
        });
    }

    void fireResultSetChange() {
        undoRedoManager.updateActions();
        for (IResultSetListener listener : getListenersCopy()) {
            listener.handleResultSetChange();
        }
    }

    private void fireResultSetLoad() {
        for (IResultSetListener listener : getListenersCopy()) {
            listener.handleResultSetLoad();
        }
    }

    public void fireResultSetSelectionChange(SelectionChangedEvent event) {
        for (IResultSetListener listener : getListenersCopy()) {
            listener.handleResultSetSelectionChange(event);
        }
    }

    private void fireResultSetModelPrepared() {
        for (IResultSetListener listener : getListenersCopy()) {
            listener.onModelPrepared();
        }
    }

    private void fireQueryExecuted(String query, StatResultSet statistics, String errorMessage) {
        for (IResultSetListener listener : getListenersCopy()) {
            listener.onQueryExecuted(query, statistics, errorMessage);
        }
    }

    private static class SimpleFilterManager implements IResultSetFilterManager {
        private final Map<String, List<QMQueryFilter>> filterHistory = new HashMap<>();

        @NotNull
        @Override
        public Collection<QMQueryFilter> getQueryFilterHistory(@Nullable DBCExecutionContext context, @NotNull String query) {
            var filters = filterHistory.get(query);
            if (filters != null) {
                return List.copyOf(filters);
            }
            return List.of();
        }

        @Override
        public void saveQueryFilterValue(@Nullable DBCExecutionContext context, @NotNull QMQueryFilter filter) {
            var filters = filterHistory.computeIfAbsent(filter.query(), k -> new ArrayList<>());
            filters.add(filter);
        }

        @Override
        public void deleteQueryFilterValue(@Nullable DBCExecutionContext context, @NotNull QMQueryFilter filter) {
            var filters = filterHistory.get(filter.query());
            if (filters != null) {
                filters.add(filter);
            }
        }

        @Override
        public void useQueryFilter(@NotNull DBCExecutionContext context, @NotNull QMQueryFilter filter) throws DBException {
            var filters = filterHistory.get(filter.query());
            if (filters != null && filters.remove(filter)) {
                filters.add(new QMQueryFilter(
                    filter.query(),
                    filter.text(),
                    filter.title(),
                    Instant.now(),
                    filter.useCount() + 1
                ));
                return;
            }
            throw new DBException("Filter not found in history");
        }

        @Override
        public boolean isPersistent() {
            return false;
        }
    }

    private class EmptySelection extends StructuredSelection implements IResultSetSelection {
        @NotNull
        @Override
        public IResultSetController getController() {
            return ResultSetViewer.this;
        }

        @NotNull
        @Override
        public List<DBDAttributeBinding> getSelectedAttributes() {
            return Collections.emptyList();
        }

        @NotNull
        @Override
        public List<ResultSetRow> getSelectedRows() {
            return Collections.emptyList();
        }

        @Override
        public DBDAttributeBinding getElementAttribute(Object element) {
            return null;
        }

        @Override
        public ResultSetRow getElementRow(Object element) {
            return null;
        }

    }

    public static class PanelsMenuContributor extends CompoundContributionItem
    {
        @Override
        protected IContributionItem[] getContributionItems() {
            final ResultSetViewer rsv = (ResultSetViewer) ResultSetHandlerMain.getActiveResultSet(
                UIUtils.getActiveWorkbenchWindow().getActivePage().getActivePart());
            if (rsv == null) {
                return new IContributionItem[0];
            }
            List<IContributionItem> items = rsv.fillPanelsMenu();
            return items.toArray(new IContributionItem[0]);
        }
    }

    private class ConfigAction extends Action {
        ConfigAction()
        {
            super(ResultSetMessages.controls_resultset_viewer_action_options);
            setImageDescriptor(DBeaverIcons.getImageDescriptor(UIIcon.CONFIGURATION));
        }

        @Override
        public void runWithEvent(Event event)
        {
            UIUtils.showPreferencesFor(
                getControl().getShell(),
                ResultSetViewer.this,
                PrefPageResultSetMain.PAGE_ID);
        }

    }

    private static class ToggleFilterPanelAction extends Action {
        private final ResultSetViewer resultSetViewer;

        ToggleFilterPanelAction(@NotNull ResultSetViewer resultSetViewer) {
            super(ResultSetMessages.controls_resultset_viewer_action_show_filter_panel, Action.AS_CHECK_BOX);
            this.resultSetViewer = resultSetViewer;
        }

        @Override
        public boolean isChecked() {
            return resultSetViewer.getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_SET_SHOW_FILTER_PANEL);
        }

        @Override
        public void run() {
            DBPPreferenceStore preferenceStore = resultSetViewer.getPreferenceStore();
            preferenceStore.setValue(
                ResultSetPreferences.RESULT_SET_SHOW_FILTER_PANEL,
                !preferenceStore.getBoolean(ResultSetPreferences.RESULT_SET_SHOW_FILTER_PANEL));
            PrefUtils.savePreferenceStore(preferenceStore);
            resultSetViewer.updateFilterPanelVisibility();
        }
    }

    class HistoryStateItem {
        private static final int HISTORY_STATE_ITEM_MAXIMAL_LENGTH = 50;

        DBSDataContainer dataContainer;
        DBDDataFilter filter;
        int rowNumber;

        HistoryStateItem(DBSDataContainer dataContainer, @Nullable DBDDataFilter filter, int rowNumber) {
            this.dataContainer = dataContainer;
            this.filter = filter;
            this.rowNumber = rowNumber;
        }

        String describeState() {
            DBCExecutionContext context = getExecutionContext();
            String desc = dataContainer.getName();
            if (context != null && filter != null && filter.hasConditions()) {
                try {
                    StringBuilder condBuffer = new StringBuilder();
                    SQLUtils.appendConditionString(filter, context.getDataSource(), null, condBuffer, true);
                    desc += " [" + condBuffer + "]";
                } catch (DBException e) {
                    log.error("Can't describe filter condition", e);
                }
            }
            if (desc != null && desc.length() > HISTORY_STATE_ITEM_MAXIMAL_LENGTH) {
                desc = desc.substring(0, HISTORY_STATE_ITEM_MAXIMAL_LENGTH) + "...";
            }
            return desc;
        }
    }

    static final class PresentationSettings {
        PresentationSettings() {
        }

        final Set<String> enabledPanelIds = new LinkedHashSet<>();
        String activePanelId;
        int panelRatio;
        boolean panelsVisible;
        boolean verticalLayout;
    }

    private static class PanelInfo {
        private ResultSetPanelDescriptor descriptor;
        private final IResultSetPanel panel;
        private ToolBarManager actionToolBar;

        public PanelInfo(ResultSetPanelDescriptor descriptor, IResultSetPanel panel) {
            this.descriptor = descriptor;
            this.panel = panel;
        }
    }

    private class ResultSetDataPumpJob extends ResultSetJobDataRead {
        private final int focusRow;
        private final boolean saveHistory;
        private final boolean scroll;
        private final Map<IStatefulControl, Object> presentationState;
        private final Runnable finalizer;

        ResultSetDataPumpJob(
            @NotNull DBSDataContainer dataContainer,
            @NotNull ResultSetExecutionSource executionSource,
            @NotNull DBCExecutionContext executionContext,
            @NotNull Composite progressControl,
            int focusRow,
            boolean saveHistory,
            boolean scroll,
            @Nullable Runnable finalizer)
        {
            super(dataContainer, executionSource, executionContext, progressControl);
            this.focusRow = focusRow;
            this.saveHistory = saveHistory;
            this.scroll = scroll;
            this.finalizer = finalizer;
            this.presentationState = savePresentationState();
        }

        @Override
        public String toString() {
            return "ResultSetDataPumpJob: " + getName();
        }

        @NotNull
        @Override
        protected IStatus run(@NotNull DBRProgressMonitor monitor) {
            if (!acquireDataReadLock()) {
                // Must run finalizer in any case
                if (finalizer != null) {
                    finalizer.run();
                }
                return Status.CANCEL_STATUS;
            }
            beforeDataRead();
            try {
                return super.run(monitor);
            } finally {
                afterDataRead();
                releaseDataReadLock();
            }
        }

        @Override
        public void forceDataReadCancel(Throwable error) {
            setError(error);
            afterDataRead();

            final DBSDataContainer dataContainer = executionSource.getDataContainer();
            if (dataContainer instanceof IQueryExecuteController) {
                ((IQueryExecuteController) dataContainer).forceDataReadCancel(error);
            }
        }

        private void beforeDataRead() {
            dataReceiver.setFocusRow(focusRow);
            // Set explicit target container
            dataReceiver.setTargetDataContainer(executionSource.getDataContainer());

            model.setUpdateInProgress(this);
            model.setStatistics(null);
            if (filtersPanel != null) {
                UIUtils.asyncExec(() -> {
                    filtersPanel.enableFilters(false);
                    getAutoRefresh().enableControls(false);
                });
            }
        }

        private void afterDataRead() {
            UIUtils.syncExec(this::updateResultsInUI);
        }

        private void updateResultsInUI() {
            final Throwable error = getError();
            if (getStatistics() != null) {
                model.setStatistics(getStatistics());
            }
            try {
                final DBSDataContainer dataContainer = executionSource.getDataContainer();
                final Control control1 = getControl();
                if (control1.isDisposed()) {
                    return;
                }
                model.setUpdateInProgress(null);

                // update history. Do it first otherwise we are in the incorrect state (getDatacontainer() may return wrong value)
                if (saveHistory && error == null) {
                    setNewState(dataContainer, executionSource.getUseDataFilter());
                }

                boolean panelUpdated = false;
                final boolean metadataChanged = !scroll && model.isMetadataChanged();
                if (error != null) {
                    String errorMessage = error.getMessage();
                    setStatus(errorMessage, DBPMessageType.ERROR);

                    String sqlText;
                    SQLScriptElement query = null;
                    if (dataContainer instanceof SQLQueryContainer) {
                        query = ((SQLQueryContainer) dataContainer).getQuery();
                    }

                    if (error instanceof DBSQLException) {
                        sqlText = ((DBSQLException) error).getSqlQuery();
                    } else if (query != null) {
                        sqlText = query.getText();
                    } else {
                        sqlText = getActiveQueryText();
                    }

                    if (CommonUtils.isNotEmpty(errorMessage) && query instanceof SQLQuery) {
                        String extraErrorMessage = ((SQLQuery) query).getExtraErrorMessage();
                        if (CommonUtils.isNotEmpty(extraErrorMessage)) {
                            errorMessage = errorMessage + System.lineSeparator() + extraErrorMessage;
                        }
                    }

                    if (getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_SET_SHOW_ERRORS_IN_DIALOG)) {
                        DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_execute_query_title, ResultSetMessages.error_execute_query_message, error);
                    } else {
                        if (CommonUtils.isEmpty(errorMessage)) {
                            if (error.getCause() instanceof InterruptedException) {
                                errorMessage = "Query execution was interrupted";
                            } else {
                                errorMessage = "Error executing query";
                            }
                        }
                        showErrorPresentation(sqlText, errorMessage, error);
                        log.error(errorMessage, error);
                    }
                } else {
                    if (!metadataChanged) {
                        // Seems to be refresh
                        // Restore original position
                        restorePresentationState(presentationState);
                    }
                    /*
                    We allow zero length row list for the situations when we load new an empty resultSet and the last resultSet
                    wasn't empty. Previously we didn't update the selected row count which caused a problem described in #15767
                    Now we call the ResultSetStatListener even if the resultSet is empty.
                     */
                    if (focusRow >= 0 && (focusRow < model.getRowCount() || model.getRowCount() == 0) && model.getVisibleAttributeCount() > 0) {
                        if (getCurrentRow() == null && model.getRowCount() > 0) {
                            setCurrentRow(getModel().getRow(focusRow));
                        }
                        if (getActivePresentation().getCurrentAttribute() == null || model.getRowCount() == 0) {
                            getActivePresentation().setCurrentAttribute(model.getVisibleAttribute(0));
                        }
                    }
                }
                activePresentation.updateValueView();

                if (!scroll) {
                    final DBDDataFilter dataFilter = executionSource.getDataFilter();
                    if (dataFilter != null) {
                        boolean visibilityChanged = !model.getDataFilter().equalVisibility(dataFilter);
                        model.updateDataFilter(dataFilter, true);
                        // New data filter may have different columns visibility
                        redrawData(visibilityChanged, false);
                    }
                }
                if (!panelUpdated) {
                    updatePanelsContent(true);
                }
                if (getStatistics() == null || !getStatistics().isEmpty()) {
                    if (error == null) {
                        // Update status (update execution statistics)
                        updateStatusMessage();
                    }
                    try {
                        fireResultSetLoad();
                    } catch (Throwable e) {
                        log.debug("Error handling resulset load", e);
                    }
                }
                UIUtils.asyncExec(() -> {
                    if (getControl().isDisposed()) {
                        return;
                    }
                    updateFiltersText(true);
                    updateToolbar();
                });

                // auto-refresh
                autoRefreshControl.scheduleAutoRefresh(error != null);
            } finally {
                if (finalizer != null) {
                    try {
                        finalizer.run();
                    } catch (Throwable e) {
                        log.error(e);
                    }
                }
            }
        }
    }

}
