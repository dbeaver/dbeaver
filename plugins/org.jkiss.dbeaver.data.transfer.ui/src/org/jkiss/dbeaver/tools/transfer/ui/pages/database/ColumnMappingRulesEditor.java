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
package org.jkiss.dbeaver.tools.transfer.ui.pages.database;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.*;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.tools.transfer.database.DatabaseColumnRules;
import org.jkiss.dbeaver.tools.transfer.ui.internal.DTUIMessages;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.CustomTableEditor;
import org.jkiss.dbeaver.ui.internal.UIMessages;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public class ColumnMappingRulesEditor {
    private final Table renames;
    private final Button skipMissing;

    private final CustomTableEditor editor;
    @Nullable
    private final Runnable onChange;

    public ColumnMappingRulesEditor(@NotNull Composite group, @Nullable Runnable onChange) {
        this.onChange = onChange;
        skipMissing = UIUtils.createCheckbox(group, DTUIMessages.mapping_skip_missing_columns, false);
        renames = new Table(group, SWT.BORDER | SWT.FULL_SELECTION | SWT.SINGLE);
        renames.setHeaderVisible(true);
        renames.setLinesVisible(true);
        GridData layout = new GridData(GridData.FILL_HORIZONTAL);
        layout.heightHint = renames.getItemHeight() * 4;
        renames.setLayoutData(layout);
        UIUtils.createTableColumn(renames, SWT.LEFT, DTUIMessages.columns_mapping_dialog_column_source_text).setWidth(180);
        UIUtils.createTableColumn(renames, SWT.LEFT, DTUIMessages.columns_mapping_dialog_column_target_text).setWidth(180);
        editor = new CustomTableEditor(renames) {
            @Override
            protected Control createEditor(@NotNull Table table, int index, @NotNull TableItem item) {
                Text text = new Text(table, SWT.SINGLE);
                String original = item.getText(index);
                text.setText(original);
                text.addModifyListener(e -> {
                    item.setText(index, text.getText());
                    rulesChanged();
                });
                text.addTraverseListener(e -> {
                    if (e.detail == SWT.TRAVERSE_ESCAPE) {
                        text.setText(original);
                    }
                });
                text.selectAll();
                return text;
            }

            @Override
            protected void saveEditorValue(@NotNull Control control, int index, @NotNull TableItem item) {
                // The modify listener updates the rule while the cell is active.
            }
        };
        Composite buttons = UIUtils.createComposite(group, 2);
        UIUtils.createPushButton(buttons, UIMessages.button_add, null, SelectionListener.widgetSelectedAdapter(e -> {
            TableItem item = new TableItem(renames, SWT.NONE);
            renames.setSelection(item);
            editor.showEditor(item, 0);
            rulesChanged();
        }));
        UIUtils.createPushButton(buttons, UIMessages.button_remove, null, SelectionListener.widgetSelectedAdapter(e -> {
            if (renames.getSelectionIndex() >= 0) {
                editor.closeEditor();
                renames.remove(renames.getSelectionIndex());
                rulesChanged();
            }
        }));
    }

    public void setRules(@NotNull DatabaseColumnRules rules) {
        editor.closeEditor();
        renames.removeAll();
        skipMissing.setSelection(rules.skipMissing());
        rules.renames().forEach((source, target) ->
            new TableItem(renames, SWT.NONE).setText(new String[]{source, target}));
        rulesChanged();
    }

    private void rulesChanged() {
        if (onChange != null) {
            onChange.run();
        }
    }

    @Nullable
    public DatabaseColumnRules readRules() {
        Map<String, String> rules = new LinkedHashMap<>();
        Set<String> targets = new HashSet<>();
        for (TableItem item : renames.getItems()) {
            String source = item.getText(0);
            String target = item.getText(1);
            if (source.isBlank() || target.isBlank() || rules.put(source, target) != null || !targets.add(target)) {
                return null;
            }
        }
        return new DatabaseColumnRules(skipMissing.getSelection(), rules);
    }
}
