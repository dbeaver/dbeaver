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

import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.dialogs.DialogPage;
import org.eclipse.jface.fieldassist.ControlDecoration;
import org.eclipse.jface.fieldassist.FieldDecorationRegistry;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.ResourceLocator;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.FocusListener;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.ModelPreferences;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.model.connection.DBPDriverSubstitutionDescriptor;
import org.jkiss.dbeaver.model.connection.DataSourceVariableResolver;
import org.jkiss.dbeaver.model.rm.RMConstants;
import org.jkiss.dbeaver.registry.DataSourceDescriptor;
import org.jkiss.dbeaver.registry.DataSourceProviderRegistry;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ui.UIServiceSecurity;
import org.jkiss.dbeaver.ui.*;
import org.jkiss.dbeaver.ui.controls.CEditableLabel;
import org.jkiss.dbeaver.ui.controls.VariablesHintLabel;
import org.jkiss.dbeaver.ui.css.CSSUtils;
import org.jkiss.dbeaver.ui.dialogs.AcceptLicenseDialog;
import org.jkiss.dbeaver.ui.dialogs.IConnectionWizard;
import org.jkiss.dbeaver.ui.internal.UIConnectionMessages;
import org.jkiss.dbeaver.utils.HelpUtils;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.CommonUtils;

import java.util.*;
import java.util.List;

/**
 * ConnectionPageAbstract
 */
public abstract class ConnectionPageAbstract extends DialogPage implements IDataSourceConnectionEditor {
    private static final Log log = Log.getLog(ConnectionPageAbstract.class);

    public static final String PROP_DRIVER_SUBSTITUTION = "driver-substitution";

    protected static final String GROUP_CONNECTION_MODE = "connectionMode"; //$NON-NLS-1$
    protected static final String GROUP_CONNECTION = "connection"; //$NON-NLS-1$
    protected static final String GROUP_URL = "url"; //$NON-NLS-1$
    protected static final List<String> GROUP_CONNECTION_ARR = List.of(GROUP_CONNECTION);
    protected static final List<String> GROUP_URL_ARR = List.of(GROUP_URL);
    private static final String CSS_CLASS_READ_ONLY_CONNECTION_URL = "readOnlyConnectionUrl";

    protected static final String URL_TEXT_DATA_ERROR_DECORATOR_KEY = "decorator";

    @NotNull
    protected final Map<String, Set<Control>> propGroupMap = new HashMap<>();

    protected IDataSourceConnectionEditorSite site;
    private CEditableLabel connectionNameText;
    private boolean updatingConnectionName;
    private ToolItem driverItem;
    protected Text passwordText;
    protected Button savePasswordCheck;
    protected ToolBar userManagementToolbar;
    @Nullable
    protected Button typeManualRadio;
    @Nullable
    protected Button typeURLRadio;
    private Combo driverSubstitutionCombo;

    private ImageDescriptor curImageDescriptor;

    @NotNull
    public IDataSourceConnectionEditorSite getSite() {
        return site;
    }

    @Override
    public void dispose() {
        super.dispose();
    }

    @Override
    public void setSite(@NotNull IDataSourceConnectionEditorSite site)
    {
        this.site = site;
    }

    protected boolean isCustomURL() {
        return typeURLRadio != null && typeURLRadio.getSelection();
    }

    @Override
    public void loadSettings() {
        DBPDriver driver = site.getDriver();
        if (driverItem != null) {
            driverItem.setText(driver.getFullName());
            driverItem.setImage(DBeaverIcons.getImage(driver.getIcon()));
        }
        refreshConnectionName();

        DataSourceDescriptor dataSource = (DataSourceDescriptor) getSite().getActiveDataSource();

        if (savePasswordCheck != null) {
            if (dataSource != null) {
                savePasswordCheck.setSelection(dataSource.isSavePassword());
            } else {
                savePasswordCheck.setSelection(true);
            }
        }
        if (driverSubstitutionCombo != null) {
            final DBPDriverSubstitutionDescriptor driverSubstitution = dataSource.getDriverSubstitution();
            if (driverSubstitution != null) {
                final DBPDriverSubstitutionDescriptor[] substitutions
                    = DataSourceProviderRegistry.getInstance().getAllDriverSubstitutions();
                driverSubstitutionCombo.select(ArrayUtils.indexOf(substitutions, driverSubstitution) + 1);
            } else {
                driverSubstitutionCombo.select(0);
            }
        }
    }

    void refreshConnectionName() {
        refreshConnectionName(false);
    }

    private void refreshConnectionName(boolean allowFocused) {
        if (connectionNameText == null || connectionNameText.isDisposed()) {
            return;
        }
        if (!allowFocused && connectionNameText.isFocusControl()) {
            return;
        }
        updatingConnectionName = true;
        try {
            ConnectionWizard wizard = (ConnectionWizard) site.getWizard();
            ConnectionPageSettings settings = wizard.getPageSettings();
            String name = settings == null ? wizard.getConnectionNamePreview() : settings.getConnectionNamePreview();
            wizard.updateWindowTitle(name);
            if (!connectionNameText.getText().equals(name)) {
                connectionNameText.setText(name);
            }
        } finally {
            updatingConnectionName = false;
        }
    }

    private void activateConnectionNameEditor() {
        var selection = connectionNameText.getSelection();
        saveSettings(site.getActiveDataSource());
        if (((ConnectionWizard) site.getWizard()).getConnectionNameOverride() == null) {
            refreshConnectionName(true);
        }
        connectionNameText.setSelection(selection);
    }

    @Override
    public void saveSettings(@NotNull DBPDataSourceContainer dataSource) {
        saveConnectionURL(dataSource.getConnectionConfiguration());
        if (savePasswordCheck != null) {
            DataSourceDescriptor descriptor = (DataSourceDescriptor) dataSource;
            descriptor.setSavePassword(savePasswordCheck.getSelection());

            if (!descriptor.isSavePassword() && !descriptor.isCredentialsFromEnvironment()) {
                descriptor.resetPassword();
            }
        }

        if (driverSubstitutionCombo != null) {
            final int substitutionIndex = driverSubstitutionCombo.getSelectionIndex();
            if (substitutionIndex > 0) {
                final DBPDriverSubstitutionDescriptor[] substitutions
                    = DataSourceProviderRegistry.getInstance().getAllDriverSubstitutions();
                dataSource.setDriverSubstitution(substitutions[substitutionIndex - 1]);
            } else {
                dataSource.setDriverSubstitution(null);
            }
        }
    }

    protected void saveConnectionURL(@NotNull DBPConnectionConfiguration connectionInfo) {
        if (!isCustomURL()) {
            try {
                connectionInfo.setUrl(site.getDriver().getConnectionURL(connectionInfo));
            } catch (DBException e) {
                // ignore url preparation errors, it'll be regenerated from template either way
                // required params configuration errors reported with the updateUrl(..) method
                connectionInfo.setUrl(null);
            }
        }
    }

    protected void createDriverPanel(@NotNull Composite parent) {
        final Composite panel = UIUtils.createComposite(parent, 5);
        GridData gd = new GridData(GridData.FILL_HORIZONTAL | GridData.VERTICAL_ALIGN_END);
        gd.horizontalSpan = ((GridLayout) parent.getLayout()).numColumns;
        gd.grabExcessHorizontalSpace = true;
        gd.grabExcessVerticalSpace = true;
        panel.setLayoutData(gd);

        UIUtils.createLabelSeparator(panel, SWT.HORIZONTAL, 5);

        Composite details = UIUtils.createComposite(panel, 3);
        gd = new GridData(GridData.FILL_HORIZONTAL);
        gd.horizontalSpan = 5;
        details.setLayoutData(gd);

        UIUtils.createControlLabel(details, UIConnectionMessages.dialog_connection_wizard_final_label_connection_name);
        connectionNameText = new CEditableLabel(details, SWT.NONE);
        connectionNameText.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        connectionNameText.addFocusListener(FocusListener.focusGainedAdapter(e -> activateConnectionNameEditor()));
        connectionNameText.addModifyListener(e -> {
            if (!updatingConnectionName) {
                ((ConnectionWizard) site.getWizard()).setConnectionNameOverride(connectionNameText.getText());
            }
        });
        refreshConnectionName();

        ToolBar toolbar = new ToolBar(details, SWT.FLAT | SWT.RIGHT);
        if (site.isNew()) {
            ToolItem generalItem = new ToolItem(toolbar, SWT.PUSH);
            generalItem.setImage(DBeaverIcons.getImage(UIIcon.CONFIGURATION));
            generalItem.setToolTipText(UIConnectionMessages.dialog_connection_edit_wizard_conn_conf_general_link);
            generalItem.addSelectionListener(SelectionListener.widgetSelectedAdapter(e ->
                ((NewConnectionWizard) site.getWizard()).openGeneralSettingsDialog()));
        }
        driverItem = new ToolItem(toolbar, SWT.DROP_DOWN);
        driverItem.setText(site.getDriver().getFullName());
        driverItem.setImage(DBeaverIcons.getImage(site.getDriver().getIcon()));
        var menuManager = new MenuManager();
        menuManager.setRemoveAllWhenShown(true);
        menuManager.addMenuListener(manager -> {
            String url = site.getDriver().getDatabaseDocumentationSuffixURL();
            if (DBWorkbench.getPlatform().getWorkspace().hasRealmPermission(RMConstants.PERMISSION_DRIVER_MANAGER)) {
                manager.add(new Action(UIConnectionMessages.dialog_connection_edit_driver_button) {
                    @Override
                    public void run() {
                        if (site.openDriverEditor()) {
                            updateDriverInfo(site.getDriver());
                            driverItem.setText(site.getDriver().getFullName());
                            driverItem.setImage(DBeaverIcons.getImage(site.getDriver().getIcon()));
                            toolbar.getParent().layout(true);
                        }
                    }
                });
                if (CommonUtils.isNotEmpty(url) || CommonUtils.isNotEmpty(site.getDriver().getLicense())) {
                    manager.add(new Separator());
                }
            }
            if (CommonUtils.isNotEmpty(url)) {
                manager.add(new Action(UIConnectionMessages.dialog_connection_view_documentation) {
                    @Override
                    public void run() {
                        ShellUtils.launchProgram(url.startsWith("https://") || url.startsWith("http://")
                            ? url : HelpUtils.getHelpExternalReference(url));
                    }
                });
            }
            if (CommonUtils.isNotEmpty(site.getDriver().getLicense())) {
                manager.add(new Action(UIConnectionMessages.dialog_connection_view_driver_license) {
                    @Override
                    public void run() {
                        AcceptLicenseDialog dialog = new AcceptLicenseDialog(
                            getShell(), site.getDriver().getFullName(), site.getDriver().getLicense());
                        dialog.setViewMode(true);
                        dialog.open();
                    }
                });
            }
            if (DBWorkbench.getPlatform().getPreferenceStore().getBoolean(ModelPreferences.CONNECT_USE_ENV_VARS)) {
                if (manager.getItems().length > 0) {
                    manager.add(new Separator());
                }
                manager.add(new Action(UIConnectionMessages.dialog_connection_edit_connection_settings_variables_hint_label) {
                    @Override
                    public void run() {
                        DataSourceDescriptor dataSource = (DataSourceDescriptor) site.getActiveDataSource();
                        VariablesHintLabel.openDialog(
                            getShell(),
                            UIConnectionMessages.dialog_connection_edit_connection_settings_variables_hint_label,
                            DBPConnectionConfiguration.INTERNAL_CONNECT_VARIABLES,
                            new DataSourceVariableResolver(dataSource, dataSource.getConnectionConfiguration())
                        );
                    }
                });
            }
        });
        driverItem.addDisposeListener(e -> menuManager.dispose());
        driverItem.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
            var bounds = driverItem.getBounds();
            Point location = toolbar.getDisplay().map(toolbar, null, bounds.x, bounds.height);
            Menu menu = menuManager.createContextMenu(details);
            menu.setLocation(location.x, location.y);
            menu.setVisible(true);
        }));
    }

    protected void updateDriverInfo(@NotNull DBPDriver driver) {

    }

    @Override
    public void setImageDescriptor(ImageDescriptor desc) {
        if (curImageDescriptor != desc) {
            super.setImageDescriptor(desc);
            curImageDescriptor = desc;
        }
    }

    protected Text createPasswordText(Composite parent, String label) {
        if (label != null) {
            UIUtils.createControlLabel(parent, label);
        }
        Composite ph = UIUtils.createPlaceholder(parent, 1);
        ph.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        passwordText = new Text(ph, SWT.BORDER | SWT.PASSWORD);
        passwordText.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        return passwordText;
    }

    protected void createPasswordControls(Composite parent) {
        createPasswordControls(parent, 1);
    }

    protected void createPasswordControls(Composite parent, int hSpan) {
        // We don't support password preview in standard project secure storage (as we need password encryption)
        UIServiceSecurity serviceSecurity = DBWorkbench.getService(UIServiceSecurity.class);
        boolean supportsPasswordView = serviceSecurity != null;

        Composite panel = UIUtils.createComposite(parent, supportsPasswordView ? 2 : 1);
        GridData gd = new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING);
        if (hSpan > 1) {
            gd.horizontalSpan = hSpan;
        }
        panel.setLayoutData(gd);

        DataSourceDescriptor dataSource = (DataSourceDescriptor)getSite().getActiveDataSource();
        savePasswordCheck = UIUtils.createCheckbox(panel,
            UIConnectionMessages.dialog_connection_wizard_final_checkbox_save_password,
            dataSource == null || dataSource.isSavePassword());
        savePasswordCheck.setToolTipText(UIConnectionMessages.dialog_connection_wizard_final_checkbox_save_password);
        //savePasswordCheck.setLayoutData(gd);

        if (supportsPasswordView) {
            userManagementToolbar = new ToolBar(panel, SWT.HORIZONTAL);
            ToolItem showPasswordLabel = new ToolItem(userManagementToolbar, SWT.NONE);
            showPasswordLabel.setToolTipText("Show password on screen");
            showPasswordLabel.setImage(DBeaverIcons.getImage(UIIcon.SHOW_ALL_DETAILS));
            showPasswordLabel.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> showPasswordText(serviceSecurity)));
        }

    }

    private void showPasswordText(UIServiceSecurity serviceSecurity) {
        boolean passHidden = (passwordText.getStyle() & SWT.PASSWORD) == SWT.PASSWORD;
        if (passHidden) {
            if (!serviceSecurity.validatePassword(
                site.getProject(),
                UIConnectionMessages.dialog_connection_project_password_title,
                "Enter project password to unlock connection password view",
                true))
            {
                return;
            }
        }

        passwordText = UIUtils.recreateTextControl(
            passwordText,
            passHidden ? SWT.BORDER : SWT.BORDER | SWT.PASSWORD
        );
    }


    protected Image createImage(String imageFilePath) {
        ImageDescriptor imageDescriptor = ResourceLocator.imageDescriptorFromBundle(getClass(), imageFilePath).orElse(null);
        return imageDescriptor == null ? null : imageDescriptor.createImage();
    }

    protected void createConnectionModeSwitcher(Composite parent, SelectionListener typeSwitcher) {
        Label cnnTypeLabel = UIUtils.createControlLabel(parent, UIConnectionMessages.dialog_connection_mode_label);
        cnnTypeLabel.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING));
        Composite modeGroup = UIUtils.createComposite(parent, 3);
        typeManualRadio = UIUtils.createRadioButton(modeGroup, UIConnectionMessages.dialog_connection_host_label, false, typeSwitcher);
        typeURLRadio = UIUtils.createRadioButton(modeGroup, UIConnectionMessages.dialog_connection_url_label, true, typeSwitcher);
        modeGroup.setLayoutData(GridDataFactory.fillDefaults().span(3, 1).create());
        if (supportsDriverSubstitution()) {
            createDriverSubstitutionControls(modeGroup);
        }
        addControlToGroup(GROUP_CONNECTION_MODE, cnnTypeLabel);
        addControlToGroup(GROUP_CONNECTION_MODE, modeGroup);
    }

    @NotNull
    protected Control createDriverSubstitutionControls(@NotNull Composite parent) {
        return createDriverSubstitutionControls(parent, 1, true);
    }

    @NotNull
    protected Control createDriverSubstitutionControls(@NotNull Composite parent, int hSpan, boolean grab) {
        final Composite substitutionGroup = UIUtils.createComposite(parent, 2);
        final DBPDriverSubstitutionDescriptor[] driverSubstitutions = DataSourceProviderRegistry.getInstance().getAllDriverSubstitutions();

        if (driverSubstitutions.length > 0) {
            GridDataFactory.fillDefaults()
                .grab(grab, false)
                .span(hSpan, 1)
                .align(SWT.END, SWT.BEGINNING)
                .applyTo(substitutionGroup);

            driverSubstitutionCombo = UIUtils.createLabelCombo(
                substitutionGroup,
                UIConnectionMessages.dialog_connection_driver_type,
                NLS.bind(
                    UIConnectionMessages.dialog_connection_driver_type_tip,
                    site.getActiveDataSource().getDriver().getFullName()
                ),
                SWT.DROP_DOWN | SWT.READ_ONLY
            );
            driverSubstitutionCombo.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                final int index = driverSubstitutionCombo.getSelectionIndex();
                final DBPDriverSubstitutionDescriptor driverSubstitution = index > 0 ? driverSubstitutions[index - 1] : null;
                final IConnectionWizard wizard = (IConnectionWizard) site.getWizard();
                if (wizard != null) {
                    wizard.firePropertyChangeEvent(PROP_DRIVER_SUBSTITUTION, wizard.getDriverSubstitution(), driverSubstitution);
                }
            }));
            driverSubstitutionCombo.add("JDBC");

            for (DBPDriverSubstitutionDescriptor descriptor : driverSubstitutions) {
                driverSubstitutionCombo.add(descriptor.getName());
            }
        }

        return substitutionGroup;
    }

    protected boolean isHideNonApplicableControls() {
        return false;
    }

    protected void setupConnectionModeSelection(
        @NotNull Text urlText,
        boolean useUrl,
        @NotNull Collection<String> nonUrlPropGroups
    ) {
        addControlToGroup(GROUP_URL, urlText);
        setupConnectionModeSelection(useUrl, Collections.singleton(GROUP_URL), nonUrlPropGroups);
        urlText.setEnabled(true);
        urlText.setEditable(useUrl);
        CSSUtils.setCSSClass(urlText, useUrl ? null : CSS_CLASS_READ_ONLY_CONNECTION_URL);
        CSSUtils.applyStyles(urlText);
    }

    protected void setupConnectionModeSelection(
        boolean useUrl,
        @NotNull Collection<String> urlPropGroups,
        @NotNull Collection<String> nonUrlPropGroups
    ) {
        if (typeURLRadio != null) typeURLRadio.setSelection(useUrl);
        if (typeManualRadio != null) typeManualRadio.setSelection(!useUrl);

        updateConnectionModeControlsVisibility(urlPropGroups, useUrl);
        updateConnectionModeControlsVisibility(nonUrlPropGroups, !useUrl);
        if (isHideNonApplicableControls()) {
            Control shellControl = getControl();
            if (shellControl instanceof Composite shc) {
                shc.layout(true, true);
            }
        }
    }

    private void updateConnectionModeControlsVisibility(@NotNull Collection<String> nonUrlPropGroups, boolean enable) {
        for (String groupName : nonUrlPropGroups) {
            Set<Control> controls = propGroupMap.get(groupName);
            if (controls != null) {
                for (Control control : controls) {
                    control.setEnabled(enable);
                    if (control instanceof Text text) {
                        text.setEditable(enable);
                    }
                    if (isHideNonApplicableControls()) {
                        UIUtils.setControlVisible(control, enable);
                    }
                }
            }
        }
    }

    protected void addControlToGroup(@NotNull String group, @NotNull Control ... list) {
        Set<Control> controls = propGroupMap
            .computeIfAbsent(group, k -> new HashSet<>());
        Collections.addAll(controls, list);
    }

    protected void updateUrl(@NotNull Text urlText) {
        this.updateUrl(urlText, site.getActiveDataSource());
    }

    protected void updateUrl(@NotNull Text urlText, @NotNull DBPDataSourceContainer dataSourceContainer) {
        ControlDecoration decoration = urlText.getData(URL_TEXT_DATA_ERROR_DECORATOR_KEY) instanceof ControlDecoration d ? d : null;
        if (decoration != null) {
            decoration.hide();
        }
        try {
            saveSettings(dataSourceContainer);
            if (typeURLRadio != null && typeURLRadio.getSelection()) {
                String connectionUrl = dataSourceContainer.getConnectionConfiguration().getUrl();
                urlText.setText(CommonUtils.notNull(connectionUrl, ""));
            } else {
                String connectionUrl = dataSourceContainer.getDriver().getConnectionURL(dataSourceContainer.getConnectionConfiguration());
                urlText.setText(CommonUtils.notNull(connectionUrl, ""));
            }
        } catch (DBException ex) {
            if (decoration != null) {
                decoration.setImage(FieldDecorationRegistry.getDefault().getFieldDecoration(FieldDecorationRegistry.DEC_ERROR).getImage());
                StringBuilder sb = new StringBuilder();
                for (Throwable t = ex; t != null; t = t.getCause()) {
                    sb.append(t.getMessage());
                    if (t.getCause() != null) {
                        sb.append("\n");
                    }
                }
                decoration.setDescriptionText(sb.toString());
                decoration.show();
            }
        }
    }

    protected boolean supportsDriverSubstitution() {
        return true;
    }
}
