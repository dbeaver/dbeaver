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

import org.eclipse.core.runtime.Status;
import org.eclipse.jface.dialogs.StatusDialog;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.ModifyListener;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.FileDialog;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.core.CoreMessages;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.browser.BrowserProfile;
import org.jkiss.dbeaver.ui.internal.UIMessages;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

final class BrowserProfileDialog extends StatusDialog {

    @Nullable
    private BrowserProfile profile;
    @NotNull
    private final List<String> existingNames;

    private Text nameText;
    private Text executableText;
    private Text argumentsText;

    BrowserProfileDialog(@NotNull Shell shell, @Nullable BrowserProfile profile, @NotNull List<String> existingNames) {
        super(shell);
        this.profile = profile;
        this.existingNames = existingNames;
        setTitle(CoreMessages.pref_page_ui_browser_profile_title);
        setHelpAvailable(false);
    }

    @NotNull
    @Override
    protected Control createDialogArea(@NotNull Composite parent) {
        Composite area = (Composite) super.createDialogArea(parent);
        Composite fields = UIUtils.createComposite(area, 3);
        GridDataFactory.fillDefaults().grab(true, false).applyTo(fields);

        nameText = UIUtils.createLabelText(fields, CoreMessages.pref_page_ui_browser_profile_name, profile == null ? "" : profile.name());
        GridDataFactory.fillDefaults().grab(true, false).span(2, 1).hint(320, SWT.DEFAULT).applyTo(nameText);
        executableText = UIUtils.createLabelText(
            fields, CoreMessages.pref_page_ui_browser_profile_executable, profile == null ? "" : profile.executable());
        UIUtils.createPushButton(fields, UIMessages.text_with_open_dialog_browse, null,
            SelectionListener.widgetSelectedAdapter(e -> browseForExecutable()));
        argumentsText = UIUtils.createLabelText(
            fields, CoreMessages.pref_page_ui_browser_profile_arguments, profile == null ? "" : profile.arguments());
        GridDataFactory.fillDefaults().grab(true, false).span(2, 1).applyTo(argumentsText);
        argumentsText.setMessage("--profile-directory=\"Profile 1\""); //$NON-NLS-1$
        argumentsText.setToolTipText(CoreMessages.pref_page_ui_browser_profile_arguments_tip);

        ModifyListener clearError = e -> updateStatus(Status.OK_STATUS);
        nameText.addModifyListener(clearError);
        executableText.addModifyListener(clearError);
        argumentsText.addModifyListener(clearError);
        return area;
    }

    private void browseForExecutable() {
        FileDialog dialog = new FileDialog(getShell(), SWT.OPEN);
        dialog.setText(CoreMessages.pref_page_ui_browser_profile_executable);
        if (RuntimeUtils.isMacOS()) {
            // Cocoa SWT treats .app packages as directories with a wildcard filter, but not without a filter.
            dialog.setFilterExtensions("*"); //$NON-NLS-1$
        }
        try {
            Path current = Path.of(executableText.getText().strip());
            if (current.isAbsolute()) {
                Path directory = current;
                while (directory != null && !Files.isDirectory(directory)) {
                    directory = directory.getParent();
                }
                if (directory != null) {
                    dialog.setFilterPath(directory.toString());
                    if (Files.isRegularFile(current)) {
                        dialog.setFileName(current.getFileName().toString());
                    }
                }
            }
        } catch (InvalidPathException ignored) {
            // An invalid manually entered path should not prevent opening the chooser.
        }
        String selected = dialog.open();
        if (selected != null) {
            executableText.setText(selected);
        }
    }

    @Override
    protected void okPressed() {
        String name = nameText.getText().strip();
        String executable = executableText.getText().strip();
        String arguments = argumentsText.getText();
        if (name.isEmpty()) {
            updateStatus(Status.error(CoreMessages.pref_page_ui_browser_profile_name_required));
            nameText.setFocus();
            return;
        }
        if (existingNames.stream().anyMatch(name::equalsIgnoreCase)) {
            updateStatus(Status.error(CoreMessages.pref_page_ui_browser_profile_name_duplicate));
            nameText.setFocus();
            return;
        }
        if (!isExecutableFile(executable)) {
            updateStatus(Status.error(CoreMessages.pref_page_ui_browser_profile_executable_invalid));
            executableText.setFocus();
            return;
        }
        try {
            BrowserProfile.parseArguments(arguments);
        } catch (IllegalArgumentException e) {
            updateStatus(Status.error(CoreMessages.pref_page_ui_browser_profile_arguments_invalid));
            argumentsText.setFocus();
            return;
        }
        profile = new BrowserProfile(profile == null ? UUID.randomUUID().toString() : profile.id(), name, executable, arguments);
        super.okPressed();
    }

    private static boolean isExecutableFile(@NotNull String executable) {
        try {
            Path path = Path.of(executable);
            return path.isAbsolute() && Files.isRegularFile(path) && Files.isExecutable(path);
        } catch (InvalidPathException e) {
            return false;
        }
    }

    @Nullable
    BrowserProfile getProfile() {
        return profile;
    }
}
