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
package org.jkiss.dbeaver.ui.ai.controls;

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.ai.AIContextSettings;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.ai.internal.AIUIMessages;

public class AIPermissionsDialog extends MessageDialog {
    private final AIContextSettings settings;
    private Boolean dataReadingAllowed;

    public AIPermissionsDialog(@Nullable Shell parentShell, @NotNull AIContextSettings settings) {
        super(
            parentShell,
            AIUIMessages.confirm_meta_transfer_usage_title,
            null,
            NLS.bind(AIUIMessages.confirm_meta_transfer_usage_message, settings.getDataSourceContainer().getName()),
            QUESTION,
            new String[] {AIUIMessages.confirm_meta_transfer_allow_selected, AIUIMessages.confirm_meta_transfer_deny},
            1
        );
        this.settings = settings;
        this.dataReadingAllowed = settings.getDataReadingAllowed();
    }

    @NotNull
    @Override
    protected Control createCustomArea(@NotNull Composite parent) {
        Composite options = UIUtils.createComposite(parent, 1);
        Button metadataCheck = UIUtils.createCheckbox(
            options, AIUIMessages.confirm_meta_transfer_metadata_label, true);
        Button dataReadingCheck = UIUtils.createCheckbox(
            options, AIUIMessages.ai_data_reading_label, AIUIMessages.ai_data_reading_tip, settings.isDataReadingAllowed(), 1);
        metadataCheck.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> {
            boolean metadataAllowed = metadataCheck.getSelection();
            getButton(IDialogConstants.OK_ID).setEnabled(metadataAllowed);
            dataReadingCheck.setEnabled(metadataAllowed);
        }));
        // An untouched checkbox keeps inheritance from the global preference.
        dataReadingCheck.addSelectionListener(SelectionListener.widgetSelectedAdapter(
            event -> dataReadingAllowed = dataReadingCheck.getSelection()));
        return options;
    }

    @Nullable
    public Boolean getDataReadingAllowed() {
        return dataReadingAllowed;
    }
}
