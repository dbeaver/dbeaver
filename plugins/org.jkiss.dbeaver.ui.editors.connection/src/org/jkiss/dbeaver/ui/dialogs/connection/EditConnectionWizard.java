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

import org.eclipse.core.runtime.IAdaptable;
import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.dialogs.IDialogPage;
import org.eclipse.jface.preference.IPreferencePage;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.wizard.IWizardPage;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPropertyPage;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.app.DBPDataSourceRegistry;
import org.jkiss.dbeaver.model.app.DBPProject;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.connection.DBPDriverLibrary;
import org.jkiss.dbeaver.model.connection.DBPDriverSubstitutionDescriptor;
import org.jkiss.dbeaver.model.navigator.DBNBrowseSettings;
import org.jkiss.dbeaver.model.secret.DBSSecretValue;
import org.jkiss.dbeaver.registry.ConnectionPageDescriptor;
import org.jkiss.dbeaver.registry.DataSourceConfiguratorDescriptor;
import org.jkiss.dbeaver.registry.DataSourceConfiguratorRegistry;
import org.jkiss.dbeaver.registry.DataSourceDescriptor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.IDialogPageProvider;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.actions.datasource.DataSourceHandler;
import org.jkiss.dbeaver.ui.dialogs.BaseAuthDialog;
import org.jkiss.dbeaver.ui.internal.UIConnectionMessages;
import org.jkiss.dbeaver.ui.preferences.PrefPageErrorHandle;
import org.jkiss.dbeaver.ui.preferences.PrefPageMetaData;
import org.jkiss.dbeaver.ui.preferences.PrefPageTransactions;
import org.jkiss.dbeaver.ui.preferences.WizardPrefPage;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.utils.CommonUtils;

import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Edit connection dialog
 */

public class EditConnectionWizard extends ConnectionWizard {
    private static final Log log = Log.getLog(EditConnectionWizard.class);

    @NotNull
    private final DataSourceDescriptor originalDataSource;
    @NotNull
    private final DataSourceDescriptor dataSource;
    @NotNull
    private final Map<String, String> originalDriverLibsIdVersion;
    @Nullable
    private ConnectionPageSettings pageSettings;
    private ConnectionPageGeneral pageGeneral;
    private ConnectionPageInternalParameters pageInternalParameters;
    //private ConnectionPageNetwork pageNetwork;
    private ConnectionPageInitialization pageInit;

    /**
     * Constructor for SampleNewWizard.
     */
    public EditConnectionWizard(@NotNull DataSourceDescriptor dataSource) {
        this.originalDataSource = dataSource;
        this.originalDriverLibsIdVersion = getLibsIdVersion(dataSource);
        this.dataSource = dataSource.getRegistry().createDataSource(dataSource);
        this.dataSource.setId(dataSource.getId());
        if (!this.dataSource.isSavePassword() && !this.dataSource.isCredentialsFromEnvironment()) {
            this.dataSource.resetPassword();
        }

        setWindowTitle(UIConnectionMessages.dialog_connection_wizard_title);
        setDriverSubstitution(dataSource.getDriverSubstitution());

        addPropertyChangeListener(event -> {
            if (ConnectionPageAbstract.PROP_DRIVER_SUBSTITUTION.equals(event.getProperty())) {
                ((Dialog) getContainer()).close();

                UIUtils.asyncExec(() -> EditConnectionDialog.openEditConnectionDialog(
                    UIUtils.getActiveWorkbenchWindow(),
                    getOriginalDataSource(),
                    null,
                    wizard -> wizard.setDriverSubstitution((DBPDriverSubstitutionDescriptor) event.getNewValue())
                ));
            }
        });
    }

    @NotNull
    private static Map<String, String> getLibsIdVersion(@NotNull DataSourceDescriptor dataSource) {
        Map<String, String> libs = new HashMap<>();
        for (DBPDriverLibrary lib : dataSource.getDriver().getDriverLibraries()) {
            if (!lib.isDisabled()) {
                libs.put(lib.getId(), lib.getVersion());
            }
        }
        return libs;
    }

    @NotNull
    @Override
    public DataSourceDescriptor getActiveDataSource() {
        return dataSource;
    }

    @NotNull
    @Override
    public DataSourceDescriptor getOriginalDataSource() {
        return originalDataSource;
    }

    @Override
    public DBPDataSourceRegistry getDataSourceRegistry() {
        return dataSource.getRegistry();
    }

    @Override
    public DBPDriver getSelectedDriver() {
        return dataSource.getDriver();
    }

    @Override
    DBPProject getSelectedProject() {
        return dataSource.getRegistry().getProject();
    }

    @Override
    @NotNull
    DBNBrowseSettings getSelectedNavigatorSettings() {
        return dataSource.getNavigatorSettings();
    }

    @Nullable
    @Override
    public ConnectionPageSettings getPageSettings() {
        return this.pageSettings;
    }

    /**
     * Adding the page to the wizard.
     */
    @Override
    public void addPages() {
        if (dataSource.getDriver().getDriverStub() != null) {
            addPage(new ConnectionPageDeprecation(dataSource.getDriver().getDriverStub()));
            return;
        }

        DataSourceConfiguratorDescriptor configurator = DataSourceConfiguratorRegistry.getInstance()
            .findConnectionConfigurator(dataSource.getDriver());
        if (configurator != null) {
            pageSettings = new ConnectionPageSettings(this, configurator, getDriverSubstitution());
            addPage(pageSettings);
        }

        pageGeneral = new ConnectionPageGeneral(this, dataSource);
        pageInternalParameters = new ConnectionPageInternalParameters(dataSource);

//        if (!embedded) {
//            pageNetwork = new ConnectionPageNetwork(this);
//        }
        pageInit = new ConnectionPageInitialization(dataSource);

        addPage(pageGeneral);
        if (pageSettings != null) {
            pageSettings.addSubPage(pageInit);
            pageSettings.addSubPage(createPreferencePage(
                new PrefPageTransactions(),
                UIConnectionMessages.dialog_connection_edit_wizard_transactions,
                UIConnectionMessages.dialog_connection_edit_wizard_transactions_description
            ));

            pageSettings.addSubPage(pageInternalParameters);
        }

        addPreferencePage(new PrefPageMetaData(), UIConnectionMessages.dialog_connection_edit_wizard_metadata,  UIConnectionMessages.dialog_connection_edit_wizard_metadata_description);
        addPreferencePage(new PrefPageErrorHandle(), UIConnectionMessages.pref_page_error_handle_name,  UIConnectionMessages.pref_page_error_handle_description);

        for (ConnectionPageDescriptor page : DataSourceConfiguratorRegistry.getInstance().getRootDataSourcePages(dataSource)) {
            addDataSourcePage(null, page);
        }
    }

    private void addDataSourcePage(WizardPrefPage parent, ConnectionPageDescriptor page) {
        IPreferencePage pageInstance;
        try {
            pageInstance = page.createPage();
        } catch (Exception e) {
            log.error("Error instantiating connection preference page '" + page.getId() + "'", e);
            return;
        }
        WizardPrefPage thisWizardPage = null;
        if (parent != null) {
            if (page.getTitle() != null) {
                thisWizardPage = parent.addSubPage(pageInstance, page.getTitle(), page.getDescription());
            } else {
                parent.addSubPage(page.getId(), pageInstance);
            }
        } else {
            if (pageInstance instanceof IWizardPage) {
                addPage((IWizardPage) pageInstance);
            } else {
                thisWizardPage = addPreferencePage(pageInstance, page.getTitle(), page.getDescription());
            }
        }
        if (thisWizardPage != null) {
            for (ConnectionPageDescriptor childPage : DataSourceConfiguratorRegistry.getInstance().getChildDataSourcePages(dataSource, page.getId())) {
                addDataSourcePage(thisWizardPage, childPage);
            }
        }
    }

    @Override
    protected IAdaptable getActiveElement() {
        return dataSource;
    }

    public IWizardPage getPage(String name) {
        for (IWizardPage page : getPages()) {
            String pageName = page.getName();
            if (pageName.equals(name)) {
                return page;
            }
            if (page instanceof IDialogPageProvider) {
                final IDialogPage[] subPages = ((IDialogPageProvider) page).getDialogPages(false, true);
                if (subPages != null) {
                    for (IDialogPage subPage : subPages) {
                        if (subPage instanceof IWizardPage && ((IWizardPage) subPage).getName().equals(name)) {
                            return (IWizardPage) subPage;
                        }
                    }
                }
            }
        }
        return null;
    }

    @NotNull
    @Override
    protected PersistResult persistDataSource() {
        if (dataSource.getDriver().getDriverStub() != null) {
            return PersistResult.UNCHANGED;
        }

        DBPDataSourceRegistry registry = originalDataSource.getRegistry();
        DataSourceDescriptor dsCopy = registry.createDataSource(originalDataSource);
        dsCopy.setId(originalDataSource.getId());
        DataSourceDescriptor dsChanged = dataSource.getRegistry().createDataSource(dataSource);
        dsChanged.setId(dataSource.getId());
        try {
            saveSettings(dsChanged);

            if (dsCopy.equalSettings(dsChanged) && isDriverLibsVersionsSame(dsChanged)) {
                // No changes
                return PersistResult.UNCHANGED;
            }

            // Check locked datasources
            if (!CommonUtils.isEmpty(dataSource.getLockPasswordHash())) {
                if (!isOnlyUserCredentialChanged(dsCopy, dsChanged)) {
                    if (!checkLockPassword()) {
                        return PersistResult.ERROR;
                    }
                }
            }
        } finally {
            dsCopy.dispose();
            dsChanged.dispose();
        }

        // Save
        saveSettings(originalDataSource);

        // Set selected shared creds (creds may be resolved during auth model interactions)
        DBSSecretValue selectedSharedCredentials = dataSource.getSelectedSharedCredentials();
        if (selectedSharedCredentials != null) {
            selectedSharedCredentials.setValue(originalDataSource.saveToSecret());
            originalDataSource.setSelectedSharedCredentials(selectedSharedCredentials);
        }

        if (originalDataSource.persistConfiguration()) {
            return PersistResult.CHANGED;
        } else {
            return PersistResult.ERROR;
        }
    }

    private boolean isDriverLibsVersionsSame(@NotNull DataSourceDescriptor dsChangedSource) {
        Map<String, String> currentLibs = getLibsIdVersion(dsChangedSource);
        return originalDriverLibsIdVersion.equals(currentLibs);
    }

    /**
     * This method is called when 'Finish' button is pressed in
     * the wizard. We will create an operation and run it
     * using wizard as execution context.
     */
    @Override
    public boolean performFinish() {
        PersistResult result = persistDataSource();
        if (result != PersistResult.ERROR) {
            firePropertyChangeEvent(PROP_CONNECTION_SAVED, null, originalDataSource);
        }
        if (result == PersistResult.CHANGED && originalDataSource.isConnected()) {
            if (UIUtils.confirmAction(getShell(), UIConnectionMessages.dialog_connection_edit_wizard_conn_change_title,
                NLS.bind(UIConnectionMessages.dialog_connection_edit_wizard_conn_change_question,
                originalDataSource.getName()) )
            ) {
                DataSourceHandler.reconnectDataSource(null, originalDataSource);
            }
        }
        return result != PersistResult.ERROR;
    }

    private boolean isOnlyUserCredentialChanged(DataSourceDescriptor dsCopy, DataSourceDescriptor dsChanged) {
        dsCopy.getConnectionConfiguration().setUserName(null);
        dsCopy.getConnectionConfiguration().setUserPassword(null);
        dsChanged.getConnectionConfiguration().setUserName(null);
        dsChanged.getConnectionConfiguration().setUserPassword(null);
        return dsCopy.equalSettings(dsChanged);
    }

    private boolean checkLockPassword() {
        BaseAuthDialog dialog = new BaseAuthDialog(getShell(), UIConnectionMessages.dialog_connection_edit_wizard_lock_pwd_title, true, false);
        if (dialog.open() == IDialogConstants.OK_ID) {
            final String userPassword = dialog.getUserPassword();
            if (!CommonUtils.isEmpty(userPassword)) {
                try {
                    final byte[] md5hash = MessageDigest.getInstance("MD5").digest(userPassword.getBytes(GeneralUtils.DEFAULT_ENCODING));
                    final String hexString = CommonUtils.toHexString(md5hash).toLowerCase(Locale.ENGLISH).trim();
                    if (hexString.equals(dataSource.getLockPasswordHash())) {
                        return true;
                    }
                    UIUtils.showMessageBox(getShell(), UIConnectionMessages.dialog_connection_edit_wizard_bad_pwd_title, UIConnectionMessages.dialog_connection_edit_wizard_bad_pwd_msg, SWT.ICON_ERROR);
                } catch (Throwable e) {
                    DBWorkbench.getPlatformUI().showError(UIConnectionMessages.dialog_connection_edit_wizard_error_md5_title, UIConnectionMessages.dialog_connection_edit_wizard_error_md5_msg, e);
                }
            }
        }
        return false;
    }

    @Override
    public boolean performCancel() {
        return super.performCancel();
    }

    /**
     * We will accept the selection in the workbench to see if
     * we can initialize from it.
     */
    @Override
    public void init(IWorkbench workbench, IStructuredSelection selection) {
    }

    @Override
    protected void saveSettings(DataSourceDescriptor dataSource) {
        if (dataSource.getDriver().getDriverStub() != null) {
            return;
        }

        // Broadcast the (potentially copied) data source to all pages first...
        for (IDialogPage page : getPages()) {
            setPageDataSourceElement(dataSource, page);
        }
        for (WizardPrefPage wpp : getPrefPages()) {
            setPageDataSourceElement(dataSource, wpp);
        }

        // ...then persist page settings
        if (isPageActive(pageSettings)) {
            pageSettings.saveSettings(dataSource);
        }
        pageGeneral.saveSettings(dataSource);
        applyConnectionName(dataSource);
        pageInternalParameters.saveSettings(dataSource);
        pageInit.saveSettings(dataSource);

        super.savePrefPageSettings();

        // Reset password if "Save password" was disabled
        if (!dataSource.isSavePassword() && !dataSource.isCredentialsFromEnvironment()) {
            dataSource.resetPassword();
        }
    }

    private void setPageDataSourceElement(DataSourceDescriptor dataSource, IDialogPage page) {
        if (page instanceof WizardPrefPage) {
            WizardPrefPage[] subPages = ((WizardPrefPage)page).getDialogPages(false, true);
            if (subPages != null) {
                for (IDialogPage dp : subPages) {
                    setPageDataSourceElement(dataSource, dp);
                }
            }

            page = ((WizardPrefPage) page).getPreferencePage();
        } else if (page instanceof IDialogPageProvider) {
            IDialogPage[] subPages = ((IDialogPageProvider)page).getDialogPages(false, true);
            if (subPages != null) {
                for (IDialogPage dp : subPages) {
                    setPageDataSourceElement(dataSource, dp);
                }
            }
        }
        if (page instanceof IWorkbenchPropertyPage wpp) {
            wpp.setElement(dataSource);
        }
    }

    @Override
    public void dispose() {
        super.dispose();
        // Dispose temp datasource
        this.dataSource.dispose();
    }
}
