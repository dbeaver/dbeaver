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
package org.jkiss.dbeaver.ui.datadam;

import com.dbeaver.datadam.dam.remote.api.DDRemoteDamSettingKeys;
import com.dbeaver.datadam.dam.remote.api.model.DDConnectedRemoteDam;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDam;
import com.dbeaver.datadam.dam.remote.api.model.DDRemoteDamSettings;
import com.dbeaver.datadam.dam.remote.api.service.web.DDAccountService;
import com.dbeaver.datadam.dam.remote.api.service.web.DDDamService;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamSubscription;
import com.dbeaver.datadam.sso.api.DDPermissionIds;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.jface.dialogs.ControlEnableState;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;
import org.eclipse.ui.preferences.IWorkbenchPreferenceContainer;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.datadam.DDEndpoints;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamAccessListener;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamTokenManager;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSettingsStore;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.ui.BaseEditorColors;
import org.jkiss.dbeaver.ui.BaseThemeSettings;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.ai.preferences.McpConnectionsPreferencePage;
import org.jkiss.dbeaver.ui.controls.CInfoLabel;
import org.jkiss.dbeaver.ui.css.CSSUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.management.DDManagementActions;
import org.jkiss.dbeaver.ui.datadam.project.keys.DDProjectKeyUIManager;
import org.jkiss.dbeaver.ui.forms.UIAlignX;
import org.jkiss.dbeaver.ui.forms.UIGrowX;
import org.jkiss.dbeaver.ui.forms.UIObservable;
import org.jkiss.dbeaver.ui.forms.UIPanelBuilder;
import org.jkiss.dbeaver.ui.preferences.AbstractPrefPage;

import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.util.Objects;

public class DDSyncPreferencePage extends AbstractPrefPage implements IWorkbenchPreferencePage {

    private static final Log log = Log.getLog(DDSyncPreferencePage.class);

    private static final String SYNC_TITLE = DDTrackingUIMessages.sync_preference_page_title;
    private static final String MCP_SETTINGS_URL = "remote-dams";
    private final DBDamTokenManager tokens = DBDamTokenManager.getInstance();
    private final DBDamSettingsStore settingsStore = DBDamSettingsStore.getInstance();
    private final DBDamSettingsStore.Listener settingsListener = this::settingsChanged;
    private final DBDamAccessListener accessListener = new DBDamAccessListener() {
        @Override
        public void accessChanging() {
        }

        @Override
        public void accessChanged(@NotNull DBDamTokenManager.Status status) {
            UIUtils.asyncExec(() -> {
                if (content != null && !content.isDisposed()) {
                    refresh();
                }
            });
        }
    };
    private final UIObservable<Boolean> mcpLoading = UIObservable.of(false);
    private final UIObservable<Boolean> mcpUnavailable = UIObservable.of(false);
    private final UIObservable<Boolean> mcpGloballyDisabled = UIObservable.of(false);
    private final UIObservable<Boolean> mcpVisible = UIObservable.of(false);
    private final UIObservable<Boolean> mcpConnectionsInfoVisible = UIObservable.of(false);
    @Nullable
    private AbstractJob damNameJob;
    @Nullable
    private AbstractJob damPermissionJob;
    @Nullable
    private AbstractJob mcpJob;
    @Nullable
    private Boolean canManageMcp;
    @Nullable
    private Boolean pendingMcpEnabled;
    @Nullable
    private DDRemoteDamSubscription damConnectionObservation;
    private boolean damReady;

    private Composite content;
    private DDIntegrationPreferenceState integrationState;
    private Button integrationCheck;
    private Control settingsForm;
    @Nullable
    private ControlEnableState settingsEnableState;
    @Nullable
    private DDServerUnavailableControl serverStatus;
    private Button mcpCheck;
    private Text userText;
    private Button accountActionButton;
    private Link accountLink;
    private Composite damRegistrationWarning;
    private Label damRegistrationWarningText;
    private Text damIdText;
    private Text damNameText;
    private Text damDescriptionText;
    private Label damDescriptionWarningSpacer;
    private CInfoLabel damDescriptionWarning;
    private Label damNameWarningSpacer;
    private CInfoLabel damNameWarning;
    private Composite damNameRow;
    private boolean canRenameDam;
    private boolean settingDamName;
    private boolean damNameEdited;
    private boolean settingDamDescription;
    private boolean damDescriptionEdited;
    @Nullable
    private DDConnectedRemoteDam dam;

    public DDSyncPreferencePage() {
        noDefaultButton();
    }

    private void settingsChanged(@Nullable DDRemoteDamSettings settings) {
        UIUtils.asyncExec(() -> {
            if (mcpCheck == null || mcpCheck.isDisposed()) {
                return;
            }
            if (settings == null) {
                if (mcpJob != null) {
                    mcpJob.cancel();
                }
                canManageMcp = null;
                showMcpStatus();
            } else if (canManageMcp != null) {
                showMcpStatus();
            } else if (DDProductConfig.isIntegrationEnabled() && tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN) {
                loadMcpStatus();
            }
        });
    }

    @Override
    public void init(@NotNull IWorkbench workbench) {
        //empty
    }

    @NotNull
    @Override
    protected Control createPreferenceContent(@NotNull Composite parent) {
        content = UIUtils.createPlaceholder(parent, 1);
        content.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
        ((GridLayout) content.getLayout()).verticalSpacing = 8;
        integrationState = DDIntegrationPreferenceState.get(parent.getShell());
        integrationCheck = UIUtils.createCheckbox(content, DDTrackingUIMessages.integration_enabled,
            integrationState.isEnabled());
        integrationCheck.setEnabled(DDProductConfig.isIntegrationAvailable());
        integrationCheck.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> {
            integrationState.setEnabled(integrationCheck.getSelection());
            if (integrationCheck.getSelection()) {
                if (settingsEnableState != null) {
                    settingsEnableState.restore();
                    settingsEnableState = null;
                }
                refresh();
            } else {
                settingsEnableState = ControlEnableState.disable(settingsForm);
            }
        }));
        Label description = DDUIUtils.create(
            content, DDTrackingUIMessages.sync_preference_page_description,
            DDTrackingUIMessages.sync_preference_page_about_link, DDUIUtils.getDocumentationUrl("Explore-DataDam")
        );
        Composite descriptionRow = description.getParent();
        descriptionRow.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false));
        GridLayout descriptionLayout = (GridLayout) descriptionRow.getLayout();
        descriptionLayout.marginLeft = 0;
        descriptionLayout.marginTop = 8;
        descriptionLayout.marginBottom = 0;
        GridData descriptionData = (GridData) description.getLayoutData();
        descriptionData.widthHint = 660;
        descriptionData.horizontalAlignment = SWT.BEGINNING;
        descriptionData.grabExcessHorizontalSpace = false;
        settingsForm = UIPanelBuilder.build(content, pb -> pb
            .margins(0, 0)
            .spacing(0, 8)
            .row(rb -> rb.control(this::createAuthenticationGroup, cb -> cb.align(UIAlignX.FILL).grow(UIGrowX.ALWAYS)))
            .row(rb -> rb.titledPanel(DDTrackingUIMessages.sync_preference_page_ai_integration_group, panel -> panel
                    .margins(0, 0)
                    .row(row -> row.visible(mcpGloballyDisabled).control(this::createMcpInfo))
                    .row(row -> row.visible(mcpVisible).control(this::createMcpCheck))
                    .row(row -> row.visible(mcpConnectionsInfoVisible).control(p -> UIUtils.createPreferenceLink(
                        p,
                        DDTrackingUIMessages.sync_preference_page_mcp_connections_info,
                        McpConnectionsPreferencePage.PAGE_ID,
                        getContainer() instanceof IWorkbenchPreferenceContainer container ? container : null,
                        null)))
                    .row(row -> row.control(p -> UIUtils.createInfoLink(p,
                        "<a>" + DDTrackingUIMessages.sync_preference_page_mcp_docs_link + "</a>",
                        () -> UIUtils.openWebBrowser(DDUIUtils.getDocumentationUrl("DataDam-MCP")))))
                    .row(row -> row.visible(mcpLoading)
                        .label(DDTrackingUIMessages.sync_preference_page_mcp_loading))
                    .row(row -> row.visible(mcpUnavailable)
                        .label(DDTrackingUIMessages.sync_preference_page_mcp_unavailable))
                ))
        );
        GridData formLayout = new GridData(SWT.FILL, SWT.BEGINNING, true, false);
        formLayout.verticalIndent = 16;
        settingsForm.setLayoutData(formLayout);
        if (!integrationCheck.getSelection()) {
            settingsEnableState = ControlEnableState.disable(settingsForm);
        }

        tokens.addAccessListener(accessListener);
        settingsStore.addListener(settingsListener);
        refresh();
        return content;
    }

    @NotNull
    private Composite createMcpInfo(@NotNull Composite parent) {
        return DDUIUtils.create(
            parent, DDTrackingUIMessages.sync_preference_page_mcp_globally_disabled,
            DDTrackingUIMessages.sync_preference_page_mcp_settings_link,
            URI.create(DDEndpoints.getAccountBaseUrl()).resolve("/" + MCP_SETTINGS_URL).toString()
        ).getParent();
    }

    @NotNull
    private Button createMcpCheck(@NotNull Composite parent) {
        mcpCheck = UIUtils.createCheckbox(parent,
            DDTrackingUIMessages.sync_preference_page_mcp_enabled,
            DDTrackingUIMessages.sync_preference_page_mcp_hint, false, 1);
        mcpCheck.setEnabled(false);
        mcpCheck.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
            pendingMcpEnabled = mcpCheck.getSelection();
            updateMcpConnectionsInfo();
        }));
        return mcpCheck;
    }

    private void updateMcpConnectionsInfo() {
        DDRemoteDamSettings settings = settingsStore.getSettings();
        mcpConnectionsInfoVisible.set(mcpVisible.get() && mcpCheck.getSelection()
            && settings != null && settings.isEnabled(DDRemoteDamSettingKeys.MCP_ENABLED, true, false));
    }

    @NotNull
    private Control createAuthenticationGroup(@NotNull Composite parent) {
        Composite authenticationGroup = UIUtils.createTitledComposite(
            parent, DDTrackingUIMessages.sync_preference_page_authentication_group,
            1, GridData.FILL_HORIZONTAL, SWT.DEFAULT
        );
        userText = new Text(authenticationGroup, SWT.READ_ONLY);
        UIUtils.fixReadonlyTextBackground(userText);
        GridData statusLayout = new GridData(SWT.BEGINNING, SWT.CENTER, false, false);
        userText.setLayoutData(statusLayout);
        CInfoLabel rejectionWarning = new CInfoLabel(authenticationGroup, "", DBIcon.SMALL_WARNING, 480);
        damRegistrationWarning = rejectionWarning;
        GridData warningLayout = (GridData) rejectionWarning.getLayoutData();
        warningLayout.exclude = true;
        damRegistrationWarning.setLayoutData(warningLayout);
        damRegistrationWarning.setVisible(false);
        damRegistrationWarningText = rejectionWarning.getTextLabel();
        try {
            serverStatus = new DDServerUnavailableControl(authenticationGroup, DBDamSessionService.getInstance(), 1,
                this::loadMcpStatus, unavailable -> showDamNameRow(!unavailable
                    && DDProductConfig.isIntegrationEnabled() && tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN
                    && isServerReady()));
        } catch (DBException e) {
            log.debug("Cannot observe DataDam server status", e);
        }
        createDamNameRow(authenticationGroup);
        Composite accountActions = UIUtils.createComposite(authenticationGroup, 2);
        accountActions.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false));
        accountActionButton = UIUtils.createPushButton(
            accountActions, DDTrackingUIMessages.sync_preference_page_desktop_sign_in, null,
            SelectionListener.widgetSelectedAdapter(e -> {
                DBDamTokenManager.Status status = tokens.getStatus();
                if (status == DBDamTokenManager.Status.SIGNED_IN) {
                    logOut();
                } else {
                    logIn();
                }
            })
        );
        BaseThemeSettings.instance.addPropertyListener(
            BaseEditorColors.COLOR_ERROR,
            id -> UIUtils.asyncExec(this::updateAccountActionBackground),
            accountActionButton
        );
        accountLink = UIUtils.createLink(accountActions,
            "<a>" + DDTrackingUIMessages.sync_preference_page_open_account + "</a>",
            SelectionListener.widgetSelectedAdapter(e -> UIUtils.openWebBrowser(
                tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN
                    ? URI.create(DDEndpoints.getAccountBaseUrl()).resolve("/account").toString()
                    : DDEndpoints.getAccountBaseUrl())));
        accountLink.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false));
        return authenticationGroup.getParent();
    }

    private void createDamNameRow(@NotNull Composite parent) {
        damNameRow = UIUtils.createComposite(parent, 2);
        GridData rowLayout = new GridData(SWT.FILL, SWT.CENTER, true, false);
        rowLayout.horizontalIndent = 4;
        damNameRow.setLayoutData(rowLayout);
        UIUtils.createLabel(damNameRow, DDTrackingUIMessages.sync_preference_page_dam_id_label);
        damIdText = new Text(damNameRow, SWT.READ_ONLY | SWT.BORDER);
        damIdText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        UIUtils.createLabel(damNameRow, DDTrackingUIMessages.sync_preference_page_dam_name_label);
        damNameText = new Text(damNameRow, SWT.BORDER);
        damNameText.setMessage(DDTrackingUIMessages.sync_preference_page_dam_name_not_set);
        damNameText.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
        damNameText.addVerifyListener(e -> {
            String text = damNameText.getText();
            String newName = text.substring(0, e.start) + e.text + text.substring(e.end);
            e.doit = newName.codePointCount(0, newName.length()) <= DDRemoteDam.MAX_DAM_NAME_LENGTH;
        });
        damNameWarningSpacer = UIUtils.createLabel(damNameRow, "");
        GridData spacerLayout = new GridData();
        spacerLayout.exclude = true;
        damNameWarningSpacer.setLayoutData(spacerLayout);
        damNameWarningSpacer.setVisible(false);
        damNameWarning = new CInfoLabel(damNameRow,
            NLS.bind(DDTrackingUIMessages.sync_preference_page_dam_name_max_length, DDRemoteDam.MAX_DAM_NAME_LENGTH),
            DBIcon.SMALL_WARNING, 480);
        GridData warningLayout = (GridData) damNameWarning.getLayoutData();
        warningLayout.exclude = true;
        damNameWarning.setVisible(false);
        damNameText.addModifyListener(e -> {
            if (!settingDamName) {
                damNameEdited = true;
            }
            boolean atLimit = damNameText.getText().codePointCount(0, damNameText.getCharCount())
                == DDRemoteDam.MAX_DAM_NAME_LENGTH;
            if (damNameWarning.getVisible() != atLimit) {
                damNameWarningSpacer.setVisible(atLimit);
                ((GridData) damNameWarningSpacer.getLayoutData()).exclude = !atLimit;
                damNameWarning.setVisible(atLimit);
                ((GridData) damNameWarning.getLayoutData()).exclude = !atLimit;
                content.layout(true, true);
            }
        });
        createDamDescription(damNameRow);
    }

    private void createDamDescription(@NotNull Composite parent) {
        damDescriptionText = UIUtils.createLabelText(
            parent,
            DDTrackingUIMessages.sync_preference_page_dam_description_label,
            "");
        GridData descriptionLayout = new GridData(SWT.FILL, SWT.CENTER, true, false);
        damDescriptionText.setLayoutData(descriptionLayout);
        damDescriptionText.setToolTipText(NLS.bind(DDTrackingUIMessages.sync_preference_page_dam_description_max_length,
            DDRemoteDam.MAX_DAM_DESCRIPTION_LENGTH));
        damDescriptionText.addVerifyListener(e -> {
            String text = damDescriptionText.getText();
            String description = text.substring(0, e.start) + e.text + text.substring(e.end);
            e.doit = description.codePointCount(0, description.length()) <= DDRemoteDam.MAX_DAM_DESCRIPTION_LENGTH;
            if (!e.doit) {
                showDamDescriptionWarning(true);
            }
        });
        damDescriptionText.addModifyListener(e -> {
            if (!settingDamDescription) {
                damDescriptionEdited = true;
            }
            showDamDescriptionWarning(false);
        });
        damDescriptionWarningSpacer = UIUtils.createLabel(parent, "");
        GridData spacerLayout = new GridData();
        spacerLayout.exclude = true;
        damDescriptionWarningSpacer.setLayoutData(spacerLayout);
        damDescriptionWarningSpacer.setVisible(false);
        damDescriptionWarning = new CInfoLabel(parent,
            NLS.bind(DDTrackingUIMessages.sync_preference_page_dam_description_max_length, DDRemoteDam.MAX_DAM_DESCRIPTION_LENGTH),
            DBIcon.SMALL_WARNING, 480);
        GridData warningLayout = (GridData) damDescriptionWarning.getLayoutData();
        warningLayout.exclude = true;
        damDescriptionWarning.setVisible(false);
    }

    private void showDamDescriptionWarning(boolean visible) {
        if (damDescriptionWarning.getVisible() != visible) {
            damDescriptionWarningSpacer.setVisible(visible);
            ((GridData) damDescriptionWarningSpacer.getLayoutData()).exclude = !visible;
            damDescriptionWarning.setVisible(visible);
            ((GridData) damDescriptionWarning.getLayoutData()).exclude = !visible;
            content.layout(true, true);
        }
    }

    @Override
    public void dispose() {
        tokens.removeAccessListener(accessListener);
        settingsStore.removeListener(settingsListener);
        stopObservingDamConnection();
        if (serverStatus != null) {
            serverStatus.dispose();
        }
        if (mcpJob != null) {
            mcpJob.cancel();
        }
        cancelDamNameJob();
        super.dispose();
    }

    private void runOperation(@NotNull String errorMessage, @NotNull AccessOperation operation) {
        try {
            UIUtils.runInProgressDialog(monitor -> {
                try {
                    operation.run(monitor);
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            });
        } catch (InvocationTargetException e) {
            DDUIUtils.showError(SYNC_TITLE, errorMessage, e.getTargetException());
        } finally {
            refresh();
        }
    }

    @FunctionalInterface
    private interface AccessOperation {
        void run(@NotNull DBRProgressMonitor monitor) throws DBException, InterruptedException;
    }

    private void logIn() {
        runOperation(DDTrackingUIMessages.sync_preference_page_login_failed, tokens::signIn);
    }

    private void logOut() {
        if (!DDManagementActions.confirmSignOut(getShell())) {
            return;
        }
        try {
            DDUIUtils.runWithProgressBlocking(DDTrackingUIMessages.sync_preference_page_desktop_sign_out, monitor -> {
                try {
                    DDProjectKeyUIManager.getInstance().signOut();
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            });
        } catch (InvocationTargetException e) {
            DDUIUtils.showError(SYNC_TITLE, DDTrackingUIMessages.sync_preference_page_logout_failed, e.getTargetException());
        } finally {
            refresh();
        }
    }

    private void refresh() {
        boolean enabled = DDProductConfig.isIntegrationEnabled();
        DBDamTokenManager.Status status = tokens.getStatus();
        boolean signedIn = status == DBDamTokenManager.Status.SIGNED_IN;
        String userName = signedIn ? getUserName() : null;
        userText.setText(!signedIn ? DDTrackingUIMessages.sync_preference_page_account_not_signed_in
            : userName == null ? DDTrackingUIMessages.sync_preference_page_account_signed_in
            : NLS.bind(DDTrackingUIMessages.sync_preference_page_account_signed_in_as, userName));
        accountActionButton.setText(signedIn
            ? DDTrackingUIMessages.sync_preference_page_desktop_sign_out
            : DDTrackingUIMessages.sync_preference_page_desktop_sign_in);
        accountLink.setText("<a>" + (signedIn
            ? DDTrackingUIMessages.sync_preference_page_open_account
            : DDTrackingUIMessages.sync_preference_page_open_datadam) + "</a>");
        // Apply after the dialog's initial CSS pass, which otherwise resets the background.
        UIUtils.asyncExec(this::updateAccountActionBackground);
        accountActionButton.setEnabled(enabled);
        mcpVisible.set(enabled && signedIn);
        showDamNameRow(enabled && signedIn && isServerReady());
        if (serverStatus != null) {
            serverStatus.setActive(enabled && signedIn);
        }
        if (enabled && signedIn) {
            observeDamRegistration();
            loadMcpStatus();
        } else {
            pendingMcpEnabled = null;
            damNameEdited = false;
            damDescriptionEdited = false;
            stopObservingDamConnection();
            showDamRegistrationWarning(null);
            cancelDamNameJob();
            damIdText.setText("");
            showDam(null);
            if (mcpJob != null) {
                mcpJob.cancel();
            }
            canManageMcp = null;
            showMcpStatus();
        }
        keepSettingsDisabled();
        content.layout(true, true);
    }

    private void keepSettingsDisabled() {
        if (settingsEnableState != null) {
            ControlEnableState.disable(settingsForm);
        }
    }

    @Nullable
    private String getUserName() {
        var claims = tokens.getUnverifiedTokenClaims();
        var email = claims == null ? null : claims.get("email");
        return email != null && email.isJsonPrimitive() && email.getAsJsonPrimitive().isString()
            ? email.getAsString() : null;
    }

    private void observeDamRegistration() {
        try {
            var session = DBDamSessionService.getInstance();
            damIdText.setText(session.getClientDamId());
            if (damConnectionObservation == null) {
                damConnectionObservation = DDUIUtils.observeConnectionStatus(status -> {
                    if (damRegistrationWarning.isDisposed() || !DDProductConfig.isIntegrationEnabled()
                        || tokens.getStatus() != DBDamTokenManager.Status.SIGNED_IN) {
                        return;
                    }
                    boolean ready = status == DDUIUtils.ConnectionStatus.CONNECTED;
                    boolean wasRejected = damRegistrationWarning.getVisible();
                    boolean rejected = showDamRegistrationWarning(session.getMonitor().getRegistrationRejection());
                    boolean becameReady = ready && !damReady;
                    if (damReady && !ready) {
                        cancelDamNameJob();
                        canRenameDam = false;
                        damDescriptionText.setEnabled(false);
                        if (!rejected) {
                            showDam(null, DDTrackingUIMessages.sync_preference_page_dam_name_connecting);
                        }
                    }
                    damReady = ready;
                    showDamNameRow(ready);
                    if (!rejected && ready && (becameReady || wasRejected)) {
                        loadDamName();
                    }
                });
            }
            showDamRegistrationWarning(session.getMonitor().getRegistrationRejection());
        } catch (DBException e) {
            log.debug("Cannot observe DataDam connection", e);
            showDamRegistrationWarning(null);
        }
    }

    private void showDamNameRow(boolean visible) {
        damNameRow.setVisible(visible);
        ((GridData) damNameRow.getLayoutData()).exclude = !visible;
        content.layout(true, true);
    }

    private boolean isServerReady() {
        try {
            return DDUIUtils.getConnectionStatus() == DDUIUtils.ConnectionStatus.CONNECTED;
        } catch (DBException e) {
            log.debug("Cannot read DataDam server status", e);
            return false;
        }
    }

    private void stopObservingDamConnection() {
        if (damConnectionObservation != null) {
            damConnectionObservation.close();
            damConnectionObservation = null;
        }
        damReady = false;
    }

    private boolean showDamRegistrationWarning(@Nullable String reason) {
        boolean rejected = reason != null;
        String message = reason == null ? "" : reason;
        if (damRegistrationWarning.getVisible() != rejected || !damRegistrationWarningText.getText().equals(message)) {
            damRegistrationWarningText.setText(message);
            damRegistrationWarning.setVisible(rejected);
            ((GridData) damRegistrationWarning.getLayoutData()).exclude = !rejected;
            damNameText.setMessage(rejected ? "" : DDTrackingUIMessages.sync_preference_page_dam_name_not_set);
            if (rejected) {
                cancelDamNameJob();
                showDam(null, "");
            }
            content.layout(true, true);
        }
        return rejected;
    }

    private void cancelDamNameJob() {
        if (damNameJob != null) {
            damNameJob.cancel();
            damNameJob = null;
        }
        if (damPermissionJob != null) {
            damPermissionJob.cancel();
            damPermissionJob = null;
        }
    }

    private void updateAccountActionBackground() {
        if (!accountActionButton.isDisposed()) {
            if (tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN) {
                accountActionButton.setBackground(BaseThemeSettings.instance.colorError);
            } else {
                accountActionButton.setBackground(null);
                CSSUtils.applyStyles(accountActionButton);
            }
        }
    }

    private void loadDamName() {
        cancelDamNameJob();
        canRenameDam = false;
        if (!damNameEdited) {
            setDamNameText(DDTrackingUIMessages.sync_preference_page_dam_name_connecting);
        }
        damNameText.setEnabled(false);
        damDescriptionText.setEnabled(false);
        damNameJob = DDUIUtils.createRpcJob("Read DataDam desktop details",
            DDDamService.SERVICE_ID, DDDamService.class,
            service -> service.getDam(DBDamSessionService.getInstance().getClientDamId()),
            result -> {
                if (!damNameText.isDisposed()) {
                    showDam(result);
                }
            },
            error -> {
                if (!damNameText.isDisposed()) {
                    log.debug("Cannot read DataDam desktop details", error);
                    showDam(null);
                }
            });
        damNameJob.setSystem(true);
        damNameJob.schedule();
        damPermissionJob = DDUIUtils.createRpcJob("Check DataDam desktop management permission",
            DDAccountService.SERVICE_ID, DDAccountService.class,
            DDAccountService::getPermissions,
            permissions -> {
                if (!damNameText.isDisposed()) {
                    canRenameDam = permissions.contains(DDPermissionIds.REMOTE_DAM_MANAGE);
                    damNameText.setEnabled(dam != null && canRenameDam);
                    damDescriptionText.setEnabled(dam != null && canRenameDam);
                    keepSettingsDisabled();
                }
            },
            error -> {
                if (!damNameText.isDisposed()) {
                    log.debug("Cannot read DataDam management permissions", error);
                    damNameText.setEnabled(false);
                    damDescriptionText.setEnabled(false);
                }
            });
        damPermissionJob.setSystem(true);
        damPermissionJob.schedule();
    }

    private void showDam(@Nullable DDConnectedRemoteDam result) {
        showDam(result, DDTrackingUIMessages.sync_preference_page_dam_name_unavailable);
    }

    private void showDam(@Nullable DDConnectedRemoteDam result, @NotNull String unavailableMessage) {
        dam = result;
        if (!damNameEdited) {
            setDamNameText(result == null ? unavailableMessage : result.damName() == null ? "" : result.damName());
        }
        if (!damDescriptionEdited) {
            setDamDescriptionText(result == null || result.damDescription() == null ? "" : result.damDescription());
        }
        damNameText.setEnabled(result != null && canRenameDam);
        damDescriptionText.setEnabled(result != null && canRenameDam);
        keepSettingsDisabled();
    }

    private void setDamNameText(@NotNull String name) {
        settingDamName = true;
        try {
            damNameText.setText(name);
        } finally {
            settingDamName = false;
            damNameEdited = false;
        }
        damNameRow.getParent().layout(true, true);
    }

    private void setDamDescriptionText(@NotNull String description) {
        settingDamDescription = true;
        try {
            damDescriptionText.setText(description);
        } finally {
            settingDamDescription = false;
            damDescriptionEdited = false;
        }
        damNameRow.getParent().layout(true, true);
    }

    private boolean updateDamName(@NotNull String name) {
        cancelDamNameJob();
        AbstractJob renameJob = DDUIUtils.createRpcJob("Update DataDam desktop name",
            DDDamService.SERVICE_ID, DDDamService.class,
            service -> service.renameDam(DBDamSessionService.getInstance().getClientDamId(), name),
            updated -> {
                if (!damNameText.isDisposed()) {
                    showDam(updated);
                }
            }, error -> {
                if (!damNameText.isDisposed()) {
                    DDUIUtils.showError(SYNC_TITLE, DDTrackingUIMessages.sync_preference_page_dam_name_update_failed, error);
                }
            });
        try {
            IStatus status = DDUIUtils.runRpcJobWithProgress(renameJob);
            if (!status.isOK()) {
                return false;
            }
        } catch (InvocationTargetException e) {
            DDUIUtils.showError(SYNC_TITLE, DDTrackingUIMessages.sync_preference_page_dam_name_update_failed,
                e.getTargetException());
            return false;
        }
        setDamNameText(name);
        return true;
    }

    private boolean updateDamDescription(@NotNull String description) {
        cancelDamNameJob();
        AbstractJob updateJob = DDUIUtils.createRpcJob("Update DataDam desktop description",
            DDDamService.SERVICE_ID, DDDamService.class,
            service -> service.updateDamDescription(DBDamSessionService.getInstance().getClientDamId(), description),
            updated -> {
                if (!damDescriptionText.isDisposed()) {
                    showDam(updated);
                }
            }, error -> {
                if (!damDescriptionText.isDisposed()) {
                    DDUIUtils.showError(SYNC_TITLE, DDTrackingUIMessages.sync_preference_page_dam_description_update_failed, error);
                }
            });
        try {
            if (!DDUIUtils.runRpcJobWithProgress(updateJob).isOK()) {
                return false;
            }
        } catch (InvocationTargetException e) {
            DDUIUtils.showError(SYNC_TITLE, DDTrackingUIMessages.sync_preference_page_dam_description_update_failed,
                e.getTargetException());
            return false;
        }
        setDamDescriptionText(description);
        return true;
    }

    private void loadMcpStatus() {
        if (mcpJob != null) {
            mcpJob.cancel();
        }
        if (settingsStore.getSettings() == null) {
            showMcpStatus();
            return;
        }
        canManageMcp = null;
        showMcpLoading();
        mcpJob = DDUIUtils.createRpcJob(
            "Read DataDam MCP permission",
            DDAccountService.SERVICE_ID, DDAccountService.class,
            DDAccountService::getPermissions,
            permissions -> {
                if (!mcpCheck.isDisposed() && tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN) {
                    canManageMcp = permissions.contains(DDPermissionIds.SETTINGS_MANAGE);
                    showMcpStatus();
                }
            },
            error -> {
                if (!mcpCheck.isDisposed() && tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN) {
                    log.debug("Cannot read DataDam MCP permission", error);
                    showMcpStatus();
                }
            });
        mcpJob.setSystem(true);
        mcpJob.schedule();
    }

    @Override
    public boolean performOk() {
        boolean enabled = integrationCheck.getSelection();
        String name = null;
        boolean updateDescription = enabled && damDescriptionEdited && damDescriptionText.isEnabled();
        String description = null;
        if (enabled && damNameEdited && damNameText.isEnabled()) {
            try {
                name = DDRemoteDam.normalizeName(damNameText.getText());
            } catch (IllegalArgumentException e) {
                DDUIUtils.showError(SYNC_TITLE, DDTrackingUIMessages.sync_preference_page_dam_name_update_failed, e);
                return false;
            }
        }
        if (updateDescription) {
            try {
                description = DDRemoteDam.normalizeDescription(damDescriptionText.getText());
            } catch (DBException e) {
                DDUIUtils.showError(SYNC_TITLE, DDTrackingUIMessages.sync_preference_page_dam_description_update_failed, e);
                return false;
            }
        }
        if (enabled && pendingMcpEnabled != null) {
            boolean mcpEnabled = pendingMcpEnabled;
            AbstractJob updateJob = DDUIUtils.createRpcJob(DDTrackingUIMessages.sync_preference_page_mcp_enabled,
                DDDamService.SERVICE_ID, DDDamService.class,
                service -> {
                    var session = DBDamSessionService.getInstance();
                    var settings = service.setDamSetting(session.getClientDamId(), DDRemoteDamSettingKeys.MCP_ENABLED,
                        Boolean.toString(mcpEnabled));
                    settingsStore.updateSettings(settings);
                    return settings;
                }, ignored -> {}, error -> DDUIUtils.showError(
                    SYNC_TITLE, DDTrackingUIMessages.sync_preference_page_mcp_update_failed, error));
            try {
                if (!DDUIUtils.runRpcJobWithProgress(updateJob).isOK()) {
                    return false;
                }
            } catch (InvocationTargetException e) {
                DDUIUtils.showError(
                    SYNC_TITLE, DDTrackingUIMessages.sync_preference_page_mcp_update_failed, e.getTargetException());
                return false;
            }
            pendingMcpEnabled = null;
        }
        if (enabled && name != null) {
            if (dam != null && name.equals(dam.damName())) {
                setDamNameText(name);
            } else if (!updateDamName(name)) {
                return false;
            }
        }
        if (updateDescription) {
            if (dam != null && Objects.equals(description, dam.damDescription())) {
                setDamDescriptionText(description == null ? "" : description);
            } else if (!updateDamDescription(description == null ? "" : description)) {
                return false;
            }
        }
        if (enabled != DDProductConfig.isIntegrationEnabled()) {
            DDManagementActions.setIntegrationEnabled(enabled);
            refresh();
        }
        return super.performOk();
    }

    private void showMcpLoading() {
        mcpCheck.setEnabled(false);
        mcpConnectionsInfoVisible.set(false);
        mcpLoading.set(true);
        mcpUnavailable.set(false);
        mcpGloballyDisabled.set(false);
        content.layout(true, true);
    }

    private void showMcpStatus() {
        var settings = settingsStore.getSettings();
        boolean accountEnabled = settings != null && settings.isAccountEnabled(DDRemoteDamSettingKeys.MCP_ENABLED, true);
        mcpCheck.setSelection(accountEnabled && (pendingMcpEnabled != null
            ? pendingMcpEnabled : settings.isDamEnabled(DDRemoteDamSettingKeys.MCP_ENABLED, false)));
        updateMcpConnectionsInfo();
        mcpCheck.setEnabled(DDProductConfig.isIntegrationEnabled() && accountEnabled && Boolean.TRUE.equals(canManageMcp));
        mcpLoading.set(false);
        mcpUnavailable.set(settings == null || canManageMcp == null);
        mcpGloballyDisabled.set(settings != null && !accountEnabled);
        keepSettingsDisabled();
        content.layout(true, true);
    }
}
