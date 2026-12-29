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
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Layout;
import org.jkiss.code.NotNull;

final class TitledCompositeLayout extends Layout {
    private static final int SPACING = 3;

    @NotNull
    @Override
    protected Point computeSize(@NotNull Composite composite, int wHint, int hHint, boolean flushCache) {
        var tc = (TitledComposite) composite;
        var size = tc.title.computeSize(SWT.DEFAULT, SWT.DEFAULT, flushCache);
        var header = tc.getHeaderControl();
        if (header != null) {
            Point headerSize = header.computeSize(SWT.DEFAULT, SWT.DEFAULT, flushCache);
            size.x += TitledComposite.HEADER_SPACING + headerSize.x;
            size.y = Math.max(size.y, headerSize.y);
        }
        if (tc.client != null) {
            Point preferredSize = tc.client.computeSize(wHint, hHint, flushCache);
            size.x = Math.max(size.x, preferredSize.x);
            size.y += preferredSize.y;

            size.x += tc.clientIndent;
            size.y += SPACING;
        }
        return size;
    }

    @Override
    protected void layout(@NotNull Composite composite, boolean flushCache) {
        var tc = (TitledComposite) composite;
        var client = tc.getClientArea();
        var titleSize = tc.title.computeSize(SWT.DEFAULT, SWT.DEFAULT, flushCache);
        int headerHeight = titleSize.y;
        var header = tc.getHeaderControl();
        if (header != null) {
            Point headerSize = header.computeSize(SWT.DEFAULT, SWT.DEFAULT, flushCache);
            headerHeight = Math.max(headerHeight, headerSize.y);
            int width = Math.min(headerSize.x, client.width);
            int offset = client.width - width;
            header.setBounds(client.x + offset, client.y + (headerHeight - headerSize.y) / 2, width, headerSize.y);
            titleSize.x = Math.min(titleSize.x, Math.max(0, offset - TitledComposite.HEADER_SPACING));
        }
        tc.title.setBounds(client.x, client.y + (headerHeight - titleSize.y) / 2, titleSize.x, titleSize.y);

        if (tc.client != null) {
            tc.client.setBounds(
                client.x + tc.clientIndent,
                client.y + headerHeight + SPACING,
                Math.max(0, client.width - tc.clientIndent),
                Math.max(0, client.height - headerHeight - SPACING)
            );
        }
    }
}
