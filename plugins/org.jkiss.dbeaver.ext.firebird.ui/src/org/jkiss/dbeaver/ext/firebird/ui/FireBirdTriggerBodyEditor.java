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
package org.jkiss.dbeaver.ext.firebird.ui;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.firebird.FireBirdUtils;
import org.jkiss.dbeaver.ext.firebird.model.FireBirdTrigger;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.ui.editors.sql.SQLSourceViewer;

/**
 * Edits the body of a Firebird trigger. The trigger header is edited in the trigger properties.
 */
public class FireBirdTriggerBodyEditor extends SQLSourceViewer<FireBirdTrigger<?>> {

    private static final String PROP_BODY = "body";

    @Nullable
    @Override
    protected String getSourceText(@NotNull DBRProgressMonitor monitor) throws DBException {
        FireBirdTrigger<?> trigger = getSourceObject();
        return trigger == null ? null : trigger.getBody(monitor);
    }

    @Override
    protected void setSourceText(@NotNull DBRProgressMonitor monitor, @Nullable String sourceText) {
        getInputPropertySource().setPropertyValue(monitor, PROP_BODY, sourceText);
    }

    /**
     * The body alone can't be executed, the SQL console gets the complete trigger statement with the current header.
     */
    @NotNull
    @Override
    protected String getConsoleText(@NotNull String sourceText) {
        FireBirdTrigger<?> trigger = getSourceObject();
        return trigger == null ? sourceText : FireBirdUtils.getTriggerSourceWithHeader(trigger, sourceText);
    }

    @Override
    protected boolean isReadOnly() {
        FireBirdTrigger<?> trigger = getSourceObject();
        // The header of triggers with an unknown type (e.g. DDL triggers) can't be restored
        return trigger == null || trigger.getType() == null || trigger.isSystem();
    }
}
