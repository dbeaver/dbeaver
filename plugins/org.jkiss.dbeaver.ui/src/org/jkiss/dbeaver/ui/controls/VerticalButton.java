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

import org.eclipse.core.commands.Command;
import org.eclipse.core.commands.ICommandListener;
import org.eclipse.jface.action.IAction;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.swt.SWT;
import org.eclipse.swt.events.*;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.graphics.Point;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Canvas;
import org.eclipse.swt.widgets.Event;
import org.eclipse.ui.services.IServiceLocator;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ui.ActionUtils;
import org.jkiss.dbeaver.ui.BaseThemeSettings;
import org.jkiss.dbeaver.ui.UIFonts;
import org.jkiss.dbeaver.ui.UIStyles;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.utils.CommonUtils;

import java.awt.*;
import java.text.BreakIterator;

public class VerticalButton extends Canvas {

    /** @deprecated Use {@link UIStyles#DEFAULT_ROUND_ARC_SIZE}. */
    @Deprecated
    public static final int BACKGROUND_ARC_SIZE = UIStyles.DEFAULT_ROUND_ARC_SIZE;

    private static final Insets BASE_MARGIN = new Insets(2, 2, 2, 2);
    private static final Insets TEXT_MARGIN = new Insets(4, 0, 4, 0);
    private static final int TEXT_SPACING = TEXT_MARGIN.bottom;
    private static final int MAX_HORIZONTAL_WIDTH = 80;
    private static final RGB LIGHT_SELECTION_BACKGROUND = new RGB(0xea, 0xea, 0xea);
    private static final int DARK_SELECTION_TINT_PERCENT = 15;
    private static final int HOVER_BLEND_PERCENT = 50;
    private static final String ELLIPSIS = "…"; //$NON-NLS-1$

    private boolean hit = false;

    private String text = "";
    private Image image = null;
    private Image imageDisabled = null;

    private boolean isHover;

    private IAction action;
    private IServiceLocator serviceLocator;
    private String commandId;
    private ICommandListener commandListener;
    private boolean checked;

    public VerticalButton(@NotNull VerticalFolder parent, int style) {
        super(parent, style | SWT.NO_FOCUS | SWT.DOUBLE_BUFFERED);

        setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_FILL));
        BaseThemeSettings.instance.addPropertyListener(UIFonts.DBeaver.MAIN_FONT, property -> {
            requestLayout();
            redraw();
        }, this);
        parent.addItem(this);

        this.addPaintListener(this::paint);
        addMouseMoveListener(e -> {
            if (!isHover) {
                isHover = true;
                redraw();
            }
        });
        this.addMouseTrackListener(new MouseTrackAdapter() {
            public void mouseEnter(MouseEvent e) {
                isHover = true;
                redraw();
            }

            public void mouseExit(MouseEvent e) {
                isHover = false;
                redraw();
            }

            @Override
            public void mouseHover(MouseEvent e) {
                if (!isHover) {
                    isHover = true;
                    redraw();
                }
            }
        });
        this.addMouseListener(new MouseAdapter() {
            public void mouseDown(MouseEvent e) {
                isHover = true;
                hit = e.button == 1;
                redraw();
            }

            public void mouseUp(MouseEvent e) {
                isHover = true;
                redraw();
                if (hit && e.button == 1) {
                    Event event = new Event();
                    event.widget = event.item = VerticalButton.this;
                    runAction(event);
                }
                hit = false;
            }
        });
        addListener(SWT.MenuDetect, event -> hit = false);
        this.addKeyListener(new KeyAdapter() {
            public void keyPressed(KeyEvent e) {
                if (e.keyCode == '\r' || e.character == ' ') {
                    Event event = new Event();
                    event.widget = event.item = VerticalButton.this;
                    runAction(event);
                }
            }
        });

        this.addDisposeListener(e -> {
            UIUtils.dispose(imageDisabled);
            getFolder().removeItem(this);
            if (commandId != null) {
                removeCommandListener(commandId);
            }
        });
    }

    private void runAction(Event event) {
        notifyListeners(SWT.Selection, event);
        if (!event.doit) {
            return;
        }
        if ((getStyle() & SWT.RADIO) == SWT.RADIO) {
            getFolder().setSelection(this);
        }
        if (action != null) {
            if (action.isEnabled()) {
                action.runWithEvent(event);
                redraw();
            }
        } else if (commandId != null) {
            if (ActionUtils.isCommandEnabled(commandId, serviceLocator)) {
                ActionUtils.runCommand(commandId, serviceLocator);
            }
        }
    }

    public VerticalFolder getFolder() {
        return (VerticalFolder) getParent();
    }

    public String getText() {
        return text;
    }

    public void setText(String string) {
        this.text = string;
        redraw();
    }

    @Nullable
    public Image getImage() {
        return image;
    }

    public void setImage(@Nullable Image image) {
        if (this.image == image) {
            return;
        }
        UIUtils.dispose(imageDisabled);
        imageDisabled = null;
        this.image = image;
        redraw();
    }

    private void setImage(@Nullable ImageDescriptor imageDescriptor) {
        if (imageDescriptor != null) {
            Image image = imageDescriptor.createImage(true);
            setImage(image);
            addDisposeListener(e -> {
                UIUtils.dispose(image);
            });
        }
    }

    private boolean isHorizontal() {
        return getFolder().getAppearance().labels() == VerticalButtonFolderAppearance.Labels.HORIZONTAL;
    }

    private boolean hasImage() {
        return image != null && (getFolder().getAppearance().showIcons() || CommonUtils.isEmpty(text));
    }

    private boolean hasText() {
        return !CommonUtils.isEmpty(text) && (getFolder().getAppearance().showLabels() || image == null);
    }

    @NotNull
    @Override
    public Point computeSize(int widthHint, int heightHint, boolean changed) {
        GC gc = new GC(this);
        try {
            return computeSize(gc);
        } finally {
            gc.dispose();
        }
    }

    @NotNull
    private Point computeSize(@NotNull GC gc) {
        final Point size = new Point(0, 0);

        if (hasImage()) {
            Rectangle imageBounds = image.getBounds();
            size.x = imageBounds.width;
            size.y = imageBounds.height;
        }

        if (hasText()) {
            BaseThemeSettings theme = BaseThemeSettings.instance;
            if (isHorizontal()) {
                // On Windows, enabling antialiasing in paint changes the text metrics.
                gc.setAntialias(SWT.ON);
                gc.setFont(theme.smallFont);
                Point normal = gc.stringExtent(text);
                gc.setFont(theme.smallFontBold);
                Point selected = gc.stringExtent(text);
                int width = Math.max(size.x, Math.max(normal.x, selected.x));
                return new Point(
                    Math.min(MAX_HORIZONTAL_WIDTH, width + BASE_MARGIN.left + BASE_MARGIN.right),
                    size.y + Math.max(normal.y, selected.y) + BASE_MARGIN.top + BASE_MARGIN.bottom
                );
            }
            gc.setFont(theme.smallFontBold);
            Point extent = gc.stringExtent(text);
            size.x = size.x + extent.x;
            size.y = Math.max(size.y, extent.y);

            // Extra margins so the text is not too close to the border
            size.x += TEXT_MARGIN.top + TEXT_MARGIN.bottom;
            size.y += TEXT_MARGIN.left + TEXT_MARGIN.right;

            if (hasImage()) {
                size.x += TEXT_SPACING;
            }
        }

        return new Point(
            size.y + BASE_MARGIN.left + BASE_MARGIN.right,
            size.x + BASE_MARGIN.top + BASE_MARGIN.bottom
        );
    }

    @NotNull
    private static String fitLabel(@NotNull GC gc, @NotNull String label, int width) {
        // Fractional scaling can round the button width down. Let a full label use the margins.
        if (gc.stringExtent(label).x <= width) {
            return label;
        }
        int availableWidth = width - BASE_MARGIN.left - BASE_MARGIN.right;
        // Keep combining marks and multi-code-point characters together.
        BreakIterator characters = BreakIterator.getCharacterInstance();
        characters.setText(label);
        String result = ELLIPSIS;
        for (int end = characters.next(); end != BreakIterator.DONE; end = characters.next()) {
            String candidate = label.substring(0, end) + ELLIPSIS;
            if (gc.stringExtent(candidate).x > availableWidth) {
                break;
            }
            result = candidate;
        }
        return result;
    }

    private void paint(@NotNull PaintEvent e) {
        boolean selected = isSelected();
        Point size = getSize();

        boolean enabled = isEnabled();
        if (enabled && getFolder().isCheckCommandEnablement()) {
            if (action != null && !action.isEnabled()) {
                enabled = false;
            } else if (commandId != null) {
                enabled = ActionUtils.isCommandEnabled(commandId, serviceLocator);
            }
        }
        e.gc.setAntialias(SWT.ON);
        if (enabled && (selected || isHover)) {
            RGB background = UIStyles.getDefaultWidgetBackground().getRGB();
            RGB fill = UIUtils.isDark(background)
                ? UIUtils.blend(UIStyles.COLOR_WHITE.getRGB(), background, DARK_SELECTION_TINT_PERCENT)
                : LIGHT_SELECTION_BACKGROUND;
            if (!selected) {
                fill = UIUtils.blend(fill, background, HOVER_BLEND_PERCENT);
            }
            e.gc.setBackground(UIUtils.getSharedColor(fill));
            int arc = UIStyles.DEFAULT_ROUND_ARC_SIZE;
            e.gc.fillRoundRectangle(0, 0, size.x, size.y, arc, arc);
        }

        int offset = BASE_MARGIN.top;

        Transform transform = null;
        if (hasText() && !isHorizontal()) {
            offset += TEXT_MARGIN.top;
            transform = new Transform(e.display);

            if ((getStyle() & SWT.RIGHT) == SWT.RIGHT) {
                transform.translate(size.x, 0);
                transform.rotate(90);
            } else {
                transform.translate(0, size.y);
                transform.rotate(-90);
            }
            e.gc.setTransform(transform);
        }

        if (hasImage()) {
            final Image image;
            if (!enabled) {
                if (imageDisabled == null) {
                    imageDisabled = new Image(e.display, this.image, SWT.IMAGE_GRAY);
                }
                image = imageDisabled;
            } else {
                image = this.image;
            }

            final Rectangle bounds = image.getBounds();
            if (transform != null) {
                e.gc.drawImage(image, offset, (size.x - bounds.height) / 2);
                offset += bounds.height + TEXT_SPACING;
            } else {
                e.gc.drawImage(image, (size.x - bounds.width) / 2, offset);
                offset += bounds.height;
            }
        }

        if (hasText()) {
            BaseThemeSettings theme = BaseThemeSettings.instance;
            e.gc.setFont(selected ? theme.smallFontBold : theme.smallFont);
            if (!enabled) {
                e.gc.setForeground(e.display.getSystemColor(SWT.COLOR_WIDGET_DISABLED_FOREGROUND));
            } else {
                boolean isDarkBG = UIUtils.isDark(e.gc.getBackground().getRGB());
                e.gc.setForeground(isDarkBG ? UIStyles.COLOR_WHITE : UIStyles.getDefaultTextForeground());
            }
            if (isHorizontal()) {
                String label = fitLabel(e.gc, text, Math.min(size.x, MAX_HORIZONTAL_WIDTH));
                e.gc.drawString(label, (size.x - e.gc.stringExtent(label).x) / 2, offset, true);
            } else {
                e.gc.drawString(text, offset, (size.x - e.gc.stringExtent(text).y) / 2, true);
            }
        }

        if (transform != null) {
            transform.dispose();
        }
    }

    private boolean isSelected() {
        return checked ||
            ((getStyle() & SWT.RADIO) == SWT.RADIO && getFolder().getSelection() == this) ||
            (action != null && (action.getStyle() & IAction.AS_CHECK_BOX) == IAction.AS_CHECK_BOX && action.isChecked());
    }

    public void addSelectionListener(SelectionListener listener) {
        addListener(SWT.Selection, event -> {
            SelectionEvent selectionEvent = new SelectionEvent(event);
            listener.widgetSelected(selectionEvent);
            event.doit = selectionEvent.doit;
        });
    }

    public IAction getAction() {
        return action;
    }

    public void setAction(IAction action, boolean showText) {
        this.action = action;
        setImage(action.getImageDescriptor());
        if (showText) {
            this.text = action.getText();
        }
        String toolTipText = action.getToolTipText();
        if (!CommonUtils.isEmpty(toolTipText)) {
            this.setToolTipText(toolTipText);
        }
    }

    public String getCommandId() {
        return commandId;
    }

    public void setCommand(IServiceLocator serviceLocator, String commandId, boolean showText) {
        if (this.commandId != null) {
            this.removeCommandListener(this.commandId);
        }
        this.setCommandListener(commandId);
        this.serviceLocator = serviceLocator;
        this.commandId = commandId;
        setImage(ActionUtils.findCommandImage(commandId));
        if (showText) {
            this.text = ActionUtils.findCommandName(commandId);
        }
        String toolTipText = ActionUtils.findCommandDescription(commandId, serviceLocator, false);
        if (!CommonUtils.isEmpty(toolTipText)) {
            this.setToolTipText(toolTipText);
        }
    }

    private void setCommandListener(@NotNull String commandId) {
        final Command command = ActionUtils.findCommand(commandId);
        if (command != null) {
            command.addCommandListener(commandListener = event -> {
                // Update visuals
                final String toolTipText = ActionUtils.findCommandDescription(commandId, serviceLocator, false);
                if (CommonUtils.isNotEmpty(toolTipText)) {
                    setToolTipText(toolTipText);
                }
            });
        }
    }

    private void removeCommandListener(@NotNull String commandId) {
        final Command command = ActionUtils.findCommand(commandId);
        if (command != null && commandListener != null) {
            command.removeCommandListener(commandListener);
            commandListener = null;
        }
    }

    public boolean isChecked() {
        return checked;
    }

    public void setChecked(boolean selection) {
        this.checked = selection;
    }

    public static VerticalButton create(VerticalFolder folder, int style, IServiceLocator serviceLocator, String commandId, boolean showText) {
        VerticalButton button = new VerticalButton(folder, style);
        button.setCommand(serviceLocator, commandId, showText);
        return button;
    }

    public static VerticalButton create(VerticalFolder folder, int style, IAction action, boolean showText) {
        VerticalButton button = new VerticalButton(folder, style);
        button.setAction(action, showText);
        return button;
    }

}
