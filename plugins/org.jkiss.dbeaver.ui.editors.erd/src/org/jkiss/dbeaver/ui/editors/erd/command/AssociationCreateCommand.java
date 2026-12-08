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
package org.jkiss.dbeaver.ui.editors.erd.command;

import org.eclipse.gef.commands.Command;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.erd.*;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.struct.DBSEntity;
import org.jkiss.dbeaver.model.struct.DBSEntityAttribute;
import org.jkiss.dbeaver.model.virtual.DBVEntity;
import org.jkiss.dbeaver.model.virtual.DBVEntityForeignKey;
import org.jkiss.dbeaver.model.virtual.DBVUtils;
import org.jkiss.dbeaver.ui.UIUtils;
import org.jkiss.dbeaver.ui.editors.erd.editor.ERDEditorPart;
import org.jkiss.dbeaver.ui.editors.object.struct.EditForeignKeyPage;
import org.jkiss.utils.CommonUtils;

import java.util.Collections;
import java.util.List;

/**
 * Command to create association
 */
public class AssociationCreateCommand extends Command {

    private static final Log log = Log.getLog(AssociationCreateCommand.class);

    protected ERDAssociation association;
    protected ERDElement<?> sourceEntity;
    protected ERDElement<?> targetEntity;

    protected List<ERDEntityAttribute> sourceAttributes;
    protected List<ERDEntityAttribute> targetAttributes;
    private ERDEditorPart editor;

    public AssociationCreateCommand() {
    }

    @Nullable
    public ERDEntityAttribute getSourceAttribute() {
        return CommonUtils.isEmpty(sourceAttributes) ? null : sourceAttributes.getFirst();
    }

    @Nullable
    public ERDEntityAttribute getTargetAttribute() {
        return CommonUtils.isEmpty(targetAttributes) ? null : targetAttributes.getFirst();
    }


    public void setAttributes(@NotNull ERDEntityAttribute sourceAttribute, @NotNull ERDEntityAttribute targetAttribute) {
        this.sourceAttributes = Collections.singletonList(sourceAttribute);
        this.targetAttributes = Collections.singletonList(targetAttribute);
    }

    @Override
    public boolean canExecute() {
        if (sourceEntity == null || targetEntity == null || sourceEntity.equals(targetEntity)) {
            return false;
        }
        // Attribute drags are checked once the final FK direction is known.
        return (!CommonUtils.isEmpty(sourceAttributes) && !CommonUtils.isEmpty(targetAttributes)) || !isAssociationExists();
    }

    protected boolean isAssociationExists() {
        return isAssociationExists(sourceEntity, targetEntity);
    }

    private boolean isAssociationExists(@NotNull ERDElement<?> sourceEntity, @NotNull ERDElement<?> targetEntity) {
        // Check for existence of relationship already
        List<ERDAssociation> relationships = targetEntity.getReferences();
        for (ERDAssociation currentRelationship : relationships) {
            if (currentRelationship.getSourceEntity().equals(sourceEntity)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void execute() {
        association = createAssociation(sourceEntity, targetEntity, true);
    }

    @NotNull
    public ERDElement<?> getSourceEntity() {
        return sourceEntity;
    }

    public void setSourceEntity(@NotNull ERDElement<?> sourceEntity) {
        this.sourceEntity = sourceEntity;
    }

    @NotNull
    public ERDElement<?> getTargetEntity() {
        return targetEntity;
    }

    public void setTargetEntity(@NotNull ERDElement<?> targetEntity) {
        this.targetEntity = targetEntity;
    }

    @Nullable
    public ERDAssociation getAssociation() {
        return association;
    }

    public void setAssociation(@Nullable ERDAssociation association) {
        this.association = association;
    }

    @Override
    public void redo() {
        if (association != null) {
            sourceEntity.addAssociation(association, true);
            targetEntity.addReferenceAssociation(association, true);
        }
    }

    @Override
    public void undo() {
        if (association != null) {
            sourceEntity.removeAssociation(association, true);
            targetEntity.removeReferenceAssociation(association, true);
        }
    }

    @Nullable
    protected ERDAssociation createAssociation(
        @Nullable ERDElement<?> sourceEntity,
        @Nullable ERDElement<?> targetEntity,
        boolean reflect
    ) {
        ERDAssociation association = null;
        if (sourceEntity instanceof ERDEntity sourceERDEntity && targetEntity instanceof ERDEntity targetERDEntity) {
            List<DBSEntityAttribute> srcAttrs = ERDUtils.getObjectsFromERD(sourceAttributes);
            List<DBSEntityAttribute> refAttrs = ERDUtils.getObjectsFromERD(targetAttributes);

            boolean reverse = false;
            if (!CommonUtils.isEmpty(srcAttrs) && !CommonUtils.isEmpty(refAttrs)) {
                // Read metadata off the UI thread, but finish creation within this undoable command.
                try {
                    Boolean swap = UIUtils.runWithMonitor(monitor -> {
                        try {
                            boolean shouldSwap = needToSwapForeignKeyDirection(monitor, srcAttrs, refAttrs);
                            return monitor.isCanceled() ? null : shouldSwap;
                        } catch (DBException e) {
                            if (monitor.isCanceled()) {
                                return null;
                            }
                            throw e;
                        }
                    });
                    if (swap == null) {
                        return null;
                    }
                    reverse = swap;
                    if (reverse) {
                        var tmpEntity = sourceERDEntity;
                        sourceERDEntity = targetERDEntity;
                        targetERDEntity = tmpEntity;
                    }
                } catch (DBException e) {
                    log.error("Error reading constraints", e);
                }
                if (isAssociationExists(sourceERDEntity, targetERDEntity)) {
                    return null;
                }
            }
            DBSEntity srcEntityObject = sourceERDEntity.getObject();
            DBSEntity targetEntityObject = targetERDEntity.getObject();
            DBVEntity vEntity = DBVUtils.getVirtualEntity(srcEntityObject, true);
            assert vEntity != null;

            DBVEntityForeignKey vfk = EditForeignKeyPage.createVirtualForeignKey(
                vEntity,
                targetEntityObject,
                new EditForeignKeyPage.FKType[] {
                    EditForeignKeyPage.FK_TYPE_LOGICAL
                },
                reverse ? refAttrs : srcAttrs,
                reverse ? srcAttrs : refAttrs);
            if (vfk == null) {
                return null;
            }
            this.sourceEntity = sourceERDEntity;
            this.targetEntity = targetERDEntity;
            vEntity.persistConfiguration();
            association = new ERDAssociation(vfk, sourceERDEntity, targetERDEntity, true);
        } else {
            if (sourceEntity != null && targetEntity != null) {
                association = new ERDAssociation(sourceEntity, targetEntity, true);
            }
        }
        if (association != null) {
            association.resolveAttributes();
        }
        return association;
    }

    @Nullable
    public ERDEditorPart getEditor() {
        return editor;
    }

    public void setEditor(@Nullable ERDEditorPart editor) {
        this.editor = editor;
    }

    protected boolean needToSwapForeignKeyDirection(
        @NotNull DBRProgressMonitor monitor, @NotNull List<DBSEntityAttribute> srcAttrs, @NotNull List<DBSEntityAttribute> targetAttrs
    ) throws DBException {
        return DBVUtils.shouldSwapVirtualForeignKeyDirection(monitor, srcAttrs, targetAttrs);
    }
}
