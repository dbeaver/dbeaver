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

package org.jkiss.dbeaver.ui.controls.lightgrid;

import org.eclipse.swt.SWT;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.widgets.Event;
import org.eclipse.swt.widgets.Slider;
import org.jkiss.code.NotNull;

record SliderScrollBar(@NotNull Slider slider) implements IGridScrollBar {
    @Override
    public int getWidth() {
        return slider.getSize().x;
    }

    @Override
    public boolean getVisible() {
        return slider.getVisible();
    }

    @Override
    public void setVisible(boolean visible) {
        slider.setVisible(visible);
    }

    @Override
    public int getSelection() {
        return slider.getSelection();
    }

    @Override
    public void setSelection(int selection) {
        slider.setSelection(selection);
    }

    @Override
    public void setValues(int selection, int min, int max, int thumb, int increment, int pageIncrement) {
        slider.setValues(selection, min, max, thumb, increment, pageIncrement);
    }

    @Override
    public void handleMouseWheel(@NotNull Event e) {
        if (!e.doit || e.count == 0) {
            return;
        }
        int previous = slider.getSelection();
        boolean page = e.detail == SWT.SCROLL_PAGE;
        int step = page ? slider.getPageIncrement() : slider.getIncrement();
        long target = previous - (long) e.count * step;
        int next = Math.clamp(target, slider.getMinimum(), slider.getMaximum() - slider.getThumb());
        if (next != previous) {
            slider.setSelection(next);
            Event selection = new Event();
            selection.time = e.time;
            selection.stateMask = e.stateMask;
            selection.detail = page
                ? (e.count < 0 ? SWT.PAGE_DOWN : SWT.PAGE_UP)
                : (e.count < 0 ? SWT.ARROW_DOWN : SWT.ARROW_UP);
            slider.notifyListeners(SWT.Selection, selection);
        }
    }

    @Override
    public void setMinimum(int min) {
        slider.setMinimum(min);
    }

    @Override
    public int getMinimum() {
        return slider.getMinimum();
    }

    @Override
    public void setMaximum(int max) {
        slider.setMaximum(max);
    }

    @Override
    public int getMaximum() {
        return slider.getMaximum();
    }

    @Override
    public void setThumb(int thumb) {
        slider.setThumb(thumb);
    }

    @Override
    public int getThumb() {
        return slider.getThumb();
    }

    @Override
    public void setIncrement(int increment) {
        slider.setIncrement(increment);
    }

    @Override
    public int getIncrement() {
        return slider.getIncrement();
    }

    @Override
    public void addSelectionListener(@NotNull SelectionListener listener) {
        slider.addSelectionListener(listener);
    }

    @Override
    public void removeSelectionListener(@NotNull SelectionListener listener) {
        slider.removeSelectionListener(listener);
    }
}
