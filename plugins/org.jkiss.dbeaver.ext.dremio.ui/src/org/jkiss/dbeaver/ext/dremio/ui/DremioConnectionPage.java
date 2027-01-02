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
package org.jkiss.dbeaver.ext.dremio.ui;

import org.eclipse.jface.dialogs.IDialogPage;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.ModifyListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Text;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.dremio.auth.DremioAuthModelToken;
import org.jkiss.dbeaver.ext.dremio.ui.internal.DremioUIMessages;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.connection.DBPConnectionConfiguration;
import org.jkiss.dbeaver.model.connection.DBPDriver;
import org.jkiss.dbeaver.ui.IDialogPageProvider;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.dialogs.connection.ConnectionPageWithAuth;
import org.jkiss.dbeaver.ui.dialogs.connection.DriverPropertiesDialogPage;
import org.jkiss.utils.CommonUtils;

import java.util.Locale;

/**
 * Connection configuration page for Dremio Cloud (Arrow Flight SQL).
 */
public class DremioConnectionPage extends ConnectionPageWithAuth implements IDialogPageProvider {

    private Text hostText;
    private Text portText;
    private Text projectIdText;

    private final DriverPropertiesDialogPage driverPropsPage;

    public DremioConnectionPage() {
        this.driverPropsPage = new DriverPropertiesDialogPage(this);
    }

    @Override
    public void createControl(@NotNull Composite composite) {
        Composite settingsGroup = new Composite(composite, SWT.NONE);
        settingsGroup.setLayout(new GridLayout(1, false));
        settingsGroup.setLayoutData(new GridData(GridData.FILL_BOTH));

        ModifyListener textListener = e -> site.updateButtons();

        Composite addrGroup = UIUtils.createTitledComposite(
            settingsGroup,
            DremioUIMessages.connection_group_server,
            4,
            GridData.FILL_HORIZONTAL
        );

        UIUtils.createControlLabel(addrGroup, DremioUIMessages.connection_label_host);
        hostText = new Text(addrGroup, SWT.BORDER);
        hostText.setToolTipText(DremioUIMessages.connection_label_host_tip);
        hostText.setLayoutData(new GridData(GridData.FILL_HORIZONTAL));
        hostText.addModifyListener(textListener);
        UIUtils.setDefaultTextControlWidthHint(hostText);

        UIUtils.createControlLabel(addrGroup, DremioUIMessages.connection_label_port);
        portText = new Text(addrGroup, SWT.BORDER);
        GridData portGd = new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING);
        portGd.widthHint = UIUtils.getFontHeight(portText) * 7;
        portText.setLayoutData(portGd);
        portText.addVerifyListener(UIUtils.getIntegerVerifyListener(Locale.ENGLISH));
        portText.addModifyListener(textListener);

        UIUtils.createControlLabel(addrGroup, DremioUIMessages.connection_label_project_id);
        projectIdText = new Text(addrGroup, SWT.BORDER);
        GridData projGd = new GridData(GridData.FILL_HORIZONTAL);
        projGd.horizontalSpan = 3;
        projectIdText.setLayoutData(projGd);
        projectIdText.setToolTipText(DremioUIMessages.connection_label_project_id_tip);
        projectIdText.addModifyListener(textListener);

        createAuthPanel(settingsGroup, 1);
        createDriverPanel(settingsGroup);
        setControl(settingsGroup);
    }

    @Override
    public boolean isComplete() {
        return hostText != null
            && !CommonUtils.isEmpty(hostText.getText())
            && super.isComplete();
    }

    @Override
    public void loadSettings() {
        super.loadSettings();

        DBPDriver driver = site.getDriver();
        DBPConnectionConfiguration connectionInfo = site.getActiveDataSource().getConnectionConfiguration();
        if (hostText != null) {
            hostText.setText(CommonUtils.notEmpty(connectionInfo.getHostName()));
        }
        if (portText != null) {
            String port = connectionInfo.getHostPort();
            if (CommonUtils.isEmpty(port)) {
                port = CommonUtils.notEmpty(driver.getDefaultPort());
            }
            portText.setText(port);
        }
        if (projectIdText != null) {
            projectIdText.setText(CommonUtils.notEmpty(connectionInfo.getDatabaseName()));
        }
    }

    @NotNull
    @Override
    protected String getDefaultAuthModelId(DBPDataSourceContainer dataSource) {
        return DremioAuthModelToken.ID;
    }

    @Override
    public void saveSettings(@NotNull DBPDataSourceContainer dataSource) {
        DBPConnectionConfiguration connectionInfo = dataSource.getConnectionConfiguration();
        if (hostText != null) {
            connectionInfo.setHostName(hostText.getText().trim());
        }
        if (portText != null) {
            connectionInfo.setHostPort(portText.getText().trim());
        }
        if (projectIdText != null) {
            connectionInfo.setDatabaseName(projectIdText.getText().trim());
        }
        super.saveSettings(dataSource);
    }

    @Nullable
    @Override
    public IDialogPage[] getDialogPages(boolean extrasOnly, boolean forceCreate) {
        return new IDialogPage[]{driverPropsPage};
    }
}
