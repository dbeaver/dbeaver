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

import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.MessageDialog;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.datadam.DDProductConfig;
import org.jkiss.dbeaver.model.datadam.auth.DDKeyBundle;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamKeyBundleService;
import org.jkiss.dbeaver.model.datadam.auth.desktop.DBDamTokenManager;
import org.jkiss.dbeaver.model.datadam.rpc.DBDamSessionService;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.RunnableWithResult;
import org.jkiss.dbeaver.model.security.DBKeychainException;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.datadam.internal.DDTrackingUIMessages;
import org.jkiss.dbeaver.ui.datadam.project.keys.DDProjectKeyUIManager;

import java.io.IOException;

/**
 * Interactive access check performed before a user-requested network operation.
 */
public class DBDamTokenUIManager {
    private static final Log log = Log.getLog(DBDamTokenUIManager.class);
    private static final DBDamTokenUIManager INSTANCE = new DBDamTokenUIManager();

    private final DBDamTokenManager tokens = DBDamTokenManager.getInstance();

    private DBDamTokenUIManager() {
    }

    @NotNull
    public static DBDamTokenUIManager getInstance() {
        return INSTANCE;
    }

    public void signIn(@NotNull DBRProgressMonitor monitor) throws DBException, InterruptedException {
        boolean signedIn = tokens.signIn(monitor, failure -> {
            DBKeychainException.Reset reset = failure.getReset();
            KeyringChoice choice = promptKeyringRecovery(reset != null);
            if (monitor.isCanceled() || choice == KeyringChoice.CANCEL) {
                return false;
            }
            if (choice == KeyringChoice.RESET && reset != null) {
                try {
                    reset.backupAndReset();
                } catch (IOException | RuntimeException ex) {
                    throw new DBException("Could not reset secure storage", ex);
                }
            }
            return true;
        });
        if (!signedIn || monitor.isCanceled() || !DDProductConfig.isIntegrationEnabled()) {
            return;
        }
        try {
            DBDamSessionService.getInstance().recoverRegistrationAfterSignIn(() ->
                UIUtils.asyncExec(() -> DDUIUtils.showNotification(DDTrackingUIMessages.sync_preference_page_title,
                    DDTrackingUIMessages.dam_reconnected, DBPMessageType.INFORMATION, null)));
        } catch (DBException e) {
            log.warn("Could not recover DataDam registration", e);
        }
    }

    private enum KeyringChoice { RETRY, RESET, CANCEL }

    @NotNull
    private KeyringChoice promptKeyringRecovery(boolean missing) {
        KeyringChoice choice = UIUtils.syncExec(new RunnableWithResult<KeyringChoice>() {
            @NotNull
            @Override
            public KeyringChoice runWithResult() {
                String[] buttons = missing
                    ? new String[] {IDialogConstants.RETRY_LABEL, DDTrackingUIMessages.keyring_reset, IDialogConstants.CANCEL_LABEL}
                    : new String[] {IDialogConstants.RETRY_LABEL, IDialogConstants.CANCEL_LABEL};
                MessageDialog dialog = new MessageDialog(
                    UIUtils.getActiveWorkbenchShell(), DDTrackingUIMessages.sync_preference_page_login_failed, null,
                    missing ? DDTrackingUIMessages.keyring_missing : DDTrackingUIMessages.keyring_denied,
                    MessageDialog.WARNING, buttons, buttons.length - 1);
                return switch (dialog.open()) {
                    case 0 -> KeyringChoice.RETRY;
                    case 1 -> missing ? KeyringChoice.RESET : KeyringChoice.CANCEL;
                    default -> KeyringChoice.CANCEL;
                };
            }
        });
        return choice == null ? KeyringChoice.CANCEL : choice;
    }

    public boolean ensureTokenReady(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (monitor.isCanceled() || !DDProductConfig.isIntegrationEnabled()) {
            return false;
        }
        DBDamTokenManager.Status status = tokens.getStatus();
        if (status == DBDamTokenManager.Status.UNLOADED) {
            try {
                tokens.load();
            } catch (DBException e) {
                log.debug("Could not load DataDam desktop access", e);
            }
            status = tokens.getStatus();
        }
        if (status == DBDamTokenManager.Status.INVALID_TOKEN) {
            var snapshot = DBDamKeyBundleService.getInstance().getBundle();
            if (snapshot.status() == DBDamKeyBundleService.Status.UNLOADED) {
                throw new DBException("DataDam local keys have not been loaded");
            }
            DDKeyBundle keys = snapshot.bundle();
            String message = keys == null ? DDTrackingUIMessages.desktop_relogin_message
                : DDTrackingUIMessages.desktop_relogin_delete_projects_message;
            ReloginChoice choice = promptRelogin(message);
            if (choice == ReloginChoice.SIGN_OUT) {
                DDProjectKeyUIManager.getInstance().signOut(keys);
            }
            if (choice != ReloginChoice.SIGN_IN) {
                return false;
            }

            try {
                signIn(monitor);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !monitor.isCanceled() && tokens.getStatus() == DBDamTokenManager.Status.SIGNED_IN;
    }

    @Nullable
    private ReloginChoice promptRelogin(@NotNull String message) {
        return UIUtils.syncExec(new RunnableWithResult<>() {
            @Nullable
            @Override
            public ReloginChoice runWithResult() {
                MessageDialog dialog = new MessageDialog(
                    UIUtils.getActiveWorkbenchShell(), DDTrackingUIMessages.desktop_relogin_title,
                    null, message, MessageDialog.QUESTION,
                    new String[] {IDialogConstants.YES_LABEL, IDialogConstants.NO_LABEL}, 0);
                return switch (dialog.open()) {
                    case 0 -> ReloginChoice.SIGN_IN;
                    case 1 -> ReloginChoice.SIGN_OUT;
                    default -> ReloginChoice.CANCEL;
                };
            }
        });
    }

    private enum ReloginChoice {
        SIGN_IN, SIGN_OUT, CANCEL
    }
}
