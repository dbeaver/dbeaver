/*******************************************************************************
 * Copyright (c) 2004, 2011 Tasktop Technologies and others.
 * Copyright (c) 2026 DBeaver Corp and others.
 * All rights reserved. This program and the accompanying materials
 * are made available under the terms of the Eclipse Public License v1.0
 * which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v10.html
 *
 * Contributors:
 *     Tasktop Technologies - initial API and implementation
 *******************************************************************************/
package org.jkiss.dbeaver.ui.notifications;

import org.eclipse.jface.action.LegacyActionTools;
import org.eclipse.jface.layout.GridDataFactory;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.events.ControlAdapter;
import org.eclipse.swt.events.ControlEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.forms.events.HyperlinkAdapter;
import org.eclipse.ui.forms.events.HyperlinkEvent;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ui.BaseThemeSettings;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.internal.UIMessages;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.utils.CommonUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * @author Rob Elves
 * @author Mik Kersten
 */
public class DBeaverNotificationPopup extends AbstractWorkbenchNotificationPopup {

    private static final int NUM_NOTIFICATIONS_TO_DISPLAY = 4;
    private static final int POPUP_EDGE_PADDING = 5;

    public static final Color HYPERLINK_WIDGET_COLOR = new Color(Display.getDefault(), 12, 81, 172);

    private List<AbstractNotification> notifications;

    private Composite parent;

    DBeaverNotificationPopup(@NotNull Display display) {
        super(display);
        IWorkbenchWindow window = UIUtils.findActiveWorkbenchWindow();
        Shell shell = window == null ? null : window.getShell();
        if (shell != null && !shell.isDisposed() && shell.isVisible() && !shell.getMinimized()) {
            setParentShell(shell);
            // GTK needs ON_TOP to position the borderless popup on Wayland.
            if (!RuntimeUtils.isWayland()) {
                setShellStyle(getShellStyle() & ~SWT.ON_TOP);
            }
        }
    }

    @Override
    protected void configureShell(@NotNull Shell shell) {
        super.configureShell(shell);
        // Paint only the border so the accent doesn't show through the title during fade-out.
        shell.addPaintListener(event -> {
            Rectangle area = shell.getClientArea();
            event.gc.setForeground(BaseThemeSettings.instance.colorAccent);
            event.gc.drawRectangle(area.x, area.y, area.width - 1, area.height - 1);
        });

        Shell workbenchShell = getParentShell();
        if (workbenchShell != null) {
            followWorkbench(workbenchShell, shell);
        }
    }

    @Override
    protected void initializeBounds() {
        super.initializeBounds();
        Shell workbenchShell = getParentShell();
        if (workbenchShell != null) {
            positionAtWorkbenchCorner(workbenchShell, getShell());
        }
    }

    private void followWorkbench(@NotNull Shell workbenchShell, @NotNull Shell popupShell) {
        Listener listener = event -> {
            if (!popupShell.isDisposed() && popupShell.isVisible() && workbenchShell.isVisible() && !workbenchShell.getMinimized()) {
                positionAtWorkbenchCorner(workbenchShell, popupShell);
            }
        };
        workbenchShell.addListener(SWT.Move, listener);
        workbenchShell.addListener(SWT.Resize, listener);
        popupShell.addDisposeListener(event -> {
            if (!workbenchShell.isDisposed()) {
                workbenchShell.removeListener(SWT.Move, listener);
                workbenchShell.removeListener(SWT.Resize, listener);
            }
        });
    }

    private void positionAtWorkbenchCorner(@NotNull Shell workbenchShell, @NotNull Shell popupShell) {
        Monitor monitor = popupShell.getMonitor();
        anchorToWorkbench(workbenchShell, popupShell);
        if (!monitor.equals(popupShell.getMonitor())) {
            // Moving across monitors may change the popup's scale and physical size.
            anchorToWorkbench(workbenchShell, popupShell);
        }
    }

    private void anchorToWorkbench(@NotNull Shell workbenchShell, @NotNull Shell popupShell) {
        // Compute the position in popup-local coordinates before converting to display coordinates.
        // Adding a size to a display origin can cross a monitor boundary in the wrong coordinate system.
        Rectangle area = popupShell.getDisplay().map(workbenchShell, popupShell, workbenchShell.getClientArea());
        Point size = popupShell.getSize();
        Point location = popupShell.toDisplay(
            area.x + area.width - size.x - POPUP_EDGE_PADDING,
            area.y + area.height - size.y - POPUP_EDGE_PADDING
        );
        if (popupShell.isVisible()) {
            // Clamp before moving so the visible popup doesn't flash at the unconstrained location.
            Rectangle preferredBounds = new Rectangle(location.x, location.y, size.x, size.y);
            Rectangle constrainedBounds = getConstrainedShellBounds(preferredBounds);
            if (!constrainedBounds.equals(preferredBounds)) {
                if (!constrainedBounds.equals(popupShell.getBounds())) {
                    popupShell.setBounds(constrainedBounds);
                }
                return;
            }
        }
        popupShell.setLocation(location);
    }

    @Override
    protected void createContentArea(Composite parent) {
        this.parent = parent;
        int count = 0;
        for (final AbstractNotification notification : notifications) {
            Composite notificationComposite = new Composite(parent, SWT.NO_FOCUS);
            GridDataFactory.fillDefaults().grab(true, true).align(SWT.FILL, SWT.FILL).applyTo(notificationComposite);
            notificationComposite.setLayout(new GridLayout(2, false));
            notificationComposite.setBackground(parent.getBackground());

            if (count < NUM_NOTIFICATIONS_TO_DISPLAY) {
                final Label notificationLabelIcon = new Label(notificationComposite, SWT.NONE);
                notificationLabelIcon.setBackground(parent.getBackground());
                if (notification instanceof AbstractUiNotification) {
                    notificationLabelIcon.setImage(((AbstractUiNotification) notification).getNotificationKindImage());
                }

                final ScalingHyperlink itemLink = new ScalingHyperlink(notificationComposite, SWT.BEGINNING | SWT.NO_FOCUS);
                GridDataFactory.fillDefaults().grab(true, false).align(SWT.FILL, SWT.TOP).applyTo(itemLink);
                itemLink.setForeground(HYPERLINK_WIDGET_COLOR);
                itemLink.registerMouseTrackListener();
                itemLink.setText(LegacyActionTools.escapeMnemonics(notification.getLabel()));
                if (notification instanceof AbstractUiNotification) {
                    itemLink.setImage(((AbstractUiNotification) notification).getNotificationImage());
                }
                itemLink.setBackground(parent.getBackground());
                itemLink.addHyperlinkListener(new HyperlinkAdapter() {
                    @Override
                    public void linkActivated(HyperlinkEvent e) {
                        if (notification instanceof AbstractUiNotification) {
                            ((AbstractUiNotification) notification).open();
                        }
                        IWorkbenchWindow window = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
                        if (window != null) {
                            Shell windowShell = window.getShell();
                            if (windowShell != null) {
                                if (windowShell.getMinimized()) {
                                    windowShell.setMinimized(false);
                                }

                                windowShell.open();
                                windowShell.forceActive();
                            }
                        }
                    }
                });

                String descriptionText = null;
                if (notification.getDescription() != null) {
                    descriptionText = notification.getDescription();
                }
                if (!CommonUtils.isEmptyTrimmed(descriptionText)) { //$NON-NLS-1$
                    Text descriptionLabel = new Text(notificationComposite, SWT.READ_ONLY | SWT.WRAP | SWT.MULTI);
                    descriptionLabel.setText(LegacyActionTools.escapeMnemonics(descriptionText));
                    descriptionLabel.setBackground(parent.getBackground());
                    GridDataFactory.fillDefaults()
                        .span(2, SWT.DEFAULT)
                        .grab(true, true)
                        .align(SWT.FILL, SWT.FILL)
                        .applyTo(descriptionLabel);
                    descriptionLabel.addControlListener(new ControlAdapter() {
                        @Override
                        public void controlResized(ControlEvent e) {
                            final Text label = (Text) e.widget;
                            label.removeControlListener(this);
                            ((GridData) label.getLayoutData()).widthHint = label.getSize().x;
                            initializeBounds(); // will force the shell to resize
                        }
                    });
                    descriptionLabel.getAccessible().addAccessibleListener(new AccessibleAdapter() {
                        @Override
                        public void getName(final AccessibleEvent event) {
                            event.result = NLS.bind(UIMessages.notification_popup_context_message, descriptionLabel.getText());
                        }
                    });
                }
            } else {
                int numNotificationsRemain = notifications.size() - count;
                ScalingHyperlink remainingLink = new ScalingHyperlink(notificationComposite, SWT.NO_FOCUS);
                remainingLink.setForeground(HYPERLINK_WIDGET_COLOR);
                remainingLink.registerMouseTrackListener();
                remainingLink.setBackground(parent.getBackground());

                remainingLink.setText(NLS.bind("{0} more", numNotificationsRemain)); //$NON-NLS-1$
                GridDataFactory.fillDefaults().span(2, SWT.DEFAULT).applyTo(remainingLink);
                remainingLink.addHyperlinkListener(new HyperlinkAdapter() {
                    @Override
                    public void linkActivated(HyperlinkEvent e) {
                        IWorkbenchWindow window = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
                        if (window != null) {
                            Shell windowShell = window.getShell();
                            if (windowShell != null) {
                                windowShell.setMaximized(true);
                                windowShell.open();
                            }
                        }
                    }
                });
                break;
            }
            count++;
        }
    }

    @Override
    protected void createTitleArea(Composite parent) {
        super.createTitleArea(parent);
    }

    public List<AbstractNotification> getNotifications() {
        return new ArrayList<>(notifications);
    }

    public void setContents(List<AbstractNotification> notifications) {
        this.notifications = notifications;
    }

    /**
     * Allows to set focus on first child
     */
    public void setFocus() {
        if (parent != null && parent.getChildren() != null && parent.getChildren().length > 0) {
            parent.getChildren()[0].setFocus();
        }
    }

}
