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
package org.jkiss.dbeaver.ui.controls;

import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.SashForm;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Listener;
import org.eclipse.ui.services.IServiceLocator;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;

import java.util.function.BooleanSupplier;

/**
 * A layout toggle, visible only while both sash areas are shown and secondary content exists.
 * Call {@link #refresh()} when secondary content is added or removed.
 */
public class SashFormLayoutSwitch extends VerticalFolder {
    private final SashForm sashForm;
    private final BooleanSupplier hasSecondaryContent;
    private final VerticalButton toggleButton;

    public SashFormLayoutSwitch(
        @NotNull Composite parent,
        int style,
        @NotNull SashForm sashForm,
        @NotNull BooleanSupplier hasSecondaryContent
    ) {
        super(parent, style);
        this.sashForm = sashForm;
        this.hasSecondaryContent = hasSecondaryContent;
        ((GridLayout) getLayout()).marginWidth = 0;
        setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_CENTER));
        toggleButton = new VerticalButton(this, style | SWT.FLAT);
        toggleButton.addListener(SWT.Selection, event -> notifyListeners(SWT.Selection, event));

        // SashForm maximization changes child bounds, not their SWT visibility.
        Control[] controls = sashForm.getChildren();
        Listener resizeListener = event -> refresh();
        for (Control control : controls) {
            control.addListener(SWT.Resize, resizeListener);
        }
        addDisposeListener(event -> {
            for (Control control : controls) {
                if (!control.isDisposed()) {
                    control.removeListener(SWT.Resize, resizeListener);
                }
            }
        });
        refresh();
    }

    public void setCommand(@NotNull IServiceLocator serviceLocator, @NotNull String commandId) {
        toggleButton.setCommand(serviceLocator, commandId, false);
        refresh();
    }

    public void refresh() {
        if (isDisposed() || sashForm.isDisposed()) {
            return;
        }
        boolean visible = sashForm.getMaximizedControl() == null && hasSecondaryContent.getAsBoolean();
        if (getVisible() != visible) {
            UIUtils.setControlVisible(this, visible);
            requestLayout();
        }
        toggleButton.setImage(DBeaverIcons.getImage(
            sashForm.getOrientation() == SWT.VERTICAL ? UIIcon.LAYOUT_BELOW : UIIcon.LAYOUT_RIGHT));
        redraw();
    }
}
