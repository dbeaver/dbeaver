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

package org.jkiss.dbeaver.ui.controls.resultset;

import org.eclipse.jface.action.MenuManager;
import org.eclipse.jface.action.Separator;
import org.eclipse.jface.dialogs.IDialogConstants;
import org.eclipse.jface.fieldassist.ContentProposal;
import org.eclipse.jface.fieldassist.ContentProposalAdapter;
import org.eclipse.jface.fieldassist.IContentProposal;
import org.eclipse.jface.fieldassist.IContentProposalProvider;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.jface.text.Document;
import org.eclipse.jface.text.IUndoManager;
import org.eclipse.jface.text.TextViewer;
import org.eclipse.jface.text.TextViewerUndoManager;
import org.eclipse.jface.viewers.StyledCellLabelProvider;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.jface.viewers.ViewerCell;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.events.*;
import org.eclipse.swt.events.SelectionListener;
import org.eclipse.swt.graphics.*;
import org.eclipse.swt.layout.FillLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.*;
import org.eclipse.ui.IWorkbenchCommandConstants;
import org.eclipse.ui.PartInitException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.data.DBDAttributeBinding;
import org.jkiss.dbeaver.model.data.DBDAttributeConstraint;
import org.jkiss.dbeaver.model.data.DBDDataFilter;
import org.jkiss.dbeaver.model.exec.DBCExecutionContext;
import org.jkiss.dbeaver.model.navigator.DBNDatabaseNode;
import org.jkiss.dbeaver.model.qm.QMQueryFilter;
import org.jkiss.dbeaver.model.runtime.DBRRunnableWithProgress;
import org.jkiss.dbeaver.model.runtime.SystemJob;
import org.jkiss.dbeaver.model.sql.SQLConstants;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;
import org.jkiss.dbeaver.model.sql.SQLUtils;
import org.jkiss.dbeaver.model.sql.parser.SQLWordPartDetector;
import org.jkiss.dbeaver.model.struct.DBSDataContainer;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.runtime.ui.UIServiceSQL;
import org.jkiss.dbeaver.ui.*;
import org.jkiss.dbeaver.ui.contentassist.ContentAssistUtils;
import org.jkiss.dbeaver.ui.contentassist.ContentProposalExt;
import org.jkiss.dbeaver.ui.controls.ListContentProvider;
import org.jkiss.dbeaver.ui.controls.StyledTextUtils;
import org.jkiss.dbeaver.ui.controls.VerticalButton;
import org.jkiss.dbeaver.ui.controls.findandreplace.FindReplaceOverlay;
import org.jkiss.dbeaver.ui.controls.resultset.actions.FilterResetAllPinsAction;
import org.jkiss.dbeaver.ui.controls.resultset.actions.FilterResetAllSettingsAction;
import org.jkiss.dbeaver.ui.controls.resultset.actions.FilterResetAllTransformersAction;
import org.jkiss.dbeaver.ui.controls.resultset.colors.ResetAllColorAction;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.controls.resultset.spreadsheet.SpreadsheetCommandHandler;
import org.jkiss.dbeaver.ui.controls.resultset.spreadsheet.SpreadsheetPresentation;
import org.jkiss.dbeaver.ui.css.CSSUtils;
import org.jkiss.dbeaver.ui.css.ICSSBackgroundMimicControl;
import org.jkiss.dbeaver.ui.editors.TextEditorUtils;
import org.jkiss.dbeaver.ui.navigator.database.NavigatorThemeSettings;
import org.jkiss.utils.CommonUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ResultSetFilterPanel
 */
class ResultSetFilterPanel extends Composite implements IContentProposalProvider, DBPAdaptable
{
    private static final Log log = Log.getLog(ResultSetFilterPanel.class);

    private static final int MIN_FILTER_TEXT_WIDTH = 50;
    private static final int MIN_FILTER_TEXT_HEIGHT = 20;
    private static final int QUERY_DIVIDER_WIDTH = 7;
    private static final int MAX_HISTORY_PANEL_HEIGHT = 200;

    private final FindReplaceOverlay.EventListener findReplaceOverlayListener = new FindReplaceOverlay.EventListener() {
        @Override
        public void opened(@NotNull FindReplaceOverlay overlay) {
            setFindReplaceButtonSelection(overlay);
        }

        @Override
        public void closed(@NotNull FindReplaceOverlay overlay) {
            setFindReplaceButtonSelection(overlay);
        }

        @Override
        public void disposed(@NotNull FindReplaceOverlay overlay) {
            setFindReplaceButtonSelection(overlay);
        }
    };

    @NotNull
    private final ResultSetViewer viewer;

    @Nullable
    private final ActiveObjectPanel activeObjectPanel;
    @Nullable
    private final Sash querySash;
    private final FilterExpandPanel filterExpandPanel;
    //private final RefreshPanel refreshPanel;
    private final HistoryPanel historyPanel;
    private final ExecutePanel executePanel;

    private final TextViewer filtersTextViewer;
    private final StyledText filtersText;

    //IME composition state (e.g., Zhuyin)
    private final IME filtersIme;

    private ContentProposalAdapter filtersProposalAdapter;

    private final ToolBar filterToolbar;
    private ToolItem filtersClearButton;
    private ToolItem historyBackButton;
    private ToolItem historyForwardButton;
    private ToolItem openFindReplaceButton;
    @Nullable
    private FindReplaceOverlay activeFindReplaceOverlay;

    private final Composite filterComposite;

    private final Color shadowColor;

    private String activeDisplayName = ResultSetViewer.DEFAULT_QUERY_TEXT;

    private String prevQuery = null;
    private final List<QMQueryFilter> filtersHistory = new ArrayList<>();
    private Menu historyMenu;
    private boolean filterExpanded = false;

    ResultSetFilterPanel(@NotNull ResultSetViewer rsv, @NotNull Composite parent, boolean compactMode) {
        super(parent, SWT.NONE);
        this.viewer = rsv;

        CSSUtils.markConnectionTypeColor(this);

        GridLayout gl = new GridLayout(2, false);
        gl.marginHeight = ResultSetViewer.PANEL_MARGIN;
        gl.marginWidth = ResultSetViewer.PANEL_MARGIN;
        this.setLayout(gl);

        this.shadowColor = getDisplay().getSystemColor(SWT.COLOR_WIDGET_NORMAL_SHADOW);

        {
            this.filterComposite = new Composite(this, SWT.DOUBLE_BUFFERED);
            CSSUtils.setExcludeFromStyling(this.filterComposite);

            gl = new GridLayout(compactMode ? 4 : 6, false);
            gl.marginHeight = 2;
            gl.marginWidth = VerticalButton.BACKGROUND_ARC_SIZE / 2;
            gl.horizontalSpacing = 0;
            gl.verticalSpacing = 0;
            this.filterComposite.setLayout(gl);
            this.filterComposite.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, false));

            if (viewer.isEmbedded()) {
                // The SQL cell already displays the statement directly above the filter.
                this.activeObjectPanel = null;
                this.querySash = null;
                gl.numColumns -= compactMode ? 1 : 2;
            } else {
                this.activeObjectPanel = new ActiveObjectPanel(filterComposite, compactMode);
                this.querySash = compactMode ? null : createQuerySash();
            }
            this.filterExpandPanel = compactMode ? null : new FilterExpandPanel(filterComposite);

            this.filtersTextViewer = new TextViewer(filterComposite, SWT.MULTI);
            this.filtersTextViewer.setDocument(new Document());
            this.filtersText = this.filtersTextViewer.getTextWidget();
            this.filterComposite.addPaintListener(this::paintFilterBackground);

            this.filtersIme = new IME(this.filtersText, SWT.NONE);

            this.filtersText.setFont(BaseThemeSettings.instance.baseFont);
            TextViewerUndoManager undoManager = new TextViewerUndoManager(200);
            undoManager.connect(filtersTextViewer);
            this.filtersTextViewer.setUndoManager(undoManager);

            GridData gd = new GridData(GridData.FILL_BOTH);
            this.filtersText.setLayoutData(gd);
            StyledTextUtils.fillDefaultStyledTextContextMenu(filtersText);
            StyledTextUtils.enableDND(this.filtersText);

            if (!compactMode) {
                this.executePanel = new ExecutePanel(filterComposite);
            } else {
                this.executePanel = null;
            }
            //this.refreshPanel = new RefreshPanel(filterComposite);
            this.historyPanel = new HistoryPanel(filterComposite);

            // Register filters text in focus service
            UIUtils.addDefaultEditActionsSupport(viewer.getSite(), this.filtersText);

            UIUtils.addEmptyTextHint(this.filtersText, styledText ->
                viewer.supportsDataFilter() ?
                    ResultSetMessages.sql_editor_resultset_filter_panel_text_enter_sql_to_filter:
                    ResultSetMessages.sql_editor_resultset_filter_panel_text_enter_filter_not_support
            );
            this.filtersText.addFocusListener(new FocusListener() {
                @Override
                public void focusGained(FocusEvent e) {
                    filtersText.redraw();
                }

                @Override
                public void focusLost(FocusEvent e) {
                    filtersText.redraw();
                }
            });

            this.filtersText.addModifyListener(e -> {
                filtersText.getText();
                if (executePanel != null) {
                    executePanel.setEnabled(true);
                    executePanel.redraw();
                }
                filtersProposalAdapter.refresh();
            });

            this.filtersText.addTraverseListener(e -> {
                if (e.detail == SWT.TRAVERSE_RETURN) {
                    if (filterExpanded) {
                        e.doit = true;
                        return;
                    }
                    //  handle enter/return for commit Chinese or when popup is open
                    if (isImeComposing() || filtersProposalAdapter.isProposalPopupOpen()) {
                        e.doit = true;
                        return;
                    }

                    e.doit = false;
                    e.detail = SWT.TRAVERSE_NONE;
                }
            });

            this.filtersText.addVerifyKeyListener(e -> {
                if (e.character == SWT.CR || e.character == SWT.LF) {
                    if (filterExpanded && (e.stateMask & SWT.MOD1) == 0) {
                        return;
                    }
                    if (isImeComposing()) {
                        return;
                    }
                    e.doit = false;
                }
            });


            this.filtersText.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.keyCode == SWT.ARROW_DOWN) {
                        if (filterExpanded && (e.stateMask & SWT.CTRL) == 0) {
                            return;
                        }
                        historyPanel.showFilterHistoryPopup();
                    } else if (e.character == SWT.CR || e.character == SWT.LF) {
                        if (filtersProposalAdapter.isProposalPopupOpen()) {
                            return;
                        }
                        // allows add new line when filter is expanded
                        if (filterExpanded && (e.stateMask & SWT.MOD1) == 0) {
                            return;
                        }
                        // don't apply filter(need to commit symbols)
                        if (isImeComposing()) {
                            return;
                        }
                        e.doit = false;
                        setCustomDataFilter();
                    } else if (e.keyCode == SWT.SPACE) {
                        // close the proposal window, if space is pressed.
                        filtersProposalAdapter.closeProposalPopup();
                    }
                }
            });
            ResultSetFilterContentAdapter contentAdapter = new ResultSetFilterContentAdapter(viewer);
            filtersProposalAdapter = ContentAssistUtils.installContentProposalWithPreferences(
                filtersText,
                contentAdapter,
                this,
                viewer::getPreferenceStore);
        }

        // Handle all shortcuts by filters editor, not by host editor
        TextEditorUtils.enableHostEditorKeyBindingsSupport(viewer.getSite(), this.filtersText);

        {
            filterToolbar = new ToolBar(this, SWT.HORIZONTAL | SWT.RIGHT);
            filterToolbar.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING | GridData.VERTICAL_ALIGN_CENTER));
            CSSUtils.markConnectionTypeColor(filterToolbar);
            if (!compactMode) {
                filtersClearButton = new ToolItem(filterToolbar, SWT.NO_FOCUS | SWT.DROP_DOWN);
                filtersClearButton.setImage(DBeaverIcons.getImage(UIIcon.ERASE));
                filtersClearButton.setToolTipText(ActionUtils.findCommandDescription(
                    IResultSetCommands.CMD_FILTER_CLEAR_SETTING,
                    viewer.getSite(),
                    false
                ));
                filtersClearButton.addSelectionListener(new EraseItemListener());
                filtersClearButton.setEnabled(false);
            }

            ToolItem filtersCustomButton = new ToolItem(filterToolbar, SWT.NO_FOCUS | SWT.DROP_DOWN);
            filtersCustomButton.setImage(DBeaverIcons.getImage(UIIcon.FILTER));
            filtersCustomButton.setToolTipText(ActionUtils.findCommandDescription(
                IResultSetCommands.CMD_FILTER_EDIT_SETTINGS,
                viewer.getSite(),
                false
            ));
            filtersCustomButton.setEnabled(true);
            filtersCustomButton.addSelectionListener(new CustomFilterListener(compactMode));

            //UIUtils.createToolBarSeparator(filterToolbar, SWT.VERTICAL);

            if (!compactMode) {
                historyBackButton = new ToolItem(filterToolbar, SWT.DROP_DOWN | SWT.NO_FOCUS);
                historyBackButton.setImage(DBeaverIcons.getImage(UIIcon.RS_BACK));
                historyBackButton.setEnabled(false);
                historyBackButton.addSelectionListener(new HistoryMenuListener(historyBackButton, true));

                historyForwardButton = new ToolItem(filterToolbar, SWT.DROP_DOWN | SWT.NO_FOCUS);
                historyForwardButton.setImage(DBeaverIcons.getImage(UIIcon.RS_FORWARD));
                historyForwardButton.setEnabled(false);
                historyForwardButton.addSelectionListener(new HistoryMenuListener(historyForwardButton, false));
            }

            UIUtils.createToolBarSeparator(filterToolbar, SWT.NONE);

            this.openFindReplaceButton = new ToolItem(filterToolbar, SWT.CHECK | SWT.NO_FOCUS);
            this.openFindReplaceButton.setImage(DBeaverIcons.getImage(UIIcon.FIND_REPLACE));
            this.openFindReplaceButton.setToolTipText(ActionUtils.findCommandDescription(
                IWorkbenchCommandConstants.EDIT_FIND_AND_REPLACE, viewer.getSite(), false
            ));
            this.openFindReplaceButton.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                FindReplaceOverlay currentOverlay = this.viewer.getActivePresentation().getFindReplaceOverlay();
                if (this.openFindReplaceButton.getSelection()) {
                    if (currentOverlay != null) {
                        UIUtils.asyncExec(currentOverlay::open);
                    } else {
                        ResultSetPresentationDescriptor pd = this.viewer.getAvailablePresentations().stream()
                            .filter(p -> p.getId().equals(SpreadsheetPresentation.PRESENTATION_ID))
                            .findFirst().orElse(null);
                        this.viewer.switchPresentation(pd);

                        // open overlay after the presentation init events for the focus to correctly go to the search-box
                        UIUtils.asyncExec(() -> {
                            FindReplaceOverlay spreadsheetOverlay = this.viewer.getActivePresentation().getFindReplaceOverlay();
                            if (spreadsheetOverlay != null) {
                                spreadsheetOverlay.open();
                            }
                        });
                    }
                } else {
                    if (currentOverlay != null) {
                        UIUtils.asyncExec(currentOverlay::close);
                    }
                }
            }));
        }

        this.addControlListener(new ControlListener() {
            @Override
            public void controlMoved(ControlEvent e) {
                redrawPanels();
            }

            @Override
            public void controlResized(ControlEvent e) {
                redrawPanels();
            }
        });

        // The companion panels copy the text background, so style their source before styling them.
        CSSUtils.applyStyles(filtersText);
        CSSUtils.applyStyles(filterComposite);
        if (!UIStyles.isDarkTheme()) {
            // On Windows, StyledText can paint its parent's background even when getBackground() returns white.
            Color background = UIStyles.getDefaultTextBackground();
            filterComposite.setBackground(background);
            filtersText.setBackground(background);
        }

        enablePanelControls(false);

        this.addDisposeListener(e -> {
            if (historyMenu != null) {
                historyMenu.dispose();
                historyMenu = null;
            }
        });

    }

    void resultsetPresentationChanged(@NotNull IResultSetPresentation activePresentation) {
        if (activeFindReplaceOverlay != null) {
            activeFindReplaceOverlay.removeEventListener(findReplaceOverlayListener);
        }
        activeFindReplaceOverlay = activePresentation.getFindReplaceOverlay();
        if (activeFindReplaceOverlay != null) {
            activeFindReplaceOverlay.addEventListener(findReplaceOverlayListener);
            setFindReplaceButtonSelection(activeFindReplaceOverlay);
        } else if (openFindReplaceButton != null && !openFindReplaceButton.isDisposed()) {
            openFindReplaceButton.setSelection(false);
        }
    }

    private void setFindReplaceButtonSelection(@NotNull FindReplaceOverlay overlay) {
        if (!openFindReplaceButton.isDisposed()) {
            boolean isOpened = overlay.isOpened();
            if (openFindReplaceButton.getSelection() != isOpened) {
                openFindReplaceButton.setSelection(isOpened);
            }
        } else {
            overlay.removeEventListener(this.findReplaceOverlayListener);
        }
    }

    private boolean isImeComposing() {
        return filtersIme != null && !filtersIme.isDisposed() && filtersIme.getCaretOffset() != -1;
    }

    void enableFilters(boolean enableFilters) {
        if (isDisposed()) {
            return;
        }
        enablePanelControls(enableFilters);
        if (enableFilters) {
            final boolean supportsDataFilter = viewer.supportsDataFilter();
            int historyPosition = viewer.getHistoryPosition();
            List<ResultSetViewer.HistoryStateItem> stateHistory = viewer.getStateHistory();

            filtersText.getText();
            filtersText.setEditable(supportsDataFilter);
            if (executePanel != null) {
                executePanel.setEnabled(supportsDataFilter);
            }
            if (filtersClearButton != null) {
                filtersClearButton.setEnabled(true);
//                    viewer.getModel().getDataFilter().hasFilters() ||
//                    viewer.getModel().getDataFilter().hasOrdering() ||
//                    !CommonUtils.isEmpty(filterText));
            }
            // Update history buttons
            if (historyBackButton != null) {
                if (historyPosition > 0) {
                    historyBackButton.setEnabled(true);
                    historyBackButton.setToolTipText(
                        stateHistory.get(historyPosition - 1).describeState() +
                            " (" + ActionUtils.findCommandDescription(IWorkbenchCommandConstants.NAVIGATE_BACKWARD_HISTORY, viewer.getSite(), true) + ")");
                } else {
                    historyBackButton.setEnabled(false);
                }
            }
            if (historyForwardButton != null) {
                if (historyPosition < stateHistory.size() - 1) {
                    historyForwardButton.setEnabled(true);
                    historyForwardButton.setToolTipText(
                        stateHistory.get(historyPosition + 1).describeState() +
                            " (" + ActionUtils.findCommandDescription(IWorkbenchCommandConstants.NAVIGATE_FORWARD_HISTORY, viewer.getSite(), true) + ")");
                } else {
                    historyForwardButton.setEnabled(false);
                }
            }
        }

        {
            String displayName = getActiveSourceQueryNormalized(true);
            if (prevQuery == null || !prevQuery.equals(displayName)) {
                prevQuery = displayName;
            }

            updateActiveQueryDisplayText(displayName);

            if (enableFilters && !CommonUtils.equalObjects(prevQuery, displayName)) {
                filtersHistory.clear();
            }
        }

        filterComposite.layout();
        redrawPanels();
    }

    private void paintFilterBackground(@NotNull PaintEvent event) {
        Rectangle area = filterComposite.getClientArea();
        GC gc = event.gc;
        gc.setBackground(getBackground());
        gc.fillRectangle(area);
        gc.setAntialias(SWT.ON);
        int arc = VerticalButton.BACKGROUND_ARC_SIZE;
        if (activeObjectPanel != null && activeObjectPanel.hover) {
            // Continue the query highlight through the padding, retaining only the outer rounded corners.
            int divider = Math.clamp(getQueryDividerX(), 0, area.width);
            gc.setClipping(0, 0, divider, area.height);
            gc.setBackground(getQueryHoverColor());
            gc.fillRoundRectangle(0, 0, area.width, area.height, arc, arc);
            gc.setClipping(divider, 0, area.width - divider, area.height);
        }
        gc.setBackground(filtersText.getBackground());
        gc.fillRoundRectangle(0, 0, area.width, area.height, arc, arc);
        gc.setClipping((Rectangle) null);
    }

    private int getQueryDividerX() {
        if (querySash != null) {
            Rectangle bounds = querySash.getBounds();
            return bounds.x + bounds.width / 2;
        }
        Rectangle bounds = activeObjectPanel.getBounds();
        int textWidth = bounds.width - QUERY_DIVIDER_WIDTH;
        return bounds.x + textWidth + QUERY_DIVIDER_WIDTH / 2;
    }

    @NotNull
    private Color getQueryHoverColor() {
        RGB background = filtersText.getBackground().getRGB();
        Color tint = UIUtils.isDark(background) ? UIStyles.COLOR_WHITE : UIStyles.COLOR_BLACK;
        return UIUtils.getSharedTextColors().getColor(UIUtils.blend(background, tint.getRGB(), 90));
    }

    @NotNull
    private Sash createQuerySash() {
        Sash sash = new Sash(filterComposite, SWT.VERTICAL | SWT.SMOOTH);
        activeObjectPanel.trackHover(sash);
        GridData sashData = new GridData(SWT.CENTER, SWT.FILL, false, false);
        sashData.widthHint = QUERY_DIVIDER_WIDTH;
        sashData.heightHint = MIN_FILTER_TEXT_HEIGHT;
        sash.setLayoutData(sashData);
        sash.addPaintListener(e -> {
            Point size = sash.getSize();
            e.gc.setBackground(filtersText.getBackground());
            e.gc.fillRectangle(0, 0, size.x, size.y);
            if (activeObjectPanel.hover) {
                e.gc.setBackground(getQueryHoverColor());
                e.gc.fillRectangle(0, 0, size.x / 2, size.y);
            }
            paintDivider(e.gc, size.x / 2, size.y);
        });
        GridData queryData = (GridData) activeObjectPanel.getLayoutData();
        sash.addListener(SWT.Selection, event -> {
            int width = activeObjectPanel.getSize().x + event.x - sash.getLocation().x;
            queryData.widthHint = Math.clamp(width, MIN_FILTER_TEXT_WIDTH, getMaxQueryWidth(sash));
            filterComposite.layout();
            event.x = sash.getLocation().x;
        });
        filterComposite.addListener(SWT.Resize, event -> {
            if (queryData.widthHint != SWT.DEFAULT) {
                queryData.widthHint = Math.min(queryData.widthHint, getMaxQueryWidth(sash));
                filterComposite.layout();
            }
        });
        return sash;
    }

    private void paintDivider(@NotNull GC gc, int x, int height) {
        gc.setForeground(shadowColor);
        gc.drawLine(x, 2, x, height - 4);
    }

    private int getMaxQueryWidth(@NotNull Sash sash) {
        GridLayout layout = (GridLayout) filterComposite.getLayout();
        int available = filterComposite.getClientArea().width - 2 * layout.marginWidth
            - filterExpandPanel.getSize().x - sash.getSize().x - executePanel.getSize().x - historyPanel.getSize().x;
        return Math.max(MIN_FILTER_TEXT_WIDTH, available - MIN_FILTER_TEXT_WIDTH);
    }

    public void updateActiveQueryDisplayText(String displayName) {
        activeDisplayName = CommonUtils.notEmpty(CommonUtils.truncateString(displayName, 200));
        if (CommonUtils.isEmpty(activeDisplayName)) {
            activeDisplayName = ResultSetViewer.DEFAULT_QUERY_TEXT;
        }
    }

    private void enablePanelControls(boolean enable) {
        setRedraw(false);
        try {
            if (filterToolbar != null) {
                filterToolbar.setVisible(enable);
            }
            if (filterExpandPanel != null) {
                filterExpandPanel.setVisible(enable);
            }
            historyPanel.setVisible(enable);
            filtersText.setEditable(viewer.supportsDataFilter() && enable);
            //filtersText.setEnabled(enable);
            //filtersText.setVisible(enable);
            if (executePanel != null) {
                executePanel.setVisible(enable);
            }
        } finally {
            setRedraw(true);
        }
    }

    private boolean isFiltersAvailable() {
        DBSDataContainer dataContainer = viewer.getDataContainer();
        return dataContainer != null && dataContainer.isFeatureSupported(DBSDataContainer.FEATURE_DATA_FILTER);
    }

    private void redrawPanels() {
        if (activeObjectPanel != null && !activeObjectPanel.isDisposed()) {
            activeObjectPanel.redraw();
        }
        if (historyPanel != null && !historyPanel.isDisposed()) {
            historyPanel.redraw();
        }
        if (filterExpandPanel != null && !filterExpandPanel.isDisposed()) {
            filterExpandPanel.redraw();
        }
        if (executePanel != null && !executePanel.isDisposed()) {
            executePanel.redraw();
        }
        if (filterToolbar != null && !filterToolbar.isDisposed()) {
            filterToolbar.redraw();
        }
    }

    public String getFilterText() {
        return filtersText.getText();
    }

    @Nullable
    private DBPImage getActiveObjectImage() {
        DBSDataContainer dataContainer = viewer.getDataContainer();
        if (dataContainer instanceof DBSEntity) {
            DBPDataSource dataSource = viewer.getDataContainer().getDataSource();
            if (dataSource != null) {
                DBNDatabaseNode dcNode = dataContainer.getDataSource().getContainer().getProject()
                    .getNavigatorModel().findNode(dataContainer);
                if (dcNode != null) {
                    return dcNode.getNodeIcon();
                }
            }
        }
        if (dataContainer instanceof DBPImageProvider) {
            return ((DBPImageProvider) dataContainer).getObjectImage();
        } else if (dataContainer instanceof DBSEntity) {
            return DBIcon.TREE_TABLE;
        } else {
            return DBIcon.SQL_TEXT;
        }
    }

    @NotNull
    private String getActiveSourceQuery(boolean forUI) {
        String displayName;
        DBSDataContainer dataContainer = viewer.getDataContainer();
        if (forUI && dataContainer instanceof DBSEntity && !viewer.getDataFilter().hasFilters()) {
            displayName = ResultSetMessages.sql_editor_resultset_filter_panel_show_sql_label;
        } else if (!forUI && dataContainer != null) {
            displayName = dataContainer.getName();
        } else {
            displayName = viewer.getActiveQueryText();
        }
        return displayName;
    }

    @NotNull
    private String getActiveSourceQueryNormalized(boolean forUI) {
        String displayName = getActiveSourceQuery(forUI);
        Pattern mlCommentsPattern = Pattern.compile("/\\*.*\\*/", Pattern.DOTALL);
        Matcher m = mlCommentsPattern.matcher(displayName);
        if (m.find()) {
            displayName = m.replaceAll("");
        }

        displayName = displayName.replaceAll("--.+", "");
        displayName = CommonUtils.compactWhiteSpaces(displayName);

        return displayName;
    }

    private void loadFiltersHistory(@NotNull String query) {
        filtersHistory.clear();
        try {
            if (ResultSetViewer.DEFAULT_QUERY_TEXT.equals(query)) {
                return;
            }
            DBCExecutionContext context = viewer.getExecutionContext();
            if (context == null) {
                return;
            }
            filtersHistory.addAll(viewer.getFilterManager().getQueryFilterHistory(context, query));
        } catch (Throwable e) {
            log.debug("Error reading history", e);
        }
    }

    private void setCustomDataFilter()
    {
        DBCExecutionContext context = viewer.getExecutionContext();
        if (context == null) {
            return;
        }
        String condition = filtersText.getText();
        StringBuilder currentCondition = new StringBuilder();
        try {
            SQLUtils.appendConditionString(
                viewer.getModel().getDataFilter(),
                context.getDataSource(),
                null,
                currentCondition,
                true
            );
        } catch (DBException e) {
            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_set_filter_title, ResultSetMessages.error_set_filter_message, e);
            return;
        }
        if (currentCondition.toString().trim().equals(condition.trim())) {
            // The same
            return;
        }
        DBDDataFilter newFilter = new DBDDataFilter(viewer.getModel().getDataFilter());
        for (DBDAttributeConstraint ac : newFilter.getConstraints()) {
            ac.setCriteria(null);
        }
        newFilter.setWhere(condition);
        viewer.setDataFilter(newFilter, true);
        //viewer.getControl().setFocus();
    }

    void addFiltersHistory(@NotNull String whereCondition) {
        var oldFilter = filtersHistory.stream()
            .filter(f -> f.text().equals(whereCondition))
            .findFirst().orElse(null);
        if (oldFilter != null) {
            // Make it the first
            filtersHistory.remove(oldFilter);
            filtersHistory.addFirst(oldFilter);
        } else {
            var newFilter = new QMQueryFilter(
                getActiveSourceQueryNormalized(false),
                whereCondition,
                null,
                Instant.now(),
                1
            );
            filtersHistory.addFirst(newFilter);
            try {
                DBCExecutionContext context = viewer.getExecutionContext();
                if (context != null) {
                    viewer.getFilterManager().saveQueryFilterValue(context, newFilter);
                }
            } catch (Throwable e) {
                log.debug("Error saving filter", e);
            }
        }

        setFilterValue(whereCondition);
    }

    Control getEditControl() {
        return filtersText;
    }

    void setFilterValue(@NotNull String whereCondition) {
        if (whereCondition.isBlank()) {
            setQueryFilter(null);
            return;
        }
        for (QMQueryFilter filter : filtersHistory) {
            if (filter.text().equals(whereCondition)) {
                setQueryFilter(filter);
                return;
            }
        }
    }

    private void setQueryFilter(@Nullable QMQueryFilter filter) {
        if (filter == null) {
            filtersText.setText("");
            return;
        } else if (filtersText.getText().trim().equals(filter.text().trim())) {
            // Same filter is already applied
            return;
        }

        filtersText.setText(filter.text());

        var executionContext = viewer.getExecutionContext();
        if (executionContext != null) {
            try {
                viewer.getFilterManager().useQueryFilter(executionContext, filter);
                filtersHistory.remove(filter);
                filtersHistory.add(new QMQueryFilter(
                    filter.query(),
                    filter.text(),
                    filter.title(),
                    Instant.now(),
                    filter.useCount() + 1
                ));
            } catch (DBException e) {
                log.error("Error updating last used filter mark", e);
            }
        }
    }

    @NotNull
    private Control createObjectPanel(Shell popup) throws PartInitException {
        Composite panel = new Composite(popup, SWT.NONE);
        GridLayout gl = new GridLayout(2, false);
//        gl.marginWidth = 0;
        gl.marginHeight = 0;
//        gl.horizontalSpacing = 0;
        panel.setLayout(gl);

        Label iconLabel = new Label(panel, SWT.NONE);
        DBPImage activeObjectImage = getActiveObjectImage();
        if (activeObjectImage != null) {
            iconLabel.setImage(DBeaverIcons.getImage(activeObjectImage));
        }
        iconLabel.setToolTipText(ResultSetMessages.sql_editor_resultset_filter_panel_label);
        iconLabel.setLayoutData(new GridData(GridData.VERTICAL_ALIGN_BEGINNING));
        iconLabel.setCursor(getDisplay().getSystemCursor(SWT.CURSOR_HAND));
        iconLabel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseUp(MouseEvent e) {
                openEditorForActiveQuery();
            }
        });
        Composite editorPH = new Composite(panel, SWT.NONE);
        editorPH.setLayoutData(new GridData(GridData.FILL_BOTH));
        editorPH.setLayout(new FillLayout());

        try {
            UIServiceSQL serviceSQL = DBWorkbench.getService(UIServiceSQL.class);
            if (serviceSQL != null) {
                Object sqlPanel = serviceSQL.createSQLPanel(viewer.getSite(), editorPH, viewer, ResultSetViewer.DEFAULT_QUERY_TEXT, false, viewer.getActiveQueryText());
                if (sqlPanel instanceof TextViewer) {
                    StyledText textWidget = ((TextViewer) sqlPanel).getTextWidget();
                    //textWidget.setAlwaysShowScrollBars(false);

                    panel.setBackground(textWidget.getBackground());

                    return textWidget;
                }
            }

            throw new PartInitException("Cannot create filter panel because SQL service is not available");
        } catch (DBException e) {
            throw new PartInitException("Error creating SQL panel", e);
        }
    }

    private void openEditorForActiveQuery() {
        DBSDataContainer dataContainer = viewer.getDataContainer();
        String editorName;
        if (dataContainer instanceof DBSEntity) {
            editorName = dataContainer.getName();
        } else {
            editorName = "Query";
        }
        UIServiceSQL serviceSQL = DBWorkbench.getService(UIServiceSQL.class);
        if (serviceSQL != null && dataContainer != null && dataContainer.getDataSource() != null) {
            serviceSQL.openSQLConsole(
                dataContainer.getDataSource().getContainer(),
                null, // This is workaround to open new SQL Editor with this dataContainer schema/catalog, not default
                dataContainer,
                editorName,
                viewer.getActiveQueryText());
        }
    }

    @Override
    public IContentProposal[] getProposals(String contents, int position) {
        if (!viewer.getPreferenceStore().getBoolean(ResultSetPreferences.RESULT_SET_FILTER_AUTO_COMPLETE_PROPOSIAL)) {
            return null;
        }
        SQLSyntaxManager syntaxManager = new SQLSyntaxManager();
        DBPDataSource dataSource = viewer.getDataSource();
        if (dataSource != null) {
            syntaxManager.init(dataSource.getSQLDialect(), dataSource.getContainer().getPreferenceStore());
        }
        SQLWordPartDetector wordDetector = new SQLWordPartDetector(new Document(contents), syntaxManager, position);
        final List<IContentProposal> proposals = new ArrayList<>();

        String attrName = wordDetector.getFullWord().toLowerCase(Locale.ENGLISH);

        final DBRRunnableWithProgress reader = monitor -> {
            DBDAttributeBinding[] attributes = viewer.getModel().getAttributes();
            for (DBDAttributeBinding attribute : attributes) {
                if (attribute.isCustom()) {
                    continue;
                }
                final String name = DBUtils.getUnQuotedIdentifier(attribute.getDataSource(), attribute.getName());
                if (CommonUtils.isEmpty(attrName) || name.toLowerCase(Locale.ENGLISH).startsWith(attrName)) {
                    final String content = DBUtils.getQuotedIdentifier(attribute) + " ";
                    proposals.add(
                        new ContentProposalExt(
                            content,
                            attribute.getName(),
                            DBInfoUtils.makeObjectDescription(monitor, attribute.getAttribute(), false),
                            content.length(),
                            DBValueFormatting.getObjectImage(attribute)));
                }
            }
        };
        SystemJob searchJob = new SystemJob("Extract attribute proposals", reader);
        searchJob.schedule();
        UIUtils.waitJobCompletion(searchJob);

        String[] filterKeywords = {
            SQLConstants.KEYWORD_AND,
            SQLConstants.KEYWORD_OR,
            SQLConstants.KEYWORD_IS,
            SQLConstants.KEYWORD_NOT,
            SQLConstants.KEYWORD_NULL,
            SQLConstants.KEYWORD_BETWEEN,
            SQLConstants.KEYWORD_LIKE};

        for (String kw : filterKeywords) {
            if (attrName.isEmpty() || kw.startsWith(attrName.toUpperCase())) {
                if (dataSource != null) {
                    kw = dataSource.getSQLDialect().storesUnquotedCase().transform(kw);
                }
                proposals.add(new ContentProposal(kw + " ", kw + ": SQL expression keyword"));
            }
        }

        return proposals.toArray(new IContentProposal[0]);
    }

    @Override
    public <T> T getAdapter(@NotNull Class<T> adapter) {
        if (adapter == IUndoManager.class) {
            return adapter.cast(filtersTextViewer.getUndoManager());
        }
        return null;
    }

    private class FilterPanel extends Canvas implements ICSSBackgroundMimicControl {
        protected boolean hover = false;
        FilterPanel(Composite parent, int style) {
            super(parent, style | SWT.DOUBLE_BUFFERED);

            GridData gd = new GridData(GridData.VERTICAL_ALIGN_BEGINNING | GridData.FILL_VERTICAL);
            setLayoutData(gd);
            addPaintListener(e -> {
                e.gc.setBackground(filtersText.getBackground());
                e.gc.fillRectangle(e.x, e.y, e.width, e.height);
                paintPanel(e);
            });
            trackHover(this);
        }

        protected final void trackHover(@NotNull Control control) {
            control.addListener(SWT.MouseEnter, this::updateHover);
            control.addListener(SWT.MouseMove, this::updateHover);
            control.addListener(SWT.MouseExit, this::updateHover);
        }

        protected void updateHover(@NotNull Event event) {
            boolean hovered = event.type != SWT.MouseExit;
            if (hover != hovered) {
                hover = hovered;
                redraw();
            }
        }

        @NotNull
        @Override
        public Control getOriginWidget() {
            // CSS can run while the companion panels are constructed, before the text control exists.
            return filtersText == null ? ResultSetFilterPanel.this : filtersText;
        }

        protected void paintPanel(PaintEvent e) {

        }

    }

    private class ActiveObjectPanel extends FilterPanel {
        static final int MIN_INFO_PANEL_WIDTH = 300;
        static final int MIN_INFO_PANEL_HEIGHT = 100;
        static final int MAX_INFO_PANEL_HEIGHT = 400;
        private Shell popup;
        private final boolean compactMode;

        ActiveObjectPanel(@NotNull Composite addressBar, boolean compactMode) {
            super(addressBar, SWT.NO_FOCUS);
            this.compactMode = compactMode;
            trackHover(addressBar);
            addListener(SWT.Resize, event -> {
                if (hover) {
                    addressBar.redraw();
                }
            });
            setToolTipText(ResultSetMessages.sql_editor_resultset_filter_panel_btn_open_console);
            //setLayoutData(new GridData(GridData.FILL_BOTH));

            addMouseListener(MouseListener.mouseUpAdapter(e -> {
                if (e.button == 1 && getClientArea().contains(e.x, e.y)) {
                    showObjectInfoPopup(e);
                }
            }));
        }

        @Override
        protected void updateHover(@NotNull Event event) {
            Point cursor = getDisplay().map((Control) event.widget, filterComposite, event.x, event.y);
            boolean hovered = filterComposite.getClientArea().contains(cursor) && cursor.x < getQueryDividerX();
            if (hover != hovered) {
                hover = hovered;
                redraw();
                filterComposite.redraw();
                if (querySash != null) {
                    querySash.redraw();
                }
            }
        }

        private void showObjectInfoPopup(@NotNull MouseEvent e) {
            if (popup != null) {
                popup.dispose();
            }

            if ((e.stateMask & SWT.CTRL) != 0) {
                openEditorForActiveQuery();
                return;
            }

            popup = new Shell(getShell(), SWT.ON_TOP | SWT.RESIZE);
            popup.setLayout(new FillLayout());
            Control editControl;
            try {
                editControl = createObjectPanel(popup);
            } catch (PartInitException e1) {
                DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_object_info_title, ResultSetMessages.error_object_info_message, e1);
                popup.dispose();
                return;
            }

            Point controlRect = editControl.computeSize(-1, -1);

            Rectangle parentRect = getDisplay().map(activeObjectPanel, null, getBounds());
            Rectangle displayRect = getMonitor().getClientArea();
            int width = Math.min(filterComposite.getSize().x, Math.max(MIN_INFO_PANEL_WIDTH, controlRect.x + 30));
            int height = Math.min(MAX_INFO_PANEL_HEIGHT, Math.max(MIN_INFO_PANEL_HEIGHT, controlRect.y + 30));
            int x = parentRect.x + e.x + 1;
            int y = parentRect.y + e.y + 1;
            if (y + height > displayRect.y + displayRect.height) {
                y = parentRect.y - height;
            }
            popup.setBounds(x, y, width, height);
            popup.setVisible(true);
            editControl.setFocus();

            editControl.addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    popup.dispose();
                }
            });
        }

        @Override
        public Point computeSize(int wHint, int hHint, boolean changed) {
            int maxWidth = 0;
            for (Control control = viewer.getControl().getParent(); maxWidth == 0 && control != null; control = control.getParent()) {
                maxWidth = control.getSize().x / 4;
            }
            GC sizingGC = new GC(this);
            sizingGC.setFont(BaseThemeSettings.instance.baseFont);
            Point textSize = sizingGC.textExtent(activeDisplayName);

            int maxTextLength = compactMode ? 16 : 24;

            int maxFilterTextWidth = sizingGC.textExtent("X".repeat(maxTextLength)).x;
            sizingGC.dispose();
            DBPImage activeObjectImage = getActiveObjectImage();
            if (activeObjectImage != null) {
                Image image = DBeaverIcons.getImage(activeObjectImage);
                textSize.x += image.getBounds().width + 4;
            }
            if (textSize.x < maxFilterTextWidth) {
                maxFilterTextWidth = textSize.x;
            }
            int padding = 3 + (compactMode ? QUERY_DIVIDER_WIDTH : 0);
            return new Point(
                wHint == SWT.DEFAULT ? Math.max(maxFilterTextWidth, Math.min(textSize.x + padding, maxWidth)) : wHint,
                filterExpanded ? filtersText.getSize().y : Math.min(textSize.y + 6, MIN_FILTER_TEXT_HEIGHT));
        }

        @Override
        protected void paintPanel(@NotNull PaintEvent e) {
            Point size = getSize();
            int textWidth = size.x - (compactMode ? QUERY_DIVIDER_WIDTH : 0);
            int divider = textWidth + QUERY_DIVIDER_WIDTH / 2;
            e.gc.setFont(BaseThemeSettings.instance.baseFont);
            if (hover) {
                e.gc.setBackground(getQueryHoverColor());
                e.gc.fillRectangle(0, 0, compactMode ? divider : textWidth, size.y);
            }
            if (compactMode) {
                paintDivider(e.gc, divider, size.y);
            }

            e.gc.setForeground(ResultSetThemeSettings.instance.dataPanelForegroundColor);
            e.gc.setClipping(0, 0, textWidth - 1, size.y);

            int textOffset = 2;
            DBPImage activeObjectImage = getActiveObjectImage();
            if (activeObjectImage != null) {
                Image icon = DBeaverIcons.getImage(activeObjectImage);
                Rectangle iconBounds = icon.getBounds();
                e.gc.drawImage(icon, 2, (size.y - iconBounds.height) / 2);
                textOffset += iconBounds.width + 2;
            }
            int textHeight = e.gc.getFontMetrics().getHeight();
            e.gc.drawText(activeDisplayName, textOffset, (size.y - textHeight) / 2, true);
            e.gc.setClipping((Rectangle) null);
        }
    }

    private class HistoryPanel extends FilterPanel {

        private final Image dropImageE, dropImageD;
        private TableItem hoverItem;
        private Shell popup;

        HistoryPanel(Composite addressBar) {
            super(addressBar, SWT.NONE);
            setToolTipText(ResultSetMessages.filter_panel_filters_history_text);
            dropImageE = DBeaverIcons.getImage(UIIcon.DROP_DOWN);
            dropImageD = new Image(dropImageE.getDevice(), dropImageE, SWT.IMAGE_GRAY);

            GridData gd = new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING | GridData.FILL_VERTICAL);
            gd.heightHint = MIN_FILTER_TEXT_HEIGHT;
            gd.widthHint = dropImageE.getBounds().width + 6;
            setLayoutData(gd);

            addDisposeListener(e -> UIUtils.dispose(dropImageD));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseUp(MouseEvent e) {
                    showFilterHistoryPopup();
                }
            });
        }

        @Override
        protected void paintPanel(@NotNull PaintEvent e) {
            paintDivider(e.gc, 2, getSize().y);
            e.gc.drawImage(hover ? dropImageE : dropImageD, 4, 2);
        }

        private void showFilterHistoryPopup() {
            if (popup != null && !popup.isDisposed()) {
                closeHistoryPopup();
                return;
            }

            popup = new Shell(getShell(), SWT.NO_TRIM);
            popup.setLayout(new FillLayout());

            Composite composite = new Composite(popup, SWT.NONE);
            GridLayoutFactory.fillDefaults().margins(2, 2).applyTo(composite);
            new CompositeBorderPainter(composite);

            String query = getActiveSourceQueryNormalized(false);
            if (filtersHistory.isEmpty()) {
                loadFiltersHistory(query);
            }

            Table editControl = createFilterHistoryPanel(composite, filtersHistory);

            var context = viewer.getExecutionContext();
            if (viewer.getFilterManager().isPersistent() && context != null && editControl.getItemCount() > 0) {
                var manageButton = new Button(composite, SWT.PUSH);
                manageButton.setLayoutData(new GridData(GridData.HORIZONTAL_ALIGN_END));
                manageButton.setText(ResultSetMessages.filter_panel_manage_filters);
                editControl.addKeyListener(KeyListener.keyPressedAdapter(e -> {
                    if (e.keyCode == SWT.ARROW_DOWN && editControl.getSelectionIndex() == editControl.getItemCount() - 1) {
                        e.doit = false;
                        manageButton.setFocus();
                    }
                }));
                editControl.addTraverseListener(e -> {
                    if (e.detail == SWT.TRAVERSE_TAB_NEXT || e.detail == SWT.TRAVERSE_TAB_PREVIOUS) {
                        e.doit = false;
                        manageButton.setFocus();
                    }
                });
                manageButton.addTraverseListener(e -> {
                    if (e.detail == SWT.TRAVERSE_ARROW_NEXT || e.detail == SWT.TRAVERSE_ARROW_PREVIOUS) {
                        e.doit = false;
                    } else if (e.detail == SWT.TRAVERSE_TAB_NEXT || e.detail == SWT.TRAVERSE_TAB_PREVIOUS) {
                        e.doit = false;
                        editControl.setSelection(e.detail == SWT.TRAVERSE_TAB_NEXT ? 0 : editControl.getItemCount() - 1);
                        editControl.showSelection();
                        editControl.setFocus();
                    }
                });
                manageButton.addKeyListener(KeyListener.keyPressedAdapter(e -> {
                    if (e.keyCode == SWT.ARROW_DOWN || e.keyCode == SWT.ARROW_UP) {
                        e.doit = false;
                        editControl.setSelection(e.keyCode == SWT.ARROW_DOWN ? 0 : editControl.getItemCount() - 1);
                        editControl.showSelection();
                        editControl.setFocus();
                    }
                }));
                manageButton.addSelectionListener(SelectionListener.widgetSelectedAdapter(e -> {
                    closeHistoryPopup();

                    var dialog = new ResultSetFilterDialog(
                        getShell(),
                        context,
                        filtersHistory,
                        viewer.getFilterManager(),
                        query
                    );
                    if (dialog.open() == IDialogConstants.OK_ID) {
                        // Reload filters to reflect possible changes in the dialog
                        loadFiltersHistory(query);

                        var filter = dialog.getSelectedFilter();
                        if (filter == null) {
                            // Did the user delete the current filter?
                            filter = filtersHistory.stream()
                                .filter(f -> f.text().equals(filtersText.getText()))
                                .findFirst().orElse(null);
                        }
                        setQueryFilter(filter);
                        setCustomDataFilter();
                    }
                }));
                UIUtils.asyncExec(() -> composite.setBackground(editControl.getBackground()));
            }

            UIUtils.applyMainFont(composite);
            Point parentRect = getDisplay().map(filtersText, null, new Point(0, 0));
            Rectangle displayRect = getMonitor().getClientArea();

            int x = parentRect.x;
            int width = filtersText.getSize().x + historyPanel.getSize().x;
            if (filterExpandPanel != null) {
                int w = filterExpandPanel.getSize().x;
                x -= w;
                width += w;
            }
            if (executePanel != null) {
                width += executePanel.getSize().x;
            }
            int height = editControl.getItemCount() <= 0 ? editControl.getItemHeight() :
                Math.min(MAX_HISTORY_PANEL_HEIGHT, popup.computeSize(SWT.DEFAULT, SWT.DEFAULT).y);
            int y = parentRect.y + getSize().y;
            if (y + height > displayRect.y + displayRect.height) {
                y = parentRect.y - height;
            }
            popup.setBounds(x, y, width, height);
            int tableWidth = editControl.getSize().x - editControl.getBorderWidth() * 2;
            final ScrollBar vsb = editControl.getVerticalBar();
            if (vsb != null) {
                tableWidth -= vsb.getSize().x;
            }
            int queryWidth = (int) (tableWidth * 0.7f) - 2;
            int titleWidth = tableWidth - queryWidth - 2;
            editControl.getColumn(0).setWidth(queryWidth);
            editControl.getColumn(1).setWidth(titleWidth);

            var onFocusLost = FocusListener.focusLostAdapter(e -> UIUtils.asyncExec(() -> {
                if (popup == null || popup.isDisposed()) {
                    return;
                }
                var focusControl = popup.getDisplay().getFocusControl();
                if (focusControl != null && !UIUtils.isParent(popup, focusControl)) {
                    // Do not nullify it to avoid double-opening of popup
                    // when user click on button and popup is already visible
                    popup.dispose();
                }
            }));
            Control[] compChildren = composite.getChildren();
            for (Control child : compChildren) {
                child.addFocusListener(onFocusLost);
            }

            popup.setVisible(true);
            if (editControl.getItemCount() > 0) {
                editControl.setSelection(0);
            }
            editControl.setFocus();
        }

        private void closeHistoryPopup() {
            if (popup != null) {
                popup.dispose();
                popup = null;
            }
        }

        @NotNull
        private Table createFilterHistoryPanel(@NotNull Composite popup, @NotNull List<QMQueryFilter> filters) {
            var historyViewer = new TableViewer(popup, SWT.FULL_SELECTION | SWT.SINGLE);
            historyViewer.setContentProvider(new ListContentProvider());

            var historyTable = historyViewer.getTable();
            GridData gd = new GridData(SWT.FILL, SWT.FILL, true, true);
            historyTable.setLayoutData(gd);

            var filterTextColumn = new TableViewerColumn(historyViewer, SWT.LEFT);
            filterTextColumn.setLabelProvider(new StyledCellLabelProvider() {
                @Override
                public void update(@NotNull ViewerCell cell) {
                    cell.setText(((QMQueryFilter) cell.getElement()).text());
                }
            });

            var filterTitleColumn = new TableViewerColumn(historyViewer, SWT.RIGHT);
            filterTitleColumn.setLabelProvider(new StyledCellLabelProvider() {
                @Override
                public void update(@NotNull ViewerCell cell) {
                    cell.setText(((QMQueryFilter) cell.getElement()).title());
                    cell.setForeground(NavigatorThemeSettings.instance.hintColor);
                }
            });

            var currentFilterText = filtersText.getText();
            var entries = filters.stream()
                .filter(f -> !f.text().equals(currentFilterText))
                .toList();

            historyViewer.setInput(entries);

            historyTable.addKeyListener(KeyListener.keyPressedAdapter(e -> {
                final int selectionIndex = historyTable.getSelectionIndex();
                TableItem item = selectionIndex == -1 ? null : historyTable.getItem(selectionIndex);
                if (item != null && !item.isDisposed()) {
                    switch (e.keyCode) {
                        case SWT.CR, SWT.SPACE -> {
                            final String newFilter = item.getText();
                            closeHistoryPopup();
                            setFilterValue(newFilter);
                            setCustomDataFilter();
                        }
                        case SWT.ARROW_UP -> {
                            if (historyTable.getSelectionIndex() <= 0) {
                                closeHistoryPopup();
                            }
                        }
                    }
                }
            }));
            historyTable.addMouseTrackListener(MouseTrackListener.mouseExitAdapter(e -> hoverItem = null));
            historyTable.addMouseMoveListener(e -> hoverItem = historyTable.getItem(new Point(e.x, e.y)));
            historyTable.addMouseListener(MouseListener.mouseDownAdapter(e -> {
                if (hoverItem != null) {
                    final String newFilter = hoverItem.getText();
                    closeHistoryPopup();
                    setFilterValue(newFilter);
                    setCustomDataFilter();
                }
            }));

            return historyTable;
        }

    }

    private class FilterExpandPanel extends FilterPanel {

        private final Image enabledImageExpand, disabledImageExpand;
        private final Image enabledImageCollapse, disabledImageCollapse;

        FilterExpandPanel(Composite addressBar) {
            super(addressBar, SWT.NO_FOCUS);
            setToolTipText(ResultSetMessages.filter_panel_expand_panel_text);
            enabledImageExpand = DBeaverIcons.getImage(UIIcon.FIT_WINDOW);
            disabledImageExpand = new Image(enabledImageExpand.getDevice(), enabledImageExpand, SWT.IMAGE_GRAY);
            enabledImageCollapse = DBeaverIcons.getImage(UIIcon.ORIGINAL_SIZE);
            disabledImageCollapse = new Image(enabledImageCollapse.getDevice(), enabledImageCollapse, SWT.IMAGE_GRAY);
            addDisposeListener(e -> {
                UIUtils.dispose(disabledImageExpand);
                UIUtils.dispose(disabledImageCollapse);
            });
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseUp(MouseEvent e) {
                    togglePanelExpand();
                }
            });

            GridData gd = new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING | GridData.FILL_VERTICAL);
            gd.heightHint = MIN_FILTER_TEXT_HEIGHT;
            gd.widthHint = enabledImageExpand.getBounds().width + 4;
            setLayoutData(gd);
        }

        @Override
        protected void paintPanel(@NotNull PaintEvent e) {
            // During a sash drag the paint event may cover only a strip of the button.
            if (hover) {
                e.gc.drawImage(filterExpanded ? enabledImageCollapse : enabledImageExpand, 0, 2);
            } else {
                e.gc.drawImage(filterExpanded ? disabledImageCollapse : disabledImageExpand, 0, 2);
            }
        }
    }

    private void togglePanelExpand() {
        filterExpanded = !filterExpanded;

        GridData gd = (GridData) filtersText.getLayoutData();
        gd.heightHint = filtersText.getLineHeight() * (filterExpanded ? 5 : 1);
        filtersText.redraw();
        if (viewer.isEmbedded()) {
            filtersText.requestLayout();
        } else {
            this.getParent().getParent().layout(true);
        }
    }

    private abstract class ToolItemPanel extends FilterPanel {

        private final Image enabledImage, disabledImage;
        private final int style;

        protected ToolItemPanel(Composite addressBar, DBPImage image, String toolTip, int style) {
            super(addressBar, SWT.NONE);
            this.style = style;
            setToolTipText(toolTip);
            enabledImage = DBeaverIcons.getImage(image);
            disabledImage = new Image(enabledImage.getDevice(), enabledImage, SWT.IMAGE_GRAY);
            addDisposeListener(e -> UIUtils.dispose(disabledImage));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseUp(MouseEvent e) {
                    if (executeAction(e)) {
                        redraw();
                    }
                }
            });

            GridData gd = new GridData(GridData.HORIZONTAL_ALIGN_BEGINNING | GridData.FILL_VERTICAL);
            gd.heightHint = MIN_FILTER_TEXT_HEIGHT;
            gd.widthHint = 4 + enabledImage.getBounds().width;
            if ((this.style & SWT.LEFT) == SWT.LEFT) gd.widthHint += 4;
            if ((this.style & SWT.RIGHT) == SWT.RIGHT) gd.widthHint += 4;
            setLayoutData(gd);
        }

        @Override
        protected void paintPanel(@NotNull PaintEvent e) {
            int x = 0;
            if ((this.style & SWT.LEFT) == SWT.LEFT) {
                x += 4;
                paintDivider(e.gc, x, getSize().y);
                x += 6;
            }
            if (viewer.isRefreshInProgress()) {
                e.gc.drawImage(DBeaverIcons.getImage(UIIcon.CLOSE), x, 2);
            } else if (isItemEnabled()) {
                e.gc.drawImage(enabledImage, x, 2);
            } else {
                e.gc.drawImage(disabledImage, x, 2);
            }
            if ((this.style & SWT.RIGHT) == SWT.RIGHT) {
                x += enabledImage.getBounds().width + 4;
                paintDivider(e.gc, x, getSize().y);
            }
        }

        protected abstract boolean isItemEnabled();

        protected abstract boolean executeAction(MouseEvent e);

    }

    private class RefreshPanel extends ToolItemPanel {

        RefreshPanel(Composite addressBar) {
            super(addressBar, UIIcon.REFRESH, ResultSetMessages.controls_resultset_viewer_action_refresh, SWT.RIGHT);
        }

        @Override
        protected boolean isItemEnabled() {
            return !viewer.isRefreshInProgress();
        }

        @Override
        protected boolean executeAction(MouseEvent e) {
            if (isItemEnabled()) {
                viewer.refreshData(null);
                return true;
            }
            return false;
        }
    }

    private class ExecutePanel extends ToolItemPanel {

        ExecutePanel(Composite addressBar) {
            super(addressBar, UIIcon.SQL_EXECUTE, ResultSetMessages.sql_editor_resultset_filter_panel_btn_apply, SWT.NONE);
        }

        @Override
        protected boolean isItemEnabled() {
            if (viewer.isRefreshInProgress() && isEnabled()) {
                return false;
            }
            DBCExecutionContext context = viewer.getExecutionContext();
            if (context == null) {
                return false;
            }
            StringBuilder currentCondition = new StringBuilder();
            try {
                SQLUtils.appendConditionString(
                    viewer.getModel().getDataFilter(),
                    context.getDataSource(),
                    null,
                    currentCondition,
                    true
                );
            } catch (DBException e) {
                log.error(e);
                return false;
            }
            return !currentCondition.toString().trim().equals(filtersText.getText().trim());
        }

        @Override
        protected boolean executeAction(MouseEvent e) {
            if (isItemEnabled()) {
                setCustomDataFilter();
                return true;
            }
            return false;
        }
    }

    private class HistoryMenuListener extends SelectionAdapter {
        private final ToolItem dropdown;
        private final boolean back;
        HistoryMenuListener(ToolItem item, boolean back) {
            this.dropdown = item;
            this.back = back;
        }

        @Override
        public void widgetSelected(SelectionEvent e) {
            int historyPosition = viewer.getHistoryPosition();
            List<ResultSetViewer.HistoryStateItem> stateHistory = viewer.getStateHistory();
            if (e.detail == SWT.ARROW) {
                ToolItem item = (ToolItem) e.widget;
                Rectangle rect = item.getBounds();
                Point pt = item.getParent().toDisplay(new Point(rect.x, rect.y));

                if (historyMenu != null) {
                    historyMenu.dispose();
                }
                historyMenu = new Menu(dropdown.getParent().getShell());
                for (int i = historyPosition + (back ? -1 : 1); i >= 0 && i < stateHistory.size(); i += back ? -1 : 1) {
                    MenuItem mi = new MenuItem(historyMenu, SWT.NONE);
                    ResultSetViewer.HistoryStateItem state = stateHistory.get(i);
                    mi.setText(state.describeState());
                    final int statePosition = i;
                    mi.addSelectionListener(SelectionListener.widgetSelectedAdapter(event -> viewer.navigateHistory(statePosition)));
                }
                historyMenu.setLocation(pt.x, pt.y + rect.height);
                historyMenu.setVisible(true);
            } else {
                int newPosition = back ? historyPosition - 1 : historyPosition + 1;
                viewer.navigateHistory(newPosition);
            }
        }
    }

    private abstract static class AbstractDropDownListener extends SelectionAdapter {
        private Menu ddMenu;
        private MenuManager menuManager;

        @Override
        public void widgetSelected(SelectionEvent e) {
            if (e.detail == SWT.ARROW) {
                ToolItem item = (ToolItem) e.widget;
                {
                    if (menuManager == null) {
                        menuManager = new MenuManager();
                        item.addDisposeListener(e1 -> menuManager.dispose());
                    } else {
                        menuManager.removeAll();
                    }

                    fillDropDownMenu(menuManager);

                    if (ddMenu == null) {
                        ddMenu = menuManager.createContextMenu(item.getParent().getShell());
                    } else {
                        menuManager.update();
                    }
                }
                Rectangle rect = item.getBounds();
                Point pt = item.getParent().toDisplay(new Point(rect.x, rect.y));
                ddMenu.setLocation(pt.x, pt.y + rect.height);
                ddMenu.setVisible(true);
            } else {
                executeDefaultAction();
            }
        }

        protected abstract void fillDropDownMenu(MenuManager menuManager);

        protected abstract void executeDefaultAction();
    }

    private class EraseItemListener extends AbstractDropDownListener {
        @Override
        protected void fillDropDownMenu(MenuManager menuManager) {
            menuManager.add(ActionUtils.makeCommandContribution(viewer.getSite(), IResultSetCommands.CMD_FILTER_CLEAR_SETTING));
            if (viewer.getDataFilter().hasHiddenAttributes()) {
                menuManager.add(ActionUtils.makeCommandContribution(
                    viewer.getSite(),
                    SpreadsheetCommandHandler.CMD_SHOW_COLUMNS,
                    ResultSetMessages.controls_resultset_viewer_show_hidden_columns,
                    null));
            }
            if (viewer.hasColorOverrides()) {
                menuManager.add(new ResetAllColorAction(viewer));
            }
            if (viewer.hasColumnTransformers()) {
                menuManager.add(new FilterResetAllTransformersAction(viewer));
            }
            if (viewer.getDataFilter().hasPinnedAttributes()) {
                menuManager.add(new FilterResetAllPinsAction(viewer));
            }
            if (menuManager.getSize() > 1) {
                menuManager.add(new FilterResetAllSettingsAction(viewer));
            }
        }

        @Override
        protected void executeDefaultAction() {
            viewer.clearDataFilter(true);
        }
    }

    private class CustomFilterListener extends AbstractDropDownListener {
        private final boolean showHistoryItems;

        public CustomFilterListener(boolean showHistoryItems) {
            this.showHistoryItems = showHistoryItems;
        }

        @Override
        protected void fillDropDownMenu(MenuManager menuManager) {
            menuManager.add(ActionUtils.makeCommandContribution(
                viewer.getSite(), IResultSetCommands.CMD_FILTER_EDIT_SETTINGS));
            if (viewer.getDataContainer() instanceof DBSEntity) {
                menuManager.add(ActionUtils.makeCommandContribution(
                    viewer.getSite(), IResultSetCommands.CMD_FILTER_SAVE_SETTING));
                menuManager.add(ActionUtils.makeCommandContribution(
                    viewer.getSite(), IResultSetCommands.CMD_FILTER_RESET_SETTING));
            }

            if (showHistoryItems) {
                menuManager.add(new Separator());
                menuManager.add(ActionUtils.makeCommandContribution(
                    viewer.getSite(),
                    IWorkbenchCommandConstants.NAVIGATE_BACKWARD_HISTORY
                ));
                menuManager.add(ActionUtils.makeCommandContribution(
                    viewer.getSite(),
                    IWorkbenchCommandConstants.NAVIGATE_FORWARD_HISTORY
                ));
                menuManager.add(ActionUtils.makeCommandContribution(
                    viewer.getSite(),
                    IResultSetCommands.CMD_FILTER_CLEAR_SETTING
                ));
            }
        }

        @Override
        protected void executeDefaultAction() {
            viewer.showFilterSettingsDialog();
        }
    }

}
