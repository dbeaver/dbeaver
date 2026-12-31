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
package org.jkiss.dbeaver.ui.ai.chat.controls;

import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.jface.bindings.keys.KeyStroke;
import org.eclipse.jface.layout.GridLayoutFactory;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.SWT;
import org.eclipse.swt.accessibility.AccessibleAdapter;
import org.eclipse.swt.accessibility.AccessibleEvent;
import org.eclipse.swt.custom.StyledText;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.FileTransfer;
import org.eclipse.swt.dnd.ImageTransfer;
import org.eclipse.swt.events.KeyAdapter;
import org.eclipse.swt.events.KeyEvent;
import org.eclipse.swt.events.VerifyEvent;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.graphics.GC;
import org.eclipse.swt.graphics.ImageData;
import org.eclipse.swt.graphics.Rectangle;
import org.eclipse.swt.graphics.TextLayout;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Event;
import org.eclipse.ui.IWorkbenchPartSite;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.ai.AIChatConversation;
import org.jkiss.dbeaver.model.ai.AIChatListener;
import org.jkiss.dbeaver.model.ai.AIChatMessage;
import org.jkiss.dbeaver.model.ai.AIImageAttachment;
import org.jkiss.dbeaver.model.ai.AIMessageType;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.*;
import org.jkiss.dbeaver.ui.ai.chat.AIChatController;
import org.jkiss.dbeaver.ui.ai.chat.internal.AIChatMessagesUI;
import org.jkiss.dbeaver.ui.editors.TextEditorUtils;
import org.jkiss.utils.CommonUtils;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class PromptComposite extends Composite {

    private static final int BUTTON_SIZE = 30;
    private static final int CORNER_ARC = 20;
    private static final int BACKGROUND_TINT_PERCENT = 3;
    private static final int MIN_LINES = 2;
    private static final int MAX_LINES = 10;

    private final AIChatControl chat;
    private final StyledText promptText;
    private final TextLayout promptHint;
    private final AIChatButton sendButton;
    private final AIChatButton attachButton;
    private final ProfileModelComposite selectors;
    private final AIImageAttachmentsComposite imageAttachments;
    private boolean cancelMode;
    private final List<AIImageAttachment> images = new ArrayList<>();
    private final Map<UUID, Draft> drafts = new HashMap<>();
    private UUID draftConversationId;
    private final Map<UUID, Integer> loadingImages = new HashMap<>();

    public PromptComposite(@NotNull AIChatControl chat, @NotNull Composite parent) {
        super(parent, SWT.DOUBLE_BUFFERED);
        this.chat = chat;
        setBackgroundMode(SWT.INHERIT_FORCE);
        draftConversationId = chat.getActiveConversation().getId();

        final IWorkbenchPartSite site = chat.getController().getSite();

        chat.getChatSession().addListener(new AIChatListener() {
            @Override
            public void conversationChanged(@NotNull AIChatConversation conversation) {
                UIUtils.asyncExec(() -> {
                    restoreDraft(conversation.getId());
                });
            }

            @Override
            public void conversationRemoved(@NotNull AIChatConversation conversation) {
                UIUtils.asyncExec(() -> discardDraft(conversation.getId()));
            }

            @Override
            public void busyChanged(boolean busy) {
                if (chat.isDisposed()) {
                    return;
                }
                UIUtils.asyncExec(() -> {
                    if (isDisposed()) {
                        return;
                    }
                    imageAttachments.setEnabled(!busy);
                    attachButton.setEnabled(!busy);

                    if (!busy) {
                        cancelMode = false;
                        sendButton.setActionName(getSendButtonToolTip(), AIChatMessagesUI.ai_chat_send_button_tip);
                        updateSendButton();
                        if (getShell() == getDisplay().getActiveShell() && site.getPage().getActivePart() == site.getPart()) {
                            setFocusOnPrompt();
                        }
                    } else {
                        sendButton.setEnabled(false);
                        new AbstractUIJob("Enable AI cancellation") {
                            @NotNull
                            @Override
                            protected IStatus runInUIThread(@NotNull DBRProgressMonitor monitor) {
                                if (!isDisposed() && chat.getActiveConversation().isActive()) {
                                    cancelMode = true;
                                    String cancel = AIChatMessagesUI.ai_chat_cancel_button_tip;
                                    sendButton.setActionName(cancel, cancel);
                                    sendButton.setEnabled(true);
                                }
                                return Status.OK_STATUS;
                            }
                        }.schedule(250);
                    }
                });
            }
        });

        setLayout(GridLayoutFactory.fillDefaults().margins(8, 8).spacing(6, 8).numColumns(3).create());
        WebViewMessageList messageList = chat.getMessageList();
        imageAttachments = new AIImageAttachmentsComposite(
            this,
            messageList == null ? null : messageList.getThumbnailBrowser(),
            index -> {
                if (!chat.getChatSession().isBusy()) {
                    images.remove(index);
                    refreshImages();
                }
            }
        );
        GridData attachmentData = new GridData(SWT.FILL, SWT.TOP, true, false, 3, 1);
        attachmentData.exclude = true;
        imageAttachments.setLayoutData(attachmentData);
        imageAttachments.setVisible(false);

        promptText = new AIPromptStyledText(this, this::pasteImages);
        GridData textData = new GridData(SWT.FILL, SWT.CENTER, true, false, 3, 1);
        textData.widthHint = 0;
        promptText.setLayoutData(textData);
        promptText.setMargins(8, 4, 8, 0);
        promptText.setAlwaysShowScrollBars(false);
        promptText.addListener(SWT.FocusIn, event -> redraw());
        promptText.addListener(SWT.FocusOut, event -> redraw());
        promptText.addKeyListener(new PromptKeyAdapter(chat));
        promptText.addVerifyKeyListener(this::handlePromptEnter);
        chat.enableDragAndDrop(promptText);
        promptText.addTraverseListener(e -> {
            if (e.detail == SWT.TRAVERSE_RETURN) {
                e.doit = false;
            } else if (e.detail == SWT.TRAVERSE_TAB_NEXT || e.detail == SWT.TRAVERSE_TAB_PREVIOUS) {
                e.doit = true;
                if (e.detail == SWT.TRAVERSE_TAB_PREVIOUS) {
                    UIUtils.asyncExec(chat::setFocusOnMessages);
                }
            }
        });
        promptText.getAccessible().addAccessibleListener(new AccessibleAdapter() {
            @Override
            public void getName(@NotNull AccessibleEvent e) {
                e.result = AIChatMessagesUI.ai_chat_a11y_prompt_name;
            }
        });
        TextEditorUtils.enableHostEditorKeyBindingsSupport(site, promptText);
        String sendShortcut = KeyStroke.getInstance(SWT.CR).format();
        String newLineShortcut = KeyStroke.getInstance(SWT.MOD1, SWT.CR).format();
        promptHint = new TextLayout(getDisplay());
        promptHint.setText(NLS.bind(AIChatMessagesUI.ai_chat_prompt_text_hint, sendShortcut, newLineShortcut));
        promptText.addDisposeListener(event -> promptHint.dispose());
        promptText.addListener(SWT.Resize, event -> updatePromptEditorSize());
        promptText.addPaintListener(event -> {
            if (promptText.getCharCount() == 0 && promptText.isEnabled()) {
                event.gc.setForeground(getForeground());
                event.gc.setAlpha(215);
                promptHint.draw(event.gc, promptText.getLeftMargin() + 1, promptText.getTopMargin());
            }
        });

        String shortcut = ActionUtils.findCommandDescription(AIChatController.CMD_ATTACH, site, true);
        String attach = AIChatMessagesUI.ai_chat_attach_button_tip;
        attachButton = new AIChatButton(
            this, CommonUtils.isEmpty(shortcut) ? attach : attach + " (" + shortcut + ")", attach,
            () -> ActionUtils.runCommand(AIChatController.CMD_ATTACH, site)
        );
        attachButton.setLayoutData(new GridData(BUTTON_SIZE, BUTTON_SIZE));
        attachButton.addPaintListener(event -> paintButton(event.gc, attachButton));

        selectors = new ProfileModelComposite(chat, this);
        sendButton = new AIChatButton(this, getSendButtonToolTip(), AIChatMessagesUI.ai_chat_send_button_tip, this::submitPrompt);
        sendButton.setLayoutData(new GridData(BUTTON_SIZE, BUTTON_SIZE));
        sendButton.addPaintListener(event -> paintButton(event.gc, sendButton));
        promptText.addModifyListener(e -> {
            updatePromptEditorSize();
            updateSendButton();
            promptText.redraw();
        });
        updatePromptEditorSize();
        updateSendButton();

        addPaintListener(event -> paintFrame(event.gc));
        addListener(SWT.MouseDown, event -> {
            if (event.button == 1) {
                promptText.setFocus();
            }
        });
        setTabList(new Control[]{promptText, attachButton, sendButton, imageAttachments});
    }

    // Eclipse can restyle the panel after the workbench theme notification.
    @Override
    public void setBackground(@Nullable Color color) {
        super.setBackground(color);
        applyEditorColors();
    }

    @Override
    public void setForeground(@Nullable Color color) {
        super.setForeground(color);
        applyEditorColors();
    }

    void applyEditorColors() {
        if (selectors == null || selectors.isDisposed()) {
            return;
        }
        // Editor preferences can still contain the previous theme while SWT restyles the chat.
        super.setBackground(UIUtils.getSharedColor(UIUtils.blend(
            getForeground().getRGB(), getParent().getBackground().getRGB(), BACKGROUND_TINT_PERCENT)));
        // StyledText uses the system list background instead of SWT background inheritance.
        promptText.setBackground(getBackground());
        promptText.setForeground(getForeground());
        selectors.applyPromptColors();
        Rectangle area = getClientArea();
        redraw(0, 0, area.width, area.height, true);
    }

    private void paintFrame(@NotNull GC gc) {
        Rectangle area = getClientArea();
        gc.setAntialias(SWT.ON);
        gc.setBackground(getParent().getBackground());
        gc.fillRectangle(area);
        gc.setBackground(getBackground());
        gc.fillRoundRectangle(0, 0, area.width, area.height, CORNER_ARC, CORNER_ARC);
        gc.setForeground(getForeground());
        gc.setAlpha(promptText.isFocusControl() ? 130 : 60);
        gc.drawRoundRectangle(0, 0, area.width - 1, area.height - 1, CORNER_ARC, CORNER_ARC);
    }

    private void paintButton(@NotNull GC gc, @NotNull AIChatButton button) {
        final int center = BUTTON_SIZE / 2;
        gc.setAntialias(SWT.ON);
        gc.setLineCap(SWT.CAP_ROUND);
        gc.setLineJoin(SWT.JOIN_ROUND);
        gc.setBackground(getForeground());
        if (button == sendButton) {
            gc.setAlpha(!button.isEnabled() ? 65 : button.isHovered() ? 210 : 255);
            gc.fillRoundRectangle(1, 1, BUTTON_SIZE - 2, BUTTON_SIZE - 2, 12, 12);
            gc.setAlpha(255);
            gc.setForeground(getBackground());
            if (cancelMode) {
                gc.setBackground(getBackground());
                gc.fillRoundRectangle(center - 5, center - 5, 10, 10, 3, 3);
            } else {
                gc.drawPolyline(new int[]{center - 6, center, center, center - 6, center + 6, center});
                gc.drawLine(center, center - 6, center, center + 6);
            }
        } else {
            if (button.isHovered()) {
                gc.setAlpha(25);
                gc.fillRoundRectangle(1, 1, BUTTON_SIZE - 2, BUTTON_SIZE - 2, 12, 12);
            }
            gc.setAlpha(button.isEnabled() ? 190 : 65);
            gc.setForeground(getForeground());
            gc.drawLine(center - 6, center, center + 6, center);
            gc.drawLine(center, center - 6, center, center + 6);
        }
        if (button.isFocusControl()) {
            gc.setAlpha(255);
            gc.setForeground(BaseThemeSettings.instance.colorAccent);
            gc.drawRoundRectangle(0, 0, BUTTON_SIZE - 1, BUTTON_SIZE - 1, 12, 12);
        }
    }

    // A workbench Enter binding can also match Shift+Enter before StyledText receives it.
    private void handlePromptEnter(@NotNull VerifyEvent event) {
        if (event.keyCode != SWT.CR && event.keyCode != SWT.KEYPAD_CR) {
            return;
        }
        if (event.stateMask == 0) {
            event.doit = false;
            chat.sendPrompt();
        } else if (event.stateMask == SWT.MOD1 || event.stateMask == SWT.SHIFT) {
            event.doit = false;
            int start = promptText.getSelectionRange().x;
            String delimiter = promptText.getLineDelimiter();
            promptText.insert(delimiter);
            promptText.setSelection(start + delimiter.length());
        }
    }

    @NotNull
    private String getSendButtonToolTip() {
        String shortcut = ActionUtils.findCommandDescription(
            AIChatController.CMD_SEND_PROMPT,
            chat.getController().getSite(),
            true
        );
        if (CommonUtils.isEmpty(shortcut)) {
            shortcut = KeyStroke.getInstance(SWT.CR).format();
        }
        return AIChatMessagesUI.ai_chat_send_button_tip + " (" + shortcut + ")";
    }

    @NotNull
    public List<AIImageAttachment> getImages() {
        return List.copyOf(images);
    }

    public void addImages(@NotNull List<AIImageAttachment> attachments) {
        if (!chat.getChatSession().isBusy()) {
            addImages(draftConversationId, attachments);
        }
    }

    public void addImages(@NotNull UUID conversationId, @NotNull List<AIImageAttachment> attachments) {
        if (isDisposed()) {
            return;
        }
        if (!chat.getChatSession().hasConversation(conversationId)
            && !conversationId.equals(chat.getActiveConversation().getId())) {
            return;
        }
        boolean currentDraft = conversationId.equals(draftConversationId);
        Draft draft = drafts.getOrDefault(conversationId, new Draft("", List.of()));
        List<AIImageAttachment> targetImages = currentDraft ? images : draft.images();
        List<AIImageAttachment> combined = new ArrayList<>(targetImages);
        combined.addAll(attachments);
        try {
            AIImageAttachment.validateImages(combined);
        } catch (IllegalArgumentException exception) {
            DBWorkbench.getPlatformUI().showError(AIChatMessagesUI.ai_chat_image_error, AIChatMessagesUI.ai_chat_image_limit);
            return;
        }
        if (currentDraft) {
            images.addAll(attachments);
            refreshImages();
            setFocusOnPrompt();
        } else {
            drafts.put(conversationId, new Draft(draft.text(), List.copyOf(combined)));
        }
    }

    public boolean isLoadingImages() {
        return loadingImages.getOrDefault(chat.getActiveConversation().getId(), 0) > 0;
    }

    public void imageLoadingStarted(@NotNull UUID conversationId) {
        if (isDisposed()) {
            return;
        }
        loadingImages.merge(conversationId, 1, Integer::sum);
        updateSendButton();
    }

    public void imageLoadingFinished(@NotNull UUID conversationId) {
        if (isDisposed()) {
            return;
        }
        loadingImages.computeIfPresent(conversationId, (id, count) -> count > 1 ? count - 1 : null);
        updateSendButton();
    }

    private void updateSendButton() {
        if (!chat.getChatSession().isBusy()) {
            sendButton.setEnabled(!isLoadingImages() && (!images.isEmpty() || !promptText.getText().isBlank()));
        }
    }

    private void restoreDraft(@NotNull UUID conversationId) {
        if (isDisposed()) {
            return;
        }
        if (draftConversationId.equals(conversationId)) {
            return;
        }
        if (chat.getChatSession().hasConversation(draftConversationId)) {
            drafts.put(draftConversationId, new Draft(getPromptText(), List.copyOf(images)));
        }
        draftConversationId = conversationId;
        Draft draft = drafts.getOrDefault(draftConversationId, new Draft("", List.of()));
        setPromptText(draft.text());
        images.clear();
        images.addAll(draft.images());
        refreshImages();
    }

    private void discardDraft(@NotNull UUID conversationId) {
        if (isDisposed()) {
            return;
        }
        drafts.remove(conversationId);
        loadingImages.remove(conversationId);
        if (conversationId.equals(draftConversationId)) {
            setPromptText("");
            images.clear();
            refreshImages();
        }
    }

    public void draftSubmitted() {
        if (sendButton.isFocusControl()) {
            promptText.setFocus();
        }
        setPromptText("");
        images.clear();
        drafts.remove(draftConversationId);
        refreshImages();
    }

    private void refreshImages() {
        imageAttachments.setImages(images);
        ((GridData) imageAttachments.getLayoutData()).exclude = images.isEmpty();
        imageAttachments.setVisible(!images.isEmpty());
        updateSendButton();
        getParent().layout(true, true);
    }

    private boolean pasteImages() {
        if (chat.getChatSession().isBusy()) {
            return false;
        }
        Clipboard clipboard = new Clipboard(getDisplay());
        try {
            // finder also offers file icons as clipboard images
            Object files = clipboard.getContents(FileTransfer.getInstance());
            if (files instanceof String[] paths && paths.length > 0) {
                List<Path> imageFiles = java.util.Arrays.stream(paths).map(Path::of).filter(AIChatControl::isImageFile).toList();
                if (!imageFiles.isEmpty()) {
                    chat.attachFiles(imageFiles);
                    return true;
                }
                return false;
            }
            Object png = clipboard.getContents(AIImageClipboardTransfer.INSTANCE);
            if (png instanceof byte[] bytes) {
                chat.attachImage(AIImageAttachment.fromBytes(AIChatMessagesUI.ai_chat_image_clipboard_name, bytes));
                return true;
            }
            Object contents = clipboard.getContents(ImageTransfer.getInstance());
            if (contents instanceof ImageData image) {
                chat.attachImage(image);
                return true;
            }
        } catch (Exception exception) {
            DBWorkbench.getPlatformUI().showError(
                AIChatMessagesUI.ai_chat_image_error, AIChatMessagesUI.ai_chat_image_load_error, exception);
            return true;
        } finally {
            clipboard.dispose();
        }
        return false;
    }

    private record Draft(@NotNull String text, @NotNull List<AIImageAttachment> images) { }

    public void submitPrompt() {
        if (cancelMode && chat.getActiveConversation().isActive()) {
            chat.cancelPrompt();
        } else if (!isLoadingImages()) {
            String text = getPromptText();
            chat.submitPrompt(text);
        }
    }

    void updatePromptEditorSize() {
        int lineHeight = promptText.getLineHeight();
        int contentHeight;
        if (promptText.getCharCount() == 0) {
            int width = promptText.getClientArea().width - promptText.getLeftMargin() - promptText.getRightMargin() - 1;
            promptHint.setWidth(width > 0 ? width : SWT.DEFAULT);
            promptHint.setFont(promptText.getFont());
            contentHeight = promptHint.getBounds().height;
        } else if (promptText.getLineCount() >= MAX_LINES) {
            contentHeight = MAX_LINES * lineHeight;
        } else {
            // Line pixels include soft wraps and are relative to the current scroll position.
            contentHeight = promptText.getLinePixel(promptText.getLineCount()) - promptText.getLinePixel(0);
        }
        int height = Math.clamp(contentHeight, MIN_LINES * lineHeight, MAX_LINES * lineHeight)
            + promptText.getTopMargin() + promptText.getBottomMargin();
        GridData data = (GridData) promptText.getLayoutData();
        if (data.heightHint != height) {
            data.heightHint = height;
            promptText.requestLayout();
        }
    }

    @NotNull
    public String getPromptText() {
        if (promptText.isDisposed()) {
            return "";
        }
        return promptText.getText();
    }

    public void setPromptText(@NotNull String text) {
        if (promptText.isDisposed()) {
            return;
        }
        promptText.setText(text);
        promptText.setCaretOffset(text.length());
        updatePromptEditorSize();
    }

    public boolean setFocusOnPrompt() {
        boolean focused = promptText.setFocus();
        promptText.notifyListeners(SWT.Modify, new Event());
        return focused;
    }

    private class PromptKeyAdapter extends KeyAdapter {
        private final AIChatControl chat;

        public PromptKeyAdapter(@NotNull AIChatControl chat) {
            this.chat = chat;
        }

        @Override
        public void keyPressed(KeyEvent e) {
            if (e.keyCode == SWT.ARROW_UP && promptText.getText().isBlank()) {
                AIChatConversation conversation = chat.getActiveConversation();
                List<AIChatMessage> messages = conversation.getMessages();
                for (int i = messages.size() - 1; i >= 0; i--) {
                    AIChatMessage message = messages.get(i);
                    if (message.message().getRole() == AIMessageType.USER) {
                        String oldPrompt = message.message().getContent();
                        promptText.setText(oldPrompt);
                        promptText.setSelection(oldPrompt.length());
                        break;
                    }
                }

                e.doit = false;
            } else if (e.keyCode == SWT.ESC) {
                // ?
            }
        }
    }

}
