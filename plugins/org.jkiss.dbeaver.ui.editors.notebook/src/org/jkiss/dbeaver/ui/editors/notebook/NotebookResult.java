/*
 * DBeaver - Universal Database Manager
 * Copyright (C) 2010-2027 DBeaver Corp and others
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
import org.eclipse.jface.resource.JFaceColors;
import org.eclipse.jface.text.Document;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPDataSourcePermission;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.data.DBDDataFilter;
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
import org.jkiss.dbeaver.ui.UIStyles;
import org.jkiss.dbeaver.ui.controls.resultset.IResultSetContainer;
import org.jkiss.dbeaver.ui.controls.resultset.IResultSetDecorator;
import org.jkiss.dbeaver.ui.controls.resultset.QueryResultsDecorator;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetListenerAdapter;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetViewer;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.css.CSSUtils;
import org.jkiss.dbeaver.ui.editors.notebook.messages.NotebookMessages;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditor;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorParametersProvider;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorUtils;
import org.jkiss.dbeaver.ui.editors.sql.internal.SQLEditorMessages;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.io.Writer;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;

final class NotebookResult extends Composite implements IResultSetContainer {
    private static final Log log = Log.getLog(NotebookResult.class);
    private static final int MIN_HEIGHT = 180;
    private static final int MAX_HEIGHT = 1200;
    private static final int DEFAULT_HEIGHT = 320;

    private static final Pattern METADATA_QUERY = Pattern.compile(
        "(?i)^(?:SHOW|DESCRIBE|DESC)\\s+|^EXPLAIN\\s+(?:QUERY\\s+PLAN\\s+)?SELECT\\b"
    );
    private static final Pattern SQLITE_METADATA = Pattern.compile(
        "(?i)^PRAGMA\\s+(?:\\w+\\s*\\.\\s*)?(?:table_x?info|index_x?info|index_list|foreign_key_list|database_list|table_list)\\b"
    );

    private final Button run;
    private final Label status;
    private final IntConsumer heightChanged;
    private int resultHeight = DEFAULT_HEIGHT;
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
        var layout = new GridLayout(2, false);
        layout.marginWidth = 0;
        layout.marginHeight = 0;
        setLayout(layout);
        run = new Button(this, SWT.PUSH);
        run.setText(NotebookMessages.run);
        this.heightChanged = heightChanged;
        status = new Label(this, SWT.NONE);
        var size = new GridData(SWT.FILL, SWT.CENTER, true, false);
        size.widthHint = 0;
        status.setLayoutData(size);
        run.addListener(SWT.Selection, event -> {
            if (!run.getEnabled() || cell.source().isBlank() || viewer != null && viewer.isRefreshInProgress()) {
                return;
            }
            // On macOS the previous grid may still have focus when its run button is clicked.
            run.setFocus();
            clearResult();
            var selected = host.selectedConnection();
            if (selected == null) {
                setStatus(NotebookMessages.connection, true);
                return;
            }
            String sql = cell.source();
            if (selected.isConnected()) {
                execute(host, cell, selected, sql);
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
                    setStatus("", false);
                } else if (!result.isOK()) {
                    setStatus(result.getMessage(), true);
                } else {
                    execute(host, cell, selected, sql);
                }
            });
        });
    }

    private void execute(
        @NotNull JupyterNotebookEditor host,
        @NotNull NotebookCell cell,
        @NotNull DBPDataSourceContainer selected,
        @NotNull String sql
    ) {
        var execution = host.getExecutionContext();
        if (execution == null) {
            setStatus(SQLEditorMessages.editors_sql_error_cant_obtain_session, true);
            return;
        }
        if (!selected.hasModifyPermission(DBPDataSourcePermission.PERMISSION_EXECUTE_SCRIPTS)) {
            setStatus(SQLEditorMessages.editors_sql_error_cant_execute_permissions_query_message, true);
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
                setStatus("", false);
                return;
            }
            if (script.isIgnoreParameters() || parameters.stream().anyMatch(p -> p.getValue() == null || p.getValue().isBlank())) {
                setStatus(NotebookMessages.missingParameter, true);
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
                setStatus(NotebookMessages.missingParameter, true);
                return;
            }
        }
        boolean readQuery = query.getType() == SQLQueryType.SELECT && !query.isModifying();
        if (selected.isConnectionReadOnly() && !readQuery && !isMetadataRead(query, syntax)) {
            setStatus(SQLEditorMessages.editors_sql_error_cant_execute_readonly_query_message, true);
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
                setStatus("", false);
                return;
            }
        }
        data = readQuery
            ? new SQLQueryDataContainer(this, query, script, log)
            : new NotebookStatement(this, query, script);
        String name = selected.getName();
        setStatus(name + "  …", false);
        loadResult(host, cell, name);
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
        setStatus(NotebookMessages.singleStatement, true);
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

    private void clearResult() {
        if (viewer != null) {
            viewer.getControl().dispose();
            viewer = null;
        }
        if (grip != null) {
            grip.dispose();
            grip = null;
            dragOffset = null;
            heightChanged.accept(SWT.DEFAULT);
        }
    }

    private void loadResult(@NotNull JupyterNotebookEditor host, @NotNull NotebookCell cell, @NotNull String name) {
        // Keep the native data pump, paging and filters, but reserve no space until rows arrive.
        var loaded = new ResultSetViewer(this, host.getSite(), this);
        viewer = loaded;
        var grid = new GridData(SWT.FILL, SWT.FILL, true, true, 2, 1);
        grid.exclude = true;
        loaded.getControl().setLayoutData(grid);
        loaded.getControl().setVisible(false);
        loaded.addListener(new ResultSetListenerAdapter() {
            private String error;

            @Override
            public void onQueryExecuted(@NotNull String sql, @Nullable StatResultSet statistics, @Nullable String message) {
                error = message;
            }

            @Override
            public void handleResultSetLoad() {
                loaded.removeListener(this);
                // Let the viewer finish its own load callbacks before disposing it.
                getDisplay().asyncExec(() -> {
                    if (!isDisposed() && viewer == loaded) {
                        showResult(name, grid, error);
                        // Keep the saved output until its replacement has a height to avoid a scroll jump.
                        host.notebook().hideSavedOutput(cell);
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
            if (data instanceof NotebookStatement statement && statement.isTruncated()) {
                setStatus(NLS.bind(NotebookMessages.truncated, model.getRowCount()) + "  ·  " + name, false);
            } else {
                setStatus(name, false);
            }
            grid.exclude = false;
            viewer.getControl().setVisible(true);
            grip = createResizeGrip();
            heightChanged.accept(resultHeight);
        } else {
            clearResult();
            if (error != null || statistics == null) {
                setStatus(error == null || error.isBlank() ? NotebookMessages.error : error, true);
            } else {
                setStatus(formatStatistics(statistics) + "  ·  " + name, false);
            }
        }
        layout(true, true);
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
        status.setText(text.replace("&", "&&").replace('\n', ' ').replace('\r', ' '));
        status.setToolTipText(text);
        if (error) {
            status.setForeground(JFaceColors.getErrorText(getDisplay()));
        } else {
            // Restore the label's theme immediately, with a readable fallback before CSS is available.
            status.setForeground(UIStyles.getContrastColor(status.getBackground()));
            CSSUtils.applyStyles(status);
        }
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
                dragOffset = handle.toDisplay(0, event.y).y - resultHeight;
                handle.setCapture(true);
            }
        });
        handle.addListener(SWT.MouseMove, event -> {
            if (dragOffset != null && (event.stateMask & SWT.BUTTON1) != 0) {
                int height = Math.clamp(handle.toDisplay(0, event.y).y - dragOffset, MIN_HEIGHT, MAX_HEIGHT);
                if (height != resultHeight) {
                    resultHeight = height;
                    heightChanged.accept(height);
                }
            }
        });
        handle.addListener(SWT.MouseUp, event -> {
            dragOffset = null;
            handle.setCapture(false);
            handle.redraw();
        });
        handle.addListener(SWT.MouseDoubleClick, event -> {
            if (event.button == 1) {
                dragOffset = null;
                resultHeight = DEFAULT_HEIGHT;
                heightChanged.accept(resultHeight);
            }
        });
        return handle;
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

    @Override
    public boolean isReadyToRun() {
        return context != null && context.isConnected();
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
                return data instanceof NotebookStatement ? features : features | FEATURE_FILTERS;
            }
        };
    }
}
