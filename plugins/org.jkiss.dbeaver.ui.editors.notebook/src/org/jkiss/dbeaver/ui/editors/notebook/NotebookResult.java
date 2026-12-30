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
package org.jkiss.dbeaver.ui.editors.notebook;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.jface.dialogs.DialogSettings;
import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jface.text.Document;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StackLayout;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourcePermission;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.DBDDataFilter;
import org.jkiss.dbeaver.model.data.resultset.DBCSmartTransactionManager;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.exec.DBCStatistics;
import org.jkiss.dbeaver.model.impl.local.StatResultSet;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLQuery;
import org.jkiss.dbeaver.model.sql.SQLQueryType;
import org.jkiss.dbeaver.model.sql.SQLScriptContext;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.sql.data.SQLQueryDataContainer;
import org.jkiss.dbeaver.model.sql.parser.SQLParserContext;
import org.jkiss.dbeaver.model.sql.parser.SQLRuleManager;
import org.jkiss.dbeaver.model.sql.parser.SQLScriptParser;
import org.jkiss.dbeaver.model.sql.parser.SQLSemanticProcessor;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.lightgrid.LightGrid;
import org.jkiss.dbeaver.ui.controls.resultset.IResultSetContainer;
import org.jkiss.dbeaver.ui.controls.resultset.IResultSetDecorator;
import org.jkiss.dbeaver.ui.controls.resultset.QueryResultsDecorator;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetListenerAdapter;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetViewer;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.editors.notebook.messages.NotebookMessages;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorParametersProvider;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorUtils;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.io.IOException;
import java.io.Writer;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;

final class NotebookResult extends Composite implements IResultSetContainer, DBCSmartTransactionManager {
    private static final Log log = Log.getLog(NotebookResult.class);
    private static final int VISIBLE_ROWS = 6;
    private static final int MAX_HEIGHT = 1200;

    private static final Pattern METADATA_QUERY = Pattern.compile(
        "(?i)^(?:SHOW|DESCRIBE|DESC)\\s+|^EXPLAIN\\s+(?:QUERY\\s+PLAN\\s+)?SELECT\\b"
    );
    private static final Pattern SQLITE_METADATA = Pattern.compile(
        "(?i)^PRAGMA\\s+(?:\\w+\\s*\\.\\s*)?(?:table_x?info|index_x?info|index_list|foreign_key_list|database_list|table_list)\\b"
    );

    private final JupyterNotebookEditor host;
    private final NotebookCell cell;
    private final Button run;
    private final Composite header;
    private final StackLayout headerLayout = new StackLayout();
    private final Label status;
    private Composite tools;
    private final IntConsumer heightChanged;
    private int manualHeight = SWT.DEFAULT;
    private boolean resizePending;
    private Canvas grip;
    private Integer dragOffset;

    private DBCExecutionContext context;
    private SQLQueryDataContainer data;
    private ResultSetViewer viewer;

    NotebookResult(
        @NotNull Composite parent,
        @NotNull JupyterNotebookEditor host,
        @NotNull NotebookCell cell,
        @NotNull IntConsumer heightChanged
    ) {
        super(parent, SWT.NONE);
        this.host = host;
        this.cell = cell;
        var layout = new GridLayout(2, false);
        layout.marginWidth = 0;
        layout.marginHeight = 0;
        setLayout(layout);
        run = UIUtils.createPushButton(this, NotebookMessages.run, DBeaverIcons.getImage(UIIcon.SQL_EXECUTE));
        this.heightChanged = heightChanged;
        header = new Composite(this, SWT.NONE);
        header.setLayout(headerLayout);
        var size = new GridData(SWT.FILL, SWT.CENTER, true, false);
        size.widthHint = 0;
        header.setLayoutData(size);
        header.addListener(SWT.Resize, event -> scheduleResize());
        status = new Label(UIUtils.createPlaceholder(header, 1), SWT.NONE);
        status.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, true));
        headerLayout.topControl = status.getParent();
        run.addListener(SWT.Selection, event -> {
            // On macOS the previous grid may still have focus when its run button is clicked.
            run.setFocus();
            runSQL();
        });
    }

    void runSQL() {
        if (!run.getEnabled() || cell.source().isBlank() || viewer != null && viewer.isRefreshInProgress()) {
            return;
        }
        if (!host.confirmResultChanges(cell)) {
            return;
        }
        // Keep the cell's height until the next result is known. A temporary collapse at the
        // bottom of the notebook would make the scroller clamp its origin to the shorter page.
        disposeResultControls();
        var selected = host.selectedConnection();
        if (selected == null) {
            showStatusOnly(NotebookMessages.connection, true);
            return;
        }
        String sql = cell.source();
        if (selected.isConnected()) {
            execute(selected, sql);
            return;
        }
        run.setEnabled(false);
        setStatus(selected.getName() + "  …", false);
        host.connect(selected, result -> {
            if (isDisposed()) {
                return;
            }
            run.setEnabled(true);
            if (result.matches(IStatus.CANCEL) || host.selectedConnection() != selected
                || !host.cells().contains(cell) || !cell.source().equals(sql)) {
                showStatusOnly("", false);
            } else if (!result.isOK()) {
                showStatusOnly(result.getMessage(), true);
            } else {
                execute(selected, sql);
            }
        });
    }

    private void execute(@NotNull DBPDataSourceContainer selected, @NotNull String sql) {
        var execution = host.getExecutionContext();
        if (execution == null) {
            showStatusOnly(SQLEditorMessages.editors_sql_error_cant_obtain_session, true);
            return;
        }
        if (!selected.hasModifyPermission(DBPDataSourcePermission.PERMISSION_EXECUTE_SCRIPTS)) {
            showStatusOnly(SQLEditorMessages.editors_sql_error_cant_execute_permissions_query_message, true);
            return;
        }
        var source = execution.getDataSource();
        var syntax = "sqlite".equals(source.getSQLDialect().getDialectId()) ? new SQLiteSyntax() : new SQLSyntaxManager();
        syntax.init(source.getSQLDialect(), selected.getPreferenceStore());
        var query = parseStatement(source, syntax, sql);
        if (query == null) {
            return;
        }
        context = execution;
        var script = new SQLScriptContext(null, this, null, Writer.nullWriter(), new SQLEditorParametersProvider(host.getSite()));
        var parameters = query.getParameters();
        if (parameters != null && !parameters.isEmpty()) {
            // Bind before creating a viewer. Cancel and Ignore must never send unbound values to the driver.
            run.setEnabled(false);
            boolean accepted;
            try {
                accepted = script.fillQueryParameters(query, () -> null, false);
            } finally {
                if (!isDisposed()) {
                    run.setEnabled(true);
                }
            }
            if (isDisposed()) {
                return;
            }
            if (!accepted || host.selectedConnection() != selected || !execution.isConnected() ||
                !host.cells().contains(cell) || !cell.source().equals(sql)) {
                showStatusOnly("", false);
                return;
            }
            if (script.isIgnoreParameters() || parameters.stream().anyMatch(p -> p.getValue() == null || p.getValue().isBlank())) {
                showStatusOnly(NotebookMessages.missingParameter, true);
                return;
            }
            // Values can be SQL expressions. Revalidate the final statement and its permissions.
            var bound = parseStatement(source, syntax, query.getText());
            if (bound == null) {
                return;
            }
            if (bound.getParameters() == null || bound.getParameters().isEmpty()) {
                query = bound;
            } else if (bound.getParameters().stream().anyMatch(p -> !p.isNativeBinding())) {
                showStatusOnly(NotebookMessages.missingParameter, true);
                return;
            }
        }
        boolean readQuery = query.getType() == SQLQueryType.SELECT && !query.isModifying();
        if (selected.isConnectionReadOnly() && !readQuery && !isMetadataRead(query, syntax)) {
            showStatusOnly(SQLEditorMessages.editors_sql_error_cant_execute_readonly_query_message, true);
            return;
        }
        var type = selected.getConnectionConfiguration().getConnectionType();
        boolean confirmConnection = type.isConfirmExecute() && !SQLSemanticProcessor.isSelectQuery(source.getSQLDialect(), query.getText());
        if (!readQuery || confirmConnection) {
            run.setEnabled(false);
            boolean confirmed;
            try {
                confirmed = SQLEditor.confirmDangerousQuery(getShell(), syntax, query)
                    && !isDisposed() && (!confirmConnection || SQLEditorUtils.confirmQueryExecution(type, query));
            } finally {
                if (!isDisposed()) {
                    run.setEnabled(true);
                }
            }
            if (isDisposed()) {
                return;
            }
            if (!confirmed || host.selectedConnection() != selected || !execution.isConnected() ||
                !host.cells().contains(cell) || !cell.source().equals(sql)) {
                showStatusOnly("", false);
                return;
            }
        }
        data = readQuery
            ? new SQLQueryDataContainer(this, query, script, log)
            : new NotebookStatement(this, query, script);
        String name = selected.getName();
        setStatus(name + "  …", false);
        loadResult(name);
    }

    private static boolean isMetadataRead(@NotNull SQLQuery query, @NotNull SQLSyntaxManager syntax) {
        if (query.getType() != SQLQueryType.UNKNOWN || query.isMutatingStatement()) {
            return false;
        }
        // Metadata reads and writes such as PRAGMA user_version = 1 can both be UNKNOWN.
        // Only allow known read forms, never arbitrary unclassified SQL.
        String sql = SQLUtils.stripComments(syntax.getDialect(), query.getText()).stripLeading();
        return METADATA_QUERY.matcher(sql).find() || syntax instanceof SQLiteSyntax && SQLITE_METADATA.matcher(sql).find();
    }

    @Nullable
    private SQLQuery parseStatement(@NotNull DBPDataSource source, @NotNull SQLSyntaxManager syntax, @NotNull String sql) {
        var rules = new SQLRuleManager(syntax);
        rules.loadRules(source, false);
        var parser = new SQLParserContext(source, syntax, rules, new Document(sql));
        var statements = SQLScriptParser.extractScriptQueries(parser, 0, sql.length(), true, false, true);
        if (statements.size() == 1 && statements.getFirst() instanceof SQLQuery query) {
            return query;
        }
        showStatusOnly(NotebookMessages.singleStatement, true);
        return null;
    }

    // SQLite silently substitutes NULL for unbound markers, even with anonymous parameters disabled.
    private static final class SQLiteSyntax extends SQLSyntaxManager {
        @Override
        public boolean isParametersEnabled() {
            return true;
        }

        @Override
        public boolean isAnonymousParametersEnabled() {
            return true;
        }

        @Override
        public char getAnonymousParameterMark() {
            return '?';
        }

        @NotNull
        @Override
        public String[] getNamedParameterPrefixes() {
            return new String[] {":", "@", "$", "?"};
        }
    }

    private void disposeResultControls() {
        if (viewer != null) {
            viewer.getControl().dispose();
            viewer = null;
            headerLayout.topControl = status.getParent();
            tools.dispose();
            tools = null;
            header.layout(true, true);
        }
        if (grip != null) {
            grip.dispose();
            grip = null;
            dragOffset = null;
        }
    }

    private void showStatusOnly(@NotNull String text, boolean error) {
        setStatus(text, error);
        if (((GridData) getLayoutData()).heightHint != SWT.DEFAULT) {
            heightChanged.accept(SWT.DEFAULT);
        }
    }

    private void loadResult(@NotNull String name) {
        // The replacement stays outside the layout until its rows are available.
        tools = UIUtils.createPlaceholder(header, 1);
        tools.setVisible(false);
        var loaded = new ResultSetViewer(this, host.getSite(), this);
        viewer = loaded;
        loaded.getControl().addDisposeListener(event -> host.resultDisposed(cell, loaded));
        var grid = new GridData(SWT.FILL, SWT.FILL, true, true, 2, 1);
        grid.exclude = true;
        loaded.getControl().setLayoutData(grid);
        loaded.getControl().setVisible(false);
        loaded.getControl().addListener(SWT.Resize, event -> scheduleResize());
        NotebookTheme.onChange(loaded.getControl(), this::scheduleResize);
        loaded.addListener(new ResultSetListenerAdapter() {
            private String error;
            private Control presentation;

            @Override
            public void handleResultSetChange() {
                if (host.resultChanged(cell, loaded) && grip != null) {
                    updateResultStatus(name);
                }
                var control = loaded.getActivePresentation().getControl();
                if (presentation != control) {
                    presentation = control;
                    scheduleResize();
                }
            }

            @Override
            public void onQueryExecuted(@NotNull String sql, @Nullable StatResultSet statistics, @Nullable String message) {
                error = message;
            }

            @Override
            public void handleResultSetLoad() {
                // Let the viewer finish its own load callbacks before disposing it.
                getDisplay().asyncExec(() -> {
                    if (isDisposed() || viewer != loaded) {
                        return;
                    }
                    if (grip == null) {
                        showResult(name, grid, error);
                        // Keep the saved output until its replacement has a height to avoid a scroll jump.
                        host.notebook().hideSavedOutput(cell);
                    } else {
                        // A filter can leave zero matches. Keep its editor available to clear it.
                        updateResult(name);
                    }
                });
            }
        });
        loaded.refresh();
    }

    private void showResult(@NotNull String name, @NotNull GridData grid, @Nullable String error) {
        var model = viewer.getModel();
        var statistics = model.getStatistics();
        if (error == null && statistics != null && model.getRowCount() > 0) {
            grid.exclude = false;
            viewer.getControl().setVisible(true);
            grip = createResizeGrip();
            updateResult(name);
        } else {
            disposeResultControls();
            if (error != null || statistics == null) {
                showStatusOnly(error == null || error.isBlank() ? NotebookMessages.error : error, true);
            } else {
                showStatusOnly(formatStatistics(statistics) + "  ·  " + name, false);
            }
        }
        layout(true, true);
    }

    private void updateResult(@NotNull String name) {
        updateResultStatus(name);
        updateHeight();
    }

    private void updateResultStatus(@NotNull String name) {
        String rows = data instanceof NotebookStatement statement && statement.isTruncated()
            ? NotebookMessages.truncated : ResultSetMessages.result_set_stat_rows;
        String filter = viewer.getDataFilter().hasConditions()
            ? "  ·  " + ResultSetMessages.controls_resultset_viewer_action_filter : "";
        String prefix = viewer.isDirty() ? "* " : "";
        setStatus(prefix + NLS.bind(rows, viewer.getModel().getRowCount()) + filter + "  ·  " + name, false);
    }

    @Nullable
    static NotebookResult findResult(@NotNull Control target) {
        var result = UIUtils.getParentOfType(target, NotebookResult.class);
        if (result == null || result.grip == null) {
            return null;
        }
        return target == result.grip || UIUtils.isParent(result.viewer.getControl(), target) ||
            UIUtils.isParent(result.tools, target) ? result : null;
    }

    void setExpanded(boolean expanded) {
        // Both layers are measured together. Focusing a result must never resize a notebook cell.
        headerLayout.topControl = expanded ? tools : status.getParent();
        header.layout(false);
        viewer.setCompact(!expanded);
        // The toolbar may have taken the space occupied by the row that received the click.
        if (expanded && viewer.getActivePresentation().getControl() instanceof LightGrid grid && grid.isFocusControl()) {
            int row = grid.getFocusPos().row;
            if (row >= grid.getBottomIndex() && row < grid.getItemCount()) {
                grid.showItem(row);
            }
        }
    }

    private void scheduleResize() {
        if (resizePending || grip == null) {
            return;
        }
        resizePending = true;
        getDisplay().asyncExec(() -> {
            resizePending = false;
            if (!isDisposed() && grip != null) {
                updateHeight();
            }
        });
    }

    private void updateHeight() {
        int width = getClientArea().width;
        int widthHint = width > 0 ? width : SWT.DEFAULT;
        boolean manual = manualHeight != SWT.DEFAULT;
        int preferred = viewer.computeEmbeddedHeight(widthHint, gridHeight(manual ? 1 : VISIBLE_ROWS), manual);
        // The grip sizes the entire result. Keep room for at least one row when the toolbar appears.
        ((GridData) viewer.getControl().getLayoutData()).heightHint = Math.max(preferred, manualHeight);
        int height = computeSize(widthHint, SWT.DEFAULT, true).y;
        if (height != ((GridData) getLayoutData()).heightHint) {
            heightChanged.accept(height);
        }
    }

    private int gridHeight(int rows) {
        var control = viewer.getActivePresentation().getControl();
        if (control instanceof LightGrid grid) {
            int count = Math.clamp(grid.getItemCount(), 1, rows);
            int trim = (grid.getScrollbarsMode() & SWT.SCROLLBAR_OVERLAY) == 0 ? grid.computeTrim(0, 0, 0, 0).height : 0;
            return grid.getHeaderHeight() + count * (grid.getItemHeight() + 1) + trim;
        }
        if (control instanceof StyledText text) {
            int lines = Math.min(text.getLineCount(), rows + 2);
            return lines * text.getLineHeight() + text.getTopMargin() + text.getBottomMargin();
        }
        return rows * run.computeSize(SWT.DEFAULT, SWT.DEFAULT).y;
    }

    @NotNull
    private static String formatStatistics(@NotNull DBCStatistics statistics) {
        String time = RuntimeUtils.formatExecutionTime(statistics.getTotalTime());
        if (statistics.getRowsUpdated() >= 0) {
            return NotebookMessages.affectedRows + " " + statistics.getRowsUpdated() + "  ·  " + time;
        }
        if (statistics.getRowsFetched() == 0) {
            return ResultSetMessages.controls_resultset_viewer_status_no_data + "  ·  " + time;
        }
        return "✓  " + time;
    }

    private void setStatus(@NotNull String text, boolean error) {
        status.setForeground(error ? JFaceColors.getErrorText(getDisplay()) : null);
        status.setText(text.replace("&", "&&").replace('\n', ' ').replace('\r', ' '));
        status.setToolTipText(text);
    }

    @NotNull
    private Canvas createResizeGrip() {
        var handle = new Canvas(this, SWT.DOUBLE_BUFFERED);
        var size = new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1);
        size.heightHint = 14;
        handle.setLayoutData(size);
        handle.setCursor(getDisplay().getSystemCursor(SWT.CURSOR_SIZENS));
        handle.addPaintListener(event -> {
            boolean active = dragOffset != null || getDisplay().getCursorControl() == handle;
            event.gc.setBackground(getDisplay().getSystemColor(active ? SWT.COLOR_LIST_SELECTION : SWT.COLOR_WIDGET_NORMAL_SHADOW));
            event.gc.fillRoundRectangle(handle.getSize().x / 2 - 24, 5, 48, 4, 4, 4);
        });
        handle.addListener(SWT.MouseEnter, event -> handle.redraw());
        handle.addListener(SWT.MouseExit, event -> handle.redraw());
        handle.addListener(SWT.MouseDown, event -> {
            if (event.button == 1) {
                dragOffset = handle.toDisplay(0, event.y).y - viewer.getControl().getSize().y;
                handle.setCapture(true);
            }
        });
        handle.addListener(SWT.MouseMove, event -> {
            if (dragOffset != null && (event.stateMask & SWT.BUTTON1) != 0) {
                resizePanel(handle.toDisplay(0, event.y).y - dragOffset);
            }
        });
        handle.addListener(SWT.MouseUp, event -> {
            // The last move may be coalesced with the release, especially on a quick drag.
            if (dragOffset != null && event.button == 1) {
                resizePanel(handle.toDisplay(0, event.y).y - dragOffset);
            }
            dragOffset = null;
            handle.setCapture(false);
            handle.redraw();
        });
        handle.addListener(SWT.MouseDoubleClick, event -> {
            if (event.button == 1) {
                dragOffset = null;
                manualHeight = SWT.DEFAULT;
                updateHeight();
            }
        });
        return handle;
    }

    private void resizePanel(int height) {
        if (height == viewer.getControl().getSize().y) {
            return;
        }
        int size = Math.clamp(height, 0, MAX_HEIGHT);
        if (size != manualHeight) {
            manualHeight = size;
            updateHeight();
        }
    }

    @Nullable
    @Override
    public DBPProject getProject() {
        return context == null ? null : context.getDataSource().getContainer().getProject();
    }

    @Nullable
    @Override
    public DBCExecutionContext getExecutionContext() {
        return context;
    }

    @Nullable
    @Override
    public DBSDataContainer getDataContainer() {
        return data;
    }

    @Nullable
    @Override
    public ResultSetViewer getResultSetController() {
        return viewer;
    }

    @Nullable
    @Override
    public Composite getFilterPanelParent() {
        return tools;
    }

    @NotNull
    @Override
    public IDialogSettings createViewerSettings(@NotNull String section) {
        return new DialogSettings(section);
    }

    @Override
    public boolean isReadyToRun() {
        return context != null && context.isConnected();
    }

    @Override
    public boolean isSmartAutoCommit() {
        return NotebookStatement.isSmartAutoCommit(context.getDataSource().getContainer());
    }

    @Override
    public void setSmartAutoCommit(boolean smartAutoCommit) {
        var preferences = context.getDataSource().getContainer().getPreferenceStore();
        preferences.setValue(ModelPreferences.TRANSACTIONS_SMART_COMMIT, smartAutoCommit);
        try {
            preferences.save();
        } catch (IOException e) {
            log.error("Error saving smart auto-commit option", e);
        }
    }

    @Override
    public void openNewContainer(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBSDataContainer container,
        @NotNull DBDDataFilter filter
    ) {
        // Link navigation is disabled for embedded results.
    }

    @NotNull
    @Override
    public IResultSetDecorator createResultSetDecorator() {
        return new QueryResultsDecorator() {
            @Override
            public long getDecoratorFeatures() {
                long features = FEATURE_STATUS_BAR | FEATURE_PANELS | FEATURE_PRESENTATIONS;
                if (data instanceof NotebookStatement) {
                    return features;
                }
                // A cell may still display rows from a previously selected connection.
                return features | FEATURE_FILTERS | (context == host.getExecutionContext() ? FEATURE_EDIT : 0);
            }

            @NotNull
            @Override
            public Boolean getAutoRecordMode() {
                return false;
            }
        };
    }
}
