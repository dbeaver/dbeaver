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
package org.jkiss.dbeaver.ui.datadam.project.preference;

import com.dbeaver.datadam.dam.remote.api.model.DDAccountInfo;
import com.dbeaver.datadam.dam.remote.api.service.web.DDAccountService;
import com.dbeaver.datadam.dam.remote.api.service.web.DDGatewayKeyService;
import com.dbeaver.datadam.dam.remote.api.transport.DDRemoteDamSubscription;
import com.dbeaver.datadam.sso.api.DDPermissionIds;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Text;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamAccessListener;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamEncryptionKeyService;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamKeyBundleService;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamTokenManager;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.model.runtime.AbstractJob;
import org.jkiss.dbeaver.model.runtime.DBRRunnable;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.CInfoLabel;
import org.jkiss.dbeaver.ui.datadam.DDImportKeyDialog;
import org.jkiss.dbeaver.ui.datadam.DDServerUnavailableControl;
import org.jkiss.dbeaver.ui.datadam.DDUIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.keys.DDGeneratedEncryptionKeyDialog;
import org.jkiss.dbeaver.ui.datadam.project.keys.DDProjectKeyUIManager;

import java.lang.reflect.InvocationTargetException;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Encryption key controls and their local account display on the Projects preference page. */
final class DDEncryptionKeysSection {
    private static final Log log = Log.getLog(DDEncryptionKeysSection.class);

    private final DBDamKeyBundleService keyBundles = DBDamKeyBundleService.getInstance();
    private final DBDamTokenManager tokens = DBDamTokenManager.getInstance();
    private final DDProjectKeyUIManager keyManager = DDProjectKeyUIManager.getInstance();
    private final Runnable onKeysChanged;
    private final Runnable onControlsUpdated;
    private final BiConsumer<String, Throwable> onError;
    private final Composite accountRow;
    private final Text accountText;
    private final Button importKeysButton;
    private final Button generateKeysButton;
    private final Button forgetKeysButton;
    private final Button lostKeysButton;
    private final Control projectsHelp;
    private final Control accountLoading;
    private final Control accountUnavailable;
    private final Button accountRetryButton;
    private final Control statusLoading;
    private final Control statusUnavailable;
    private final Control noManagePermission;
    private final Button statusRetryButton;
    private final Composite content;
    private final CInfoLabel registrationWarning;
    @Nullable
    private final DBDamSessionService session;
    @Nullable
    private final DDRemoteDamSubscription registrationObservation;
    @Nullable
    private final DDServerUnavailableControl serverStatus;
    private final Consumer<DBDamKeyBundleService.Status> bundleListener;
    private final DBDamAccessListener accessListener = new DBDamAccessListener() {
        @Override
        public void accessChanging() {
        }

        @Override
        public void accessChanged(@NotNull DBDamTokenManager.Status status) {
            UIUtils.asyncExec(() -> {
                if (!accountRow.isDisposed()) {
                    onKeysChanged.run();
                }
            });
        }
    };
    @Nullable
    private AbstractJob statusJob;
    @Nullable
    private AbstractJob permissionsJob;
    @Nullable
    private Boolean serverKeysPresent;
    @Nullable
    private KeyPermissions keyPermissions;
    private boolean statusUnavailableFlag;
    @Nullable
    private AbstractJob accountViewJob;
    @Nullable
    private DDAccountInfo accountInfo;
    private boolean accountLoadingFlag;
    private boolean accountUnavailableFlag;

    private record KeyPermissions(boolean canManage, boolean canReset) {
    }

    DDEncryptionKeysSection(
        @NotNull Composite parent,
        @NotNull Runnable onKeysChanged,
        @NotNull Runnable onServerConnected,
        @NotNull Runnable onControlsUpdated,
        @NotNull BiConsumer<String, Throwable> onError
    ) {
        this.content = parent;
        this.onKeysChanged = onKeysChanged;
        this.onControlsUpdated = onControlsUpdated;
        this.onError = onError;

        Composite keysGroup = UIUtils.createTitledComposite(
            parent, DDTrackingUIMessages.sync_preference_page_encryption_keys_group,
            2, GridData.FILL_HORIZONTAL, SWT.DEFAULT
        );
        GridData keysGroupLayout = (GridData) keysGroup.getParent().getLayoutData();
        keysGroupLayout.verticalIndent = 12;
        registrationWarning = new CInfoLabel(keysGroup, "", DBIcon.SMALL_WARNING, 480);
        GridData registrationLayout = (GridData) registrationWarning.getLayoutData();
        registrationLayout.horizontalSpan = 2;
        registrationLayout.exclude = true;
        registrationWarning.setVisible(false);
        DDServerUnavailableControl status = null;
        DBDamSessionService currentSession = null;
        DDRemoteDamSubscription observation = null;
        try {
            currentSession = DBDamSessionService.getInstance();
            status = new DDServerUnavailableControl(keysGroup, currentSession, 2,
                onServerConnected, unavailable -> updateControls());
            observation = DDUIUtils.observeConnectionStatus(ignored -> refreshRegistrationWarning());
        } catch (DBException e) {
            log.debug("Cannot observe DataDam server status", e);
        }
        session = currentSession;
        registrationObservation = observation;
        serverStatus = status;
        accountRow = UIUtils.createComposite(keysGroup, 2);
        bundleListener = ignored -> UIUtils.asyncExec(() -> {
            if (!accountRow.isDisposed()) {
                onKeysChanged.run();
            }
        });
        GridData accountRowData = new GridData(GridData.FILL_HORIZONTAL);
        accountRowData.horizontalSpan = 2;
        accountRow.setLayoutData(accountRowData);
        GridData accountTextData = new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING);
        accountTextData.widthHint = UIUtils.getFontHeight(accountRow.getDisplay().getSystemFont()) * 22;
        accountText = UIUtils.createLabelText(
            accountRow, DDTrackingUIMessages.sync_preference_page_account_label, "", SWT.READ_ONLY, accountTextData);
        accountLoading = UIUtils.createInfoLabel(keysGroup,
            DDTrackingUIMessages.sync_preference_page_account_loading, GridData.HORIZONTAL_ALIGN_BEGINNING, 2);
        accountUnavailable = UIUtils.createWarningLabel(keysGroup,
            DDTrackingUIMessages.sync_preference_page_account_unavailable, GridData.HORIZONTAL_ALIGN_BEGINNING, 2);
        accountRetryButton = UIUtils.createPushButton(
            keysGroup, DDTrackingUIMessages.sync_preference_page_key_status_retry, null,
            SelectionListener.widgetSelectedAdapter(e -> loadAccountInfo()));
        GridData accountRetryLayout = new GridData(SWT.BEGINNING, SWT.CENTER, false, false);
        accountRetryLayout.horizontalSpan = 2;
        accountRetryButton.setLayoutData(accountRetryLayout);
        Composite keyButtons = UIUtils.createComposite(keysGroup, 3);
        GridData keyButtonsData = new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING);
        keyButtonsData.horizontalSpan = 2;
        keyButtons.setLayoutData(keyButtonsData);
        importKeysButton = UIUtils.createPushButton(
            keyButtons, DDTrackingUIMessages.sync_preference_page_import_keys_button, null,
            SelectionListener.widgetSelectedAdapter(e -> importKeys())
        );
        GridData importKeysLayout = new GridData(SWT.BEGINNING, SWT.CENTER, false, false);
        importKeysLayout.horizontalIndent = 3;
        importKeysButton.setLayoutData(importKeysLayout);
        generateKeysButton = UIUtils.createPushButton(
            keyButtons, DDTrackingUIMessages.sync_preference_page_generate_keys_button, null,
            SelectionListener.widgetSelectedAdapter(e -> generateKeys())
        );
        generateKeysButton.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false));
        forgetKeysButton = UIUtils.createPushButton(
            keyButtons, DDTrackingUIMessages.sync_preference_page_forget_keys_button, null,
            SelectionListener.widgetSelectedAdapter(e -> forgetKeys())
        );
        GridData forgetKeysLayout = new GridData(SWT.BEGINNING, SWT.CENTER, false, false);
        forgetKeysLayout.horizontalIndent = 3;
        forgetKeysButton.setLayoutData(forgetKeysLayout);
        lostKeysButton = UIUtils.createPushButton(
            keyButtons, DDTrackingUIMessages.import_key_dialog_reset_button, null,
            SelectionListener.widgetSelectedAdapter(e -> DDUIUtils.openCredentialReset()));
        lostKeysButton.setLayoutData(new GridData(SWT.BEGINNING, SWT.CENTER, false, false));
        projectsHelp = UIUtils.createWarningLabel(
            keysGroup, DDTrackingUIMessages.projects_page_sign_in_help, GridData.HORIZONTAL_ALIGN_BEGINNING, 2);
        ((GridData) projectsHelp.getLayoutData()).verticalIndent = 5;
        statusLoading = UIUtils.createInfoLabel(keysGroup,
            DDTrackingUIMessages.sync_preference_page_key_status_loading, GridData.HORIZONTAL_ALIGN_BEGINNING, 2);
        statusUnavailable = UIUtils.createWarningLabel(keysGroup,
            DDTrackingUIMessages.sync_preference_page_key_status_unavailable, GridData.HORIZONTAL_ALIGN_BEGINNING, 2);
        statusRetryButton = UIUtils.createPushButton(
            keysGroup, DDTrackingUIMessages.sync_preference_page_key_status_retry, null,
            SelectionListener.widgetSelectedAdapter(e -> retryStatus()));
        GridData retryLayout = new GridData(SWT.BEGINNING, SWT.CENTER, false, false);
        retryLayout.horizontalSpan = 2;
        statusRetryButton.setLayoutData(retryLayout);
        noManagePermission = UIUtils.createWarningLabel(keysGroup,
            DDTrackingUIMessages.sync_preference_page_key_manage_unavailable, GridData.HORIZONTAL_ALIGN_BEGINNING, 2);

        for (Control control : new Control[] {
            accountRow, accountLoading, accountUnavailable, accountRetryButton,
            importKeysButton, generateKeysButton, forgetKeysButton, lostKeysButton,
            projectsHelp, statusLoading, statusUnavailable, statusRetryButton, noManagePermission
        }) {
            setVisible(control, false);
        }

        keyBundles.addListener(bundleListener);
        tokens.addAccessListener(accessListener);
    }

    void refresh() {
        cancelJobs();
        boolean active = DDProductConfig.isIntegrationEnabled() && tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN;
        if (serverStatus != null) {
            serverStatus.setActive(active);
        }
        refreshRegistrationWarning();
        accountInfo = null;
        accountLoadingFlag = false;
        accountUnavailableFlag = false;
        serverKeysPresent = null;
        keyPermissions = null;
        statusUnavailableFlag = false;
        updateControls();
        // Sign-in can finish before the channel handshake. The connection callback refreshes this section again.
        if (active && session != null && session.getChannel().getStatus().isReady()) {
            loadAccountInfo();
            loadKeyStatus();
        }
    }

    void suspend() {
        cancelJobs();
        if (serverStatus != null) {
            serverStatus.setActive(false);
        }
    }

    void dispose() {
        keyBundles.removeListener(bundleListener);
        tokens.removeAccessListener(accessListener);
        if (registrationObservation != null) {
            registrationObservation.close();
        }
        if (serverStatus != null) {
            serverStatus.dispose();
        }
        cancelJobs();
    }

    private void refreshRegistrationWarning() {
        String reason = session == null || !DDProductConfig.isIntegrationEnabled()
            || tokens.getStatus() != DBDamTokenManager.Status.SIGNED_IN
            ? null : session.getMonitor().getRegistrationRejection();
        boolean visible = reason != null;
        if (registrationWarning.getVisible() != visible
            || !registrationWarning.getTextLabel().getText().equals(visible ? reason : "")) {
            registrationWarning.setText(visible ? reason : "");
            registrationWarning.setVisible(visible);
            ((GridData) registrationWarning.getLayoutData()).exclude = !visible;
            content.layout(true, true);
        }
    }

    private void cancelJobs() {
        if (statusJob != null) {
            statusJob.cancel();
        }
        if (permissionsJob != null) {
            permissionsJob.cancel();
        }
        if (accountViewJob != null) {
            accountViewJob.cancel();
        }
    }

    private void retryStatus() {
        if (keyBundles.getStatus() == DBDamKeyBundleService.Status.UNLOADED) {
            Job.createSystem("Load DataDam local keys", monitor -> {
                try {
                    keyBundles.load();
                } catch (DBException e) {
                    log.debug("Could not load DataDam local keys", e);
                }
            }).schedule();
        } else {
            if (statusJob != null) {
                statusJob.cancel();
            }
            if (permissionsJob != null) {
                permissionsJob.cancel();
            }
            serverKeysPresent = null;
            keyPermissions = null;
            statusUnavailableFlag = false;
            updateControls();
            loadKeyStatus();
        }
    }

    private void loadKeyStatus() {
        statusJob = DDUIUtils.createRpcJob(
            "Check DataDam encryption key status",
            DDGatewayKeyService.SERVICE_ID, DDGatewayKeyService.class,
            DDGatewayKeyService::isKeysPresent,
            present -> {
                if (!accountRow.isDisposed()) {
                    serverKeysPresent = present;
                    updateControls();
                }
            },
            this::statusFailed);
        statusJob.setSystem(true);
        statusJob.schedule();
        permissionsJob = DDUIUtils.createRpcJob(
            "Check DataDam encryption key permissions",
            DDAccountService.SERVICE_ID, DDAccountService.class,
            DDAccountService::getPermissions,
            permissions -> {
                if (!accountRow.isDisposed()) {
                    boolean canManage = permissions.contains(DDPermissionIds.STORAGE_KEY_MANAGE);
                    keyPermissions = new KeyPermissions(canManage,
                        canManage && permissions.contains(DDPermissionIds.PROJECT_MANAGE));
                    updateControls();
                }
            },
            this::statusFailed);
        permissionsJob.setSystem(true);
        permissionsJob.schedule();
    }

    private void statusFailed(@NotNull DBException error) {
        if (!accountRow.isDisposed()) {
            log.debug("Could not check DataDam encryption key status", error);
            statusUnavailableFlag = true;
            updateControls();
        }
    }

    private void updateControls() {
        DBDamKeyBundleService.Status bundleStatus = keyBundles.getStatus();
        boolean signedIn = tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN;
        boolean serverAvailable = serverStatus == null || serverStatus.isConnected();
        boolean localKeysLoaded = bundleStatus != DBDamKeyBundleService.Status.UNLOADED;
        boolean localKeysPresent = localKeysLoaded && bundleStatus != DBDamKeyBundleService.Status.NO_BUNDLE;
        KeyPermissions permissions = keyPermissions;
        boolean remoteLoaded = serverKeysPresent != null && permissions != null && !statusUnavailableFlag;
        boolean loaded = signedIn && accountInfo != null && remoteLoaded && localKeysLoaded;
        setVisible(accountRow, signedIn && accountInfo != null);
        setVisible(accountLoading, signedIn && serverAvailable && accountLoadingFlag);
        setVisible(accountUnavailable, signedIn && serverAvailable && accountUnavailableFlag);
        setVisible(accountRetryButton, signedIn && serverAvailable && accountUnavailableFlag);
        setVisible(projectsHelp, !DDProductConfig.isIntegrationEnabled() || !signedIn);
        boolean hasServerKeys = loaded && serverKeysPresent;
        boolean canManageKeys = loaded && permissions.canManage();
        boolean canResetKeys = loaded && permissions.canReset();
        setVisible(importKeysButton, hasServerKeys && !localKeysPresent);
        setVisible(generateKeysButton, loaded && !hasServerKeys && canManageKeys);
        setVisible(forgetKeysButton, signedIn && accountInfo != null && localKeysPresent);
        setVisible(lostKeysButton, hasServerKeys && canResetKeys);
        setVisible(noManagePermission, loaded && !hasServerKeys && !canManageKeys);
        setVisible(statusLoading, signedIn && serverAvailable && DDProductConfig.isIntegrationEnabled() && !remoteLoaded
            && !statusUnavailableFlag && localKeysLoaded);
        setVisible(statusUnavailable, signedIn && serverAvailable && DDProductConfig.isIntegrationEnabled()
            && (statusUnavailableFlag || !localKeysLoaded));
        setVisible(statusRetryButton, signedIn && serverAvailable && DDProductConfig.isIntegrationEnabled()
            && (statusUnavailableFlag || !localKeysLoaded));
        onControlsUpdated.run();
        content.layout(true, true);
    }

    private void setVisible(@NotNull Control control, boolean visible) {
        control.setVisible(visible);
        ((GridData) control.getLayoutData()).exclude = !visible;
        if (control instanceof Button button) {
            button.setEnabled(visible);
        }
    }

    private void generateKeys() {
        generateKeysButton.setEnabled(false);
        CompletableFuture<String> generatedPhrase = new CompletableFuture<>();
        try {
            UIUtils.runInProgressDialog(monitor -> {
                monitor.beginTask(DDTrackingUIMessages.sync_preference_page_generate_keys_button,
                    DBDamEncryptionKeyService.GENERATION_WORK_UNITS);
                try {
                    generatedPhrase.complete(keyManager.generateKeys(monitor));
                } catch (InterruptedException e) {
                    generatedPhrase.cancel(false);
                    // The service returns the phrase even if cancellation arrives after registration.
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                } finally {
                    monitor.done();
                }
            });
            if (!generatedPhrase.isCancelled()) {
                String phrase = generatedPhrase.getNow(null);
                if (phrase != null) {
                    new DDGeneratedEncryptionKeyDialog(UIUtils.getActiveWorkbenchShell(), phrase).open();
                    importKeys(phrase);
                }
            }
        } catch (InvocationTargetException e) {
            onError.accept(DDTrackingUIMessages.sync_preference_page_generate_keys_failed, e.getTargetException());
        } finally {
            if (!generatedPhrase.isDone() || generatedPhrase.isCancelled()) {
                notifyKeysChanged();
            }
        }
    }

    private void notifyKeysChanged() {
        if (!accountRow.isDisposed()) {
            onKeysChanged.run();
        }
    }

    private void loadAccountInfo() {
        if (accountViewJob != null) {
            accountViewJob.cancel();
        }
        accountInfo = null;
        accountLoadingFlag = true;
        accountUnavailableFlag = false;
        updateControls();
        accountViewJob = DDUIUtils.createRpcJob(
            "Read DataDam account information",
            DDAccountService.SERVICE_ID, DDAccountService.class,
            DDAccountService::getAccountInfo,
            info -> {
                if (!accountText.isDisposed()) {
                    accountInfo = info;
                    accountLoadingFlag = false;
                    accountUnavailableFlag = info == null;
                    if (info != null) {
                        accountText.setText(info.accountName());
                    }
                    updateControls();
                }
            },
            error -> {
                if (!accountText.isDisposed()) {
                    log.debug("Could not read DataDam account information", error);
                    accountLoadingFlag = false;
                    accountUnavailableFlag = true;
                    updateControls();
                }
            });
        accountViewJob.setSystem(true);
        accountViewJob.schedule();
    }

    private void importKeys() {
        DDImportKeyDialog dialog = new DDImportKeyDialog(accountRow.getShell());
        if (dialog.open() == Window.OK) {
            importKeys(dialog.getPhrase());
        }
    }

    private void importKeys(@NotNull String phrase) {
        try {
            DDUIUtils.runWithProgressBlocking(DDTrackingUIMessages.import_key_dialog_title, monitor -> {
                monitor.beginTask(DDTrackingUIMessages.import_key_dialog_title, IProgressMonitor.UNKNOWN);
                try {
                    keyManager.importKeys(phrase, monitor);
                } catch (InterruptedException e) {
                    // The user canceled the import or declined to replace local projects.
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                } finally {
                    monitor.done();
                }
            });
        } catch (InvocationTargetException e) {
            onError.accept(DDTrackingUIMessages.sync_preference_page_import_keys_failed, e.getTargetException());
        } finally {
            notifyKeysChanged();
        }
    }

    private void forgetKeys() {
        if (UIUtils.confirmAction(
            accountRow.getShell(), DDTrackingUIMessages.sync_preference_page_forget_keys_confirm_title,
            DDTrackingUIMessages.sync_preference_page_project_deletion_confirm_message
        )) {
            runKeyOperation(DDTrackingUIMessages.sync_preference_page_cannot_forget_keys,
                DDProjectKeyUIManager.getInstance()::forgetKeys);
        }
    }

    private void runKeyOperation(@NotNull String errorMessage, @NotNull DBRRunnable operation) {
        try {
            DDUIUtils.runWithProgressBlocking(DDTrackingUIMessages.sync_preference_page_forget_keys_confirm_title, monitor -> {
                try {
                    operation.run();
                } catch (DBException e) {
                    throw new InvocationTargetException(e);
                }
            });
        } catch (InvocationTargetException e) {
            onError.accept(errorMessage, e.getTargetException());
        } finally {
            onKeysChanged.run();
        }
    }
}
