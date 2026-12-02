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
package org.jkiss.dbeaver.ui.data.managers;

import org.eclipse.core.filesystem.EFS;
import org.eclipse.core.filesystem.IFileStore;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.jface.action.Action;
import org.eclipse.jface.action.IContributionManager;
import org.eclipse.osgi.util.NLS;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.ide.IDE;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPMessageType;
import org.jkiss.dbeaver.model.DBValueFormatting;
import org.jkiss.dbeaver.model.data.*;
import org.jkiss.dbeaver.model.data.storage.ExternalContentStorage;
import org.jkiss.dbeaver.model.exec.DBCException;
import org.jkiss.dbeaver.model.preferences.DBPPropertyManager;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.dbeaver.ui.DBeaverIcons;
import org.jkiss.dbeaver.ui.ShellUtils;
import org.jkiss.dbeaver.ui.UIIcon;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.controls.resultset.ResultSetPreferences;
import org.jkiss.dbeaver.ui.controls.resultset.internal.ResultSetMessages;
import org.jkiss.dbeaver.ui.data.IStreamValueEditor;
import org.jkiss.dbeaver.ui.data.IStreamValueEditorPersistent;
import org.jkiss.dbeaver.ui.data.IValueController;
import org.jkiss.dbeaver.ui.data.IValueEditor;
import org.jkiss.dbeaver.ui.data.dialogs.TextViewDialog;
import org.jkiss.dbeaver.ui.data.editors.ContentInlineEditor;
import org.jkiss.dbeaver.ui.data.editors.ContentPanelEditor;
import org.jkiss.dbeaver.ui.data.editors.StringInlineEditor;
import org.jkiss.dbeaver.ui.dialogs.DialogUtils;
import org.jkiss.dbeaver.ui.editors.content.ContentEditor;
import org.jkiss.dbeaver.utils.ContentUtils;
import org.jkiss.dbeaver.utils.GeneralUtils;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.io.*;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;


/**
 * JDBC Content value handler.
 * Handle LOBs, LONGs and BINARY types.
 *
 * @author Serge Rider
 */
public class ContentValueManager extends BaseValueManager {

    private static final Log log = Log.getLog(ContentValueManager.class);

    public static final String PROP_CATEGORY_CONTENT = "CONTENT";

    @NotNull
    public static DBDContent copyContentForEdit(@NotNull DBRProgressMonitor monitor, @NotNull DBDContent content)
        throws DBCException {
        // Copy when supported; otherwise preserve editing without capturing the value in undo history.
        return content instanceof DBDValueCloneable cloneable ? (DBDContent) cloneable.cloneValue(monitor) : content;
    }

    public static void contributeContentActions(
        @NotNull IContributionManager manager,
        @NotNull final IValueController controller,
        final IValueEditor activeEditor
    ) {
        if (controller.getValue() instanceof DBDContent content) {
            if (!content.isNull()) {
                manager.add(new Action(ResultSetMessages.model_jdbc_save_to_file_, DBeaverIcons.getImageDescriptor(UIIcon.SAVE_AS)) {
                    @Override
                    public void run() {
                        saveToFile(controller);
                    }
                });
            }
            manager.add(new Action("Open in external editor", DBeaverIcons.getImageDescriptor(UIIcon.FILE)) {
                @Override
                public void run() {
                    try {
                        final Object value = controller.getValue();
                        if (value == null) {
                            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_empty_data_title, ResultSetMessages.error_save_null_value);
                        }
                        if (value instanceof DBDContent) {
                            boolean isExternalFileOpened = false;
                            if (activeEditor != null) {
                                IStreamValueEditor<Control> streamEditor = ((ContentPanelEditor) activeEditor).getStreamEditor();
                                if (streamEditor instanceof IStreamValueEditorPersistent svep) {
                                    Path externalFilePath = svep.getExternalFilePath(activeEditor.getControl());
                                    if (externalFilePath != null) {
                                        isExternalFileOpened = openExternalFile(externalFilePath);
                                    }
                                }
                            }
                            if (!isExternalFileOpened) {
                                getDBDContent(value);
                            }
                        } else {
                            String str = controller.getValueHandler()
                                    .getValueDisplayString(controller.getValueType(), 
                                            controller.getValue(), DBDDisplayFormat.EDIT);
                            String charset = DBValueFormatting.getDefaultBinaryFileEncoding(
                                controller.getExecutionContext().getDataSource());
                            byte[] bytes = str.getBytes(charset);
                            openOctetStream(bytes);
                        }
                    } catch (IOException e) {
                        DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_open_content_title, ResultSetMessages.error_open_value_message, e);
                    } catch (Exception e) {
                        DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_open_content_title,
                                ResultSetMessages.error_open_value_unexpected, e);
                    }
                }

                @Override
                public boolean isEnabled() {
                    return !controller.isReadOnly();
                }
            });
            manager.add(new Action(ResultSetMessages.model_jdbc_load_from_file_, DBeaverIcons.getImageDescriptor(UIIcon.LOAD)) {
                @Override
                public void run() {
                    if (loadFromFile(controller)) {
                        if (activeEditor != null) {
                            try {
                                activeEditor.primeEditorValue(controller.getValue());
                            } catch (DBException e) {
                                DBWorkbench.getPlatformUI().showError(
                                    ResultSetMessages.error_load_content_title, ResultSetMessages.error_load_content_file_message, e);
                            }
                        }
                    }
                }

                @Override
                public boolean isEnabled() {
                    return !controller.isReadOnly();
                }
            });
        }
    }

    private static boolean openExternalFile(@NotNull Path path) {
        return Files.exists(path) && ShellUtils.openExternalFile(path);
    }

    private static void getDBDContent(Object value) throws IOException {
        DBDContent content = (DBDContent) value;
        try {
            UIUtils.runInProgressService(monitor -> {
                String charset = null;
                DBDContentStorage storage;
                try {
                    storage = content.getContents(monitor);
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    if (storage != null) {
                        try (InputStream inputStream = storage.getContentStream()) {
                            ContentUtils.copyStreams(inputStream, -1, buffer, monitor);
                        } catch (IOException e) {
                            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_file_title, ResultSetMessages.error_file_message, e);
                        }
                        charset = storage.getCharset();
                    } else {
                        charset = DBValueFormatting.getDefaultBinaryFileEncoding(content.getDataSource());
                    }
                    byte[] byteData = buffer.toByteArray();
                    openOctetStream(byteData);
                } catch (DBCException e1) {
                    DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_read_content_title, ResultSetMessages.error_read_content_message, e1);
                } catch (IOException e) {
                    DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_file_title, ResultSetMessages.error_open_file_message, e);
                }
            });
        } catch (InvocationTargetException | InterruptedException e) {
            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_read_content_title, ResultSetMessages.error_load_content_file_message, e);
        }
    }

    private static void openOctetStream(byte[] data) throws IOException {
        Path tmpFile = Files.createTempFile("dbtmp", ".octet-stream");
        OutputStream fos = Files.newOutputStream(tmpFile);
        if (data == null) {
            DBWorkbench.getPlatformUI().showError(ResultSetMessages.error_open_content_title, ResultSetMessages.error_null_raw_value);
            fos.close();
            return;
        }
        if (data.length == 0) {
            log.info("file has no content");
            fos.close();
            Files.delete(tmpFile);
        } else {
            fos.write(data);
            fos.close();
            if (RuntimeUtils.isWindows()) {
                UIUtils.syncExec(() -> {
                    try {
                        IFileStore store = EFS.getLocalFileSystem().getStore(tmpFile.toUri());
                        IDE.openEditorOnFileStore(UIUtils.getActiveWorkbenchWindow().getActivePage(), store);
                    } catch (CoreException e) {
                        log.error("Error while opening octet stream", e);
                    }
                });
            } else {
                ShellUtils.openExternalFile(tmpFile);
            }


            // delete the file when the user closes the DBeaver application
            tmpFile.toFile().deleteOnExit();
        }
    }

    public static IValueEditor openContentEditor(@NotNull IValueController controller)
    {
        Object value = controller.getValue();
        IValueController.EditType binaryEditType = IValueController.EditType.valueOf(
                controller.getExecutionContext().getDataSource().getContainer().getPreferenceStore().getString(ResultSetPreferences.RESULT_SET_BINARY_EDITOR_TYPE));
        if (controller.getValueType().getDataKind() == DBPDataKind.STRING) {
            // String
            return new TextViewDialog(controller);
        } else if (binaryEditType != IValueController.EditType.EDITOR && value instanceof DBDContentCached) {
            // Use string editor for cached content
            return new TextViewDialog(controller);
        } else if (value instanceof DBDContent) {
            return ContentEditor.openEditor(controller);
        } else {
            controller.showMessage(ResultSetMessages.model_jdbc_unsupported_content_value_type_, DBPMessageType.ERROR);
            return null;
        }
    }

    public static boolean loadFromFile(@NotNull IValueController controller) {
        if (!(controller.getValue() instanceof DBDContent value)) {
            log.error(NLS.bind(ResultSetMessages.model_jdbc_bad_content_value_, controller.getValue()));
            return false;
        }

        Shell shell = UIUtils.getShell(controller.getValueSite());
        Path openFile = DialogUtils.openFile(shell);
        if (openFile == null) {
            return false;
        }
        UIUtils.runInUI(PlatformUI.getWorkbench().getActiveWorkbenchWindow(), monitor -> {
            try {
                DBDContentStorage storage;
                if (ContentUtils.isTextContent(value)) {
                    storage = new ExternalContentStorage(DBWorkbench.getPlatform(), openFile, GeneralUtils.UTF8_ENCODING);
                } else {
                    storage = new ExternalContentStorage(DBWorkbench.getPlatform(), openFile);
                }
                DBDContent editedValue = copyContentForEdit(monitor, value);
                try {
                    editedValue.updateContents(monitor, storage);
                } catch (DBException e) {
                    if (editedValue != value) {
                        editedValue.release();
                    }
                    throw e;
                }
                controller.updateValue(editedValue, true);
            } catch (Exception e) {
                throw new InvocationTargetException(e);
            }
        });
        return true;
    }

    public static void saveToFile(@NotNull IValueController controller)
    {
        if (!(controller.getValue() instanceof DBDContent value)) {
            log.error(NLS.bind(ResultSetMessages.model_jdbc_bad_content_value_, controller.getValue()));
            return;
        }

        Shell shell = UIUtils.getShell(controller.getValueSite());
        Path saveFile = DialogUtils.selectFileForSave(shell, controller.getValueName());
        if (saveFile == null) {
            return;
        }
        try {
            UIUtils.runInProgressService(monitor -> {
                try {
                    DBDContentStorage storage = value.getContents(monitor);
                    if (ContentUtils.isTextContent(value)) {
                        try (Reader cr = storage.getContentReader()) {
                            ContentUtils.saveContentToFile(
                                cr,
                                saveFile,
                                GeneralUtils.UTF8_ENCODING,
                                monitor);
                        }
                    } else {
                        try (InputStream cs = storage.getContentStream()) {
                            ContentUtils.saveContentToFile(cs, saveFile, monitor);
                        }
                    }
                } catch (Exception e) {
                    throw new InvocationTargetException(e);
                }
            });
        }
        catch (InvocationTargetException e) {
            DBWorkbench.getPlatformUI().showError(
                    ResultSetMessages.model_jdbc_could_not_save_content,
                    NLS.bind(ResultSetMessages.error_save_content_file, saveFile.toAbsolutePath()),
                    e.getTargetException());
        }
        catch (InterruptedException e) {
            // do nothing
        }
    }

    @Override
    public void contributeActions(
        @NotNull IContributionManager manager,
        @NotNull final IValueController controller,
        @Nullable IValueEditor activeEditor
    ) throws DBCException {
        super.contributeActions(manager, controller, activeEditor);
        contributeContentActions(manager, controller, activeEditor);
    }

    @Override
    public void contributeProperties(@NotNull DBPPropertyManager propertySource, @NotNull IValueController controller) {
        super.contributeProperties(propertySource, controller);
        try {
            Object value = controller.getValue();
            if (value instanceof DBDContent content) {
                propertySource.addProperty(
                        PROP_CATEGORY_CONTENT,
                        "content_type", //$NON-NLS-1$
                        ResultSetMessages.model_jdbc_content_type,
                    content.getContentType());
                long contentLength = content.getContentLength();
                if (contentLength >= 0) {
                    propertySource.addProperty(
                            PROP_CATEGORY_CONTENT,
                            "content_length", //$NON-NLS-1$
                            ResultSetMessages.model_jdbc_content_length,
                            contentLength);
                }
            }
        }
        catch (Exception e) {
            log.warn("Can't extract CONTENT value information", e); //$NON-NLS-1$
        }
    }

    @NotNull
    @Override
    public IValueController.EditType[] getSupportedEditTypes() {
        return new IValueController.EditType[] {IValueController.EditType.PANEL, IValueController.EditType.EDITOR};
    }

    @Override
    public IValueEditor createEditor(@NotNull final IValueController controller) throws DBException {
        switch (controller.getEditType()) {
            case INLINE:
                // Open inline/panel editor
                Object value = controller.getValue();
                if (controller.getValueType().getDataKind() == DBPDataKind.STRING) {
                    return new StringInlineEditor(controller);
                } else if (value instanceof DBDContentCached &&
                        ContentUtils.isTextValue(((DBDContentCached) value).getCachedValue()))
                {
                    return new ContentInlineEditor(controller);
                } else {
                    return null;
                }
            case EDITOR:
                return openContentEditor(controller);
            case PANEL:
                return new ContentPanelEditor(controller);
            default:
                return null;
        }
    }

}
