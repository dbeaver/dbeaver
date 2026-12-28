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

import org.eclipse.jface.action.IContributionManager;
import org.eclipse.jface.layout.PixelConverter;
import org.eclipse.jface.viewers.LabelProvider;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.ScrolledComposite;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.ui.dialogs.ElementListSelectionDialog;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ext.mysql.model.*;
import org.jkiss.dbeaver.ext.mysql.ui.config.MySQLCommandGrantPrivilege;
import org.jkiss.dbeaver.ext.mysql.ui.config.MySQLCommandRevokeObjectGrants;
import org.jkiss.dbeaver.ext.mysql.ui.controls.PrivilegeTableControl;
import org.jkiss.dbeaver.ext.mysql.ui.internal.MySQLUIMessages;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.edit.DBECommand;
import org.jkiss.dbeaver.model.edit.DBECommandContext;
import org.jkiss.dbeaver.model.edit.DBECommandReflector;
import org.jkiss.dbeaver.model.navigator.DBNEvent;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.load.DatabaseLoadService;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.LoadingJob;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.CustomSashForm;
import org.jkiss.dbeaver.ui.controls.ObjectEditorPageControl;
import org.jkiss.dbeaver.ui.editors.AbstractDatabaseObjectEditor;
import org.jkiss.dbeaver.ui.editors.DatabaseEditorUtils;
import org.jkiss.utils.CommonUtils;

import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Object-centric privileges editor: shows which users have grants on a schema/table/procedure
 * and lets them be edited with the standard editor Save/Revert/Refresh flow (deferred commands).
 */
public class MySQLObjectPrivilegesEditor extends AbstractDatabaseObjectEditor<DBSObject> {

    private static final Log log = Log.getLog(MySQLObjectPrivilegesEditor.class);

    private static final int SINGLE_LIST_WIDTH_IN_CHARS = 76;
    private static final int MULTIPLE_LISTS_WIDTH_IN_CHARS = 136;
    private static final int STACKED_PANES_HEIGHT_IN_CHARS = 32;

    private PageControl pageControl;
    private CustomSashForm sash;
    private Composite targets;
    private PixelConverter pixels;
    private Table usersTable;
    private Table tablesTable;
    private Table proceduresTable;
    private Table columnsTable;
    private Composite tablesGroup;
    private Composite proceduresGroup;
    private Composite columnsGroup;
    private PrivilegeTableControl tablePanel;
    private PrivilegeTableControl columnPanel;
    private PrivilegeTableControl procedurePanel;
    private PrivilegeTableControl otherPanel;
    private PrivilegeTableControl inheritedPanel;

    private boolean active;
    private boolean isLoaded;
    private boolean currentUserOnly;
    private SchemaPatternNotice patternNotice;
    private Label accessNotice;
    private Button usersAddButton;
    private List<MySQLUser> accounts = List.of();
    // Incremented on every load: a result of a superseded load (Refresh while loading) is dropped
    private int loadGeneration;
    // Commands added by the current user action: one click (or "-") may create several commands,
    // they are linked so a single Undo/Redo reverts/re-applies all of them
    private final List<DBECommand<?>> undoBatch = new ArrayList<>();
    private MySQLCatalog catalog;
    private MySQLTableBase rootTable;
    private MySQLProcedure rootProcedure;

    private List<MySQLUser> users = new ArrayList<>();
    private final Map<MySQLUser, List<MySQLGrant>> userGrants = new HashMap<>();
    private List<MySQLTableBase> catalogTables = new ArrayList<>();
    private List<MySQLProcedure> catalogProcedures = new ArrayList<>();
    // Whether the edited schema has tables/routines at all: their sections (with the "+" button that
    // creates the first object grant) are shown even when no grant targets an object yet
    private boolean schemaHasTables;
    private boolean schemaHasProcedures;
    private List<MySQLPrivilege> tablePrivTypes = new ArrayList<>();
    private List<MySQLPrivilege> procedurePrivTypes = new ArrayList<>();
    private List<MySQLPrivilege> columnPrivTypes = new ArrayList<>();
    private List<MySQLPrivilege> otherPrivTypes = new ArrayList<>();
    private final Map<MySQLTableBase, List<MySQLTableColumn>> tableColumnsCache = new HashMap<>();

    private MySQLUser selectedUser;
    private MySQLTableBase selectedTable;
    private MySQLTableColumn selectedColumn;
    private final List<MySQLTableColumn> selectedColumns = new ArrayList<>();
    private MySQLProcedure selectedProcedure;

    private Button usersRemoveButton;
    private Button tablesAddButton;
    private Button tablesRemoveButton;
    private Button proceduresAddButton;
    private Button proceduresRemoveButton;
    private Button columnsAddButton;
    private Button columnsRemoveButton;
    // Objects added via "+" that have no grants yet - kept in the lists until refresh
    private final Set<MySQLUser> extraUsers = new HashSet<>();
    private final Map<MySQLUser, Set<MySQLTableBase>> extraTables = new HashMap<>();
    private final Map<MySQLUser, Set<MySQLProcedure>> extraProcedures = new HashMap<>();
    private final Map<MySQLUser, Set<MySQLTableColumn>> extraColumns = new HashMap<>();
    private static final String ADD_TEXT = "+"; //$NON-NLS-1$
    private static final String REMOVE_TEXT = "-"; //$NON-NLS-1$

    private void resolveRoot() {
        DBSObject object = getDatabaseObject();
        rootTable = null;
        rootProcedure = null;
        if (object instanceof MySQLCatalog c) {
            catalog = c;
        } else if (object instanceof MySQLTableBase t) {
            catalog = t.getContainer();
            rootTable = t;
        } else if (object instanceof MySQLProcedure p) {
            catalog = p.getContainer();
            rootProcedure = p;
        }
    }

    @Override
    public void createPartControl(@NotNull Composite parent) {
        resolveRoot();
        pageControl = new PageControl(parent);
        accessNotice = new Label(pageControl, SWT.WRAP);
        accessNotice.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        accessNotice.setText(MySQLUIMessages.dialog_object_privileges_current_user_only);
        ((GridData) accessNotice.getLayoutData()).exclude = true;
        accessNotice.setVisible(false);
        patternNotice = new SchemaPatternNotice(pageControl);

        sash = new CustomSashForm(pageControl, SWT.HORIZONTAL);
        sash.setLayoutData(new GridData(GridData.FILL_BOTH));
        targets = createScrollablePane(sash);
        ((GridLayout) targets.getLayout()).makeColumnsEqualWidth = true;
        pixels = new PixelConverter(sash);

        {
            Composite usersGroup = UIUtils.createTitledComposite(
                targets, MySQLUIMessages.dialog_object_privileges_group_users, 1, GridData.FILL_BOTH);
            usersTable = new Table(usersGroup, SWT.BORDER | SWT.SINGLE | SWT.H_SCROLL | SWT.V_SCROLL);
            usersTable.setLayoutData(PrivilegeTableControl.listLayoutData(usersTable));
            usersTable.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                int index = usersTable.getSelectionIndex();
                selectedUser = index < 0 ? null : (MySQLUser) usersTable.getItem(index).getData();
                selectedTable = null;
                selectedColumn = null;
                selectedProcedure = null;
                fillObjectLists();
                updatePanels();
                updateButtons();
            }));
            Composite userButtons = UIUtils.createComposite(usersGroup, 2);
            usersAddButton = UIUtils.createPushButton(
                userButtons, ADD_TEXT, null, SelectionListener.widgetSelectedAdapter(e -> handleAddUser()));
            usersAddButton.setEnabled(false);
            usersRemoveButton = UIUtils.createPushButton(userButtons, REMOVE_TEXT, null, SelectionListener.widgetSelectedAdapter(e -> {
                handleRemoveUser();
            }));
            usersRemoveButton.setEnabled(false);
        }

        if (rootProcedure == null) {
            if (rootTable == null) {
                Composite tablesPane = UIUtils.createPlaceholder(targets, 1);
                tablesPane.setLayoutData(new GridData(GridData.FILL_BOTH));
                tablesGroup = UIUtils.createTitledComposite(
                    tablesPane, MySQLUIMessages.editors_user_editor_privileges_group_tables, 1,
                    GridData.FILL_BOTH);
                tablesTable = new Table(tablesGroup, SWT.BORDER | SWT.SINGLE | SWT.H_SCROLL | SWT.V_SCROLL);
                tablesTable.setLayoutData(PrivilegeTableControl.listLayoutData(tablesTable));
                tablesTable.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                    int index = tablesTable.getSelectionIndex();
                    selectedTable = index < 0 ? null : (MySQLTableBase) tablesTable.getItem(index).getData();
                    selectedColumn = null;
                    selectedProcedure = null;
                    if (proceduresTable != null) {
                        proceduresTable.deselectAll();
                    }
                    fillColumnsList();
                    updatePanels();
                    updateButtons();
                }));
                Composite tableButtons = UIUtils.createComposite(tablesGroup, 2);
                tablesAddButton = UIUtils.createPushButton(tableButtons, ADD_TEXT, null, SelectionListener.widgetSelectedAdapter(e -> {
                    handleAddTable();
                }));
                tablesAddButton.setEnabled(false);
                tablesRemoveButton = UIUtils.createPushButton(
                    tableButtons, REMOVE_TEXT, null,
                    SelectionListener.widgetSelectedAdapter(e -> {
                        handleRemoveTable();
                    }));
                tablesRemoveButton.setEnabled(false);

                proceduresGroup = UIUtils.createTitledComposite(
                    tablesPane, MySQLUIMessages.dialog_object_privileges_group_routines, 1,
                    GridData.FILL_BOTH);
                proceduresTable = new Table(proceduresGroup, SWT.BORDER | SWT.SINGLE | SWT.H_SCROLL | SWT.V_SCROLL);
                proceduresTable.setLayoutData(PrivilegeTableControl.listLayoutData(proceduresTable));
                proceduresTable.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                    int index = proceduresTable.getSelectionIndex();
                    selectedProcedure = index < 0 ? null : (MySQLProcedure) proceduresTable.getItem(index).getData();
                    selectedTable = null;
                    selectedColumn = null;
                    tablesTable.deselectAll();
                    fillColumnsList();
                    updatePanels();
                    updateButtons();
                }));
                Composite procButtons = UIUtils.createComposite(proceduresGroup, 2);
                proceduresAddButton = UIUtils.createPushButton(procButtons, ADD_TEXT, null, SelectionListener.widgetSelectedAdapter(e -> {
                    handleAddProcedure();
                }));
                proceduresAddButton.setEnabled(false);
                proceduresRemoveButton = UIUtils.createPushButton(
                    procButtons, REMOVE_TEXT, null,
                    SelectionListener.widgetSelectedAdapter(e -> {
                        handleRemoveProcedure();
                    }));
                proceduresRemoveButton.setEnabled(false);
            }
            columnsGroup = UIUtils.createTitledComposite(
                targets, MySQLUIMessages.editors_user_editor_privileges_group_columns, 1, GridData.FILL_BOTH);
            columnsTable = new Table(columnsGroup, SWT.BORDER | SWT.MULTI | SWT.H_SCROLL | SWT.V_SCROLL);
            columnsTable.setLayoutData(PrivilegeTableControl.listLayoutData(columnsTable));
            columnsTable.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                selectedColumns.clear();
                for (TableItem item : columnsTable.getSelection()) {
                    if (item.getData() != null) {
                        selectedColumns.add((MySQLTableColumn) item.getData());
                    }
                }
                selectedColumn = selectedColumns.isEmpty() ? null : selectedColumns.get(0);
                updatePanels();
                updateButtons();
            }));
            Composite columnButtons = UIUtils.createComposite(columnsGroup, 2);
            columnsAddButton = UIUtils.createPushButton(columnButtons, ADD_TEXT, null, SelectionListener.widgetSelectedAdapter(e -> {
                handleAddColumn();
            }));
            columnsAddButton.setEnabled(false);
            columnsRemoveButton = UIUtils.createPushButton(columnButtons, REMOVE_TEXT, null, SelectionListener.widgetSelectedAdapter(e -> {
                handleRemoveColumn();
            }));
            columnsRemoveButton.setEnabled(false);
        }

        {
            Composite panelsPane = createScrollablePane(sash);
            tablePanel = new PrivilegeTableControl(
                panelsPane, MySQLUIMessages.editors_user_editor_privileges_control_table_privileges, false);
            tablePanel.setLayoutData(new GridData(GridData.FILL_BOTH));
            columnPanel = new PrivilegeTableControl(
                panelsPane, MySQLUIMessages.editors_user_editor_privileges_control_column_privileges, false);
            columnPanel.setLayoutData(new GridData(GridData.FILL_BOTH));
            procedurePanel = new PrivilegeTableControl(
                panelsPane, MySQLUIMessages.editors_user_editor_privileges_control_procedure_privileges, false);
            procedurePanel.setLayoutData(new GridData(GridData.FILL_BOTH));
            otherPanel = new PrivilegeTableControl(
                panelsPane, MySQLUIMessages.editors_user_editor_privileges_control_other_privileges, false);
            otherPanel.setLayoutData(new GridData(GridData.FILL_BOTH));
            // Shown only next to the table privileges panel, which already holds the grant's Grant Option
            otherPanel.setShowGrantOption(false);
            // Editable panel for schema-wide (db.*) privileges that also apply to the selected object
            inheritedPanel = new PrivilegeTableControl(
                panelsPane, MySQLUIMessages.editors_object_privileges_control_schema_inherited, false);
            inheritedPanel.setLayoutData(new GridData(GridData.FILL_BOTH));

            addGrantListener(tablePanel, PanelKind.TABLE);
            addGrantListener(columnPanel, PanelKind.COLUMN);
            addGrantListener(procedurePanel, PanelKind.PROCEDURE);
            addGrantListener(otherPanel, PanelKind.OTHER);
            addGrantListener(inheritedPanel, PanelKind.SCHEMA);
        }

        updateScrollHeight(targets);
        sash.setWeights(30, 70);
        sash.addListener(SWT.Resize, event -> layoutTargets(false));
        pageControl.createOrSubstituteProgressPanel(getSite());
        pageControl.setInfo(MySQLUIMessages.dialog_object_privileges_title);
    }

    @Override
    public void setFocus() {
        if (pageControl != null) {
            pageControl.setFocus();
        }
    }

    @Override
    public synchronized void activatePart() {
        active = true;
        // Restore our actions on the shared Properties toolbar even when the grants are already loaded.
        pageControl.activate(true);
        if (isLoaded) {
            return;
        }
        isLoaded = true;
        // Do not accept edits against the previous account list while the replacement is loading.
        sash.setEnabled(false);
        final int generation = ++loadGeneration;
        LoadingJob.createService(
            new DatabaseLoadService<PrivData>(MySQLUIMessages.dialog_object_privileges_title, getExecutionContext()) {
                @Override
                public @NotNull PrivData evaluate(@NotNull DBRProgressMonitor monitor) throws InvocationTargetException {
                    try {
                        return loadData(monitor);
                    } catch (DBException e) {
                        throw new InvocationTargetException(e);
                    }
                }
            },
            pageControl.createLoadVisualizer(generation)
        ).schedule();
    }

    @Override
    public void deactivatePart() {
        active = false;
    }

    @Override
    public @NotNull RefreshResult refreshPart(@Nullable Object source, boolean force) {
        // Properties forwards refreshes to every folder, even when editing an unrelated column.
        boolean afterSave = source instanceof DBNEvent event && event.getSource() == DBNEvent.UPDATE_ON_SAVE;
        if ((!isLoaded && !active) || (!force && !afterSave)) {
            return RefreshResult.IGNORED;
        }
        if (force) {
            catalog.getDataSource().resetUsers();
        }
        isLoaded = false;
        loadGeneration++;
        tableColumnsCache.clear();
        extraUsers.clear();
        extraTables.clear();
        extraProcedures.clear();
        extraColumns.clear();
        selectedTable = null;
        selectedColumn = null;
        selectedColumns.clear();
        selectedProcedure = null;
        if (active) {
            activatePart();
        }
        return RefreshResult.REFRESHED;
    }

    private static final class PrivData {
        List<MySQLUser> accounts = List.of();
        boolean currentUserOnly;
        List<MySQLUser> users = new ArrayList<>();
        Map<MySQLUser, List<MySQLGrant>> userGrants = new HashMap<>();
        List<MySQLTableBase> catalogTables = new ArrayList<>();
        List<MySQLProcedure> catalogProcedures = new ArrayList<>();
        boolean schemaHasTables;
        boolean schemaHasProcedures;
        List<MySQLPrivilege> tablePrivs = new ArrayList<>();
        List<MySQLPrivilege> otherPrivs = new ArrayList<>();
        List<MySQLPrivilege> procedurePrivs = new ArrayList<>();
        List<MySQLPrivilege> columnPrivs = new ArrayList<>();
        List<MySQLTableColumn> rootTableColumns = new ArrayList<>();
    }

    private @NotNull PrivData loadData(@NotNull DBRProgressMonitor monitor) throws DBException {
        PrivData data = new PrivData();
        MySQLDataSource dataSource = catalog.getDataSource();
        for (MySQLPrivilege priv : dataSource.getPrivileges(monitor)) {
            if (!priv.isApplicableToDatabase()) {
                continue;
            }
            if (priv.getContext().contains("Procedure")) { //$NON-NLS-1$
                data.procedurePrivs.add(priv);
            }
            String name = priv.getName();
            if (name.equalsIgnoreCase("Select") || name.equalsIgnoreCase("Insert") //$NON-NLS-1$ //$NON-NLS-2$
                || name.equalsIgnoreCase("Update") || name.equalsIgnoreCase("References") //$NON-NLS-1$ //$NON-NLS-2$
            ) {
                data.columnPrivs.add(priv);
            }
            if (priv.getContext().contains("Table")) { //$NON-NLS-1$
                data.tablePrivs.add(priv);
            } else {
                data.otherPrivs.add(priv);
            }
        }
        MySQLDataSource.ObjectGrants objectGrants = dataSource.getObjectGrants(monitor, catalog);
        data.accounts = objectGrants.accounts();
        data.currentUserOnly = objectGrants.currentUserOnly();
        for (var entry : objectGrants.grants().entrySet()) {
            MySQLUser user = entry.getKey();
            List<MySQLGrant> catalogGrants = new ArrayList<>();
            boolean relevant = false;
            for (MySQLGrant grant : entry.getValue()) {
                if (grant.isEmpty() || !grant.matches(catalog)) {
                    continue;
                }
                catalogGrants.add(grant);
                relevant |= isRelevantGrant(grant, data.tablePrivs, data.procedurePrivs);
            }
            if (relevant || data.currentUserOnly) {
                data.users.add(user);
                data.userGrants.put(user, catalogGrants);
            }
        }
        if (rootTable == null && rootProcedure == null) {
            Set<String> tableNames = new LinkedHashSet<>();
            Set<String> procedureNames = new LinkedHashSet<>();
            for (List<MySQLGrant> grantList : data.userGrants.values()) {
                for (MySQLGrant grant : grantList) {
                    String name = grant.getTable();
                    if (name == null || "*".equals(name)) { //$NON-NLS-1$
                        continue;
                    }
                    if (grant.getObjectType() == MySQLGrant.ObjectType.TABLE) {
                        tableNames.add(name);
                    } else {
                        procedureNames.add(name);
                    }
                }
            }
            for (String name : tableNames) {
                MySQLTableBase t = catalog.getTableCache().getObject(monitor, catalog, name);
                if (t != null) {
                    data.catalogTables.add(t);
                }
            }
            data.schemaHasTables = !catalog.getTableCache().getAllObjects(monitor, catalog).isEmpty();
            Collection<MySQLProcedure> procedures = catalog.getProceduresCache().getAllObjects(monitor, catalog);
            data.schemaHasProcedures = !procedures.isEmpty();
            if (!procedureNames.isEmpty()) {
                // A procedure and a function may share a name: match each routine by name AND type
                // instead of a name-only cache lookup, which would return just one of them
                for (MySQLProcedure p : procedures) {
                    if (hasProcedureGrant(data.userGrants.values(), p)) {
                        data.catalogProcedures.add(p);
                    }
                }
            }
        }
        if (rootTable != null) {
            List<MySQLTableColumn> attributes = rootTable.getAttributes(monitor);
            if (attributes != null) {
                data.rootTableColumns.addAll(attributes);
            }
        }
        return data;
    }

    private static boolean hasProcedureGrant(@NotNull Collection<List<MySQLGrant>> grantLists, @NotNull MySQLProcedure procedure) {
        for (List<MySQLGrant> grants : grantLists) {
            for (MySQLGrant grant : grants) {
                if (grant.matchesProcedure(procedure)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void applyData(@NotNull PrivData data) {
        accounts = data.accounts;
        currentUserOnly = data.currentUserOnly;
        ((GridData) accessNotice.getLayoutData()).exclude = !currentUserOnly;
        accessNotice.setVisible(currentUserOnly);
        pageControl.layout(true, true);
        users = data.users;
        userGrants.clear();
        userGrants.putAll(data.userGrants);
        catalogTables = data.catalogTables;
        catalogProcedures = data.catalogProcedures;
        schemaHasTables = data.schemaHasTables;
        schemaHasProcedures = data.schemaHasProcedures;
        tablePrivTypes = data.tablePrivs;
        procedurePrivTypes = data.procedurePrivs;
        columnPrivTypes = data.columnPrivs;
        otherPrivTypes = data.otherPrivs;
        if (rootTable != null) {
            tableColumnsCache.put(rootTable, data.rootTableColumns);
        }

        tablePanel.fillPrivileges(tablePrivTypes);
        columnPanel.fillPrivileges(columnPrivTypes);
        procedurePanel.fillPrivileges(procedurePrivTypes);
        otherPanel.fillPrivileges(data.otherPrivs);

        usersTable.removeAll();
        for (MySQLUser user : users) {
            TableItem item = new TableItem(usersTable, SWT.NONE);
            item.setText(user.getName());
            item.setImage(DBeaverIcons.getImage(DBIcon.TREE_USER));
            item.setData(user);
        }
        UIUtils.packColumns(usersTable);
        if (!users.isEmpty()) {
            usersTable.setSelection(0);
            selectedUser = users.getFirst();
        } else {
            selectedUser = null;
        }
        fillObjectLists();
        updatePanels();
        updateButtons();
    }

    // ==== user/grant helpers ====

    /**
     * Whether the grant makes its user show up in this editor: in a table/routine editor a direct
     * grant on the object or an inherited schema-wide one holding a privilege applicable to the object
     * (e.g. EXECUTE on db.* doesn't make a user of a table), in a schema editor any grant of the schema.
     */
    private boolean isRelevantGrant(
        @NotNull MySQLGrant grant,
        @NotNull List<MySQLPrivilege> tablePrivs,
        @NotNull List<MySQLPrivilege> procedurePrivs
    ) {
        if (rootTable != null) {
            return grant.matches(rootTable)
                || (isSchemaLevelGrant(grant) && hasAnyPrivilegeOf(grant, tablePrivs));
        }
        if (rootProcedure != null) {
            return grant.matchesProcedure(rootProcedure)
                || (isSchemaLevelGrant(grant) && hasAnyPrivilegeOf(grant, procedurePrivs));
        }
        return true;
    }

    private static boolean isSchemaLevelGrant(@NotNull MySQLGrant grant) {
        return grant.getObjectType() == MySQLGrant.ObjectType.TABLE && grant.isAllTables();
    }

    private static boolean hasAnyPrivilegeOf(@NotNull MySQLGrant grant, @NotNull List<MySQLPrivilege> privileges) {
        if (grant.isAllPrivileges()) {
            return true;
        }
        for (MySQLPrivilege priv : grant.getPrivileges()) {
            if (privileges.contains(priv)) {
                return true;
            }
        }
        return false;
    }

    private @NotNull List<MySQLGrant> grantsOfSelectedUser() {
        List<MySQLGrant> grants = selectedUser == null ? null : userGrants.get(selectedUser);
        return grants == null ? Collections.emptyList() : grants;
    }

    /**
     * Whether the user has a grant on the edited object itself (not merely inherited schema-wide
     * access). Removing a user is object-scoped, so the "-" action is meaningful only in that case.
     */
    private boolean hasObjectScopedGrant(@NotNull MySQLUser user) {
        List<MySQLGrant> grants = userGrants.get(user);
        if (grants == null) {
            return false;
        }
        for (MySQLGrant grant : grants) {
            if (grant.isSchemaPattern()) {
                continue;
            }
            if (rootTable != null) {
                if (grant.matches(rootTable)) {
                    return true;
                }
            } else if (rootProcedure != null) {
                if (grant.matchesProcedure(rootProcedure)) {
                    return true;
                }
            } else {
                return true;
            }
        }
        return false;
    }

    // ==== list/panel filling (mirrors user editor semantics, keyed by selected user) ====

    private void fillObjectLists() {
        if (rootProcedure != null) {
            return;
        }
        if (rootTable == null) {
            tablesTable.removeAll();
            {
                TableItem item = new TableItem(tablesTable, SWT.NONE);
                item.setText(MySQLUIMessages.editors_user_editor_privileges_all_objects);
                item.setImage(DBeaverIcons.getImage(DBIcon.TREE_TABLE));
            }
            Set<MySQLTableBase> shownTables = new LinkedHashSet<>(catalogTables);
            shownTables.addAll(extraTables.getOrDefault(selectedUser, Collections.emptySet()));
            for (MySQLTableBase table : shownTables) {
                Set<MySQLTableBase> extra = extraTables.getOrDefault(selectedUser, Collections.emptySet());
                if (userHasTableGrant(table) || extra.contains(table)) {
                    TableItem item = new TableItem(tablesTable, SWT.NONE);
                    item.setText(table.getName());
                    item.setImage(DBeaverIcons.getImage(table.isView() ? DBIcon.TREE_VIEW : DBIcon.TREE_TABLE));
                    item.setData(table);
                }
            }
            if (selectedProcedure == null) {
                tablesTable.setSelection(0);
            }
            UIUtils.packColumns(tablesTable);

            proceduresTable.removeAll();
            Set<MySQLProcedure> shownProcedures = new LinkedHashSet<>(catalogProcedures);
            shownProcedures.addAll(extraProcedures.getOrDefault(selectedUser, Collections.emptySet()));
            for (MySQLProcedure procedure : shownProcedures) {
                boolean hasGrant = false;
                for (MySQLGrant grant : grantsOfSelectedUser()) {
                    if (grant.matchesProcedure(procedure)) {
                        hasGrant = true;
                        break;
                    }
                }
                Set<MySQLProcedure> extra = extraProcedures.getOrDefault(selectedUser, Collections.emptySet());
                if (hasGrant || extra.contains(procedure)) {
                    TableItem item = new TableItem(proceduresTable, SWT.NONE);
                    item.setText(procedure.getName());
                    item.setImage(DBeaverIcons.getImage(MySQLUserEditorPrivileges.getRoutineIcon(procedure)));
                    item.setData(procedure);
                }
            }
            UIUtils.packColumns(proceduresTable);
        }
        fillColumnsList();
    }

    private boolean userHasTableGrant(@NotNull MySQLTableBase table) {
        for (MySQLGrant grant : grantsOfSelectedUser()) {
            if (grant.matches(table)) {
                return true;
            }
        }
        return false;
    }

    private void fillColumnsList() {
        if (columnsTable == null) {
            return;
        }
        columnsTable.removeAll();
        MySQLTableBase table = rootTable != null ? rootTable : selectedTable;
        if (table != null) {
            Set<MySQLTableColumn> extra = extraColumns.getOrDefault(selectedUser, Collections.emptySet());
            for (MySQLTableColumn column : loadColumns(table)) {
                boolean hasGrant = false;
                for (MySQLGrant grant : grantsOfSelectedUser()) {
                    if (grant.matches(table) && grant.hasColumnPrivileges(column.getName())) {
                        hasGrant = true;
                        break;
                    }
                }
                if (hasGrant || extra.contains(column)) {
                    TableItem item = new TableItem(columnsTable, SWT.NONE);
                    item.setText(column.getName());
                    item.setImage(DBeaverIcons.getImage(DBIcon.TREE_COLUMN));
                    item.setData(column);
                }
            }
        }
        selectedColumn = null;
        selectedColumns.clear();
        UIUtils.packColumns(columnsTable);
        updateObjectSections();
    }

    private @NotNull List<MySQLTableColumn> loadColumns(@NotNull MySQLTableBase table) {
        List<MySQLTableColumn> columns = tableColumnsCache.get(table);
        if (columns != null) {
            return columns;
        }
        final List<MySQLTableColumn> loaded = new ArrayList<>();
        try {
            UIUtils.runInProgressService(monitor -> {
                try {
                    List<MySQLTableColumn> attributes = table.getAttributes(monitor);
                    if (attributes != null) {
                        loaded.addAll(attributes);
                    }
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            });
        } catch (InvocationTargetException e) {
            log.error("Error loading table columns", e.getTargetException()); //$NON-NLS-1$
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        tableColumnsCache.put(table, loaded);
        return loaded;
    }

    private void updatePanels() {
        boolean editable = !currentUserOnly && selectedUser != null;
        List<MySQLGrant> grants = grantsOfSelectedUser();
        patternNotice.update(grants, List.of(catalog));
        MySQLProcedure procedure = rootProcedure != null ? rootProcedure : selectedProcedure;
        MySQLTableBase table = rootTable != null ? rootTable : selectedTable;
        if (procedure != null) {
            // Only routine-specific grants are editable here. Schema-wide (db.*) privileges are
            // shown in a separate editable panel below.
            List<MySQLGrant> matched = new ArrayList<>();
            for (MySQLGrant grant : grants) {
                if (grant.matchesProcedure(procedure)) {
                    matched.add(grant);
                }
            }
            procedurePanel.fillGrants(matched, editable);
            boolean hasInherited = fillInherited(grants, procedurePrivTypes, editable);
            showPanels(false, false, true, false, hasInherited);
            return;
        }
        if (selectedColumn != null && table != null) {
            List<MySQLTableColumn> cols = selectedColumns.isEmpty() ? List.of(selectedColumn) : selectedColumns;
            Set<MySQLPrivilege> enabledAll = new HashSet<>();
            List<MySQLPrivilege> partial = new ArrayList<>();
            boolean grantOption = false;
            for (MySQLGrant grant : grants) {
                if (grant.matches(table) && grant.isGrantOption()) {
                    grantOption = true;
                }
            }
            for (MySQLPrivilege priv : columnPrivTypes) {
                int count = 0;
                for (MySQLTableColumn col : cols) {
                    for (MySQLGrant grant : grants) {
                        if (grant.matches(table) && grant.hasColumnPrivilege(priv, col.getName())) {
                            count++;
                            break;
                        }
                    }
                }
                if (count == cols.size()) {
                    enabledAll.add(priv);
                } else if (count > 0) {
                    partial.add(priv);
                }
            }
            columnPanel.fillCheckedPrivileges(enabledAll, partial, grantOption, false, editable);
            showPanels(false, true, false, false, false);
            return;
        }
        List<MySQLGrant> matched = new ArrayList<>();
        for (MySQLGrant grant : grants) {
            if (!grant.isSchemaPattern() && grant.matches(table)) {
                matched.add(grant);
            }
        }
        if (table == null) {
            // Schema (or % All) level: these grants ARE the schema-wide ones (db.*)
            tablePanel.fillGrants(matched, editable);
            otherPanel.fillGrants(matched, editable);
            showPanels(true, false, false, true, false);
        } else {
            // Only table-specific grants are editable here; schema-wide (db.*) privileges that also
            // apply to this table are shown in the separate editable panel below.
            tablePanel.fillGrants(matched, editable);
            boolean hasInherited = fillInherited(grants, tablePrivTypes, editable);
            showPanels(true, false, false, false, hasInherited);
        }
    }

    /**
     * Fills the editable "schema privileges" panel with the user's schema-wide (db.*) grants.
     * Toggling there grants/revokes on db.* (affecting the whole schema).
     *
     * @return true if there is at least one such grant (panel should be shown)
     */
    private boolean fillInherited(@NotNull List<MySQLGrant> grants, @NotNull List<MySQLPrivilege> privTypes, boolean editable) {
        List<MySQLGrant> schemaGrants = new ArrayList<>();
        for (MySQLGrant grant : grants) {
            if (isSchemaLevelGrant(grant) && !grant.isSchemaPattern()) {
                schemaGrants.add(grant);
            }
        }
        if (schemaGrants.isEmpty()) {
            return false;
        }
        inheritedPanel.fillPrivileges(privTypes);
        inheritedPanel.fillGrants(schemaGrants, editable);
        return true;
    }

    // SCHEMA targets db.* (schema-wide) - used by the editable "schema inherited" panel
    private enum PanelKind { TABLE, COLUMN, PROCEDURE, OTHER, SCHEMA }

    private void addGrantListener(@NotNull PrivilegeTableControl panel, @NotNull PanelKind kind) {
        panel.addListener(SWT.Modify, event -> {
            if (!PrivilegeTableControl.isContinuedAction(event)) {
                startUndoBatch();
            }
            if (currentUserOnly || selectedUser == null) {
                return;
            }
            final MySQLUser user = selectedUser;
            final MySQLPrivilege privilege = (MySQLPrivilege) event.data;
            final boolean isGrant = event.detail >= 1;
            final boolean withGrantOption = event.detail == 2;
            final MySQLTableBase table = (kind == PanelKind.TABLE || kind == PanelKind.COLUMN)
                ? (rootTable != null ? rootTable : selectedTable) : null;
            final MySQLProcedure procedure = kind == PanelKind.PROCEDURE
                ? (rootProcedure != null ? rootProcedure : selectedProcedure) : null;
            if (kind == PanelKind.PROCEDURE && procedure == null) {
                return;
            }
            List<MySQLTableColumn> columns = null;
            if (kind == PanelKind.COLUMN) {
                if (table == null || selectedColumns.isEmpty()) {
                    return;
                }
                columns = new ArrayList<>();
                // With several columns in a mixed (tri-state) state only the columns actually changing
                // are targeted: REVOKE of a column privilege that isn't held fails the whole statement
                boolean multi = selectedColumns.size() > 1;
                for (MySQLTableColumn column : selectedColumns) {
                    if (!multi || hasColumnPrivilege(user, table, column, privilege) != isGrant) {
                        columns.add(column);
                    }
                }
                if (columns.isEmpty()) {
                    return;
                }
            }
            String schemaPattern = null;
            Map<MySQLTableColumn, String> storedNames = Collections.emptyMap();
            if (columns != null) {
                // A REVOKE names each column as the grant stores it: taken before the local update drops it
                if (!isGrant) {
                    storedNames = getStoredColumnNames(user, table, columns, privilege);
                }
                for (MySQLTableColumn c : columns) {
                    updateLocalGrant(user, privilege, isGrant, withGrantOption, table, procedure, c, null);
                }
            } else {
                MySQLGrant row = updateLocalGrant(user, privilege, isGrant, withGrantOption, table, procedure, null, null);
                schemaPattern = row.getWildcardSchemaPattern(catalog);
            }
            MySQLCommandGrantPrivilege command =
                applyUserPrivilegeChange(user, privilege, isGrant, withGrantOption, table, procedure, columns, schemaPattern);
            if (command != null) {
                command.setStoredColumnNames(privilege, storedNames);
                command.preserveColumnPrivileges(grantsOfSelectedUser(), privilege);
            }
        });
    }

    @NotNull
    private Map<MySQLTableColumn, String> getStoredColumnNames(
        @NotNull MySQLUser user, @Nullable MySQLTableBase table,
        @NotNull List<MySQLTableColumn> columns, @NotNull MySQLPrivilege privilege
    ) {
        Map<MySQLTableColumn, String> result = new HashMap<>();
        for (MySQLTableColumn column : columns) {
            for (MySQLGrant grant : userGrants.getOrDefault(user, Collections.emptyList())) {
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

    /**
     * The schema-level grant row a command addresses by its stored pattern ({@code null} pattern - the
     * exact schema row), or {@code null} to let the local update pick/create the row.
     */
    @Nullable
    private MySQLGrant findSchemaRow(@NotNull MySQLUser user, @Nullable String schemaPattern) {
        for (MySQLGrant grant : userGrants.getOrDefault(user, Collections.emptyList())) {
            if (isSchemaLevelGrant(grant) && !grant.isSchemaPattern()
                && CommonUtils.equalObjects(grant.getWildcardSchemaPattern(catalog), schemaPattern)) {
                return grant;
            }
        }
        return null;
    }

    private boolean hasColumnPrivilege(
        @NotNull MySQLUser user, @NotNull MySQLTableBase table, @NotNull MySQLTableColumn column, @NotNull MySQLPrivilege privilege
    ) {
        for (MySQLGrant grant : userGrants.getOrDefault(user, Collections.emptyList())) {
            if (grant.matches(catalog) && grant.matches(table)
                && (privilege.isGrantOption() ? grant.isGrantOption() : grant.hasColumnPrivilege(privilege, column.getName()))
            ) {
                return true;
            }
        }
        return false;
    }

    /**
     * Folds one privilege toggle into a GRANT/REVOKE command of the current action per (user, object,
     * direction), so e.g. "Check All" collapses into one statement. A later action gets its own command
     * and stays one Undo step; an exact opposite of an earlier command is cancelled by the command merge.
     *
     * @return the queued command holding the change, or {@code null} if it cancelled a pending command out
     */
    @Nullable
    private MySQLCommandGrantPrivilege applyUserPrivilegeChange(
        @NotNull MySQLUser user, @NotNull MySQLPrivilege privilege, boolean isGrant, boolean withGrantOption,
        @Nullable MySQLTableBase table, @Nullable MySQLProcedure procedure, @Nullable List<MySQLTableColumn> columns,
        @Nullable String schemaPattern
    ) {
        DBECommandContext ctx = getEditorInput().getCommandContext();
        MySQLCommandGrantPrivilege opposite = findPendingUserCommand(user, !isGrant, schemaPattern, table, procedure, columns);
        if (opposite != null) {
            // For a pending GRANT this also drops WITH GRANT OPTION together with its pseudo-privilege
            if (opposite.removePrivilege(privilege)) {
                if (opposite.isEmptyCommand()) {
                    ctx.removeCommand(opposite);
                    // The next command of this action links to the previous one still queued
                    undoBatch.remove(opposite);
                } else {
                    ctx.updateCommand(opposite, null);
                }
                return null;
            }
        }
        MySQLCommandGrantPrivilege pending = findPendingUserCommand(user, isGrant, schemaPattern, table, procedure, columns);
        if (pending != null) {
            pending.addPrivilege(privilege);
            ctx.updateCommand(pending, null);
            return pending;
        }
        MySQLCommandGrantPrivilege command = createCommand(user, isGrant, withGrantOption, table, procedure, columns, privilege);
        command.setSchemaPattern(schemaPattern);
        addUserCommand(command);
        return command;
    }

    @Nullable
    private MySQLCommandGrantPrivilege findPendingUserCommand(
        @NotNull MySQLUser user, boolean grantDirection, @Nullable String schemaPattern,
        @Nullable MySQLTableBase table, @Nullable MySQLProcedure procedure, @Nullable List<MySQLTableColumn> columns
    ) {
        DBECommandContext ctx = getEditorInput().getCommandContext();
        if (ctx == null) {
            return null;
        }
        for (DBECommand<?> command : ctx.getFinalCommands()) {
            if (command instanceof MySQLCommandGrantPrivilege g
                && undoBatch.contains(g)
                && g.getObject() == user
                && g.isGrant() == grantDirection
                && g.hasSameTarget(catalog, schemaPattern, table, procedure, columns)
            ) {
                return g;
            }
        }
        return null;
    }

    // The commands operate on MySQLUser while this editor's object is the schema/table/procedure;
    // they are added straight to the command context, which handles them by their own object manager.
    private void addUserCommand(@NotNull MySQLCommandGrantPrivilege command) {
        addBatchCommand(command, privilegeChangeReflector);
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
        // Undo of a GRANT means the privileges are not granted, undo of a REVOKE - that they are
        final boolean granted = command.isGrant() == apply;
        final MySQLUser user = command.getObject();
        final List<MySQLTableColumn> columns = command.getColumns();
        for (MySQLPrivilege privilege : command.getPrivileges()) {
            if (CommonUtils.isEmpty(columns)) {
                updateLocalGrant(
                    user, privilege, granted, granted, command.getTable(), command.getProcedure(), null,
                    command.getTable() == null && command.getProcedure() == null
                        ? findSchemaRow(user, command.getSchemaPattern()) : null);
            } else {
                for (MySQLTableColumn column : columns) {
                    String columnName = command.getColumnName(privilege, column);
                    updateLocalGrant(user, privilege, granted, granted, command.getTable(), null, column, columnName, null);
                }
            }
        }
        refreshAfterUndoRedo();
    }

    /**
     * Rebuilds the lists and panels after Undo/Redo changed the local grants, keeping the current
     * user/object selection when it is still shown.
     */
    private void refreshAfterUndoRedo() {
        if (usersTable == null || usersTable.isDisposed()) {
            return;
        }
        if (selectedUser != null && !users.contains(selectedUser)) {
            selectedUser = null;
        }
        final MySQLTableBase table = selectedTable;
        final MySQLProcedure procedure = selectedProcedure;
        rebuildUsersTable();
        selectUserItem(selectedUser);
        fillObjectLists();
        if (tablesTable != null) {
            if (table != null && shownData(tablesTable).contains(table)) {
                selectTableByData(tablesTable, table);
            } else {
                selectedTable = null;
            }
            if (procedure != null && shownData(proceduresTable).contains(procedure)) {
                tablesTable.deselectAll();
                selectTableByData(proceduresTable, procedure);
            } else {
                selectedProcedure = null;
            }
            fillColumnsList();
        }
        updatePanels();
        updateButtons();
    }

    private @NotNull MySQLCommandGrantPrivilege createCommand(
        @NotNull MySQLUser user, boolean isGrant, boolean withGrantOption,
        @Nullable MySQLTableBase table, @Nullable MySQLProcedure procedure,
        @Nullable List<MySQLTableColumn> columns, @NotNull MySQLPrivilege privilege
    ) {
        if (procedure != null) {
            return new MySQLCommandGrantPrivilege(user, isGrant, withGrantOption, catalog, procedure, privilege);
        }
        if (columns != null && !columns.isEmpty()) {
            return new MySQLCommandGrantPrivilege(user, isGrant, withGrantOption, catalog, table, columns, privilege);
        }
        return new MySQLCommandGrantPrivilege(user, isGrant, withGrantOption, catalog, table, privilege);
    }

    /**
     * Reflects a pending change in the in-memory grant list of the user so the UI stays consistent
     * before the change is saved.
     *
     * @return the grant row that was updated (or created)
     */
    @NotNull
    private MySQLGrant updateLocalGrant(
        @NotNull MySQLUser user, @NotNull MySQLPrivilege privilege, boolean isGrant, boolean withGrantOption,
        @Nullable MySQLTableBase table, @Nullable MySQLProcedure procedure, @Nullable MySQLTableColumn column,
        @Nullable MySQLGrant row
    ) {
        return updateLocalGrant(
            user, privilege, isGrant, withGrantOption, table, procedure, column, column == null ? null : column.getName(), row);
    }

    /**
     * Same as above with an explicit column name: Undo of a REVOKE restores the spelling the grant stored.
     *
     * @param columnName the name a column privilege is stored under
     */
    @NotNull
    private MySQLGrant updateLocalGrant(
        @NotNull MySQLUser user, @NotNull MySQLPrivilege privilege, boolean isGrant, boolean withGrantOption,
        @Nullable MySQLTableBase table, @Nullable MySQLProcedure procedure, @Nullable MySQLTableColumn column,
        @Nullable String columnName, @Nullable MySQLGrant row
    ) {
        List<MySQLGrant> grants = userGrants.computeIfAbsent(user, u -> new ArrayList<>());
        MySQLGrant target = row != null ? row : MySQLGrant.findDirectGrant(
            grants, catalog, table, procedure, column == null ? null : column.getName(), privilege);
        if (target == null) {
            MySQLGrant.ObjectType type = procedure != null
                ? (procedure.getProcedureType() == org.jkiss.dbeaver.model.struct.rdb.DBSProcedureType.FUNCTION
                    ? MySQLGrant.ObjectType.FUNCTION : MySQLGrant.ObjectType.PROCEDURE)
                : MySQLGrant.ObjectType.TABLE;
            String objName = procedure != null ? procedure.getName() : (table == null ? "*" : table.getName()); //$NON-NLS-1$
            // A new schema-level row is stored under the escaped schema name, as its GRANT addresses it
            String schemaName = procedure == null && table == null ? MySQLGrant.getSchemaGrantName(catalog) : catalog.getName();
            target = new MySQLGrant(user, new ArrayList<>(), schemaName, objName, false, false, type);
            grants.add(target);
        }
        if (privilege.isGrantOption()) {
            // Only the grant-option pseudo-privilege changes the WITH GRANT OPTION flag
            target.setGrantOption(withGrantOption);
        } else if (column != null && columnName != null) {
            if (isGrant) {
                target.addColumnPrivilege(privilege, columnName);
            } else {
                target.removeColumnPrivilege(privilege, columnName);
            }
        } else if (isGrant) {
            target.addPrivilege(privilege);
        } else {
            // ALL PRIVILEGES must become an explicit list first, or the flag keeps reporting the privilege
            List<MySQLPrivilege> levelPrivileges = new ArrayList<>(procedure != null ? procedurePrivTypes : tablePrivTypes);
            if (procedure == null && table == null) {
                levelPrivileges.addAll(otherPrivTypes);
            }
            target.expandAllPrivileges(levelPrivileges);
            target.removePrivilege(privilege);
        }
        user.clearGrantsCache();
        return target;
    }

    /**
     * Shows Tables/Procedures/Columns sections only when there is something to show
     * (no procedures in the schema -> no Procedures section; no table selected -> no Columns).
     */
    private void updateObjectSections() {
        if (columnsGroup == null || columnsGroup.isDisposed()) {
            return;
        }
        boolean changed = false;
        if (proceduresGroup != null) {
            boolean hasProcedures = schemaHasProcedures || !catalogProcedures.isEmpty()
                || !extraProcedures.getOrDefault(selectedUser, Collections.emptySet()).isEmpty();
            changed |= setSectionVisible(proceduresGroup, hasProcedures);
        }
        if (tablesGroup != null) {
            boolean hasTables = schemaHasTables || !catalogTables.isEmpty()
                || !extraTables.getOrDefault(selectedUser, Collections.emptySet()).isEmpty();
            changed |= setSectionVisible(tablesGroup, hasTables);
        }
        MySQLTableBase table = rootTable != null ? rootTable : selectedTable;
        changed |= setSectionVisible(columnsGroup, table != null);
        if (changed) {
            layoutTargets(true);
        }
    }

    private static boolean setSectionVisible(@NotNull Composite group, boolean visible) {
        Composite host = group.getParent();
        GridData gd = (GridData) host.getLayoutData();
        if (gd.exclude == visible) {
            gd.exclude = !visible;
            host.setVisible(visible);
            return true;
        }
        return false;
    }

    @NotNull
    private static Composite createScrollablePane(@NotNull Composite parent) {
        ScrolledComposite scroll = new ScrolledComposite(parent, SWT.V_SCROLL);
        scroll.setExpandHorizontal(true);
        scroll.setExpandVertical(true);
        scroll.setShowFocusedControl(true);
        Composite content = UIUtils.createPlaceholder(scroll, 1);
        scroll.setContent(content);
        return content;
    }

    static void updateScrollHeight(@NotNull Composite content) {
        // Measure only visible sections, including their headers, buttons and the lists' preferred rows.
        ScrolledComposite scroll = (ScrolledComposite) content.getParent();
        scroll.setMinHeight(content.computeSize(SWT.DEFAULT, SWT.DEFAULT, true).y);
        content.layout(true, true);
    }

    record PaneLayout(int orientation, int columns) {
    }

    @NotNull
    static PaneLayout chooseLayout(
        @NotNull Rectangle area,
        @NotNull PixelConverter pixels,
        boolean schema,
        boolean hasColumns
    ) {
        boolean compact = area.width < pixels.convertWidthInCharsToPixels(MULTIPLE_LISTS_WIDTH_IN_CHARS);
        // A short page needs the full height for both panes. Stack only if width forces it
        // or there is enough room for the extra schema lists above the privileges.
        boolean narrow = area.width < pixels.convertWidthInCharsToPixels(SINGLE_LIST_WIDTH_IN_CHARS);
        boolean tall = area.height >= pixels.convertHeightInCharsToPixels(STACKED_PANES_HEIGHT_IN_CHARS);
        boolean above = narrow || (schema && compact && tall);
        int columns = 1;
        if (!compact || above) {
            columns += schema ? 1 : 0;
            columns += hasColumns ? 1 : 0;
        }
        return new PaneLayout(above ? SWT.VERTICAL : SWT.HORIZONTAL, columns);
    }

    private void layoutTargets(boolean sectionsChanged) {
        Rectangle area = sash.getClientArea();
        if (area.width == 0) {
            if (sectionsChanged) {
                updateScrollHeight(targets);
            }
            return;
        }
        boolean schema = rootTable == null && rootProcedure == null;
        boolean hasColumns = rootTable != null || (columnsGroup != null && columnsGroup.getParent().getVisible());
        PaneLayout mode = chooseLayout(area, pixels, schema, hasColumns);
        GridLayout layout = (GridLayout) targets.getLayout();
        boolean modeChanged = sash.getOrientation() != mode.orientation() || (layout.numColumns == 1) != (mode.columns() == 1);
        layout.numColumns = mode.columns();
        if (modeChanged) {
            sash.setOrientation(mode.orientation());
            int percent = mode.orientation() == SWT.VERTICAL ? 38 : mode.columns() == 1 ? 30 : schema ? 55 : 42;
            sash.setWeights(percent, 100 - percent);
        }
        if (modeChanged || sectionsChanged) {
            updateScrollHeight(targets);
        }
    }

    private void updateButtons() {
        if (usersRemoveButton == null || usersRemoveButton.isDisposed()) {
            return;
        }
        usersAddButton.setEnabled(!currentUserOnly);
        boolean editable = !currentUserOnly && selectedUser != null;
        usersRemoveButton.setEnabled(editable && hasObjectScopedGrant(selectedUser));
        if (tablesAddButton != null) {
            tablesAddButton.setEnabled(editable);
            tablesRemoveButton.setEnabled(editable && selectedTable != null);
        }
        if (proceduresAddButton != null) {
            proceduresAddButton.setEnabled(editable);
            proceduresRemoveButton.setEnabled(editable && selectedProcedure != null);
        }
        if (columnsAddButton != null) {
            MySQLTableBase table = rootTable != null ? rootTable : selectedTable;
            columnsAddButton.setEnabled(editable && table != null);
            columnsRemoveButton.setEnabled(editable && selectedColumn != null);
        }
    }

    // ==== add ("+") handlers ====

    private void handleAddUser() {
        List<MySQLUser> candidates = new ArrayList<>();
        for (MySQLUser user : accounts) {
            if (!users.contains(user)) {
                candidates.add(user);
            }
        }
        List<MySQLUser> chosen = selectObjects(candidates, MySQLUIMessages.dialog_object_privileges_add_user, DBIcon.TREE_USER);
        if (chosen == null) {
            return;
        }
        for (MySQLUser user : chosen) {
            if (!users.contains(user)) {
                users.add(user);
                extraUsers.add(user);
                userGrants.computeIfAbsent(user, u -> new ArrayList<>());
                TableItem item = new TableItem(usersTable, SWT.NONE);
                item.setText(user.getName());
                item.setImage(DBeaverIcons.getImage(DBIcon.TREE_USER));
                item.setData(user);
            }
        }
        UIUtils.packColumns(usersTable);
        selectUserItem(chosen.get(0));
        selectedUser = chosen.get(0);
        // selectUserItem() doesn't fire the users-table listener, so drop the previous user's
        // object selection here - otherwise the next toggle would target that stale object
        selectedTable = null;
        selectedColumn = null;
        selectedProcedure = null;
        fillObjectLists();
        updatePanels();
        updateButtons();
    }

    private void handleAddTable() {
        if (selectedUser == null) {
            return;
        }
        List<MySQLTableBase> allTables = loadAllTables();
        if (allTables == null) {
            return;
        }
        Set<Object> shown = shownData(tablesTable);
        List<MySQLTableBase> candidates = new ArrayList<>();
        for (MySQLTableBase t : allTables) {
            if (!shown.contains(t)) {
                candidates.add(t);
            }
        }
        List<MySQLTableBase> chosen = selectObjects(
            candidates, MySQLUIMessages.editors_user_editor_privileges_dialog_add_table_title, DBIcon.TREE_TABLE);
        if (chosen == null) {
            return;
        }
        extraTables.computeIfAbsent(selectedUser, u -> new HashSet<>()).addAll(chosen);
        selectedTable = chosen.get(0);
        selectedColumn = null;
        selectedProcedure = null;
        fillObjectLists();
        selectTableByData(tablesTable, selectedTable);
        fillColumnsList();
        updatePanels();
        updateButtons();
    }

    private void handleAddProcedure() {
        if (selectedUser == null) {
            return;
        }
        List<MySQLProcedure> allProcedures = loadAllProcedures();
        if (allProcedures == null) {
            return;
        }
        Set<Object> shown = shownData(proceduresTable);
        List<MySQLProcedure> candidates = new ArrayList<>();
        for (MySQLProcedure p : allProcedures) {
            if (!shown.contains(p)) {
                candidates.add(p);
            }
        }
        List<MySQLProcedure> chosen = selectObjects(
            candidates, MySQLUIMessages.editors_user_editor_privileges_dialog_add_procedure_title, DBIcon.TREE_PROCEDURE);
        if (chosen == null) {
            return;
        }
        extraProcedures.computeIfAbsent(selectedUser, u -> new HashSet<>()).addAll(chosen);
        selectedProcedure = chosen.get(0);
        selectedTable = null;
        selectedColumn = null;
        tablesTable.deselectAll();
        fillObjectLists();
        selectTableByData(proceduresTable, selectedProcedure);
        updatePanels();
        updateButtons();
    }

    private void handleAddColumn() {
        MySQLTableBase table = rootTable != null ? rootTable : selectedTable;
        if (selectedUser == null || table == null) {
            return;
        }
        Set<Object> shown = shownData(columnsTable);
        List<MySQLTableColumn> candidates = new ArrayList<>();
        for (MySQLTableColumn column : loadColumns(table)) {
            if (!shown.contains(column)) {
                candidates.add(column);
            }
        }
        List<MySQLTableColumn> chosen = selectObjects(
            candidates, MySQLUIMessages.editors_user_editor_privileges_dialog_add_column_title, DBIcon.TREE_COLUMN);
        if (chosen == null) {
            return;
        }
        extraColumns.computeIfAbsent(selectedUser, u -> new HashSet<>()).addAll(chosen);
        fillColumnsList();
        selectItemsByData(columnsTable, chosen);
        selectedColumns.clear();
        selectedColumns.addAll(chosen);
        selectedColumn = chosen.get(0);
        updatePanels();
        updateButtons();
    }

    // ==== remove ("-") handlers: revoke the grants the user has on the edited object only ====
    // Object-scoped, like the PostgreSQL privileges editor: removing a user from a table revokes
    // only that table's grants. Schema-wide (db.*) grants are left untouched; they can be managed
    // from the schema-level editor or the inherited-privileges panel.

    private void handleRemoveUser() {
        startUndoBatch();
        if (selectedUser == null) {
            return;
        }
        MySQLUser user = selectedUser;
        List<MySQLGrant> revoked = new ArrayList<>();
        boolean stillRelevant = false;
        for (MySQLGrant grant : grantsOfSelectedUser()) {
            boolean direct = rootTable != null ? grant.matches(rootTable)
                : rootProcedure == null || grant.matchesProcedure(rootProcedure);
            if (!direct || grant.isSchemaPattern()) {
                // In a table/routine editor only the direct grants are revoked; an untouched inherited
                // schema grant (db.*) still applies, so such a user stays listed with that grant
                stillRelevant |= isRelevantGrant(grant, tablePrivTypes, procedurePrivTypes);
            } else {
                revoked.add(grant);
            }
        }
        for (MySQLGrant grant : revoked) {
            revokeWholeGrant(user, grant, !stillRelevant);
        }
        extraUsers.remove(user);
        if (stillRelevant) {
            fillObjectLists();
            updatePanels();
            updateButtons();
            return;
        }
        users.remove(user);
        userGrants.remove(user);
        selectUserItem(null);
        selectedUser = null;
        selectedTable = null;
        selectedColumn = null;
        selectedProcedure = null;
        rebuildUsersTable();
        fillObjectLists();
        updatePanels();
        updateButtons();
    }

    private void handleRemoveTable() {
        startUndoBatch();
        if (selectedUser == null || selectedTable == null) {
            return;
        }
        MySQLUser user = selectedUser;
        MySQLTableBase table = selectedTable;
        revokeObjectGrants(user, extraTables, table, grant -> grant.matches(table));
        selectedTable = null;
        selectedColumn = null;
        fillObjectLists();
        updatePanels();
        updateButtons();
    }

    private void handleRemoveProcedure() {
        startUndoBatch();
        if (selectedUser == null || selectedProcedure == null) {
            return;
        }
        MySQLUser user = selectedUser;
        MySQLProcedure procedure = selectedProcedure;
        revokeObjectGrants(user, extraProcedures, procedure, grant -> grant.matchesProcedure(procedure));
        selectedProcedure = null;
        fillObjectLists();
        updatePanels();
        updateButtons();
    }

    private void handleRemoveColumn() {
        startUndoBatch();
        MySQLTableBase table = rootTable != null ? rootTable : selectedTable;
        if (selectedUser == null || table == null || selectedColumns.isEmpty()) {
            return;
        }
        MySQLUser user = selectedUser;
        for (MySQLTableColumn column : new ArrayList<>(selectedColumns)) {
            for (MySQLGrant grant : new ArrayList<>(grantsOfSelectedUser())) {
                if (!grant.matches(table)) {
                    continue;
                }
                List<String> privNames = new ArrayList<>();
                List<MySQLPrivilege> affected = new ArrayList<>();
                // The REVOKE (and Undo) use the column name as the grant stores it, not the metadata spelling
                Map<MySQLPrivilege, String> storedNames = new HashMap<>();
                for (MySQLPrivilege priv : new ArrayList<>(grant.getColumnPrivileges().keySet())) {
                    String stored = grant.getStoredColumnName(priv, column.getName());
                    if (stored != null) {
                        affected.add(priv);
                        storedNames.put(priv, stored);
                        privNames.add(priv.getFixedPrivilegeName().toUpperCase(Locale.ROOT)
                            + " (" + DBUtils.getQuotedIdentifier(column.getDataSource(), stored) + ")"); //$NON-NLS-1$ //$NON-NLS-2$
                    }
                }
                if (affected.isEmpty()) {
                    continue;
                }
                for (MySQLPrivilege priv : affected) {
                    grant.removeColumnPrivilege(priv, column.getName());
                }
                user.clearGrantsCache();
                final MySQLGrant curGrant = grant;
                final String columnName = column.getName();
                addUserRevokeCommand(
                    new MySQLCommandRevokeObjectGrants(user, tableSpec(table), privNames, false),
                    new DBECommandReflector<>() {
                        @Override
                        public void redoCommand(@NotNull MySQLCommandRevokeObjectGrants command) {
                            for (MySQLPrivilege priv : affected) {
                                curGrant.removeColumnPrivilege(priv, columnName);
                            }
                            refreshAfterUndoRedo();
                        }

                        @Override
                        public void undoCommand(@NotNull MySQLCommandRevokeObjectGrants command) {
                            for (MySQLPrivilege priv : affected) {
                                curGrant.addColumnPrivilege(priv, storedNames.get(priv));
                            }
                            refreshAfterUndoRedo();
                        }
                    });
            }
            Set<MySQLTableColumn> extra = extraColumns.get(user);
            if (extra != null) {
                extra.remove(column);
            }
        }
        selectedColumn = null;
        selectedColumns.clear();
        fillColumnsList();
        updatePanels();
        updateButtons();
    }

    private static void selectItemsByData(@NotNull Table table, @NotNull List<? extends DBSObject> objects) {
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < table.getItemCount(); i++) {
            Object data = table.getItem(i).getData();
            if (data != null && objects.contains(data)) {
                indices.add(i);
            }
        }
        int[] selection = new int[indices.size()];
        for (int i = 0; i < selection.length; i++) {
            selection[i] = indices.get(i);
        }
        table.setSelection(selection);
    }

    /**
     * Revokes every grant of the user on a table/routine and drops the object from the list. An object
     * added via "+" in this session (no grant on the server) is shown only through its transient entry,
     * so Undo of the removal puts that entry back together with the grants, and Redo drops it again.
     */
    private <T> void revokeObjectGrants(
        @NotNull MySQLUser user,
        @NotNull Map<MySQLUser, Set<T>> extraObjects,
        @NotNull T object,
        @NotNull Predicate<MySQLGrant> matchesObject
    ) {
        Set<T> extra = extraObjects.get(user);
        boolean transientTarget = extra != null && extra.remove(object);
        Consumer<Boolean> showTarget = !transientTarget ? null : show -> {
            if (show) {
                extraObjects.computeIfAbsent(user, u -> new HashSet<>()).add(object);
            } else {
                extraObjects.getOrDefault(user, Collections.emptySet()).remove(object);
            }
        };
        for (MySQLGrant grant : new ArrayList<>(grantsOfSelectedUser())) {
            if (matchesObject.test(grant)) {
                revokeWholeGrant(user, grant, false, showTarget);
            }
        }
    }

    private void revokeWholeGrant(@NotNull MySQLUser user, @NotNull MySQLGrant grant, boolean removesUser) {
        revokeWholeGrant(user, grant, removesUser, null);
    }

    /**
     * Creates a REVOKE for the whole grant and drops it from the user's local grant list.
     *
     * @param removesUser the removal also drops the user from the list (Redo must do it again)
     * @param showTarget  shows (true, on Undo) or hides (false, on Redo) the transient list entry of the object
     */
    private void revokeWholeGrant(
        @NotNull MySQLUser user,
        @NotNull MySQLGrant grant,
        boolean removesUser,
        @Nullable Consumer<Boolean> showTarget
    ) {
        userGrants.getOrDefault(user, new ArrayList<>()).remove(grant);
        user.clearGrantsCache();
        addUserRevokeCommand(
            new MySQLCommandRevokeObjectGrants(user, grant),
            createRemovalReflector(user, grant, removesUser, showTarget));
    }

    private @NotNull String tableSpec(@NotNull MySQLTableBase table) {
        return DBUtils.getQuotedIdentifier(catalog) + "." + DBUtils.getQuotedIdentifier(table); //$NON-NLS-1$
    }

    private void addUserRevokeCommand(
        @NotNull MySQLCommandRevokeObjectGrants command,
        @NotNull DBECommandReflector<MySQLUser, MySQLCommandRevokeObjectGrants> reflector
    ) {
        addBatchCommand(command, reflector);
    }

    /**
     * Undo/Redo of a removal: undo puts the removed grant (and its user, if it was removed from
     * the list too) back into the local state, redo drops it (and the user) again.
     */
    private @NotNull DBECommandReflector<MySQLUser, MySQLCommandRevokeObjectGrants> createRemovalReflector(
        @NotNull MySQLUser user,
        @NotNull MySQLGrant grant,
        boolean removesUser,
        @Nullable Consumer<Boolean> showTarget
    ) {
        return new DBECommandReflector<>() {
            @Override
            public void redoCommand(@NotNull MySQLCommandRevokeObjectGrants command) {
                userGrants.getOrDefault(user, new ArrayList<>()).remove(grant);
                if (removesUser) {
                    users.remove(user);
                    extraUsers.remove(user);
                }
                if (showTarget != null) {
                    showTarget.accept(false);
                }
                user.clearGrantsCache();
                refreshAfterUndoRedo();
            }

            @Override
            public void undoCommand(@NotNull MySQLCommandRevokeObjectGrants command) {
                List<MySQLGrant> grants = userGrants.computeIfAbsent(user, u -> new ArrayList<>());
                if (!grants.contains(grant)) {
                    grants.add(grant);
                }
                if (!users.contains(user)) {
                    users.add(user);
                }
                if (showTarget != null) {
                    showTarget.accept(true);
                }
                user.clearGrantsCache();
                refreshAfterUndoRedo();
            }
        };
    }

    // ==== object loading for "+" dialogs (lazy) ====

    @Nullable
    private List<MySQLTableBase> loadAllTables() {
        final List<MySQLTableBase> result = new ArrayList<>();
        if (runLoad(monitor -> result.addAll(catalog.getTableCache().getAllObjects(monitor, catalog)))) {
            return result;
        }
        return null;
    }

    @Nullable
    private List<MySQLProcedure> loadAllProcedures() {
        final List<MySQLProcedure> result = new ArrayList<>();
        if (runLoad(monitor -> result.addAll(catalog.getProceduresCache().getAllObjects(monitor, catalog)))) {
            return result;
        }
        return null;
    }

    private interface LoadTask {
        void run(@NotNull DBRProgressMonitor monitor) throws DBException;
    }

    private boolean runLoad(@NotNull LoadTask task) {
        try {
            UIUtils.runInProgressService(monitor -> {
                try {
                    task.run(monitor);
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            });
            return true;
        } catch (InvocationTargetException e) {
            log.error("Error loading objects", e.getTargetException()); //$NON-NLS-1$
            return false;
        } catch (InterruptedException e) {
            return false;
        }
    }

    @Nullable
    @SuppressWarnings("unchecked")
    private <T extends DBSObject> List<T> selectObjects(@NotNull List<T> candidates, @NotNull String title, @NotNull DBIcon icon) {
        ElementListSelectionDialog dialog = new ElementListSelectionDialog(getSite().getShell(), new LabelProvider() {
            @Override
            public @NotNull String getText(@NotNull Object element) {
                return ((DBSObject) element).getName();
            }

            @Override
            public @NotNull Image getImage(@NotNull Object element) {
                return DBeaverIcons.getImage(
                    element instanceof MySQLProcedure procedure ? MySQLUserEditorPrivileges.getRoutineIcon(procedure) : icon);
            }
        });
        dialog.setTitle(title);
        dialog.setMessage(title);
        dialog.setElements(candidates.toArray());
        dialog.setMultipleSelection(true);
        if (dialog.open() != Window.OK) {
            return null;
        }
        Object[] result = dialog.getResult();
        if (result == null || result.length == 0) {
            return null;
        }
        List<T> selected = new ArrayList<>(result.length);
        for (Object o : result) {
            selected.add((T) o);
        }
        return selected;
    }

    private static @NotNull Set<Object> shownData(@NotNull Table table) {
        Set<Object> data = new HashSet<>();
        for (TableItem item : table.getItems()) {
            if (item.getData() != null) {
                data.add(item.getData());
            }
        }
        return data;
    }

    private void selectUserItem(@Nullable MySQLUser user) {
        if (user == null) {
            usersTable.deselectAll();
            return;
        }
        selectTableByData(usersTable, user);
    }

    private void rebuildUsersTable() {
        usersTable.removeAll();
        for (MySQLUser user : users) {
            TableItem item = new TableItem(usersTable, SWT.NONE);
            item.setText(user.getName());
            item.setImage(DBeaverIcons.getImage(DBIcon.TREE_USER));
            item.setData(user);
        }
        UIUtils.packColumns(usersTable);
    }

    private static void selectTableByData(@NotNull Table table, @NotNull Object data) {
        for (int i = 0; i < table.getItemCount(); i++) {
            if (table.getItem(i).getData() == data) {
                table.setSelection(i);
                return;
            }
        }
    }

    private void showPanels(
        boolean tableVisible, boolean columnVisible, boolean procedureVisible, boolean otherVisible, boolean inheritedVisible) {
        boolean changed = setVisible(tablePanel, tableVisible);
        changed |= setVisible(columnPanel, columnVisible);
        changed |= setVisible(procedurePanel, procedureVisible);
        changed |= setVisible(otherPanel, otherVisible);
        changed |= setVisible(inheritedPanel, inheritedVisible);
        if (changed) {
            updateScrollHeight(tablePanel.getParent());
        }
    }

    private static boolean setVisible(@NotNull Composite control, boolean visible) {
        GridData gd = (GridData) control.getLayoutData();
        if (gd.exclude == visible) {
            gd.exclude = !visible;
            control.setVisible(visible);
            return true;
        }
        return false;
    }

    private class PageControl extends ObjectEditorPageControl {
        PageControl(@NotNull Composite parent) {
            super(parent, SWT.NONE, MySQLObjectPrivilegesEditor.this);
        }

        @NotNull ProgressVisualizer<PrivData> createLoadVisualizer(int generation) {
            return new ProgressVisualizer<>() {
                @Override
                public void completeLoading(@Nullable PrivData data) {
                    super.completeLoading(data);
                    if (pageControl.isDisposed() || generation != loadGeneration) {
                        return;
                    }
                    if (data == null) {
                        isLoaded = false;
                        return;
                    }
                    applyData(data);
                    sash.setEnabled(true);
                }
            };
        }

        @Override
        public void fillCustomActions(@NotNull IContributionManager contributionManager) {
            super.fillCustomActions(contributionManager);
            DatabaseEditorUtils.contributeStandardEditorActions(getSite(), contributionManager);
        }
    }
}
