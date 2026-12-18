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
package org.jkiss.dbeaver.ui.controls.resultset.panel.valueviewer;

import org.eclipse.core.runtime.IAdaptable;
import org.eclipse.jface.action.*;
import org.eclipse.jface.layout.FillLayoutFactory;
import org.eclipse.jface.viewers.ISelectionChangedListener;
import org.eclipse.jface.viewers.ISelectionProvider;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.CCombo;
import org.eclipse.swt.events.TraverseEvent;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.internal.WorkbenchMessages;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPAdaptable;
import org.jkiss.dbeaver.model.data.DBDValue;
import org.jkiss.dbeaver.model.impl.data.DBDValueError;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.*;
import org.jkiss.dbeaver.ui.controls.resultset.*;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.controls.resultset.panel.ResultSetPanelBase;
import org.jkiss.dbeaver.ui.css.CSSUtils;
import org.jkiss.dbeaver.ui.data.IValueController;
import org.jkiss.dbeaver.ui.data.IValueEditor;
import org.jkiss.dbeaver.ui.data.IValueManager;
import org.jkiss.dbeaver.ui.data.editors.BaseValueEditor;
import org.jkiss.dbeaver.ui.data.editors.ContentPanelEditor;
import org.jkiss.dbeaver.ui.data.editors.ReferenceValueEditor;
import org.jkiss.utils.CommonUtils;

import java.util.Arrays;

/**
 * RSV value view panel
 */
public class ValueViewerPanel extends ResultSetPanelBase implements DBPAdaptable {

    private static final Log log = Log.getLog(ValueViewerPanel.class);

    public static final String PANEL_ID = "value-view";

    public static final String VALUE_VIEW_CONTROL_ID = "org.jkiss.dbeaver.ui.resultset.panel.valueView";

    private IResultSetPresentation presentation;
    private Composite viewPlaceholder;

    private ResultSetValueController previewController;
    private IValueEditor valueEditor;
    private ReferenceValueEditor referenceValueEditor;

    private volatile boolean valueSaving;
    private IValueManager valueManager;

    public ValueViewerPanel() {
    }

    @Override
    public Control createContents(IResultSetPresentation presentation, Composite parent) {
        this.presentation = presentation;

        viewPlaceholder = new Composite(parent, SWT.NONE);
        viewPlaceholder.setLayout(FillLayoutFactory.fillDefaults().margins(2, 2).create());
        //new CompositeBorderPainter(this.viewPlaceholder);

        viewPlaceholder.addPaintListener(e -> {
            if (previewController == null && viewPlaceholder.getChildren().length == 0) {
                e.gc.setForeground(UIStyles.getDefaultTextForeground());
                String hidePanelCmd = ActionUtils.findCommandDescription(
                    IResultSetCommands.CMD_TOGGLE_PANELS,
                    ValueViewerPanel.this.presentation.getController().getSite(),
                    true
                );

                UIUtils.drawMessageOverControl(viewPlaceholder, e, ResultSetMessages.value_viewer_select_view_message, 0);
                UIUtils.drawMessageOverControl(
                    viewPlaceholder,
                    e,
                    NLS.bind(ResultSetMessages.value_viewer_hide_panel_message, hidePanelCmd),
                    30
                );
            }
        });
        CSSUtils.setExcludeFromStyling(viewPlaceholder);

        viewPlaceholder.addDisposeListener(e -> disposeValueEditor());
        viewPlaceholder.addTraverseListener(this::handleTraverseEvent);
/*
        addTraverseListener(new TraverseListener() {
            @Override
            public void keyTraversed(TraverseEvent e) {
                if (e.detail == SWT.TRAVERSE_ESCAPE) {
                    hidePanel();
                    e.doit = false;
                }
            }
        });
*/

        if (this.presentation instanceof ISelectionProvider selectionProvider) {
            final ISelectionChangedListener selectionListener = event -> {
                if (ValueViewerPanel.this.presentation.getController().getVisiblePanel() == ValueViewerPanel.this) {
                    refreshValue(false);
                }
            };
            selectionProvider.addSelectionChangedListener(selectionListener);
            viewPlaceholder.addDisposeListener(e -> selectionProvider.removeSelectionChangedListener(selectionListener));
        }

        return viewPlaceholder;
    }

    @Override
    public boolean isDirty() {
        return valueEditor != null && valueEditor.isDirty();
    }

    @Override
    public void activatePanel() {
        refreshValue(false);
    }

    @Override
    public void deactivatePanel() {
        // Dispose panel control
        if (viewPlaceholder != null && !viewPlaceholder.isDisposed()) {
            viewPlaceholder.dispose();
            viewPlaceholder = null;
        }
    }

    @Override
    public void setFocus() {
        viewPlaceholder.setFocus();
    }

    @Override
    public void refresh(boolean force) {
        refreshValue(force);
    }

    public void refreshAfterSave() {
        ResultSetCellLocation cellLocation = presentation.getCurrentCellLocation();
        if (isDirty() && cellLocation != null && previewController != null
            && previewController.getCurRow() == cellLocation.getRow() && isSameValueBinding(cellLocation)) {
            // Forced refresh re-primes the editor and would discard unsaved user input
            return;
        }
        refreshValue(true);
    }

    @Override
    public void contributeActions(IContributionManager manager) {
        fillToolBar(manager);
    }

    @Override
    public boolean needsSeparator() {
        return true;
    }

    private void refreshValue(boolean force) {
        ResultSetCellLocation cellLocation = presentation.getCurrentCellLocation();

        if (cellLocation == null) {
            clearValue();
            return;
        }

        boolean updateActions;
        boolean allowEditorReuse = false;
        if (previewController == null) {
            previewController = new ResultSetValueController(
                presentation.getController(),
                cellLocation,
                IValueController.EditType.PANEL,
                viewPlaceholder
            ) {
                @Override
                public void updateValue(@Nullable Object value, boolean updatePresentation) {
                    valueSaving = true;
                    try {
                        super.updateValue(value, updatePresentation);
                    } finally {
                        valueSaving = false;
                    }
                    presentation.updateValueView();
                }
            };
            updateActions = true;
            force = true;
        } else {
            boolean cellChanged = !isSameValueBinding(cellLocation);
            allowEditorReuse = !force && cellChanged;
            updateActions = force = force || cellChanged;
            previewController.setCellLocation(cellLocation);
        }
        if (!force && (valueManager == null || valueEditor == null)) {
            force = true;
            updateActions = true;
        }
        viewValue(force, allowEditorReuse);
        if (updateActions) {
            presentation.getController().updatePanelActions();
        }
    }

    private boolean isSameValueBinding(@NotNull ResultSetCellLocation cellLocation) {
        return previewController.getBinding() == cellLocation.getAttribute()
            && Arrays.equals(cellLocation.getRowIndexes(), previewController.getRowIndexes())
            && CommonUtils.equalObjects(cellLocation.getValuePath(), previewController.getValuePath());
    }

    private void viewValue(boolean forceRefresh, boolean allowEditorReuse) {
        if (valueSaving) {
            return;
        }
        if (forceRefresh) {
            IResultSetController controller = presentation.getController();
            boolean panelEditor = previewController.getEditType() == IValueController.EditType.PANEL;

            ReferenceValueEditor newReferenceValueEditor = new ReferenceValueEditor(controller, previewController, valueEditor);
            final boolean showDictionaryView = controller.getPreferenceStore().getInt(ModelPreferences.DICTIONARY_MAX_ROWS) > 0
                && newReferenceValueEditor.isReferenceValue();
            if (showDictionaryView) {
                previewController.setEditType(IValueController.EditType.INLINE);
            } else {
                previewController.setEditType(IValueController.EditType.PANEL);
            }

            IValueManager newValueManager = previewController.getValueManager();
            IValueEditor newValueEditor;
            try {
                newValueEditor = newValueManager.createEditor(previewController);
            } catch (Throwable e) {
                cleanupPanel();
                valueManager = newValueManager;
                referenceValueEditor = newReferenceValueEditor;
                DBWorkbench.getPlatformUI()
                    .showError(ResultSetMessages.value_viewer_preview_error_title, ResultSetMessages.value_viewer_preview_error_message, e);
                return;
            }
            boolean reuseValueEditor = allowEditorReuse && valueEditor != null && valueEditor.getControl() != null
                && !valueEditor.getControl().isDisposed() && newValueEditor != null
                && valueEditor.getClass() == newValueEditor.getClass()
                && valueEditor instanceof ContentPanelEditor contentPanelEditor
                && panelEditor && !showDictionaryView
                && contentPanelEditor.canReuseControl();
            if (reuseValueEditor) {
                newValueEditor.dispose();
                valueManager = newValueManager;
                referenceValueEditor = newReferenceValueEditor;
            } else {
                cleanupPanel();
                valueManager = newValueManager;
                valueEditor = newValueEditor;
                referenceValueEditor = newReferenceValueEditor;
            }
            if (valueEditor != null && !reuseValueEditor) {
                try {
                    if (showDictionaryView) {
                        Label valueLabel = new Label(viewPlaceholder, SWT.NONE);
                        valueLabel.setText(ResultSetMessages.reference_value_editor_value_label);
                        valueLabel.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
                        UIUtils.installAndUpdateMainFont(valueLabel);
                    }
                    valueEditor.createControl();
                } catch (Exception e) {
                    log.error(e);
                }
                boolean singleLineEditor = false;
                Control control = valueEditor.getControl();
                if (control != null) {
                    singleLineEditor =
                        control instanceof Combo ||
                            control instanceof CCombo ||
                            control instanceof Button ||
                            (control instanceof Text && (control.getStyle() & SWT.MULTI) == 0);
                    UIUtils.addFocusTracker(controller.getSite(), VALUE_VIEW_CONTROL_ID, control);
                    controller.lockActionsByFocus(control);

                    control.addTraverseListener(this::handleTraverseEvent);
                    CSSUtils.setExcludeFromStyling(control);
                }

                if (showDictionaryView || singleLineEditor) {
                    GridLayout gl = new GridLayout(1, false);
                    viewPlaceholder.setLayout(gl);
                    valueEditor.getControl().setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
                    referenceValueEditor.setValueEditor(valueEditor);
                    referenceValueEditor.createEditorSelector(viewPlaceholder);
                } else {
                    viewPlaceholder.setLayout(new FillLayout());
                }
            }

            if (valueEditor == null || valueEditor.getControl() == null) {
                final Composite placeholder = UIUtils.createPlaceholder(viewPlaceholder, 1);
                placeholder.addPaintListener(e -> {
                    Rectangle bounds = placeholder.getBounds();
                    String message = "No editor for [" + previewController.getValueType().getTypeName() + "]";
                    Point ext = e.gc.textExtent(message);
                    e.gc.drawText(message, (bounds.width - ext.x) / 2, bounds.height / 3 + 20);
                });
                referenceValueEditor = null;
            }

            viewPlaceholder.layout();
        }
        if (valueEditor instanceof BaseValueEditor<?> baseValueEditor) {
            baseValueEditor.setAutoSaveEnabled(false);
        }
        if (valueEditor != null) {
            try {
                Object newValue = previewController.getValue();
                if (newValue instanceof DBDValueError) {
                    // Error value. Do not populate it in value viewer
                } else if (newValue instanceof DBDValue) {
                    // Do not check for difference
                    valueEditor.primeEditorValue(newValue);
                } else {
                    Object oldValue = null;
                    try {
                        if (previewController.getExecutionContext() != null) {
                            oldValue = valueEditor.extractEditorValue();
                        }
                    } catch (Throwable e) {
                        // Some error extracting current value
                        // This may happen if we were disconnected
                    }
                    if (forceRefresh || !CommonUtils.equalObjects(oldValue, newValue)) {
                        valueEditor.primeEditorValue(newValue);
                    }
                }
            } catch (DBException e) {
                log.error(e);
            }
            valueEditor.setDirty(false);
        }
        // FIXME: applying font breaks ref panel layout??
        //UIUtils.applyMainFont(viewPlaceholder);

        if (valueEditor instanceof BaseValueEditor<?> baseValueEditor) {
            baseValueEditor.setAutoSaveEnabled(true);
        }
    }

    private void handleTraverseEvent(@NotNull TraverseEvent e) {
        if (e.detail == SWT.TRAVERSE_TAB_NEXT) {
            e.doit = false;
            Control control = presentation.getControl();
            if (control != null) {
                UIUtils.asyncExec(() -> {
                    if (!control.isDisposed()) {
                        control.setFocus();
                    }
                });
            }
        }
    }

    public void saveValue() {
        if (valueEditor == null) {
            return;
        }
        try {
            valueSaving = true;
            Object newValue = valueEditor.extractEditorValue();
            previewController.updateValue(newValue, true);
            presentation.updateValueView();
        } catch (Exception e) {
            DBWorkbench.getPlatformUI()
                .showError(ResultSetMessages.value_viewer_apply_error_title, ResultSetMessages.value_viewer_apply_error_message, e);
        } finally {
            valueSaving = false;
        }
    }

    public void clearValue() {
        cleanupPanel();
        valueManager = null;
        valueEditor = null;

        presentation.getController().updateEditControls();
        viewPlaceholder.layout();
    }

    private void cleanupPanel() {
        disposeValueEditor();
        // Cleanup previous viewer
        UIUtils.disposeChildControls(viewPlaceholder);
    }

    private void disposeValueEditor() {
        if (valueEditor != null) {
            valueEditor.dispose();
            valueEditor = null;
        }
    }

    private void fillToolBar(final IContributionManager contributionManager) {
        if (valueManager != null) {
            try {
                valueManager.contributeActions(contributionManager, previewController, valueEditor);
            } catch (Exception e) {
                log.error("Can't contribute value manager actions", e);
            }
        }
        contributionManager.add(new GroupMarker(IValueManager.GROUP_ACTIONS_ADDITIONAL));
        if (referenceValueEditor != null && referenceValueEditor.isReferenceValue()) {
            for (ContributionItem contributionItem : referenceValueEditor.getContributionItems()) {
                contributionManager.add(contributionItem);
            }
        }
        if (valueEditor != null && !valueEditor.isReadOnly()) {
            ActionContributionItem item = new ActionContributionItem(new SaveValueAction());
            item.setMode(ActionContributionItem.MODE_FORCE_TEXT);
            contributionManager.add(item);
        }
    }

    @Override
    public <T> T getAdapter(@NotNull Class<T> adapter) {
        if (valueEditor != null) {
            if (adapter.isAssignableFrom(valueEditor.getClass())) {
                return adapter.cast(valueEditor);
            }
            if (valueEditor instanceof IAdaptable) {
                return ((IAdaptable) valueEditor).getAdapter(adapter);
            }
        }

        return null;
    }


    class SaveValueAction extends Action {
        SaveValueAction() {
            super(WorkbenchMessages.Save, Action.AS_DROP_DOWN_MENU);
            setActionDefinitionId(ValueViewCommandHandler.CMD_SAVE_VALUE);
            setImageDescriptor(DBeaverIcons.getImageDescriptor(UIIcon.SAVE));
            setMenuCreator(new MenuCreator(widget -> {
                MenuManager menuManager = new MenuManager();
                menuManager.add(ActionUtils.makeCommandContribution(
                    presentation.getController().getSite(),
                    ValueViewCommandHandler.CMD_SAVE_VALUE
                ));

                menuManager.add(
                    new Action(ResultSetMessages.value_viewer_auto_apply_action_text, Action.AS_CHECK_BOX) {
                        @Override
                        public boolean isChecked() {
                            return DBWorkbench.getPlatform().getPreferenceStore().getBoolean(
                                ResultSetPreferences.RS_EDIT_AUTO_UPDATE_VALUE);
                        }

                        @Override
                        public void run() {
                            boolean newValue = !isChecked();
                            DBWorkbench.getPlatform().getPreferenceStore().setValue(
                                ResultSetPreferences.RS_EDIT_AUTO_UPDATE_VALUE, newValue);
                            presentation.getController().updatePanelActions();
                        }
                    });

                return menuManager;
            }));
        }

        @Override
        public void run() {
            ActionUtils.runCommand(
                ValueViewCommandHandler.CMD_SAVE_VALUE,
                presentation.getController().getSite()
            );
        }

    }

}
