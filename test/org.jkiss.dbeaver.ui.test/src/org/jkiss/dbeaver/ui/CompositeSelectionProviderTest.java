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
package org.jkiss.dbeaver.ui;

import org.eclipse.jface.viewers.ISelection;
import org.eclipse.jface.viewers.ISelectionChangedListener;
import org.eclipse.jface.viewers.StructuredSelection;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

public class CompositeSelectionProviderTest {
    @Test
    public void listenerAddedAfterBindingReceivesSelectionChanges() {
        CompositeSelectionProvider composite = new CompositeSelectionProvider();
        CustomSelectionProvider delegate = new CustomSelectionProvider();
        composite.setProvider(delegate);
        List<ISelection> selections = new ArrayList<>();
        composite.addSelectionChangedListener(event -> selections.add(event.getSelection()));
        ISelection selection = new StructuredSelection("column");

        delegate.setSelection(selection);

        Assertions.assertEquals(List.of(selection), selections);
    }

    @Test
    public void listenerRemovedAfterBindingStopsReceivingSelectionChanges() {
        CompositeSelectionProvider composite = new CompositeSelectionProvider();
        CustomSelectionProvider delegate = new CustomSelectionProvider();
        List<ISelection> selections = new ArrayList<>();
        ISelectionChangedListener listener = event -> selections.add(event.getSelection());
        composite.addSelectionChangedListener(listener);
        composite.setProvider(delegate);
        selections.clear();

        composite.removeSelectionChangedListener(listener);
        delegate.setSelection(new StructuredSelection("column"));

        Assertions.assertTrue(selections.isEmpty());
    }

    @Test
    public void lateListenerFollowsDelegateSwitchWithoutDuplicateNotifications() {
        CompositeSelectionProvider composite = new CompositeSelectionProvider();
        CustomSelectionProvider first = new CustomSelectionProvider();
        CustomSelectionProvider second = new CustomSelectionProvider();
        composite.setProvider(first);
        List<ISelection> selections = new ArrayList<>();
        composite.addSelectionChangedListener(event -> selections.add(event.getSelection()));
        composite.setProvider(second);
        composite.setProvider(second);
        selections.clear();
        ISelection selection = new StructuredSelection("column");

        first.setSelection(new StructuredSelection("old column"));
        second.setSelection(selection);

        Assertions.assertEquals(List.of(selection), selections);
    }

    @Test
    public void removedListenerStaysRemovedAfterDelegateSwitch() {
        CompositeSelectionProvider composite = new CompositeSelectionProvider();
        CustomSelectionProvider first = new CustomSelectionProvider();
        CustomSelectionProvider second = new CustomSelectionProvider();
        List<ISelection> selections = new ArrayList<>();
        ISelectionChangedListener listener = event -> selections.add(event.getSelection());
        composite.addSelectionChangedListener(listener);
        composite.setProvider(first);
        composite.removeSelectionChangedListener(listener);
        composite.setProvider(second);
        selections.clear();

        first.setSelection(new StructuredSelection("old column"));
        second.setSelection(new StructuredSelection("column"));

        Assertions.assertTrue(selections.isEmpty());
    }

    @Test
    public void removingUnknownListenerPreservesDirectDelegateSubscription() {
        CompositeSelectionProvider composite = new CompositeSelectionProvider();
        CustomSelectionProvider delegate = new CustomSelectionProvider();
        composite.setProvider(delegate);
        List<ISelection> selections = new ArrayList<>();
        ISelectionChangedListener listener = event -> selections.add(event.getSelection());
        delegate.addSelectionChangedListener(listener);
        ISelection selection = new StructuredSelection("column");

        composite.removeSelectionChangedListener(listener);
        delegate.setSelection(selection);

        Assertions.assertEquals(List.of(selection), selections);
    }
}
