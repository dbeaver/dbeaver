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
package org.jkiss.dbeaver.ext.mysql.ui.editors;

import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.events.SelectionEvent;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.mysql.model.*;
import org.jkiss.dbeaver.ext.mysql.ui.config.MySQLCommandGrantPrivilege;
import org.jkiss.dbeaver.ext.mysql.ui.controls.PrivilegeTableControl;
import org.jkiss.dbeaver.ext.mysql.ui.internal.MySQLUIMessages;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.edit.DBECommand;
import org.jkiss.dbeaver.model.edit.DBECommandContext;
import org.jkiss.dbeaver.model.edit.DBECommandReflector;
import org.jkiss.dbeaver.model.navigator.DBNEvent;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.load.DatabaseLoadService;
import org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType;
import org.jkiss.dbeaver.ui.BaseThemeSettings;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.LoadingJob;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.CustomSashForm;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.function.Predicate;

/**
 * MySQLUserEditorPrivileges
 */
public class MySQLUserEditorPrivileges extends MySQLUserEditorAbstract {
    private static final Log log = Log.getLog(MySQLUserEditorPrivileges.class);

    private PageControl pageControl;
    // Width of the Catalogs column in average characters: fits "performance_schema" with the icon and the scroll bar
    private static final int CATALOGS_WIDTH_IN_CHARS = 28;
    // Preferred width of lists that fill their section: the section width decides, not the longest name
    private static final int MIN_LIST_WIDTH = 1;
    private static final String FIT_COLUMN_LISTENER = "fitColumnListener"; //$NON-NLS-1$

    private Table catalogsTable;
    private Table tablesTable;
    private Table columnsTable;
    private Table proceduresTable;
    private Table functionsTable;
    private SashForm objectsSash;

    private boolean isLoaded = false;
    private MySQLCatalog selectedCatalog;
    private MySQLTableBase selectedTable;
    private MySQLTableColumn selectedColumn;
    private MySQLProcedure selectedProcedure;
    // Full multi-selections; selectedCatalog/selectedTable/selectedColumn/selectedProcedure hold the anchor (first) element
    private final List<MySQLCatalog> selectedCatalogs = new ArrayList<>();
    private final List<MySQLTableBase> selectedTables = new ArrayList<>();
    private final List<MySQLTableColumn> selectedColumns = new ArrayList<>();
    private final List<MySQLProcedure> selectedProcedures = new ArrayList<>();
    private PrivilegeTableControl tablePrivilegesTable;
    private PrivilegeTableControl columnPrivilegesTable;
    private PrivilegeTableControl procedurePrivilegesTable;
    private PrivilegeTableControl otherPrivilegesTable;
    private volatile List<MySQLGrant> grants;

    private List<MySQLTableBase> catalogTables;
    private List<MySQLTableColumn> tableColumns;
    private List<MySQLProcedure> catalogProcedures;
    // Privilege types applicable on column level (Select, Insert, Update, References)
    private List<MySQLPrivilege> columnPrivilegeTypes;
    // Privilege types shown in the table/other/procedure panels (captured on privileges load)
    private List<MySQLPrivilege> tablePrivilegeTypes;
    private List<MySQLPrivilege> otherPrivilegeTypes;
    private List<MySQLPrivilege> procedurePrivilegeTypes;
    // All privilege types incl. administrative ones - what ALL PRIVILEGES on *.* stands for
    private List<MySQLPrivilege> allPrivilegeTypes;
    // Commands added by the current user action: one click (or "-") may create several commands,
    // they are linked so a single Undo/Redo reverts/re-applies all of them. Toggles fold only into
    // these: a command of an earlier action (or of the General page) is a separate Undo step
    private final List<DBECommand<?>> undoBatch = new ArrayList<>();

    @Override
    public void createPartControl(@NotNull Composite parent) {
        pageControl = new PageControl(parent);

        GridData gd = new GridData(GridData.FILL_BOTH);
        CustomSashForm sash = new CustomSashForm(pageControl, SWT.HORIZONTAL);
        sash.setLayoutData(gd);

        Composite leftPane = UIUtils.createPlaceholder(sash, 3);
        leftPane.setLayoutData(new GridData(GridData.FILL_BOTH));
        leftPane.setLayout(GridLayoutFactory.fillDefaults().numColumns(3).create());
        {
            // Schema names are short: keep this column narrow (longer names scroll),
            // so the Tables/Views, Procedures and Functions column gets the width
            Composite catalogGroup = UIUtils.createTitledComposite(
                leftPane,
                MySQLUIMessages.editors_user_editor_privileges_group_catalogs,
                1,
                GridData.FILL_VERTICAL,
                getAverageCharWidth(leftPane) * CATALOGS_WIDTH_IN_CHARS
            );

            catalogsTable = new Table(catalogGroup, SWT.BORDER | SWT.MULTI | SWT.H_SCROLL | SWT.V_SCROLL);
            catalogsTable.setHeaderVisible(true);
            // The list fills the section and scrolls: a tiny preferred width keeps long names
            // from making it wider than the section, which would clip its border and scroll bar
            gd = new GridData(GridData.FILL_BOTH);
            gd.widthHint = MIN_LIST_WIDTH;
            catalogsTable.setLayoutData(gd);
            catalogsTable.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                if (catalogsTable.getSelectionIndex() < 0) {
                    // Ctrl-click on the only selected row: fall back to the "% (All)" row, so the
                    // privilege panel never targets an object that is no longer visibly selected
                    catalogsTable.setSelection(0);
                }
                keepAllObjectsRowExclusive(catalogsTable, e);
                selectedCatalogs.clear();
                for (TableItem item : catalogsTable.getSelection()) {
                    if (item.getData() != null) {
                        selectedCatalogs.add((MySQLCatalog) item.getData());
                    }
                }
                selectedCatalog = selectedCatalogs.isEmpty() ? null : selectedCatalogs.get(0);
                // Reset dependent selections right away: table/procedure lists reload asynchronously,
                // and showGrants() below must not see the previous catalog's selection
                selectedTable = null;
                selectedTables.clear();
                selectedColumn = null;
                selectedColumns.clear();
                selectedProcedure = null;
                selectedProcedures.clear();
                showCatalogTables();
                showCatalogProcedures();
                showGrants();
            }));
            UIUtils.createTableColumn(catalogsTable, SWT.LEFT, MySQLUIMessages.editors_user_editor_privileges_column_catalog);
            fillCatalogs();
        }

        {
            // Tables/Views get half of the column, Procedures and Functions a quarter each. Each list scrolls
            // by itself, so all three sections stay on screen; the dividers can be dragged.
            objectsSash = new SashForm(leftPane, SWT.VERTICAL);
            // This column and Columns share the width equally: the same tiny preferred width keeps
            // long table names from taking the width of the Columns section
            GridData objectsData = new GridData(GridData.FILL_BOTH);
            objectsData.widthHint = MIN_LIST_WIDTH;
            objectsSash.setLayoutData(objectsData);
            Composite tablesPane = objectsSash;

            Composite tablesGroup = UIUtils.createTitledComposite(
                tablesPane,
                MySQLUIMessages.editors_user_editor_privileges_group_tables,
                1,
                GridData.FILL_BOTH
            );

            tablesTable = new Table(tablesGroup, SWT.BORDER | SWT.MULTI | SWT.H_SCROLL | SWT.V_SCROLL);
            tablesTable.setHeaderVisible(true);
            tablesTable.setLayoutData(new GridData(GridData.FILL_BOTH));
            tablesTable.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                if (tablesTable.getSelectionIndex() < 0) {
                    // Nothing left selected: back to the schema level ("% (All)" row)
                    tablesTable.setSelection(0);
                }
                keepAllObjectsRowExclusive(tablesTable, e);
                selectedTables.clear();
                for (TableItem item : tablesTable.getSelection()) {
                    if (item.getData() != null) {
                        selectedTables.add((MySQLTableBase) item.getData());
                    }
                }
                selectedTable = selectedTables.isEmpty() ? null : selectedTables.get(0);
                selectedColumn = null;
                selectedColumns.clear();
                selectedProcedure = null;
                selectedProcedures.clear();
                deselectRoutines();
                showTableColumns();
                showGrants();
            }));
            UIUtils.createTableColumn(tablesTable, SWT.LEFT, MySQLUIMessages.editors_user_editor_privileges_column_table);
            fitColumn(tablesTable);

            Composite proceduresGroup = UIUtils.createTitledComposite(
                tablesPane,
                MySQLUIMessages.editors_user_editor_privileges_group_procedures,
                1,
                GridData.FILL_BOTH
            );
            proceduresTable = createRoutinesTable(proceduresGroup, MySQLUIMessages.editors_user_editor_privileges_column_procedure);

            Composite functionsGroup = UIUtils.createTitledComposite(
                tablesPane,
                MySQLUIMessages.editors_user_editor_privileges_group_functions,
                1,
                GridData.FILL_BOTH
            );
            functionsTable = createRoutinesTable(functionsGroup, MySQLUIMessages.editors_user_editor_privileges_column_function);
            objectsSash.setWeights(2, 1, 1);
        }

        {
            Composite columnsGroup = UIUtils.createTitledComposite(
                leftPane,
                MySQLUIMessages.editors_user_editor_privileges_group_columns,
                1,
                GridData.FILL_BOTH,
                MIN_LIST_WIDTH
            );

            columnsTable = new Table(columnsGroup, SWT.BORDER | SWT.MULTI | SWT.H_SCROLL | SWT.V_SCROLL);
            columnsTable.setHeaderVisible(true);
            // The list fills the section and scrolls
            gd = new GridData(GridData.FILL_BOTH);
            gd.widthHint = MIN_LIST_WIDTH;
            columnsTable.setLayoutData(gd);
            columnsTable.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                if (columnsTable.getSelectionIndex() < 0) {
                    // No column left selected: back to the whole table ("% (All)" row)
                    columnsTable.setSelection(0);
                }
                keepAllObjectsRowExclusive(columnsTable, e);
                selectedColumns.clear();
                for (TableItem item : columnsTable.getSelection()) {
                    if (item.getData() != null) {
                        selectedColumns.add((MySQLTableColumn) item.getData());
                    }
                }
                selectedColumn = selectedColumns.isEmpty() ? null : selectedColumns.get(0);
                selectedProcedure = null;
                selectedProcedures.clear();
                deselectRoutines();
                showGrants();
            }));
            UIUtils.createTableColumn(columnsTable, SWT.LEFT, MySQLUIMessages.editors_user_editor_privileges_column_column);
            fitColumn(columnsTable);
        }
        Composite ph = UIUtils.createPlaceholder(sash, 1);
        ph.setLayoutData(new GridData(GridData.FILL_BOTH));

        tablePrivilegesTable = new PrivilegeTableControl(
            ph, MySQLUIMessages.editors_user_editor_privileges_control_table_privileges, false);
        gd = new GridData(GridData.FILL_BOTH);
        tablePrivilegesTable.setLayoutData(gd);

        columnPrivilegesTable = new PrivilegeTableControl(
            ph, MySQLUIMessages.editors_user_editor_privileges_control_column_privileges, false);
        gd = new GridData(GridData.FILL_BOTH);
        columnPrivilegesTable.setLayoutData(gd);

        procedurePrivilegesTable = new PrivilegeTableControl(
            ph, MySQLUIMessages.editors_user_editor_privileges_control_procedure_privileges, false);
        gd = new GridData(GridData.FILL_BOTH);
        procedurePrivilegesTable.setLayoutData(gd);

        otherPrivilegesTable = new PrivilegeTableControl(
            ph, MySQLUIMessages.editors_user_editor_privileges_control_other_privileges, false);
        gd = new GridData(GridData.FILL_BOTH);
        otherPrivilegesTable.setLayoutData(gd);
        // Shown only next to the table privileges panel, which already holds the grant's Grant Option
        otherPrivilegesTable.setShowGrantOption(false);

        sash.setSashBorders(new boolean[]{false, false});

        catalogsTable.setSelection(0);
        showCatalogTables();
        showCatalogProcedures();

        pageControl.createProgressPanel();

        addGrantListener(tablePrivilegesTable);
        addGrantListener(otherPrivilegesTable);
        addColumnGrantListener(columnPrivilegesTable);
        addProcedureGrantListener(procedurePrivilegesTable);
    }

    /**
     * Procedures and functions have separate lists, but one routine selection: selecting in one list clears the other
     */
    @NotNull
    private Table createRoutinesTable(@NotNull Composite group, @NotNull String columnName) {
        Table routinesTable = new Table(group, SWT.BORDER | SWT.MULTI | SWT.H_SCROLL | SWT.V_SCROLL);
        routinesTable.setHeaderVisible(true);
        routinesTable.setLayoutData(new GridData(GridData.FILL_BOTH));
        routinesTable.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> onRoutinesSelected(routinesTable, e)));
        UIUtils.createTableColumn(routinesTable, SWT.LEFT, columnName);
        fitColumn(routinesTable);
        return routinesTable;
    }

    private void onRoutinesSelected(@NotNull Table routinesTable, @NotNull SelectionEvent e) {
        if (routinesTable.getSelectionIndex() < 0) {
            // No routine left selected: fall back to the "% (All)" row
            routinesTable.setSelection(0);
        }
        keepAllObjectsRowExclusive(routinesTable, e);
        (routinesTable == proceduresTable ? functionsTable : proceduresTable).deselectAll();
        selectedProcedures.clear();
        for (TableItem item : routinesTable.getSelection()) {
            if (item.getData() != null) {
                selectedProcedures.add((MySQLProcedure) item.getData());
            }
        }
        if (selectedProcedures.isEmpty()) {
            // "% (All)" routines: the schema level, as the "% (All)" table row
            selectedProcedure = null;
            selectedTable = null;
            selectedTables.clear();
            selectedColumn = null;
            selectedColumns.clear();
            tablesTable.setSelection(0);
            showTableColumns();
            showGrants();
            return;
        }
        selectedProcedure = selectedProcedures.isEmpty() ? null : selectedProcedures.get(0);
        selectedTable = null;
        selectedTables.clear();
        selectedColumn = null;
        selectedColumns.clear();
        tablesTable.deselectAll();
        showTableColumns();
        showGrants();
    }

    private void deselectRoutines() {
        proceduresTable.deselectAll();
        functionsTable.deselectAll();
    }

    private static boolean isFunction(@NotNull MySQLProcedure procedure) {
        return procedure.getProcedureType() == DBSProcedureType.FUNCTION;
    }


    private void addGrantListener(@NotNull final PrivilegeTableControl privTable) {
        privTable.addListener(SWT.Modify, event -> {
            if (!PrivilegeTableControl.isContinuedAction(event)) {
                startUndoBatch();
            }
            final MySQLPrivilege privilege = (MySQLPrivilege) event.data;
            final boolean isGrant = event.detail >= 1;
            final boolean withGrantOption = event.detail == 2;
            final MySQLCatalog curCatalog = selectedCatalog;
            if (selectedCatalogs.size() > 1 && selectedTable == null && selectedProcedure == null) {
                // Multiple schemas selected: apply the privilege on schema level (catalog.*) to each of them
                for (MySQLCatalog targetCatalog : new ArrayList<>(selectedCatalogs)) {
                    if (!tablePrivilegeChangeNeeded(targetCatalog, null, privilege, isGrant)) {
                        continue;
                    }
                    applyTableToggle(privilege, isGrant, withGrantOption, targetCatalog, null);
                }
                return;
            }
            List<MySQLTableBase> targets = new ArrayList<>();
            if (selectedTables.size() > 1) {
                targets.addAll(selectedTables);
            } else {
                targets.add(selectedTable); // may be null - schema-level grant
            }
            boolean multi = targets.size() > 1;
            for (MySQLTableBase curTable : targets) {
                if (multi && !tablePrivilegeChangeNeeded(curCatalog, curTable, privilege, isGrant)) {
                    continue;
                }
                applyTableToggle(privilege, isGrant, withGrantOption, curCatalog, curTable);
            }
        }
        );
    }

    /**
     * Applies a table/schema/global privilege toggle to the local grants and queues the statement.
     * Statements address the grant row the local model updated - a wildcard schema row by its stored
     * pattern. Unchecking on schema level revokes from every row holding the privilege: an exact
     * schema grant and wildcard grants matching the schema are all shown as one checkbox.
     */
    private void applyTableToggle(
        @NotNull MySQLPrivilege privilege,
        boolean isGrant,
        boolean withGrantOption,
        @Nullable MySQLCatalog catalog,
        @Nullable MySQLTableBase table
    ) {
        List<MySQLGrant> holders = new ArrayList<>();
        if (!isGrant && catalog != null && table == null) {
            for (MySQLGrant grant : grants) {
                if (grant.matches(catalog) && grant.matches((MySQLTableBase) null) && holdsPrivilege(grant, privilege)) {
                    holders.add(grant);
                }
            }
        }
        if (holders.size() <= 1) {
            MySQLGrant row = updateLocalData(privilege, isGrant, withGrantOption, catalog, table, null);
            String schemaPattern = catalog == null ? null : row.getWildcardSchemaPattern(catalog);
            applyPrivilegeChange(privilege, isGrant, withGrantOption, catalog, table, null, null, schemaPattern);
            return;
        }
        for (MySQLGrant holder : holders) {
            updateLocalData(privilege, false, false, catalog, null, holder);
            applyPrivilegeChange(privilege, false, false, catalog, null, null, null, holder.getWildcardSchemaPattern(catalog));
        }
    }

    private static boolean holdsPrivilege(@NotNull MySQLGrant grant, @NotNull MySQLPrivilege privilege) {
        return privilege.isGrantOption()
            ? grant.isGrantOption()
            : grant.isAllPrivileges() || ArrayUtils.contains(grant.getPrivileges(), privilege);
    }

    /**
     * Applies one privilege toggle to one grant target, folding it into a command of the current
     * action on the same target (e.g. "Check All" produces a single GRANT statement). A toggle of a
     * later action gets its own command, so each action stays one Undo step; an exact opposite of an
     * earlier command is still cancelled out to no SQL by the command merge.
     *
     * @return the queued command holding the change, or {@code null} if it cancelled a pending command out
     */
    @Nullable
    private MySQLCommandGrantPrivilege applyPrivilegeChange(
        @NotNull MySQLPrivilege privilege,
        boolean isGrant,
        boolean withGrantOption,
        @Nullable MySQLCatalog schema,
        @Nullable MySQLTableBase table,
        @Nullable MySQLProcedure procedure,
        @Nullable List<MySQLTableColumn> columns,
        @Nullable String schemaPattern
    ) {
        DBECommandContext commandContext = getEditorInput().getCommandContext();
        // A pending command of the opposite direction cancels this change out
        MySQLCommandGrantPrivilege opposite = findPendingCommand(!isGrant, schema, schemaPattern, table, procedure, columns);
        if (opposite != null) {
            // For a pending GRANT this also drops WITH GRANT OPTION together with its pseudo-privilege
            if (opposite.removePrivilege(privilege)) {
                if (opposite.isEmptyCommand()) {
                    commandContext.removeCommand(opposite);
                    // The next command of this action links to the previous one still queued
                    undoBatch.remove(opposite);
                } else {
                    commandContext.updateCommand(opposite, null);
                }
                return null;
            }
        }
        // Fold into a pending command of the same direction
        MySQLCommandGrantPrivilege pending = findPendingCommand(isGrant, schema, schemaPattern, table, procedure, columns);
        if (pending != null) {
            pending.addPrivilege(privilege);
            commandContext.updateCommand(pending, null);
            return pending;
        }
        MySQLCommandGrantPrivilege command;
        if (procedure != null) {
            command = new MySQLCommandGrantPrivilege(getDatabaseObject(), isGrant, withGrantOption, schema, procedure, privilege);
        } else if (columns != null) {
            command = new MySQLCommandGrantPrivilege(getDatabaseObject(), isGrant, withGrantOption, schema, table, columns, privilege);
        } else {
            command = new MySQLCommandGrantPrivilege(getDatabaseObject(), isGrant, withGrantOption, schema, table, privilege);
        }
        command.setSchemaPattern(schemaPattern);
        addBatchCommand(command, privilegeChangeReflector);
        return command;
    }

    private void startUndoBatch() {
        undoBatch.clear();
    }

    /**
     * Adds a command linked to the previous command of the current user action, so that the whole
     * action is one Undo/Redo step (the command context undoes a linked chain together).
     */
    private void addBatchCommand(
        @NotNull DBECommand<MySQLUser> command,
        @NotNull DBECommandReflector<MySQLUser, ? extends DBECommand<MySQLUser>> reflector
    ) {
        getEditorInput().getCommandContext().addCommand(command, reflector, false, undoBatch.isEmpty() ? null : undoBatch.getLast());
        undoBatch.add(command);
    }

    /**
     * Keeps the local grant state in sync with Undo/Redo of a privilege command. The command may
     * hold several folded toggles, so its current content is re-applied (redo) or reverted (undo).
     */
    private final DBECommandReflector<MySQLUser, MySQLCommandGrantPrivilege> privilegeChangeReflector =
        new DBECommandReflector<>() {
            @Override
            public void redoCommand(@NotNull MySQLCommandGrantPrivilege command) {
                reflectPrivilegeCommand(command, true);
            }

            @Override
            public void undoCommand(@NotNull MySQLCommandGrantPrivilege command) {
                reflectPrivilegeCommand(command, false);
            }
        };

    private void reflectPrivilegeCommand(@NotNull MySQLCommandGrantPrivilege command, boolean apply) {
        if (grants == null) {
            return;
        }
        // Undo of a GRANT means the privileges are not granted, undo of a REVOKE - that they are
        final boolean granted = command.isGrant() == apply;
        final MySQLCatalog schema = command.getSchema();
        final MySQLTableBase table = command.getTable();
        final MySQLProcedure procedure = command.getProcedure();
        final List<MySQLTableColumn> columns = command.getColumns();
        for (MySQLPrivilege privilege : command.getPrivileges()) {
            if (procedure != null && schema != null) {
                updateLocalProcedureData(privilege, granted, granted, schema, procedure);
            } else if (!CommonUtils.isEmpty(columns) && schema != null && table != null) {
                for (MySQLTableColumn column : columns) {
                    updateLocalColumnData(privilege, granted, granted, schema, table, column, command.getColumnName(privilege, column));
                }
            } else {
                updateLocalData(privilege, granted, granted, schema, table, findSchemaRow(schema, table, command.getSchemaPattern()));
            }
        }
        refreshObjectLists();
    }

    /**
     * The schema-level grant row a command addresses by its stored pattern ({@code null} pattern - the
     * exact schema row), or {@code null} to let the local update pick/create the row.
     */
    @Nullable
    private MySQLGrant findSchemaRow(@Nullable MySQLCatalog schema, @Nullable MySQLTableBase table, @Nullable String schemaPattern) {
        if (schema == null || table != null) {
            return null;
        }
        for (MySQLGrant grant : grants) {
            if (grant.matches(schema) && grant.matches((MySQLTableBase) null)
                && CommonUtils.equalObjects(grant.getWildcardSchemaPattern(schema), schemaPattern)
            ) {
                return grant;
            }
        }
        return null;
    }

    @Nullable
    private MySQLCommandGrantPrivilege findPendingCommand(
        boolean grantDirection,
        @Nullable MySQLCatalog schema,
        @Nullable String schemaPattern,
        @Nullable MySQLTableBase table,
        @Nullable MySQLProcedure procedure,
        @Nullable List<MySQLTableColumn> columns
    ) {
        DBECommandContext commandContext = getEditorInput().getCommandContext();
        if (commandContext == null) {
            return null;
        }
        for (DBECommand<?> command : commandContext.getFinalCommands()) {
            if (command instanceof MySQLCommandGrantPrivilege grantCommand
                && undoBatch.contains(grantCommand)
                && grantCommand.isGrant() == grantDirection
                && grantCommand.hasSameTarget(schema, schemaPattern, table, procedure, columns)
            ) {
                return grantCommand;
            }
        }
        return null;
    }

    /**
     * In multi-selection mode objects already in the desired state are skipped:
     * a GRANT would be redundant and a REVOKE of a non-existing grant fails on the server.
     */
    private boolean tablePrivilegeChangeNeeded(
        @Nullable MySQLCatalog catalog, @Nullable MySQLTableBase table, @NotNull MySQLPrivilege privilege, boolean isGrant) {
        if (grants == null) {
            return true;
        }
        return hasTablePrivilege(catalog, table, privilege) != isGrant;
    }

    private boolean hasTablePrivilege(@Nullable MySQLCatalog catalog, @Nullable MySQLTableBase table, @NotNull MySQLPrivilege privilege) {
        if (grants == null) {
            return false;
        }
        for (MySQLGrant grant : grants) {
            if (grant.matches(catalog) && grant.matches(table)
                && (privilege.isGrantOption()
                    ? grant.isGrantOption()
                    : grant.isAllPrivileges() || ArrayUtils.contains(grant.getPrivileges(), privilege))
            ) {
                return true;
            }
        }
        return false;
    }

    private void addColumnGrantListener(@NotNull final PrivilegeTableControl privTable) {
        privTable.addListener(SWT.Modify, event -> {
            if (!PrivilegeTableControl.isContinuedAction(event)) {
                startUndoBatch();
            }
            final MySQLPrivilege privilege = (MySQLPrivilege) event.data;
            final boolean isGrant = event.detail >= 1;
            final boolean withGrantOption = event.detail == 2;
            final MySQLCatalog curCatalog = selectedCatalog;
            final MySQLTableBase curTable = selectedTable;
            if (curCatalog == null || curTable == null || selectedColumn == null) {
                return;
            }
            boolean multi = selectedColumns.size() > 1;
            List<MySQLTableColumn> targets = new ArrayList<>();
            for (MySQLTableColumn column : selectedColumns) {
                if (multi && !columnPrivilegeChangeNeeded(curCatalog, curTable, column, privilege, isGrant)) {
                    continue;
                }
                targets.add(column);
            }
            if (targets.isEmpty()) {
                return;
            }
            final List<MySQLTableColumn> curColumns = List.copyOf(targets);
            // A REVOKE names each column as the grant stores it: taken before the local update drops it
            Map<MySQLTableColumn, String> storedNames = isGrant
                ? Collections.emptyMap() : getStoredColumnNames(curCatalog, curTable, curColumns, privilege);
            for (MySQLTableColumn column : curColumns) {
                updateLocalColumnData(privilege, isGrant, withGrantOption, curCatalog, curTable, column, column.getName());
            }
            // One statement per privilege toggle: GRANT priv (col1, col2, ...) ON catalog.table
            MySQLCommandGrantPrivilege command =
                applyPrivilegeChange(privilege, isGrant, withGrantOption, curCatalog, curTable, null, curColumns, null);
            if (command != null) {
                command.setStoredColumnNames(privilege, storedNames);
            }
        }
        );
    }

    @NotNull
    private Map<MySQLTableColumn, String> getStoredColumnNames(
        @NotNull MySQLCatalog catalog, @NotNull MySQLTableBase table,
        @NotNull List<MySQLTableColumn> columns, @NotNull MySQLPrivilege privilege
    ) {
        Map<MySQLTableColumn, String> result = new HashMap<>();
        for (MySQLTableColumn column : columns) {
            for (MySQLGrant grant : CommonUtils.safeCollection(grants)) {
                String stored = grant.matches(catalog) && grant.matches(table)
                    ? grant.getStoredColumnName(privilege, column.getName()) : null;
                if (stored != null) {
                    result.put(column, stored);
                    break;
                }
            }
        }
        return result;
    }

    private boolean columnPrivilegeChangeNeeded(
        @Nullable MySQLCatalog catalog, @Nullable MySQLTableBase table, @NotNull MySQLTableColumn column,
        @NotNull MySQLPrivilege privilege, boolean isGrant) {
        if (grants == null) {
            return true;
        }
        return hasColumnPrivilegeState(catalog, table, column, privilege) != isGrant;
    }

    private boolean hasColumnPrivilegeState(
        @Nullable MySQLCatalog catalog, @Nullable MySQLTableBase table,
        @NotNull MySQLTableColumn column, @NotNull MySQLPrivilege privilege) {
        if (grants == null) {
            return false;
        }
        for (MySQLGrant grant : grants) {
            if (grant.matches(catalog) && grant.matches(table)
                && (privilege.isGrantOption() ? grant.isGrantOption() : grant.hasColumnPrivilege(privilege, column.getName()))
            ) {
                return true;
            }
        }
        return false;
    }

    /**
     * Picks the local grant row to update for a toggled privilege. Prefers a grant that already
     * holds the privilege (so a revoke updates the row that actually carries it, even when the
     * server returned separate table-level and column-level rows for the same object); otherwise
     * falls back to the first grant matching the object.
     */
    @Nullable
    private MySQLGrant selectGrantToUpdate(
        @NotNull Predicate<MySQLGrant> matchesObject,
        @NotNull Predicate<MySQLGrant> holdsPrivilege
    ) {
        MySQLGrant fallback = null;
        for (MySQLGrant grant : grants) {
            if (matchesObject.test(grant)) {
                if (holdsPrivilege.test(grant)) {
                    return grant;
                }
                if (fallback == null) {
                    fallback = grant;
                }
            }
        }
        return fallback;
    }

    private void updateLocalColumnData(
        @NotNull MySQLPrivilege privilege,
        boolean isGrant,
        boolean withGrantOption,
        @NotNull MySQLCatalog curCatalog,
        @NotNull MySQLTableBase curTable,
        @NotNull MySQLTableColumn curColumn,
        @NotNull String columnName
    ) {
        getDatabaseObject().clearGrantsCache();
        MySQLGrant target = selectGrantToUpdate(
            grant -> grant.matches(curCatalog) && grant.matches(curTable),
            grant -> privilege.isGrantOption() ? grant.isGrantOption() : grant.hasColumnPrivilege(privilege, curColumn.getName()));
        if (target != null) {
            if (privilege.isGrantOption()) {
                target.setGrantOption(withGrantOption);
            } else if (isGrant) {
                target.addColumnPrivilege(privilege, columnName);
            } else {
                target.removeColumnPrivilege(privilege, columnName);
            }
        } else {
            MySQLGrant grant = new MySQLGrant(
                getDatabaseObject(),
                new ArrayList<>(),
                curCatalog.getName(),
                curTable.getName(),
                false,
                withGrantOption);
            if (isGrant && !privilege.isGrantOption()) {
                grant.addColumnPrivilege(privilege, columnName);
            }
            grants.add(grant);
        }
        highlightCatalogs();
        highlightTables();
        highlightColumns();
    }

    private void addProcedureGrantListener(@NotNull final PrivilegeTableControl privTable) {
        privTable.addListener(SWT.Modify, event -> {
            if (!PrivilegeTableControl.isContinuedAction(event)) {
                startUndoBatch();
            }
            final MySQLPrivilege privilege = (MySQLPrivilege) event.data;
            final boolean isGrant = event.detail >= 1;
            final boolean withGrantOption = event.detail == 2;
            final MySQLCatalog curCatalog = selectedCatalog;
            if (curCatalog == null || selectedProcedure == null) {
                return;
            }
            List<MySQLProcedure> targets = new ArrayList<>(selectedProcedures);
            boolean multi = targets.size() > 1;
            for (MySQLProcedure curProcedure : targets) {
                if (multi && !procedurePrivilegeChangeNeeded(curCatalog, curProcedure, privilege, isGrant)) {
                    continue;
                }
                updateLocalProcedureData(privilege, isGrant, withGrantOption, curCatalog, curProcedure);
                applyPrivilegeChange(privilege, isGrant, withGrantOption, curCatalog, null, curProcedure, null, null);
            }
        }
        );
    }

    private boolean procedurePrivilegeChangeNeeded(
        @Nullable MySQLCatalog catalog, @NotNull MySQLProcedure procedure, @NotNull MySQLPrivilege privilege, boolean isGrant) {
        if (grants == null) {
            return true;
        }
        return hasProcedurePrivilege(catalog, procedure, privilege) != isGrant;
    }

    private boolean hasProcedurePrivilege(
        @Nullable MySQLCatalog catalog, @NotNull MySQLProcedure procedure, @NotNull MySQLPrivilege privilege) {
        if (grants == null) {
            return false;
        }
        for (MySQLGrant grant : grants) {
            if (grant.matches(catalog) && grant.matchesProcedure(procedure)
                && (privilege.isGrantOption()
                    ? grant.isGrantOption()
                    : grant.isAllPrivileges() || ArrayUtils.contains(grant.getPrivileges(), privilege))
            ) {
                return true;
            }
        }
        return false;
    }

    private void updateLocalProcedureData(
        @NotNull MySQLPrivilege privilege,
        boolean isGrant,
        boolean withGrantOption,
        @NotNull MySQLCatalog curCatalog,
        @NotNull MySQLProcedure curProcedure
    ) {
        getDatabaseObject().clearGrantsCache();
        MySQLGrant target = selectGrantToUpdate(
            grant -> grant.matches(curCatalog) && grant.matchesProcedure(curProcedure),
            grant -> privilege.isGrantOption()
                ? grant.isGrantOption()
                : grant.isAllPrivileges() || ArrayUtils.contains(grant.getPrivileges(), privilege));
        if (target != null) {
            if (privilege.isGrantOption()) {
                target.setGrantOption(withGrantOption);
            } else if (isGrant) {
                if (!ArrayUtils.contains(target.getPrivileges(), privilege)) {
                    target.addPrivilege(privilege);
                }
            } else {
                target.expandAllPrivileges(CommonUtils.safeCollection(procedurePrivilegeTypes));
                target.removePrivilege(privilege);
            }
        } else {
            List<MySQLPrivilege> privileges = new ArrayList<>();
            if (!privilege.isGrantOption()) {
                privileges.add(privilege);
            }
            MySQLGrant grant = new MySQLGrant(
                getDatabaseObject(),
                privileges,
                curCatalog.getName(),
                curProcedure.getName(),
                false,
                withGrantOption,
                curProcedure.getProcedureType() == DBSProcedureType.FUNCTION
                    ? MySQLGrant.ObjectType.FUNCTION : MySQLGrant.ObjectType.PROCEDURE);
            grants.add(grant);
        }
        highlightCatalogs();
        highlightProcedures();
    }

    /**
     * Applies a table/schema/global privilege toggle to the local grants.
     *
     * @param row the grant row to update, or {@code null} to pick the matching row (or create one)
     * @return the grant row that was updated (or created)
     */
    @NotNull
    private MySQLGrant updateLocalData(
        @NotNull MySQLPrivilege privilege,
        boolean isGrant,
        boolean withGrantOption,
        @Nullable MySQLCatalog curCatalog,
        @Nullable MySQLTableBase curTable,
        @Nullable MySQLGrant row
    ) {
        // Modify local grants (and clear grants cache in user objects)
        getDatabaseObject().clearGrantsCache();
        MySQLGrant target = row != null ? row : selectGrantToUpdate(
            grant -> grant.matches(curCatalog) && grant.matches(curTable),
            grant -> holdsPrivilege(grant, privilege));
        if (target != null) {
            if (privilege.isGrantOption()) {
                target.setGrantOption(withGrantOption);
            } else if (isGrant) {
                if (!ArrayUtils.contains(target.getPrivileges(), privilege)) {
                    target.addPrivilege(privilege);
                }
            } else {
                // ALL PRIVILEGES must become an explicit list first, or the flag keeps reporting the privilege
                target.expandAllPrivileges(getLevelPrivileges(curCatalog, curTable));
                target.removePrivilege(privilege);
            }
        } else {
            List<MySQLPrivilege> privileges = new ArrayList<>();
            if (!privilege.isGrantOption()) {
                privileges.add(privilege);
            }
            // A new schema-level row is stored under the escaped schema name, as its GRANT addresses it
            String schemaName = curCatalog == null ? "*" //$NON-NLS-1$
                : (curTable == null ? MySQLGrant.getSchemaGrantName(curCatalog) : curCatalog.getName());
            MySQLGrant grant = new MySQLGrant(
                getDatabaseObject(),
                privileges,
                schemaName,
                curTable == null ? "*" : curTable.getName(), //$NON-NLS-1$
                false,
                withGrantOption);
            grants.add(grant);
            target = grant;
        }
        highlightCatalogs();
        highlightTables();
        return target;
    }

    /**
     * Privileges an {@code ALL PRIVILEGES} grant stands for on the given level, matching what the
     * privilege panels show for it: everything on {@code *.*}, table + other privileges on a schema,
     * table privileges on a table.
     */
    @NotNull
    private List<MySQLPrivilege> getLevelPrivileges(@Nullable MySQLCatalog catalog, @Nullable MySQLTableBase table) {
        List<MySQLPrivilege> result = new ArrayList<>();
        if (catalog == null && table == null) {
            result.addAll(CommonUtils.safeCollection(allPrivilegeTypes));
            return result;
        }
        result.addAll(CommonUtils.safeCollection(tablePrivilegeTypes));
        if (table == null) {
            result.addAll(CommonUtils.safeCollection(otherPrivilegeTypes));
        }
        return result;
    }

    private void fillCatalogs() {
        if (catalogsTable == null || catalogsTable.isDisposed()) {
            return;
        }
        MySQLCatalog prevSelection = selectedCatalog;
        // setRedraw(false/true) coalesces all row changes into a single native reload:
        // incremental row updates leave ghost rows on macOS
        catalogsTable.setRedraw(false);
        try {
            catalogsTable.removeAll();
            {
                TableItem item = new TableItem(catalogsTable, SWT.NONE);
                item.setText(MySQLUIMessages.editors_user_editor_privileges_all_objects);
                item.setImage(DBeaverIcons.getImage(DBIcon.TREE_DATABASE));
            }
            for (MySQLCatalog catalog : getDatabaseObject().getDataSource().getCatalogs()) {
                TableItem item = new TableItem(catalogsTable, SWT.NONE);
                item.setText(catalog.getName());
                item.setImage(DBeaverIcons.getImage(DBIcon.TREE_DATABASE));
                item.setData(catalog);
            }
            int selIndex = 0;
            if (prevSelection != null) {
                for (int i = 1; i < catalogsTable.getItemCount(); i++) {
                    if (catalogsTable.getItem(i).getData() == prevSelection) {
                        selIndex = i;
                        break;
                    }
                }
            }
            catalogsTable.setSelection(selIndex);
            selectedCatalog = (MySQLCatalog) catalogsTable.getItem(selIndex).getData();
            selectedCatalogs.clear();
            if (selectedCatalog != null) {
                selectedCatalogs.add(selectedCatalog);
            }
            fitColumn(catalogsTable);
            highlightCatalogs();
        } finally {
            catalogsTable.setRedraw(true);
        }
    }

    private void fillTables() {
        if (tablesTable == null || tablesTable.isDisposed()) {
            return;
        }
        tablesTable.setRedraw(false);
        try {
            tablesTable.removeAll();
            {
                TableItem item = new TableItem(tablesTable, SWT.NONE);
                item.setText(MySQLUIMessages.editors_user_editor_privileges_all_objects);
                item.setImage(DBeaverIcons.getImage(DBIcon.TREE_TABLE));
            }
            if (catalogTables != null) {
                for (MySQLTableBase table : catalogTables) {
                    TableItem item = new TableItem(tablesTable, SWT.NONE);
                    item.setText(table.getName());
                    item.setImage(DBeaverIcons.getImage(table.isView() ? DBIcon.TREE_VIEW : DBIcon.TREE_TABLE));
                    item.setData(table);
                }
                highlightTables();
            }
            int selIndex = 0;
            if (selectedTable != null) {
                for (int i = 1; i < tablesTable.getItemCount(); i++) {
                    if (tablesTable.getItem(i).getData() == selectedTable) {
                        selIndex = i;
                        break;
                    }
                }
            }
            if (selIndex == 0) {
                selectedTable = null;
            }
            selectedTables.clear();
            if (selectedTable != null) {
                selectedTables.add(selectedTable);
            }
            tablesTable.setSelection(selIndex);
            fitColumn(tablesTable);
        } finally {
            tablesTable.setRedraw(true);
        }
    }

    private void fillColumns() {
        if (columnsTable == null || columnsTable.isDisposed()) {
            return;
        }
        columnsTable.setRedraw(false);
        try {
            columnsTable.removeAll();
            {
                TableItem item = new TableItem(columnsTable, SWT.NONE);
                item.setText(MySQLUIMessages.editors_user_editor_privileges_all_objects);
                item.setImage(DBeaverIcons.getImage(DBIcon.TREE_COLUMN));
            }
            if (tableColumns != null) {
                for (MySQLTableColumn column : tableColumns) {
                    TableItem item = new TableItem(columnsTable, SWT.NONE);
                    item.setText(column.getName());
                    item.setImage(DBeaverIcons.getImage(DBIcon.TREE_COLUMN));
                    item.setData(column);
                }
                highlightColumns();
            }
            int selIndex = 0;
            if (selectedColumn != null) {
                for (int i = 1; i < columnsTable.getItemCount(); i++) {
                    if (columnsTable.getItem(i).getData() == selectedColumn) {
                        selIndex = i;
                        break;
                    }
                }
            }
            if (selIndex == 0) {
                selectedColumn = null;
            }
            columnsTable.setSelection(selIndex);
            selectedColumns.clear();
            if (selectedColumn != null) {
                selectedColumns.add(selectedColumn);
            }
            fitColumn(columnsTable);
        } finally {
            columnsTable.setRedraw(true);
        }
    }

    private void fillProcedures() {
        if (proceduresTable == null || proceduresTable.isDisposed()) {
            return;
        }
        boolean selectionFound = fillRoutines(proceduresTable, false);
        selectionFound |= fillRoutines(functionsTable, true);
        if (!selectionFound) {
            selectedProcedure = null;
        }
        selectedProcedures.clear();
        if (selectedProcedure != null) {
            selectedProcedures.add(selectedProcedure);
        }
        highlightProcedures();
    }

    /**
     * Fills the procedures or the functions list. Returns true if the list holds the selected routine.
     */
    private boolean fillRoutines(@NotNull Table routinesTable, boolean functions) {
        routinesTable.setRedraw(false);
        try {
            routinesTable.removeAll();
            {
                TableItem item = new TableItem(routinesTable, SWT.NONE);
                item.setText(MySQLUIMessages.editors_user_editor_privileges_all_objects);
                item.setImage(DBeaverIcons.getImage(functions ? DBIcon.TREE_FUNCTION : DBIcon.TREE_PROCEDURE));
            }
            int selIndex = -1;
            if (catalogProcedures != null) {
                for (MySQLProcedure procedure : catalogProcedures) {
                    if (isFunction(procedure) != functions) {
                        continue;
                    }
                    if (procedure == selectedProcedure) {
                        selIndex = routinesTable.getItemCount();
                    }
                    TableItem item = new TableItem(routinesTable, SWT.NONE);
                    item.setText(procedure.getName());
                    item.setImage(DBeaverIcons.getImage(getRoutineIcon(procedure)));
                    item.setData(procedure);
                }
            }
            if (selIndex < 0) {
                routinesTable.deselectAll();
            } else {
                routinesTable.setSelection(selIndex);
            }
            fitColumn(routinesTable);
            return selIndex >= 0;
        } finally {
            routinesTable.setRedraw(true);
        }
    }

    /**
     * Sizes the only column of an object list to its content, stretched to the list width,
     * so no empty space looks like a second column. Done again whenever the list is resized.
     */
    private static void fitColumn(@NotNull Table table) {
        UIUtils.maxTableColumnsWidth(table);
        if (table.getData(FIT_COLUMN_LISTENER) == null) {
            table.setData(FIT_COLUMN_LISTENER, Boolean.TRUE);
            table.addListener(SWT.Resize, e -> UIUtils.maxTableColumnsWidth(table));
        }
    }

    private static int getAverageCharWidth(@NotNull Control control) {
        GC gc = new GC(control);
        try {
            return (int) Math.ceil(gc.getFontMetrics().getAverageCharacterWidth());
        } finally {
            gc.dispose();
        }
    }


    private void refreshObjectLists() {
        fillCatalogs();
        fillTables();
        fillColumns();
        fillProcedures();
        showGrants();
    }


    /**
     * The "% (All)" row (an item without data) addresses a whole level (*.* or db.*), so it can't be a grant
     * target together with concrete objects: Ctrl-clicking it leaves only it selected, Ctrl-clicking an object
     * while it is selected deselects it. Otherwise the list would show it selected while edits ignore it.
     */
    private static void keepAllObjectsRowExclusive(@NotNull Table table, @NotNull SelectionEvent e) {
        TableItem[] selection = table.getSelection();
        if (selection.length < 2) {
            return;
        }
        for (TableItem item : selection) {
            if (item.getData() == null) {
                if (e.item == item) {
                    table.setSelection(item);
                } else {
                    table.deselect(table.indexOf(item));
                }
                return;
            }
        }
    }

    /**
     * A procedure and a function may share a name: distinct icons tell them apart in the lists.
     */
    @NotNull
    static DBIcon getRoutineIcon(@NotNull MySQLProcedure procedure) {
        return procedure.getProcedureType() == DBSProcedureType.FUNCTION ? DBIcon.TREE_FUNCTION : DBIcon.TREE_PROCEDURE;
    }

    private void showCatalogTables() {
        // Capture the requested catalog so a result arriving after the user switched catalogs is discarded
        final MySQLCatalog requestedCatalog = selectedCatalog;
        LoadingJob.createService(
                new DatabaseLoadService<>(MySQLUIMessages.editors_user_editor_privileges_service_load_tables, getExecutionContext()) {
                    @Override
                    public @Nullable Collection<MySQLTableBase> evaluate(@NotNull DBRProgressMonitor monitor) {
                        if (requestedCatalog == null) {
                            return Collections.emptyList();
                        }
                        try {
                            return requestedCatalog.getTableCache().getAllObjects(monitor, requestedCatalog);
                        } catch (DBException e) {
                            log.error(e);
                        }
                        return null;
                    }
                },
            pageControl.createTablesLoadVisualizer(requestedCatalog))
            .schedule();
    }

    private void showTableColumns() {
        // Capture the requested table so a result arriving after the user switched tables is discarded
        final MySQLTableBase requestedTable = selectedTable;
        LoadingJob.createService(
                new DatabaseLoadService<>(MySQLUIMessages.editors_user_editor_privileges_service_load_columns, getExecutionContext()) {
                    @Override
                    public @Nullable Collection<MySQLTableColumn> evaluate(@NotNull DBRProgressMonitor monitor) {
                        if (requestedTable == null) {
                            return Collections.emptyList();
                        }
                        try {
                            return requestedTable.getAttributes(monitor);
                        } catch (DBException e) {
                            log.error(e);
                        }
                        return null;
                    }
                },
            pageControl.createColumnsLoadVisualizer(requestedTable))
            .schedule();
    }

    private void showCatalogProcedures() {
        // Capture the requested catalog so a result arriving after the user switched catalogs is discarded
        final MySQLCatalog requestedCatalog = selectedCatalog;
        LoadingJob.createService(
                new DatabaseLoadService<>(MySQLUIMessages.editors_user_editor_privileges_service_load_procedures, getExecutionContext()) {
                    @Override
                    public @Nullable Collection<MySQLProcedure> evaluate(@NotNull DBRProgressMonitor monitor) {
                        if (requestedCatalog == null) {
                            return Collections.emptyList();
                        }
                        try {
                            return requestedCatalog.getProceduresCache().getAllObjects(monitor, requestedCatalog);
                        } catch (DBException e) {
                            log.error(e);
                        }
                        return null;
                    }
                },
            pageControl.createProceduresLoadVisualizer(requestedCatalog))
            .schedule();
    }

    private void showGrants() {
        if (grants == null) {
            return;
        }
        if (selectedProcedure != null) {
            if (selectedProcedures.size() > 1) {
                final MySQLCatalog curCatalog = selectedCatalog;
                fillTriState(procedurePrivilegesTable, procedurePrivilegeTypes, selectedProcedures.size(), priv -> {
                    int count = 0;
                    for (MySQLProcedure procedure : selectedProcedures) {
                        if (hasProcedurePrivilege(curCatalog, procedure, priv)) {
                            count++;
                        }
                    }
                    return count;
                });
            } else {
                List<MySQLGrant> procedureGrants = new ArrayList<>();
                for (MySQLGrant grant : grants) {
                    if (grant.matches(selectedCatalog) && grant.matchesProcedure(selectedProcedure)) {
                        procedureGrants.add(grant);
                    }
                }
                procedurePrivilegesTable.fillGrants(procedureGrants, true);
            }
            updatePrivilegePanels(false, false, true, false);
            return;
        }
        if (selectedColumn != null && selectedTable != null) {
            Set<MySQLPrivilege> enabled = new HashSet<>();
            List<MySQLPrivilege> partial = new ArrayList<>();
            int columnCount = selectedColumns.size();
            if (columnPrivilegeTypes != null) {
                for (MySQLPrivilege priv : columnPrivilegeTypes) {
                    int count = 0;
                    for (MySQLTableColumn column : selectedColumns) {
                        if (hasColumnPrivilegeState(selectedCatalog, selectedTable, column, priv)) {
                            count++;
                        }
                    }
                    if (columnCount > 0 && count == columnCount) {
                        enabled.add(priv);
                    } else if (count > 0) {
                        partial.add(priv);
                    }
                }
            }
            boolean grantOption = false;
            for (MySQLGrant grant : grants) {
                if (grant.matches(selectedCatalog) && grant.matches(selectedTable) && grant.isGrantOption()) {
                    grantOption = true;
                    break;
                }
            }
            columnPrivilegesTable.fillCheckedPrivileges(enabled, partial, grantOption, false, true);
            updatePrivilegePanels(false, true, false, false);
            return;
        }
        if (selectedTable != null && selectedTables.size() > 1) {
            final MySQLCatalog curCatalog = selectedCatalog;
            fillTriState(tablePrivilegesTable, tablePrivilegeTypes, selectedTables.size(), priv -> {
                int count = 0;
                for (MySQLTableBase table : selectedTables) {
                    if (hasTablePrivilege(curCatalog, table, priv)) {
                        count++;
                    }
                }
                return count;
            });
            updatePrivilegePanels(true, false, false, false);
            return;
        }
        if (selectedTable == null && selectedCatalogs.size() > 1) {
            java.util.function.ToIntFunction<MySQLPrivilege> catalogCounter = priv -> {
                int count = 0;
                for (MySQLCatalog catalog : selectedCatalogs) {
                    if (hasTablePrivilege(catalog, null, priv)) {
                        count++;
                    }
                }
                return count;
            };
            fillTriState(tablePrivilegesTable, tablePrivilegeTypes, selectedCatalogs.size(), catalogCounter);
            fillTriState(otherPrivilegesTable, otherPrivilegeTypes, selectedCatalogs.size(), catalogCounter);
            updatePrivilegePanels(true, false, false, true);
            return;
        }
        List<MySQLGrant> curGrants = new ArrayList<>();
        for (MySQLGrant grant : grants) {
            if (grant.matches(selectedCatalog) && grant.matches(selectedTable)) {
                curGrants.add(grant);
            }
        }
        tablePrivilegesTable.fillGrants(curGrants, true);
        if (selectedTable == null) {
            otherPrivilegesTable.fillGrants(curGrants, true);
            updatePrivilegePanels(true, false, false, true);
        } else {
            updatePrivilegePanels(true, false, false, false);
        }
    }

    /**
     * Fills a privilege panel with tri-state checks computed across a multi-selection:
     * checked - all selected objects have the privilege, partial - only some of them.
     */
    private void fillTriState(
        @NotNull PrivilegeTableControl panel,
        @Nullable List<MySQLPrivilege> privilegeTypes,
        int totalCount,
        @NotNull java.util.function.ToIntFunction<MySQLPrivilege> counter
    ) {
        List<MySQLPrivilege> checked = new ArrayList<>();
        List<MySQLPrivilege> partial = new ArrayList<>();
        boolean grantOptionAll = false;
        boolean grantOptionPartial = false;
        if (privilegeTypes != null) {
            for (MySQLPrivilege priv : privilegeTypes) {
                int count = counter.applyAsInt(priv);
                if (priv.isGrantOption()) {
                    grantOptionAll = totalCount > 0 && count == totalCount;
                    grantOptionPartial = count > 0 && count < totalCount;
                } else if (totalCount > 0 && count == totalCount) {
                    checked.add(priv);
                } else if (count > 0) {
                    partial.add(priv);
                }
            }
        }
        panel.fillCheckedPrivileges(checked, partial, grantOptionAll, grantOptionPartial, true);
    }

    /**
     * Shows only the privilege panels applicable to the current selection - hidden panels
     * are excluded from the layout so the visible ones take all the space.
     */
    private void updatePrivilegePanels(boolean tableVisible, boolean columnVisible, boolean procedureVisible, boolean otherVisible) {
        boolean changed = setPanelVisible(tablePrivilegesTable, tableVisible);
        changed |= setPanelVisible(columnPrivilegesTable, columnVisible);
        changed |= setPanelVisible(procedurePrivilegesTable, procedureVisible);
        changed |= setPanelVisible(otherPrivilegesTable, otherVisible);
        if (changed) {
            tablePrivilegesTable.getParent().layout(true, true);
        }
    }

    private static boolean setPanelVisible(@NotNull PrivilegeTableControl panel, boolean visible) {
        GridData gd = (GridData) panel.getLayoutData();
        if (gd.exclude == visible) {
            gd.exclude = !visible;
            panel.setVisible(visible);
            return true;
        }
        return false;
    }

    @Override
    public synchronized void activatePart()
    {
        if (isLoaded) {
            return;
        }
        isLoaded = true;
        LoadingJob.createService(
                new DatabaseLoadService<>(MySQLUIMessages.editors_user_editor_privileges_service_load_privileges, getExecutionContext()) {
                    @Override
                    public java.util.List<MySQLPrivilege> evaluate(@NotNull DBRProgressMonitor monitor) throws InvocationTargetException {
                        try {
                            return getDatabaseObject().getDataSource().getPrivileges(monitor);
                        } catch (DBException e) {
                            throw new InvocationTargetException(e);
                        }
                    }
                },
            pageControl.createPrivilegesLoadVisualizer())
            .schedule();
    }

    @Override
    protected PageControl getPageControl()
    {
        return pageControl;
    }

    @Override
    protected void processGrants(List<MySQLGrant> grantsTmp)
    {
        this.grants = new ArrayList<>(grantsTmp);
        for (Iterator<MySQLGrant> i = grants.iterator(); i.hasNext();) {
            MySQLGrant grant = i.next();
            if (!grant.isAllPrivileges() && !grant.hasNonAdminPrivileges() && !grant.isGrantOption()) {
                i.remove();
            }
        }
        fillCatalogs();

        showGrants();
        showCatalogTables();
        showCatalogProcedures();
    }

    private void highlightCatalogs()
    {
        // Highlight granted catalogs
        if (catalogsTable != null && !catalogsTable.isDisposed()) {
            for (TableItem item : catalogsTable.getItems()) {
                MySQLCatalog catalog = (MySQLCatalog)item.getData();
                item.setFont(null);
                if (grants != null) {
                    for (MySQLGrant grant : grants) {
                        if (grant.matches(catalog) && !grant.isEmpty()) {
                            item.setFont(BaseThemeSettings.instance.treeAndTableFontBold);
                            break;
                        }
                    }
                }
            }
        }
    }

    private void highlightTables()
    {
        if (tablesTable != null && !tablesTable.isDisposed()) {
            for (TableItem item : tablesTable.getItems()) {
                MySQLTableBase table = (MySQLTableBase) item.getData();
                item.setFont(null);
                if (table == null) {
                    // "% (All)": bold when the schema (or global) level has table privileges
                    if (hasLevelPrivilege(tablePrivilegeTypes)) {
                        item.setFont(BaseThemeSettings.instance.treeAndTableFontBold);
                    }
                    continue;
                }
                if (grants != null) {
                    for (MySQLGrant grant : grants) {
                        if (grant.matches(selectedCatalog) && grant.matches(table) && !grant.isEmpty()) {
                            item.setFont(BaseThemeSettings.instance.treeAndTableFontBold);
                            break;
                        }
                    }
                }
            }
        }
    }

    /**
     * Returns true if the grant on the selected schema as a whole ({@code db.*}, or {@code *.*} for "% (All)" schemas)
     * has one of the given privileges.
     */
    private boolean hasLevelPrivilege(@Nullable List<MySQLPrivilege> privilegeTypes) {
        if (grants == null || CommonUtils.isEmpty(privilegeTypes)) {
            return false;
        }
        for (MySQLGrant grant : grants) {
            if (!grant.matches(selectedCatalog) || !grant.matches((MySQLTableBase) null) || grant.isEmpty()) {
                continue;
            }
            if (grant.isAllPrivileges()) {
                return true;
            }
            for (MySQLPrivilege privilege : grant.getPrivileges()) {
                for (MySQLPrivilege type : privilegeTypes) {
                    if (type.getName().equalsIgnoreCase(privilege.getName())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void highlightColumns() {
        if (columnsTable != null && !columnsTable.isDisposed()) {
            for (TableItem item : columnsTable.getItems()) {
                MySQLTableColumn column = (MySQLTableColumn) item.getData();
                item.setFont(null);
                if (grants != null && column != null) {
                    for (MySQLGrant grant : grants) {
                        if (grant.matches(selectedCatalog) && grant.matches(selectedTable) && grant.hasColumnPrivileges(column.getName())) {
                            item.setFont(BaseThemeSettings.instance.treeAndTableFontBold);
                            break;
                        }
                    }
                }
            }
        }
    }

    private void highlightProcedures() {
        if (proceduresTable == null || proceduresTable.isDisposed()) {
            return;
        }
        for (Table routinesTable : List.of(proceduresTable, functionsTable)) {
            for (TableItem item : routinesTable.getItems()) {
                MySQLProcedure procedure = (MySQLProcedure) item.getData();
                item.setFont(null);
                if (procedure == null) {
                    // "% (All)": bold when the schema (or global) level has routine privileges (Execute, Alter routine)
                    if (hasLevelPrivilege(procedurePrivilegeTypes)) {
                        item.setFont(BaseThemeSettings.instance.treeAndTableFontBold);
                    }
                    continue;
                }
                if (grants != null) {
                    for (MySQLGrant grant : grants) {
                        if (grant.matches(selectedCatalog) && grant.matchesProcedure(procedure) && !grant.isEmpty()) {
                            item.setFont(BaseThemeSettings.instance.treeAndTableFontBold);
                            break;
                        }
                    }
                }
            }
        }
    }

    @Override
    public @NotNull RefreshResult refreshPart(@Nullable Object source, boolean force) {
        if (force ||
            (source instanceof DBNEvent event && event.getSource() == DBNEvent.UPDATE_ON_SAVE) ||
            !isLoaded
        ) {
            isLoaded = false;
            selectedTable = null;
            selectedColumn = null;
            selectedProcedure = null;
            selectedCatalogs.clear();
            if (selectedCatalog != null) {
                selectedCatalogs.add(selectedCatalog);
            }
            selectedTables.clear();
            selectedColumns.clear();
            selectedProcedures.clear();
            activatePart();
            return RefreshResult.REFRESHED;
        }
        return RefreshResult.IGNORED;
    }

    private class PageControl extends UserPageControl {
        public PageControl(Composite parent) {
            super(parent);
        }

        public @NotNull ProgressVisualizer<Collection<MySQLTableBase>> createTablesLoadVisualizer(
            @Nullable MySQLCatalog requestedCatalog
        ) {
            return new ProgressVisualizer<>() {
                @Override
                public void completeLoading(@Nullable Collection<MySQLTableBase> tables) {
                    super.completeLoading(tables);
                    if (tablesTable.isDisposed()) {
                        return;
                    }
                    // Discard a stale result: the user switched catalogs while this load was running
                    if (selectedCatalog != requestedCatalog) {
                        return;
                    }
                    catalogTables = tables == null ? null : new ArrayList<>(tables);
                    fillTables();
                    showTableColumns();
                    // Async load completion repaints parts of the page over already-drawn lists
                    if (!catalogsTable.isDisposed()) {
                        catalogsTable.redraw();
                    }
                }
            };
        }

        public @NotNull ProgressVisualizer<Collection<MySQLTableColumn>> createColumnsLoadVisualizer(
            @Nullable MySQLTableBase requestedTable
        ) {
            return new ProgressVisualizer<>() {
                @Override
                public void completeLoading(@Nullable Collection<MySQLTableColumn> columns) {
                    super.completeLoading(columns);
                    if (columnsTable.isDisposed()) {
                        return;
                    }
                    // Discard a stale result: the user switched tables while this load was running
                    if (selectedTable != requestedTable) {
                        return;
                    }
                    tableColumns = columns == null ? null : new ArrayList<>(columns);
                    fillColumns();
                    if (!tablesTable.isDisposed()) {
                        tablesTable.redraw();
                    }
                }
            };
        }

        public @NotNull ProgressVisualizer<Collection<MySQLProcedure>> createProceduresLoadVisualizer(
            @Nullable MySQLCatalog requestedCatalog
        ) {
            return new ProgressVisualizer<>() {
                @Override
                public void completeLoading(@Nullable Collection<MySQLProcedure> procedures) {
                    super.completeLoading(procedures);
                    if (proceduresTable.isDisposed()) {
                        return;
                    }
                    // Discard a stale result: the user switched catalogs while this load was running
                    if (selectedCatalog != requestedCatalog) {
                        return;
                    }
                    catalogProcedures = procedures == null ? null : new ArrayList<>(procedures);
                    fillProcedures();
                    if (!catalogsTable.isDisposed()) {
                        catalogsTable.redraw();
                    }
                }
            };
        }

        public ProgressVisualizer<java.util.List<MySQLPrivilege>> createPrivilegesLoadVisualizer() {
            return new ProgressVisualizer<>() {
                @Override
                public void completeLoading(@Nullable java.util.List<MySQLPrivilege> privs) {
                    super.completeLoading(privs);
                    List<MySQLPrivilege> otherPrivs = new ArrayList<>();
                    List<MySQLPrivilege> tablePrivs = new ArrayList<>();
                    List<MySQLPrivilege> procedurePrivs = new ArrayList<>();
                    List<MySQLPrivilege> columnPrivs = new ArrayList<>();
                    if (privs != null) {
                        for (MySQLPrivilege priv : privs) {
                            if (!priv.isApplicableToDatabase()) {
                                continue;
                            }
                            if (priv.getContext().contains("Procedure")) {
                                // Routine-level privileges (Execute, Alter routine, Grant option).
                                // They stay in the other panels too - they are valid on database level as well.
                                procedurePrivs.add(priv);
                            }
                            String name = priv.getName();
                            if (name.equalsIgnoreCase("Select") || name.equalsIgnoreCase("Insert") //$NON-NLS-1$ //$NON-NLS-2$
                                || name.equalsIgnoreCase("Update") || name.equalsIgnoreCase("References") //$NON-NLS-1$ //$NON-NLS-2$
                            ) {
                                // Privileges MySQL allows on individual columns
                                columnPrivs.add(priv);
                            }
                            if (priv.getContext().contains("Table")) {
                                tablePrivs.add(priv);
                            } else {
                                otherPrivs.add(priv);
                            }
                        }
                    }
                    columnPrivilegeTypes = columnPrivs;
                    tablePrivilegeTypes = tablePrivs;
                    otherPrivilegeTypes = otherPrivs;
                    procedurePrivilegeTypes = procedurePrivs;
                    allPrivilegeTypes = privs == null ? new ArrayList<>() : new ArrayList<>(privs);
                    tablePrivilegesTable.fillPrivileges(tablePrivs);
                    columnPrivilegesTable.fillPrivileges(columnPrivs);
                    procedurePrivilegesTable.fillPrivileges(procedurePrivs);
                    otherPrivilegesTable.fillPrivileges(otherPrivs);
                    loadGrants();
                }
            };
        }

    }


}