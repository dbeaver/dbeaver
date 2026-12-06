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
package org.jkiss.dbeaver.ui.dialogs.connection;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;
import org.eclipse.swt.widgets.ToolBar;
import org.eclipse.swt.widgets.ToolItem;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.access.DBAAuthModel;
import org.jkiss.dbeaver.model.impl.auth.AuthModelDatabaseNative;
import org.jkiss.dbeaver.registry.ApplicationPolicyProvider;
import org.jkiss.dbeaver.registry.DataSourceDescriptor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ui.UIServiceSecurity;
import org.jkiss.dbeaver.ui.IObjectPropertyConfigurator;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.actions.DataSourceHandlerUtils;
import org.jkiss.dbeaver.ui.internal.UIConnectionMessages;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;

/**
 * Database native auth model config
 */
public class DatabaseNativeAuthModelConfigurator implements IObjectPropertyConfigurator<DBAAuthModel<?>, DBPDataSourceContainer> {

    protected Label usernameLabel;
    protected Text usernameText;

    protected Label passwordLabel;
    protected Composite passPlaceholder;
    protected Text passwordText;

    protected Button savePasswordCheck;
    protected Button credentialsFromEnvCheck;
    protected ToolItem showPasswordButton;

    @Nullable
    private Control envVariablesHintControl;

    protected DBPDataSourceContainer dataSource;

    protected final boolean canEditCredentialsPerPolicy;
    protected boolean credentialsPromptMode;

    public DatabaseNativeAuthModelConfigurator() {
        canEditCredentialsPerPolicy = !ApplicationPolicyProvider.getInstance()
            .isPolicyEnabled(ApplicationPolicyProvider.POLICY_CREDENTIALS_EDIT);
    }

    public void setCredentialsPromptMode(boolean credentialsPromptMode) {
        this.credentialsPromptMode = credentialsPromptMode;
    }

    public void createControl(@NotNull Composite authPanel, DBAAuthModel<?> object, @NotNull Runnable propertyChangeListener) {
        boolean userNameApplicable = true;
        boolean userPasswordApplicable = true;
        if (object instanceof AuthModelDatabaseNative<?> amd) {
            userNameApplicable = amd.isUserNameApplicable();
            userPasswordApplicable = amd.isUserPasswordApplicable();
        }
        if (!userNameApplicable) {
            return;
        }

        usernameLabel = UIUtils.createLabel(authPanel, UIConnectionMessages.dialog_connection_auth_label_username);
        usernameLabel.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING));

        createUserNameControls(authPanel, propertyChangeListener);
        if (userPasswordApplicable) {
            createPasswordControls(authPanel, propertyChangeListener);
        }
    }

    protected void createUserNameControls(@NotNull Composite authPanel, @NotNull Runnable propertyChangeListener) {
        usernameText = new Text(authPanel, SWT.BORDER);
        usernameText.setLayoutData(makeAuthControlLayoutData(authPanel));
        usernameText.addModifyListener(e -> propertyChangeListener.run());
    }

    @NotNull
    protected GridData makeAuthControlLayoutData(@NotNull Composite authPanel) {
        int fontHeight = UIUtils.getFontHeight(authPanel);

        GridData gd = new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING);
        gd.widthHint = fontHeight * 20;
        return gd;
    }

    @Override
    public void loadSettings(@NotNull DBPDataSourceContainer dataSource) {
        this.dataSource = dataSource;

        if (dataSource instanceof DataSourceDescriptor dsd && dataSource.isSharedCredentials()) {
            DataSourceHandlerUtils.resolveSharedCredentials(dsd, null);
        }

        if (this.usernameText != null && !this.usernameText.isDisposed()) {
            this.usernameText.setText(CommonUtils.notEmpty(dataSource.getConnectionConfiguration().getUserName()));
        }
        if (this.passwordText != null && !this.passwordText.isDisposed()) {
            this.passwordText.setText(CommonUtils.notEmpty(dataSource.getConnectionConfiguration().getUserPassword()));
            if (canEditCredentialsPerPolicy) {
                boolean savePasswordSelected = this.savePasswordCheck == null
                    || dataSource.isSavePassword()
                    || isForceSaveCredentials();
                this.passwordText.setEnabled(credentialsPromptMode || savePasswordSelected);
                if (this.savePasswordCheck != null) {
                    this.savePasswordCheck.setSelection(dataSource.isSavePassword() || isForceSaveCredentials());
                }
                if (showPasswordButton != null) {
                    this.showPasswordButton.setEnabled(credentialsPromptMode || savePasswordSelected);
                }
            } else {
                if (this.savePasswordCheck != null) {
                    this.savePasswordCheck.setSelection(false);
                    this.savePasswordCheck.setEnabled(false);
                }
                if (showPasswordButton != null) {
                    this.showPasswordButton.setEnabled(false);
                }
            }
        }
        if (credentialsFromEnvCheck != null && !credentialsFromEnvCheck.isDisposed()) {
            credentialsFromEnvCheck.setSelection(dataSource.isCredentialsFromEnvironment());
        }
        updateCredentialsFromEnvState();
        if (dataSource.isTemporary()) {
            if (this.passwordText != null) {
                this.passwordText.setEnabled(true);
            }
            if (this.savePasswordCheck != null) {
                this.savePasswordCheck.setSelection(true);
                this.savePasswordCheck.setEnabled(false);
            }
            if (credentialsFromEnvCheck != null) {
                credentialsFromEnvCheck.setEnabled(false);
            }
            if (this.showPasswordButton != null) {
                this.showPasswordButton.setEnabled(false);
            }
        }
    }

    @Override
    public void saveSettings(@NotNull DBPDataSourceContainer dataSource) {
        boolean credentialsFromEnv = credentialsFromEnvCheck != null && credentialsFromEnvCheck.getSelection();
        dataSource.setCredentialsFromEnvironment(credentialsFromEnv);

        boolean resetPassword = !credentialsPromptMode &&
            (!canEditCredentialsPerPolicy || (this.savePasswordCheck != null && !this.savePasswordCheck.getSelection()));
        if (credentialsFromEnv || dataSource.isSharedCredentials()) {
            resetPassword = false;
        }

        if (this.usernameText != null) {
            dataSource.getConnectionConfiguration().setUserName(normalizeCredential(this.usernameText.getText()));
        }
        if (this.passwordText != null && isPasswordApplicable() && !resetPassword) {
            dataSource.getConnectionConfiguration().setUserPassword(normalizeCredential(this.passwordText.getText()));
        } else {
            dataSource.getConnectionConfiguration().setUserPassword(null);
        }
        if (credentialsPromptMode && this.savePasswordCheck == null) {
            dataSource.setSavePassword(false);
        } else if (!canEditCredentialsPerPolicy) {
            dataSource.setSavePassword(dataSource.isSharedCredentials());
        } else if (this.savePasswordCheck != null) {
            dataSource.setSavePassword(this.savePasswordCheck.getSelection());
        }
    }

    @Override
    public void resetSettings(@NotNull DBPDataSourceContainer dataSource) {
        loadSettings(dataSource);
    }

    protected boolean isPasswordApplicable() {
        return this.passwordText != null;
    }

    @NotNull
    protected String normalizeCredential(@NotNull String value) {
        return GeneralUtils.trimAllWhitespaces(value);
    }

    @Override
    public boolean isComplete() {
        return true;
    }

    protected boolean isForceSaveCredentials() {
        return false;
    }

    @NotNull
    protected Text createPasswordText(@NotNull Composite parent, @Nullable String label) {
        if (label != null) {
            UIUtils.createControlLabel(parent, label);
        }
        Composite ph = UIUtils.createPlaceholder(parent, 1);
        ph.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING));
        passwordText = new Text(ph, SWT.BORDER | SWT.PASSWORD);
        passwordText.setLayoutData(makeAuthControlLayoutData(ph));
        return passwordText;
    }

    protected void createPasswordControls(@NotNull Composite parent, @NotNull Runnable propertyChangeListener) {
        passwordLabel = UIUtils.createLabel(parent, getPasswordFieldLabel());
        passwordLabel.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING));

        passPlaceholder = UIUtils.createComposite(parent, 2);
        passPlaceholder.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));

        createPasswordText(passPlaceholder, null);
        passwordText.addModifyListener(e -> propertyChangeListener.run());

        // We don't support password preview in standard project secure storage (as we need password encryption)
        UIServiceSecurity serviceSecurity = DBWorkbench.getService(UIServiceSecurity.class);
        boolean supportsPasswordView = serviceSecurity != null;

        int colCount = 1;
        if (supportsPasswordView) {
            colCount++;
        }
        Composite panel = UIUtils.createComposite(passPlaceholder, colCount);
        GridData gd = new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING);
        panel.setLayoutData(gd);

        if (canEditCredentialsPerPolicy) {
            savePasswordCheck = UIUtils.createCheckbox(
                panel,
                UIConnectionMessages.dialog_connection_wizard_final_checkbox_save_password,
                UIConnectionMessages.dialog_connection_wizard_final_checkbox_save_password,
                dataSource == null || dataSource.isSavePassword() || isForceSaveCredentials(),
                1
            );
            savePasswordCheck.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                passwordText.setEnabled(credentialsPromptMode || savePasswordCheck.getSelection());
                if (showPasswordButton != null) {
                    showPasswordButton.setEnabled(credentialsPromptMode || savePasswordCheck.getSelection());
                }
            }));
            savePasswordCheck.setEnabled(!isForceSaveCredentials());
        }

        if (supportsPasswordView && canEditCredentialsPerPolicy) {
            ToolBar toolbar = new ToolBar(panel, SWT.FLAT);
            showPasswordButton = UIUtils.createToolItem(
                toolbar,
                UIConnectionMessages.dialog_connection_auth_label_show_password,
                UIIcon.SHOW_ALL_DETAILS,
                SelectionListener.widgetSelectedAdapter(e -> showPasswordText(serviceSecurity))
            );
        }

        createCredentialsFromEnvControls(parent, propertyChangeListener);
    }

    private void createCredentialsFromEnvControls(@NotNull Composite authPanel, @NotNull Runnable propertyChangeListener) {
        if (!DBWorkbench.getPlatform().getPreferenceStore().getBoolean(ModelPreferences.CONNECT_USE_ENV_VARS)) {
            return;
        }
        credentialsFromEnvCheck = UIUtils.createCheckbox(
            authPanel,
            UIConnectionMessages.dialog_connection_auth_credentials_from_env,
            UIConnectionMessages.dialog_connection_auth_credentials_from_env_tip,
            false,
            1
        );
        GridData gd = new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING);
        if (authPanel.getLayout() instanceof GridLayout gridLayout) {
            gd.horizontalSpan = gridLayout.numColumns;
        }
        credentialsFromEnvCheck.setLayoutData(gd);
        credentialsFromEnvCheck.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
            updateCredentialsFromEnvState();
            propertyChangeListener.run();
        }));

        envVariablesHintControl = UIUtils.createInfoLabel(authPanel, UIConnectionMessages.dialog_connection_auth_env_variables_hint);
        gd = new GridData(GridData.FILL_HORIZONTAL);
        if (authPanel.getLayout() instanceof GridLayout gridLayout) {
            gd.horizontalSpan = gridLayout.numColumns;
        }
        envVariablesHintControl.setLayoutData(gd);
        envVariablesHintControl.setVisible(false);
    }

    private void updateCredentialsFromEnvState() {
        boolean credentialsFromEnv = credentialsFromEnvCheck != null
            && !credentialsFromEnvCheck.isDisposed()
            && credentialsFromEnvCheck.getSelection();
        if (envVariablesHintControl != null && !envVariablesHintControl.isDisposed()) {
            UIUtils.setControlVisible(envVariablesHintControl, credentialsFromEnv);
            Composite parent = envVariablesHintControl.getParent();
            if (parent != null && !parent.isDisposed()) {
                parent.layout(true, true);
            }
        }
        if (savePasswordCheck != null && !savePasswordCheck.isDisposed()) {
            if (credentialsFromEnv && !savePasswordCheck.getSelection()) {
                savePasswordCheck.setSelection(true);
            }
            savePasswordCheck.setEnabled(!credentialsFromEnv && !isForceSaveCredentials());
            boolean savePassword = savePasswordCheck.getSelection();
            if (credentialsFromEnv) {
                if (passwordText != null && !passwordText.isDisposed()) {
                    passwordText.setEnabled(true);
                }
                if (showPasswordButton != null && !showPasswordButton.isDisposed()) {
                    showPasswordButton.setEnabled(true);
                }
            } else if (!credentialsPromptMode) {
                if (passwordText != null && !passwordText.isDisposed()) {
                    passwordText.setEnabled(savePassword);
                }
                if (showPasswordButton != null && !showPasswordButton.isDisposed()) {
                    showPasswordButton.setEnabled(savePassword);
                }
            }
        }
    }

    @NotNull
    protected String getPasswordFieldLabel() {
        return UIConnectionMessages.dialog_connection_auth_label_password;
    }

    private void showPasswordText(@NotNull UIServiceSecurity serviceSecurity) {
        boolean passHidden = (passwordText.getStyle() & SWT.PASSWORD) == SWT.PASSWORD;
        if (passHidden) {
            if (dataSource.getRegistry().getDataSource(dataSource.getId()) != null) {
                if (!serviceSecurity.validatePassword(
                    dataSource.getProject(),
                    UIConnectionMessages.dialog_connection_project_password_title,
                    "Enter project password to unlock connection password view",
                    true)) {
                    return;
                }
            }
        }

        passwordText = UIUtils.recreateTextControl(
            passwordText,
            passHidden ? SWT.BORDER : SWT.BORDER | SWT.PASSWORD
        );
    }

}
