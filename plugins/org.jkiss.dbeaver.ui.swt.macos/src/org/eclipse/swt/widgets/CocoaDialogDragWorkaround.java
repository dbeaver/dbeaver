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
package org.eclipse.swt.widgets;

import org.eclipse.swt.SWT;
import org.eclipse.swt.internal.Callback;
import org.eclipse.swt.internal.cocoa.NSEvent;
import org.eclipse.swt.internal.cocoa.NSPoint;
import org.eclipse.swt.internal.cocoa.NSRect;
import org.eclipse.swt.internal.cocoa.NSView;
import org.eclipse.swt.internal.cocoa.NSWindow;
import org.eclipse.swt.internal.cocoa.OS;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.util.HashSet;
import java.util.Set;

/**
 * Moves attached SWT windows without AppKit's native drag on macOS 27.2 and later.
 * Attachment stays in place so AppKit continues to order the dialog above its parent.
 */
public final class CocoaDialogDragWorkaround {
    private static final String SHELL_DATA_KEY = CocoaDialogDragWorkaround.class.getName();
    private static final int EXCLUDED_STYLES = SWT.NO_MOVE | SWT.SHEET | SWT.TOOL | SWT.ON_TOP;
    private static final int RESIZE_BORDER = 4;
    // This is the earliest release on which the AppKit bug was reproduced.
    private static final int MIN_AFFECTED_VERSION = OS.VERSION(27, 2, 0);

    private final Display display;
    private final long previousSendEvent;
    private final Listener showListener = this::prepareShell;
    private final Listener disposeListener = event -> restoreShell((Shell) event.widget);
    private final Set<Shell> dialogs = new HashSet<>();

    private CocoaDialogDragWorkaround(@NotNull Display display, long previousSendEvent) {
        this.display = display;
        this.previousSendEvent = previousSendEvent;
        display.addFilter(SWT.Show, showListener);
        display.disposeExec(this::uninstall);
    }

    @Nullable
    public static CocoaDialogDragWorkaround install(@NotNull Display display) {
        if (OS.VERSION < MIN_AFFECTED_VERSION || WindowEvents.SEND_EVENT_METHOD == 0 ||
            WindowEvents.CALLBACK.getAddress() == 0 ||
            OS.class_getMethodImplementation(WindowEvents.SWT_WINDOW, OS.sel_sendEvent_) == WindowEvents.CALLBACK.getAddress()) {
            return null;
        }
        long previousSendEvent = OS.method_setImplementation(WindowEvents.SEND_EVENT_METHOD, WindowEvents.CALLBACK.getAddress());
        return new CocoaDialogDragWorkaround(display, previousSendEvent);
    }

    public void uninstall() {
        if (!display.isDisposed()) {
            display.removeFilter(SWT.Show, showListener);
            for (Shell shell : dialogs.toArray(Shell[]::new)) {
                restoreShell(shell);
            }
        }
        if (OS.class_getMethodImplementation(WindowEvents.SWT_WINDOW, OS.sel_sendEvent_) == WindowEvents.CALLBACK.getAddress()) {
            OS.method_setImplementation(WindowEvents.SEND_EVENT_METHOD, previousSendEvent);
        }
    }

    private void prepareShell(@NotNull Event event) {
        if (!(event.widget instanceof Shell shell) || shell.getParent() == null || !shell.getParent().isVisible() || dialogs.contains(shell)) {
            return;
        }
        int style = shell.getStyle();
        NSWindow window = shell.window;
        if ((style & SWT.TITLE) == 0 || (style & EXCLUDED_STYLES) != 0 || window == null) {
            return;
        }
        if (OS.object_getClass(window.id) != WindowEvents.SWT_WINDOW ||
            !OS.objc_msgSend_bool(window.id, WindowEvents.IS_MOVABLE)) {
            return;
        }
        dialogs.add(shell);
        shell.setData(SHELL_DATA_KEY, new Drag());
        shell.addListener(SWT.Dispose, disposeListener);
        window.setMovable(false);
    }

    private void restoreShell(@NotNull Shell shell) {
        dialogs.remove(shell);
        NSWindow window = shell.window;
        if (window != null) {
            window.setMovable(true);
        }
        shell.setData(SHELL_DATA_KEY, null);
        shell.removeListener(SWT.Dispose, disposeListener);
    }

    private static boolean isTitleBar(@NotNull NSWindow window, @NotNull NSPoint point) {
        NSRect layout = new NSRect();
        OS.objc_msgSend_stret(layout, window.id, WindowEvents.CONTENT_LAYOUT_RECT);
        NSRect frame = window.frame();
        if (point.y < layout.y + layout.height || point.y >= frame.height - RESIZE_BORDER ||
            point.x < RESIZE_BORDER || point.x >= frame.width - RESIZE_BORDER) {
            return false;
        }
        NSView frameView = window.contentView().superview();
        if (frameView == null) {
            return false;
        }
        // Traffic lights and other AppKit title-bar controls still receive their own events.
        for (NSView hit = frameView.hitTest(point); hit != null && hit.id != frameView.id; hit = hit.superview()) {
            if (hit.isKindOfClass(OS.class_NSControl)) {
                return false;
            }
        }
        return true;
    }

    private static final class Drag {
        @Nullable
        private NSPoint offset;

        boolean handle(@NotNull Shell shell, @NotNull NSEvent event) {
            NSWindow window = shell.window;
            switch ((int) event.type()) {
                case OS.NSLeftMouseDown:
                    offset = null;
                    if (event.clickCount() == 1 && shell.isActive() && window.parentWindow() != null &&
                        isTitleBar(window, event.locationInWindow())) {
                        offset = window.mouseLocationOutsideOfEventStream();
                        window.makeKeyAndOrderFront(null);
                        return true;
                    }
                    return false;
                case OS.NSLeftMouseDragged:
                    if (offset == null) {
                        return false;
                    }
                    NSPoint origin = NSEvent.mouseLocation();
                    origin.x -= offset.x;
                    origin.y -= offset.y;
                    OS.objc_msgSend(window.id, OS.sel_setFrameOrigin_, origin);
                    return true;
                case OS.NSLeftMouseUp:
                    boolean wasDragging = offset != null;
                    offset = null;
                    return wasDragging;
                default:
                    return false;
            }
        }
    }

    private static final class WindowEvents {
        private static final long SWT_WINDOW = OS.objc_getClass("SWTWindow");
        private static final long SEND_EVENT_METHOD = OS.class_getInstanceMethod(SWT_WINDOW, OS.sel_sendEvent_);
        private static final long IS_MOVABLE = OS.sel_registerName("isMovable");
        private static final long CONTENT_LAYOUT_RECT = OS.sel_registerName("contentLayoutRect");
        private static final Callback CALLBACK = new Callback(WindowEvents.class, "sendEvent", 3);

        // Called by SWT's JNI trampoline.
        static long sendEvent(long window, long selector, long event) {
            Display display = Display.getCurrent();
            if (display != null && display.getWidget(window) instanceof Shell shell &&
                shell.getData(SHELL_DATA_KEY) instanceof Drag drag && drag.handle(shell, new NSEvent(event))) {
                return 0;
            }
            // SWTWindow's original sendEvent: callback dispatches through Display.windowProc.
            return Display.windowProc(window, selector, event);
        }
    }
}
