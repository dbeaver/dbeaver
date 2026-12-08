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
package org.jkiss.dbeaver.ui.preferences;

import org.eclipse.jface.viewers.CellEditor;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.ColumnViewerEditor;
import org.eclipse.jface.viewers.ColumnViewerEditorActivationEvent;
import org.eclipse.jface.viewers.ColumnViewerEditorActivationStrategy;
import org.eclipse.jface.viewers.ColumnViewerToolTipSupport;
import org.eclipse.jface.viewers.ComboBoxCellEditor;
import org.eclipse.jface.viewers.EditingSupport;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerEditor;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.core.CoreMessages;
import org.jkiss.dbeaver.model.file.FileOpenPreferences;
import org.jkiss.dbeaver.model.file.FileTypeAction;
import org.jkiss.dbeaver.model.file.FileTypeHandlerDescriptor;
import org.jkiss.dbeaver.model.file.FileTypeHandlerRegistry;
import org.jkiss.dbeaver.model.preferences.DBPPreferenceStore;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.ListContentProvider;
import org.jkiss.dbeaver.ui.controls.ViewerColumnController;
import org.jkiss.dbeaver.ui.editors.file.FileActionSelectorDialog;
import org.jkiss.dbeaver.utils.PrefUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class PrefPageFileDatabases extends AbstractPrefPage implements IWorkbenchPreferencePage {
    public static final String PAGE_ID = "org.jkiss.dbeaver.preferences.editors.filedatabases";

    private static final Log log = Log.getLog(PrefPageFileDatabases.class);

    private TableViewer fileEditorsViewer;
    private final Map<FileTypeHandlerDescriptor, List<FileTypeAction>> fileHandlerActions = new HashMap<>();
    private final Map<FileTypeHandlerDescriptor, FileTypeAction> changedFileActions = new HashMap<>();

    public PrefPageFileDatabases() {
        setPreferenceStore(new PreferenceStoreDelegate(DBWorkbench.getPlatform().getPreferenceStore()));
    }

    @Override
    public void init(@NotNull IWorkbench workbench) {
    }

    @NotNull
    @Override
    protected Control createPreferenceContent(@NotNull Composite parent) {
        Composite composite = UIUtils.createComposite(parent, 1);
        DBPPreferenceStore store = DBWorkbench.getPlatform().getPreferenceStore();
        fileEditorsViewer = new TableViewer(composite, SWT.BORDER | SWT.SINGLE | SWT.FULL_SELECTION);
        fileEditorsViewer.getTable().setLayoutData(new GridData(GridData.FILL_BOTH));
        fileEditorsViewer.getTable().setHeaderVisible(true);
        fileEditorsViewer.getTable().setLinesVisible(true);

        ViewerColumnController<Object, FileTypeHandlerDescriptor> columns =
            new ViewerColumnController<>("FileDatabases", fileEditorsViewer);
        columns.addColumn(
            CoreMessages.pref_page_editors_file_handler, null, SWT.LEFT, true, true,
            new ColumnLabelProvider() {
                @NotNull
                @Override
                public String getText(@NotNull Object element) {
                    return ((FileTypeHandlerDescriptor) element).getName();
                }

                @NotNull
                @Override
                public String getToolTipText(@NotNull Object element) {
                    return Arrays.stream(((FileTypeHandlerDescriptor) element).getExtensions())
                        .flatMap(extension -> Arrays.stream(extension.getExtensions()))
                        .distinct()
                        .map(extension -> "*." + extension)
                        .collect(Collectors.joining(", "));
                }
            }
        );
        columns.addColumn(
            CoreMessages.pref_page_editors_file_action, null, SWT.LEFT, true, true,
            handler -> getFileActionLabel(getFileAction(handler, store)),
            new EditingSupport(fileEditorsViewer) {
                @NotNull
                @Override
                protected CellEditor getCellEditor(@NotNull Object element) {
                    List<String> labels = new ArrayList<>();
                    labels.add(CoreMessages.pref_page_editors_always_ask);
                    for (FileTypeAction action : fileHandlerActions.get(element)) {
                        labels.add(FileActionSelectorDialog.getActionLabel(action));
                    }
                    ComboBoxCellEditor editor = new ComboBoxCellEditor(
                        fileEditorsViewer.getTable(), labels.toArray(String[]::new), SWT.READ_ONLY);
                    editor.setActivationStyle(ComboBoxCellEditor.DROP_DOWN_ON_MOUSE_ACTIVATION
                        | ComboBoxCellEditor.DROP_DOWN_ON_KEY_ACTIVATION);
                    return editor;
                }

                @Override
                protected boolean canEdit(@NotNull Object element) {
                    return true;
                }

                @NotNull
                @Override
                protected Object getValue(@NotNull Object element) {
                    FileTypeHandlerDescriptor handler = (FileTypeHandlerDescriptor) element;
                    return fileHandlerActions.get(handler).indexOf(getFileAction(handler, store)) + 1;
                }

                @Override
                protected void setValue(@NotNull Object element, @NotNull Object value) {
                    FileTypeHandlerDescriptor handler = (FileTypeHandlerDescriptor) element;
                    int index = (Integer) value;
                    List<FileTypeAction> actions = fileHandlerActions.get(handler);
                    if (index >= 0 && index <= actions.size()) {
                        changedFileActions.put(handler, index == 0 ? null : actions.get(index - 1));
                        fileEditorsViewer.update(handler, null);
                    }
                }
            }
        );
        columns.createColumns(false);
        columns.sortByColumn(0, SWT.UP);
        TableViewerEditor.create(
            fileEditorsViewer,
            new ColumnViewerEditorActivationStrategy(fileEditorsViewer) {
                @Override
                protected boolean isEditorActivationEvent(@NotNull ColumnViewerEditorActivationEvent event) {
                    return event.eventType == ColumnViewerEditorActivationEvent.MOUSE_CLICK_SELECTION
                        || event.eventType == ColumnViewerEditorActivationEvent.KEY_PRESSED
                            && (event.keyCode == SWT.CR || event.keyCode == SWT.SPACE)
                        || event.eventType == ColumnViewerEditorActivationEvent.TRAVERSAL
                        || event.eventType == ColumnViewerEditorActivationEvent.PROGRAMMATIC;
                }
            },
            ColumnViewerEditor.TABBING_HORIZONTAL | ColumnViewerEditor.TABBING_VERTICAL
                | ColumnViewerEditor.KEYBOARD_ACTIVATION
        );

        List<FileTypeHandlerDescriptor> handlers = new ArrayList<>();
        for (FileTypeHandlerDescriptor handler : FileTypeHandlerRegistry.getInstance().getHandlers()) {
            if (Arrays.stream(handler.getExtensions())
                .flatMap(extension -> Arrays.stream(extension.getExtensions()))
                .anyMatch("*"::equals)) {
                continue;
            }
            try {
                List<FileTypeAction> actions = FileOpenPreferences.getAvailableActions(handler.createHandler().supportedActions());
                if (!actions.isEmpty()) {
                    fileHandlerActions.put(handler, actions);
                    handlers.add(handler);
                }
            } catch (DBException e) {
                log.warn("Can't load file opening actions for handler '" + handler.getId() + "'", e);
            }
        }
        fileEditorsViewer.setContentProvider(new ListContentProvider());
        fileEditorsViewer.setInput(handlers);
        ColumnViewerToolTipSupport.enableFor(fileEditorsViewer);
        UIUtils.asyncExec(() -> UIUtils.packColumns(fileEditorsViewer.getTable(), true));
        return composite;
    }

    @Nullable
    private FileTypeAction getFileAction(@NotNull FileTypeHandlerDescriptor handler, @NotNull DBPPreferenceStore store) {
        return changedFileActions.containsKey(handler)
            ? changedFileActions.get(handler)
            : new FileOpenPreferences(store, handler).getSavedAction(fileHandlerActions.get(handler));
    }

    @NotNull
    private String getFileActionLabel(@Nullable FileTypeAction action) {
        return action == null
            ? CoreMessages.pref_page_editors_always_ask
            : FileActionSelectorDialog.getActionLabel(action);
    }

    @Override
    protected void performDefaults() {
        fileEditorsViewer.cancelEditing();
        fileHandlerActions.keySet().forEach(handler -> changedFileActions.put(handler, null));
        fileEditorsViewer.refresh();
        super.performDefaults();
    }

    @Override
    public boolean performOk() {
        DBPPreferenceStore store = DBWorkbench.getPlatform().getPreferenceStore();
        fileEditorsViewer.applyEditorValue();
        changedFileActions.forEach((handler, action) -> new FileOpenPreferences(store, handler).setSavedAction(action));
        changedFileActions.clear();
        PrefUtils.savePreferenceStore(store);
        return super.performOk();
    }
}
