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
package org.jkiss.dbeaver.ui.controls.resultset.actions;

import org.eclipse.jface.action.IAction;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.widgets.Event;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.DBPEvaluationContext;
import org.jkiss.dbeaver.model.DBUtils;
import org.jkiss.dbeaver.model.data.hints.DBDValueHintContext;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetViewer;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;

public class HintConfigurationLevelAction extends AbstractResultSetViewerAction {

    @NotNull
    private final DBDValueHintContext.HintConfigurationLevel configurationLevel;

    public HintConfigurationLevelAction(
        @NotNull ResultSetViewer resultSetViewer,
        @NotNull DBDValueHintContext.HintConfigurationLevel cl
    ) {
        super(resultSetViewer, getLevelTitle(resultSetViewer, cl), IAction.AS_RADIO_BUTTON);
        this.configurationLevel = cl;
        setChecked(configurationLevel == getResultSetViewer().getHintContext().getConfigurationLevel());
    }

    @Override
    public void setChecked(boolean checked) {
        super.setChecked(checked);
    }

    @Override
    public void runWithEvent(Event event) {
        if (isChecked()) {
            DBDValueHintContext hintContext = getResultSetViewer().getHintContext();
            hintContext.setConfigurationLevel(configurationLevel);
            getResultSetViewer().refreshData(null);
        }
    }

    @NotNull
    private static String getLevelTitle(@NotNull ResultSetViewer viewer, @NotNull DBDValueHintContext.HintConfigurationLevel level) {
        return switch (level) {
            case GLOBAL -> ResultSetMessages.hints_scope_global;
            case DATASOURCE -> {
                DBPDataSource dataSource = viewer.getDataSource();
                yield dataSource == null ? ResultSetMessages.hints_scope_unavailable
                    : NLS.bind(ResultSetMessages.hints_scope_datasource, dataSource.getName());
            }
            case ENTITY -> {
                DBSEntity singleSource = viewer.getModel().getSingleSource();
                yield singleSource == null ? ResultSetMessages.hints_scope_unavailable
                    : NLS.bind(ResultSetMessages.hints_scope_entity, DBUtils.getObjectFullName(singleSource, DBPEvaluationContext.UI));
            }
        };
    }

}
