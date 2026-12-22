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
package org.jkiss.dbeaver.ui.editors.notebook;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.ui.part.FileEditorInput;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.app.DBPResourceCreator;
import org.jkiss.dbeaver.model.navigator.DBNResource;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.actions.AbstractDataSourceHandler;
import org.jkiss.dbeaver.ui.editors.EditorUtils;
import org.jkiss.dbeaver.ui.editors.sql.SQLEditorUtils;
import org.jkiss.dbeaver.ui.editors.sql.handlers.SQLNavigatorContext;
import org.jkiss.dbeaver.ui.resources.AbstractResourceHandler;
import org.jkiss.dbeaver.utils.ResourceUtils;
import org.jkiss.dbeaver.utils.RuntimeUtils;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Project resources for the Files view, including the implicit Notebooks folder. */
public final class NotebookResourceHandler extends AbstractResourceHandler implements DBPResourceCreator {
    private static final String PLUGIN_ID = "org.jkiss.dbeaver.ui.editors.notebook";
    private static final DBIcon NOTEBOOK = new DBIcon(RuntimeUtils.makePlatformResourceUrl(PLUGIN_ID, "icons/notebook.svg"));
    private static final DBIcon FOLDER = new DBIcon(RuntimeUtils.makePlatformResourceUrl(PLUGIN_ID, "icons/notebook_folder.svg"));
    private static final String EMPTY_NOTEBOOK = """
        {
          "nbformat": 4,
          "nbformat_minor": 5,
          "metadata": {"language_info": {"name": "sql"}},
          "cells": []
        }
        """;

    @Override
    public int getFeatures(@NotNull IResource resource) {
        return resource instanceof IFolder
            ? super.getFeatures(resource) | FEATURE_CREATE_FILE
            : FEATURE_OPEN | FEATURE_RENAME | FEATURE_DELETE;
    }

    @NotNull
    @Override
    public String getTypeName(@NotNull IResource resource) {
        return resource instanceof IFolder ? "notebook_folder" : "notebook";
    }

    @NotNull
    @Override
    public DBPImage getResourceIcon(@NotNull IResource resource) {
        if (resource instanceof IFolder) {
            return resource.getParent() instanceof IFolder ? DBIcon.TREE_FOLDER : FOLDER;
        }
        return NOTEBOOK;
    }

    @Nullable
    @Override
    public List<DBPDataSourceContainer> getAssociatedDataSources(@NotNull DBNResource resource) {
        if (resource.getResource() instanceof IFile file) {
            var source = EditorUtils.getFileDataSource(file);
            return source == null ? null : List.of(source);
        }
        return null;
    }

    @NotNull
    @Override
    public IFile createResource(@NotNull IFolder folder) throws CoreException, DBException {
        ResourceUtils.checkFolderExists(folder);
        var file = ResourceUtils.getUniqueFile(folder, "Notebook", "ipynb");
        file.create(new ByteArrayInputStream(EMPTY_NOTEBOOK.getBytes(StandardCharsets.UTF_8)), false, null);
        if (SQLEditorUtils.isAttachScriptsToConnections()) {
            var editor = UIUtils.getActiveWorkbenchWindow().getActivePage().getActiveEditor();
            var source = editor instanceof JupyterNotebookEditor notebook
                ? notebook.selectedConnection() : AbstractDataSourceHandler.getDataSourceContainerFromPart(editor);
            var input = new FileEditorInput(file);
            if (source != null && source.getProject() == EditorUtils.getFileProject(input)) {
                EditorUtils.setInputDataSource(input, new SQLNavigatorContext(source, null));
            }
        }
        openResource(file);
        return file;
    }

    @Override
    public void openResource(@NotNull IResource resource) throws CoreException, DBException {
        if (resource instanceof IFile file) {
            UIUtils.getActiveWorkbenchWindow().getActivePage().openEditor(new FileEditorInput(file), JupyterNotebookEditor.ID);
        } else {
            super.openResource(resource);
        }
    }
}
