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
package org.jkiss.dbeaver.ui.data.dialogs;

import org.eclipse.jface.action.IContributionManager;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.IDialogSettings;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.IWorkbenchPartSite;
import org.eclipse.ui.internal.WorkbenchMessages;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDRowIdentifier;
import org.jkiss.dbeaver.model.data.DBDValueHandler;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.struct.DBSAttributeBase;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.ColumnInfoPanel;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.data.*;
import org.jkiss.dbeaver.ui.data.managers.BaseValueManager;
import org.jkiss.dbeaver.ui.dialogs.BaseDialog;
import org.jkiss.utils.CommonUtils;

/**
 * ValueViewDialog
 *
 * @author Serge Rider
 */
public abstract class ValueViewDialog extends BaseDialog implements IValueEditorStandalone {

    private static int dialogCount = 0;
    public static final String SETTINGS_SECTION_DI = "ValueViewDialog";

    private IValueController valueController;
    private Object editedValue;
    private boolean columnInfoVisible = true;
    private ColumnInfoPanel columnPanel;
    private final IDialogSettings dialogSettings;
    private boolean opened;

    protected ValueViewDialog(@NotNull IValueController valueController) {
        super(valueController.getValueSite().getShell(), ResultSetMessages.dialog_value_view_title, null);
        setShellStyle(SWT.CLOSE | SWT.TITLE | SWT.MAX | SWT.RESIZE);
        this.valueController = valueController;
        dialogSettings = UIUtils.getDialogSettings(SETTINGS_SECTION_DI);
        if (dialogSettings.get(getInfoVisiblePrefId()) != null) {
            columnInfoVisible = dialogSettings.getBoolean(getInfoVisiblePrefId());
        }
        dialogCount++;
    }

    @Override
    public void createControl() {

    }

    @Override
    public boolean isReadOnly() {
        return getValueController().isReadOnly();
    }

    @NotNull
    protected IDialogSettings getDialogSettings() {
        return dialogSettings;
    }

    @Nullable
    protected IValueEditor createPanelEditor(final Composite placeholder) throws DBException {
        IValueEditor editor = valueController.getValueManager().createEditor(
            valueController instanceof IAttributeController ac ?
                new ProxyAttributeValueController(ac, placeholder) :
                new ProxyValueController<>(valueController, placeholder));
        if (editor != null) {
            editor.createControl();
            Control control = editor.getControl();
            if (control != null) {
                control.setFocus();
            }
        }
        return editor;
    }

    @NotNull
    public IValueController getValueController() {
        return valueController;
    }

    @Override
    public void showValueEditor() {
        if (!opened) {
            open();
        } else {
            getShell().setFocus();
        }
    }

    @Override
    public void closeValueEditor() {
        this.valueController = null;
        this.setReturnCode(CANCEL);
        this.close();
    }

    @NotNull
    @Override
    protected Composite createDialogArea(@NotNull Composite parent) {
        Composite dialogGroup = super.createDialogArea(parent);
        if (valueController instanceof IAttributeController) {
            final Link columnHideLink = new Link(dialogGroup, SWT.NONE);
            columnHideLink.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                    columnInfoVisible = !columnInfoVisible;
                    dialogSettings.put(getInfoVisiblePrefId(), columnInfoVisible);
                    initColumnInfoVisibility(columnHideLink);
                    getShell().layout();
                    int width = getShell().getSize().x;
                    getShell().setSize(width, getShell().computeSize(SWT.DEFAULT, SWT.DEFAULT).y);
                }));

            columnPanel = new ColumnInfoPanel(dialogGroup, SWT.NONE, valueController);
            columnPanel.setLayoutData(new GridData(GridData.FILL_BOTH));

            initColumnInfoVisibility(columnHideLink);
        }

        return dialogGroup;
    }

    private void initColumnInfoVisibility(Link columnHideLink) {
        columnPanel.setVisible(columnInfoVisible);
        ((GridData) columnPanel.getLayoutData()).exclude = !columnInfoVisible;
        columnHideLink.setText(columnInfoVisible
            ? ResultSetMessages.dialog_value_view_column_info_hide
            : ResultSetMessages.dialog_value_view_column_info_show);
    }

    @Override
    protected void createButtonsForButtonBar(@NotNull Composite parent) {
        // create OK and Cancel buttons by default
        createButton(parent, IDialogConstants.OK_ID, WorkbenchMessages.Save, true)
            .setEnabled(!valueController.isReadOnly());
        boolean required
            = false;//valueController.getValueType() instanceof DBSAttributeBase && ((DBSAttributeBase) valueController.getValueType()).isRequired();
        createButton(parent, IDialogConstants.IGNORE_ID, ResultSetMessages.dialog_value_view_button_sat_null, false)
            .setEnabled(!valueController.isReadOnly() && !DBUtils.isNullValue(valueController.getValue()) && !required);
        createButton(parent, IDialogConstants.CANCEL_ID, ResultSetMessages.dialog_value_view_button_cancel, false);
    }

    @Override
    protected void initializeBounds() {
        super.initializeBounds();

        Shell shell = getShell();

        String sizeString = dialogSettings.get(getDialogSizePrefId());
        if (!CommonUtils.isEmpty(sizeString) && sizeString.contains(":")) {
            int divPos = sizeString.indexOf(':');
            shell.setSize(new Point(
                CommonUtils.toInt(sizeString.substring(0, divPos)),
                CommonUtils.toInt(sizeString.substring(divPos + 1))
            ));
            shell.layout();
        }

        Monitor primary = shell.getMonitor();
        Rectangle bounds = primary.getBounds();
        Rectangle rect = shell.getBounds();
        int x = bounds.x + (bounds.width - rect.width) / 2;
        int y = bounds.y + (bounds.height - rect.height) / 3;
        x += dialogCount * 20;
        y += dialogCount * 20;
        shell.setLocation(x, y);
    }

    @NotNull
    private String getInfoVisiblePrefId() {
        return getClass().getSimpleName() + "-" +
            CommonUtils.escapeIdentifier(getValueController().getValueType().getTypeName()) +
            "-columnInfoVisible";
    }

    @NotNull
    private String getDialogSizePrefId() {
        return getClass().getSimpleName() + "-" +
            CommonUtils.escapeIdentifier(getValueController().getValueType().getTypeName()) +
            "-dialogSize";
    }

    @Override
    public void dispose() {
        // nothing
    }

    @Override
    public final int open() {
        try {
            opened = true;
            int result = super.open();
            if (result == IDialogConstants.OK_ID) {
                getValueController().updateValue(editedValue, true);
            }
            return result;
        } finally {
            dialogCount--;
            this.valueController = null;
        }
    }

    @Override
    protected void okPressed() {
        try {
            editedValue = extractEditorValue();

            super.okPressed();
        } catch (Exception e) {
            DBWorkbench.getPlatformUI().showError(
                ResultSetMessages.dialog_value_view_dialog_error_updating_title,
                ResultSetMessages.dialog_value_view_dialog_error_updating_message,
                e
            );
            super.cancelPressed();
        }
    }

    @Override
    protected void buttonPressed(int buttonId) {
        Point size = getShell().getSize();
        String sizeString = size.x + ":" + size.y;
        dialogSettings.put(getDialogSizePrefId(), sizeString);

        if (buttonId == IDialogConstants.IGNORE_ID) {
            if (!valueController.isReadOnly()) {
                editedValue = BaseValueManager.makeNullValue(valueController);
            }
            super.okPressed();
        } else {
            super.buttonPressed(buttonId);
        }
    }

    @Override
    protected void configureShell(Shell shell) {
        super.configureShell(shell);
        if (valueController instanceof IAttributeController) {
            DBSAttributeBase meta = ((IAttributeController) valueController).getBinding();
            shell.setText(meta.getName());
        }
    }

    @Override
    public void contributeActions(@NotNull IContributionManager manager, @NotNull IValueController controller) throws DBCException {

    }

    private static class ProxyValueController<VC extends IValueController> implements IValueController {
        protected final VC valueController;
        protected final Composite placeholder;

        ProxyValueController(@NotNull VC valueController, @NotNull Composite placeholder) {
            this.valueController = valueController;
            this.placeholder = placeholder;
        }

        @Nullable
        @Override
        public DBCExecutionContext getExecutionContext() {
            return valueController.getExecutionContext();
        }

        @NotNull
        @Override
        public IDataController getDataController() {
            return valueController.getDataController();
        }

        @NotNull
        @Override
        public String getValueName() {
            return valueController.getValueName();
        }

        @NotNull
        @Override
        public DBSTypedObject getValueType() {
            return valueController.getValueType();
        }

        @Override
        public Object getValue() {
            return valueController.getValue();
        }

        @Nullable
        @Override
        public Object getOriginalValue() {
            return valueController.getOriginalValue();
        }

        @Override
        public void updateValue(Object value, boolean updatePresentation) {
            valueController.updateValue(value, updatePresentation);
        }

        @Override
        public void updateSelectionValue(Object value) {
            valueController.updateSelectionValue(value);
        }

        @NotNull
        @Override
        public DBDValueHandler getValueHandler() {
            return valueController.getValueHandler();
        }

        @NotNull
        @Override
        public IValueManager getValueManager() {
            return valueController.getValueManager();
        }

        @NotNull
        @Override
        public EditType getEditType() {
            return EditType.PANEL;
        }

        @Override
        public boolean isReadOnly() {
            return valueController.isReadOnly();
        }

        @NotNull
        @Override
        public IWorkbenchPartSite getValueSite() {
            return valueController.getValueSite();
        }

        @Nullable
        @Override
        public Composite getEditPlaceholder() {
            return placeholder;
        }

        @Override
        public void refreshEditor() {
            valueController.refreshEditor();
        }

        @Override
        public void showMessage(@NotNull String message, @NotNull DBPMessageType messageType) {
        }
    }

    private static class ProxyAttributeValueController extends ProxyValueController<IAttributeController> implements IAttributeController {

        public ProxyAttributeValueController(@NotNull IAttributeController valueController, @NotNull Composite placeholder) {
            super(valueController, placeholder);
        }

        @NotNull
        @Override
        public IRowController getRowController() {
            return valueController.getRowController();
        }

        @NotNull
        @Override
        public DBDAttributeBinding getBinding() {
            return valueController.getBinding();
        }

        @NotNull
        @Override
        public String getColumnId() {
            return valueController.getColumnId();
        }

        @Nullable
        @Override
        public DBDRowIdentifier getRowIdentifier() {
            return valueController.getRowIdentifier();
        }
    }
}
