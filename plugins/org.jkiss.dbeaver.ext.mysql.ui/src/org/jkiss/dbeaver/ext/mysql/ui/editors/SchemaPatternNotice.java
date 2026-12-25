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
package org.jkiss.dbeaver.ext.mysql.ui.editors;

import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Label;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.mysql.model.MySQLCatalog;
import org.jkiss.dbeaver.ext.mysql.model.MySQLGrant;
import org.jkiss.dbeaver.ext.mysql.ui.internal.MySQLUIMessages;

import java.util.Collection;
import java.util.StringJoiner;

/** Shows matching schema patterns separately from the checkboxes for direct grants. */
final class SchemaPatternNotice {
    private final Label label;
    private final GridData layout = new GridData(SWT.FILL, SWT.CENTER, true, false);

    SchemaPatternNotice(@NotNull Composite parent) {
        label = new Label(parent, SWT.NONE);
        layout.widthHint = 1;
        layout.exclude = true;
        label.setLayoutData(layout);
        label.setVisible(false);
    }

    void update(@NotNull Collection<MySQLGrant> grants, @NotNull Collection<MySQLCatalog> catalogs) {
        StringJoiner patterns = new StringJoiner("   ");
        for (MySQLGrant grant : grants) {
            if (grant.isSchemaPattern() && !grant.isEmpty() && catalogs.stream().anyMatch(grant::matches)) {
                patterns.add(grant.getObjectSpec() + " " + grant.getPrivilegeNames()
                    + (grant.isGrantOption() ? " WITH GRANT OPTION" : "")); //$NON-NLS-1$ //$NON-NLS-2$
            }
        }
        boolean visible = patterns.length() > 0;
        if (visible) {
            String text = MySQLUIMessages.dialog_object_privileges_schema_patterns + "  " + patterns;
            label.setText(text.replace("&", "&&"));
            label.setToolTipText(text);
        }
        if (layout.exclude == visible) {
            layout.exclude = !visible;
            label.setVisible(visible);
            label.getParent().layout(true, true);
        }
    }
}
