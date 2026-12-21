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

import org.eclipse.core.runtime.OperationCanceledException;
import org.eclipse.osgi.util.NLS;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBConstants;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.DBPObject;
import org.jkiss.dbeaver.model.fs.DBFResourceAdapter;
import org.jkiss.dbeaver.model.fs.DBFUtils;
import org.jkiss.dbeaver.model.fs.DBFVirtualFileSystemRoot;
import org.jkiss.dbeaver.model.messages.ModelMessages;
import org.jkiss.dbeaver.model.meta.Property;
import org.jkiss.dbeaver.model.navigator.*;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.runtime.DBWorkbench;
import org.jkiss.utils.ArrayUtils;
import org.jkiss.utils.ByteNumberFormat;
import org.jkiss.utils.CommonUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * DBNPath
 */
public abstract class DBNPathBase extends DBNNode implements DBNLazyNode {

    private static final Log log = Log.getLog(DBNPath.class);

    private static final DBNNode[] EMPTY_NODES = new DBNNode[0];

    private static final ByteNumberFormat numberFormat = new ByteNumberFormat();

    private DBNNode[] children;
    // Cache expensive properties
    private transient Long size;
    private transient FileTime lastModified;

    protected DBNPathBase(DBNNode parentNode) {
        super(parentNode);
    }

    public abstract Path getPath();
    protected abstract void setPath(Path path);

    @Override
    protected void dispose(boolean reflect) {
        this.children = null;
        super.dispose(reflect);
    }

    @NotNull
    @Override
    public String getNodeType() {
        return DBFUtils.DBVFS_NODE_TYPE + ".path";
    }

    @NotNull
    @Override
    @Property(id = DBConstants.PROP_ID_NAME, viewable = true, order = 1)
    public String getNodeDisplayName() {
        return getPath().getFileName().toString();
    }

    @Nullable
    @Override
//    @Property(viewable = false, order = 100)
    public String getNodeDescription() {
        return null;
    }

    @Nullable
    @Override
    public DBPImage getNodeIcon() {
        return getOwnerWorkspace().getResourceIcon(this);
    }

    @Override
    public boolean allowsChildren() {
        return isDirectory();
    }

    public boolean isDirectory() {
        DBNFileSystemRoot rootNode = getFileSystemRoot();
        return rootNode != null && rootNode.getRoot().getFileSystem().isDirectory(getPath());
    }

    @Nullable
    @Override
    public DBNNode[] getChildren(@NotNull DBRProgressMonitor monitor) throws DBException {
        if (children == null && !monitor.isForceCacheUsage() && (supportsExactPathUris() || isDirectory())) {
            this.children = readChildNodes(monitor);
        }
        return children;
    }

    final boolean supportsExactPathUris() {
        DBNFileSystemRoot rootNode = getFileSystemRoot();
        return rootNode != null && rootNode.getRoot().getFileSystem().supportsExactPathUris();
    }

    @NotNull
    protected DBNNode[] readChildNodes(@NotNull DBRProgressMonitor monitor) throws DBException {
        Path path = getPath();
        boolean exactPathUris = supportsExactPathUris();
        if (path == null || (!exactPathUris && (!isDirectory() || !Files.exists(path)))) {
            return EMPTY_NODES;
        }

        List<DBNNode> result = new ArrayList<>();
        try {
            // The boolean NIO probes treat inaccessible paths like missing paths.
            if (exactPathUris && !Files.readAttributes(path, BasicFileAttributes.class).isDirectory()) {
                return EMPTY_NODES;
            }
            try (Stream<Path> fileList = Files.list(path)) {
                for (Iterator<Path> srcFile = fileList.iterator(); srcFile.hasNext(); ) {
                    if (monitor.isCanceled()) {
                        break;
                    }
                    result.add(this.makeNode(srcFile.next()));
                }
            }
        } catch (IOException | UncheckedIOException | SecurityException e) {
            Throwable cause = e instanceof UncheckedIOException uio ? uio.getCause() : e;
            if (exactPathUris && cause instanceof NoSuchFileException) {
                return EMPTY_NODES;
            }
            throw new DBException(exactPathUris ? cause.getLocalizedMessage() : "Error reading directory members", cause);
        }
        if (result.isEmpty()) {
            return EMPTY_NODES;
        } else {
            filterChildren(result);
            final DBNNode[] childNodes = result.toArray(new DBNNode[0]);
            sortChildren(childNodes);
            return childNodes;
        }
    }

    public DBNPathBase getChild(Path thePath) {
        if (children == null) {
            return null;
        }
        for (DBNNode child : children) {
            if (child instanceof DBNPathBase && thePath.equals(((DBNPathBase) child).getPath())) {
                return (DBNPathBase) child;
            }
        }
        return null;
    }

    public DBNPathBase getChild(String name) {
        if (children == null) {
            return null;
        }
        for (DBNNode child : children) {
            if (child.getName().equals(name)) {
                return (DBNPathBase) child;
            }
        }
        return null;
    }

    public void addChildResource(Path path) {
        if (children == null) {
            return;
        }
        DBNPath child = new DBNPath(this, path);
        children = ArrayUtils.add(DBNNode.class, children, child);
        fireNodeEvent(new DBNEvent(this, DBNEvent.Action.ADD, child));
    }

    public void removeChildResource(Path path) {
        if (children == null) {
            return;
        }
        DBNPathBase child = getChild(path);
        if (child != null) {
            children = ArrayUtils.remove(DBNNode.class, children, child);
            fireNodeEvent(new DBNEvent(this, DBNEvent.Action.REMOVE, child));
        }
    }

    private DBNPathBase makeNode(Path resource) {
        return new DBNPath(this, resource);
    }

    @Override
    public boolean isManageable() {
        return true;
    }

    @Nullable
    @Override
    public DBNNode refreshNode(@NotNull DBRProgressMonitor monitor, @Nullable Object source) throws DBException {
        children = null;
        size = null;
        lastModified = null;

        this.fireNodeEvent(new DBNEvent(source, DBNEvent.Action.UPDATE, DBNEvent.NodeChange.REFRESH, this));
        return this;
    }

    @Override
    public boolean supportsRename() {
        return true;
    }

    @Override
    public void rename(@NotNull DBRProgressMonitor monitor, @NotNull String newName) throws DBException {
        Path path = getPath();
        try {
            setPath(Files.move(path, path.getParent().resolve(newName)));
        } catch (IOException e) {
            throw new DBException("Cannot rename resource '" + getPath() + "'", e);
        } catch (UnsupportedOperationException e) {
            throw new DBException("File rename is not supported by file system '" + path.getFileSystem().provider().getScheme(), e);
        }
        getModel().fireNodeUpdate(this, this, DBNEvent.NodeChange.REFRESH);
    }

    @Override
    public boolean supportsDrop(@Nullable DBNNode otherNode) {
        if (otherNode == null) {
            return true;
        }

        if (!this.isDirectory()) {
            return getParentNode().supportsDrop(otherNode);
        }

        if (getOwnerResourceAdapter() != null) {
            // Drop supported only if both nodes are resource with the same handler and DROP feature is supported
            return (otherNode.getAdapter(Path.class) != null || (otherNode instanceof DBNStreamData source && source.supportsStreamData()))
                && otherNode != this
                && otherNode.getParentNode() != this
                && !this.isChildOf(otherNode);
        }
        return false;
    }

    @Override
    public void dropNodes(@NotNull DBRProgressMonitor monitor, @NotNull Collection<DBNNode> nodes) throws DBException {
        Path folder;
        Path thisResource = getPath();
        if (thisResource == null) {
            return;
        }
        DBNNode nodeToRefresh = this;
        if (isDirectory()) {
            folder = thisResource;
        } else {
            folder = thisResource.getParent();
            nodeToRefresh = getParentNode();
        }
        if (nodes.isEmpty()) {
            return;
        }

        // Confirm\
        {
            boolean doCopy = !isTheSameFileSystem(nodes.iterator().next());
            String action = doCopy ? ModelMessages.fs_copy_resources_title : ModelMessages.fs_move_resources_title;
            String message = NLS.bind(
                doCopy ? ModelMessages.fs_copy_resources_message : ModelMessages.fs_move_resources_message,
                nodes.stream().map(DBNNode::getNodeDisplayName).collect(Collectors.joining(",")), folder);
            if (!DBWorkbench.getPlatformUI().confirmAction(action, message)) {
                return;
            }
        }

        monitor.beginTask("Drop files", nodes.size());
        try {
            for (DBNNode node : nodes) {
                if (monitor.isCanceled()) {
                    break;
                }
                Path resource = node.getAdapter(Path.class);
                if (resource == null) {
                    try (InputStream inputStream = node.getAdapter(InputStream.class)) {
                        if (inputStream != null) {
                            monitor.subTask("Copy file");
                            DBFUtils.copyFile(monitor, inputStream, folder.resolve(node.getNodeDisplayName()));
                        } else {
                            log.debug("No input stream found for node uri: %s copying will be skipped".formatted(node.getNodeUri()));
                        }
                    } finally {
                        monitor.worked(1);
                    }
                    continue;
                }
                if (Files.notExists(resource)) {
                    log.debug("Resource " + resource + " does not exist");
                    continue;
                }

                if (CommonUtils.equalObjects(resource.getParent(), folder)) {
                    // Already in this container
                    continue;
                }

                boolean doCopy = !isTheSameFileSystem(node);
                monitor.subTask((doCopy ? "Copy" : "Move") + " file " + resource);
                try {
                    if (doCopy) {
                        walkFileTree(
                            resource,
                            folder,
                            (file, targetFile) -> DBFUtils.copyFile(monitor, file, targetFile),
                            null
                        );
                    } else {
                        walkFileTree(resource, folder, this::moveFile, this::deleteEmptyDirectory);
                    }
                } finally {
                    monitor.worked(1);
                }
            }
            // Refresh folder
            nodeToRefresh.refreshNode(monitor, this);
        } catch (OperationCanceledException e) {
            // Earlier files in the same drop may already have been copied.
            nodeToRefresh.refreshNode(monitor, this);
        } catch (Exception e) {
            throw new DBException("Error creating NIO resource", e);
        } finally {
            monitor.done();
        }
    }

    protected boolean isTheSameFileSystem(DBNNode node) {
        return false;
    }

    protected void filterChildren(List<DBNNode> list) {

    }

    protected void sortChildren(DBNNode[] list) {
        Arrays.sort(list, (o1, o2) -> {
            if (o1 instanceof DBNPathBase p1 && o2 instanceof DBNPathBase p2) {
                if (p1.isDirectory() && !p2.isDirectory()) {
                    return -1;
                } else if (p2.isDirectory() && !p1.isDirectory()) {
                    return 1;
                }
            }
            return o1.getNodeDisplayName().compareToIgnoreCase(o2.getNodeDisplayName());
        });
    }

    public Collection<DBPDataSourceContainer> getAssociatedDataSources() {
        return Collections.emptyList();
    }

    public void refreshResourceState(Object source) {
        //path.
        fireNodeEvent(new DBNEvent(source, DBNEvent.Action.UPDATE, this));
    }

    @Property(viewable = true, order = 10)
    public String getResourcePath() {
        return getPath() == null ? "" : getPath().toAbsolutePath().toString();
    }

    @Property(viewable = false, order = 11)
    public String getResourceLocation() {
        return getPath() == null ? "" : getPath().toString();
    }

    @Property(viewable = true, order = 11)
    public String getResourceSize() throws IOException {
        if (size == null) {
            try {
                size = getPath() == null ? 0 : Files.size(getPath());
            } catch (IOException e) {
                log.debug("Error reading file '" + getPath() + "' size", e);
            }
            if (size == null) {
                size = 0L;
            }
        }
        return numberFormat.format(size);
    }

    @Property(viewable = true, order = 11)
    public String getResourceLastModified() throws IOException {
        if (lastModified == null) {
            lastModified = Files.getLastModifiedTime(getPath());
        }
        if (lastModified.toMillis() <= 0) {
            return null;
        }
        return lastModified.toString();
    }

    protected boolean isResourceExists() {
        return getPath() != null && Files.exists(getPath());
    }

    @Nullable
    public DBFResourceAdapter getOwnerResourceAdapter() {
        DBPObject owner = getOwnerProjectOrNull();
        if (owner == null) {
            owner = getOwnerWorkspace();
        }
        return owner instanceof DBFResourceAdapter ra ? ra : null;
    }

    @Nullable
    @Override
    public <T> T getAdapter(@NotNull Class<T> adapter) {
        DBNFileSystemRoot rootNode = getFileSystemRoot();
        DBFVirtualFileSystemRoot root = rootNode == null ? null : rootNode.getAdapter(DBFVirtualFileSystemRoot.class);
        // A refresh can dispose the root while the workbench still holds a selection under it.
        if (rootNode != null && root == null) {
            return null;
        }
        if (adapter == Path.class) {
            return adapter.cast(getPath());
        }
        // Try to get resource adapter from parent (project or workspace)
        if (root != null) {
            DBFResourceAdapter ra = getOwnerResourceAdapter();
            if (ra != null) {
                Path path = getPath();
                if (path != null) {
                    return ra.adaptResource(root, path, adapter);
                }
            }
        }
        return super.getAdapter(adapter);
    }

    @Nullable
    private DBNFileSystemRoot getFileSystemRoot() {
        return this instanceof DBNFileSystemRoot ?
            (DBNFileSystemRoot) this :
            DBNUtils.getParentOfType(DBNFileSystemRoot.class, this);
    }

    @NotNull
    @Override
    public String toString() {
        Path path = getPath();
        return path == null ? super.toString() : path.toString();
    }

    @Override
    public boolean needsInitialization() {
        return children == null;
    }

    public boolean hasDataInTree(@NotNull DBRProgressMonitor monitor, @NotNull DBNNode otherNode) throws DBException {
        if (otherNode.getAdapter(InputStream.class) != null) {
            return true;
        } else {
            DBNNode[] localChildren = otherNode.getChildren(monitor);
            if (localChildren != null) {
                for (DBNNode child : localChildren) {
                    if (hasDataInTree(monitor, child)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private void walkFileTree(
        @NotNull Path resource,
        @NotNull Path targetDir,
        @NotNull BiFileAction action,
        @Nullable FileAction directoryPostVisitAction
    ) throws IOException {
        Path parentResource = Objects.requireNonNullElse(resource.toAbsolutePath().getParent(), resource);
        Files.walkFileTree(
            resource, new SimpleFileVisitor<>() {

                @NotNull
                @Override
                public FileVisitResult visitFile(@NotNull Path file, @NotNull BasicFileAttributes attrs) throws IOException {
                    Path targetFile = targetDir.resolve(stringResolveRepresentation(file));
                    action.accept(file, targetFile);
                    return FileVisitResult.CONTINUE;
                }

                @NotNull
                @Override
                public FileVisitResult preVisitDirectory(@NotNull Path dir, @NotNull BasicFileAttributes attrs) throws IOException {
                    Path targetDirPath = targetDir.resolve(stringResolveRepresentation(dir));
                    Files.createDirectories(targetDirPath);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                @NotNull
                public FileVisitResult postVisitDirectory(@NotNull Path dir, @Nullable IOException exc) throws IOException {
                    if (directoryPostVisitAction == null) {
                        return super.postVisitDirectory(dir, exc);
                    } else {
                        directoryPostVisitAction.accept(dir);
                        return FileVisitResult.CONTINUE;
                    }
                }

                //because some file systems does not support path resolve from different providers
                @NotNull
                private String stringResolveRepresentation(@NotNull Path file) {
                    StringJoiner relativizedString = new StringJoiner(targetDir.getFileSystem().getSeparator());
                    parentResource.relativize(file).iterator().forEachRemaining(p -> relativizedString.add(p.getFileName().toString()));
                    return relativizedString.toString();
                }
            }
        );
    }

    private void moveFile(@NotNull Path file, @NotNull Path targetFile) throws IOException {
        try {
            // Try to move first
            // Note that move is not supported by some file systems
            Files.move(file, targetFile);
        } catch (Exception e) {
            log.debug("Underlying FS doesn't support file move. Do copy instead");
            Files.copy(file, targetFile, StandardCopyOption.REPLACE_EXISTING);
            log.debug("Copy of file [%s] is done. Deleting old file".formatted(file));
            Files.delete(file);
        }
    }

    private void deleteEmptyDirectory(@NotNull Path dir) throws IOException {
        if (Files.isDirectory(dir)) {
            try (Stream<Path> entries = Files.list(dir)) {
                if (entries.findAny().isEmpty()) {
                    log.trace("Deleting empty directory: " + dir);
                    Files.delete(dir);
                } else {
                    log.warn("Trying to delete non empty directory, skipping deletion");
                }
            }
        }
    }

    @FunctionalInterface
    private interface BiFileAction {

        void accept(@NotNull Path file, @NotNull Path targetFile) throws IOException;

    }

    @FunctionalInterface
    private interface FileAction {
        void accept(@NotNull Path file) throws IOException;
    }
}
