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
package org.jkiss.dbeaver.model.navigator.fs;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.fs.DBFUtils;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.navigator.DBNNode;
import org.jkiss.dbeaver.model.navigator.DBNStreamData;
import org.jkiss.dbeaver.model.navigator.DBNUtils;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * DBNPath
 */
public class DBNPath extends DBNPathBase implements DBNStreamData {
    private static final Log log = Log.getLog(DBNPath.class);

    private Path path;

    public DBNPath(DBNNode parentNode, Path path) {
        super(parentNode);
        this.path = path;
    }

    @Override
    public boolean isDisposed() {
        return path == null || super.isDisposed();
    }

    @Override
    public synchronized Path getPath() {
        return path;
    }

    @Override
    protected void setPath(Path path) {
        this.path = path;
    }

    @Override
    protected void dispose(boolean reflect) {
        this.path = null;
        super.dispose(reflect);
    }

    @NotNull
    @Override
    public String getNodeId() {
        DBNFileSystem fsNode = DBNUtils.getParentOfType(DBNFileSystem.class, this);
        if (fsNode != null && fsNode.getFileSystem().supportsExactPathUris()) {
            return getPath().toUri().toASCIIString();
        }
        return super.getNodeId();
    }

    @NotNull
    @Override
    public String getNodeType() {
        return DBFUtils.DBVFS_NODE_TYPE + (isDirectory() ? ".folder" : ".file");
    }

    @NotNull
    @Override
    public String getNodeTypeLabel() {
        return isDirectory() ? ModelMessages.fs_folder : ModelMessages.fs_file;
    }


    @Nullable
    @Override
    public String getNodeDescription() {
        return null;
    }

    @NotNull
    @Override
    public String getNodeTargetName() {
        return super.getNodeTargetName();
    }

    @Nullable
    @Override
    public DBNNode refreshNode(@NotNull DBRProgressMonitor monitor, @Nullable Object source) throws DBException {

        return super.refreshNode(monitor, source);
    }

    @Override
    protected boolean isTheSameFileSystem(DBNNode node) {
        if (node instanceof DBNPath pn) {
            return path.getFileSystem().equals(pn.path.getFileSystem());
        }
        return super.isTheSameFileSystem(node);
    }

    @Override
    public boolean supportsStreamData() {
        return !isDirectory();
    }

    @Override
    public long getStreamSize() throws IOException {
        return Files.size(path);
    }

    @Override
    public InputStream openInputStream() throws IOException {
        if (isDirectory()) {
            return null;
        }
        return Files.newInputStream(path);
    }

}
