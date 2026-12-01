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

package org.jkiss.dbeaver.ui.editors.erd.editor;

import org.eclipse.draw2d.Connection;
import org.eclipse.draw2d.IFigure;
import org.eclipse.swt.graphics.Color;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.erd.ERDEntityAttribute;
import org.jkiss.dbeaver.ui.editors.erd.connector.ERDConnection;
import org.jkiss.dbeaver.ui.editors.erd.part.AssociationPart;
import org.jkiss.dbeaver.ui.editors.erd.part.AttributePart;
import org.jkiss.dbeaver.ui.editors.erd.part.EntityPart;
import org.jkiss.dbeaver.utils.ListNode;

import java.util.*;
import java.util.function.Supplier;


public class ERDHighlightingManager {

    private static final Log log = Log.getLog(ERDHighlightingManager.class);

    @NotNull
    private final Map<IFigure, PartHighlighter> highlightedParts = new HashMap<>();

    // we are removing entry somewhere in the middle of the highlighting stack, so reference identity is required,
    // which Color class does not follow, as it supports by-value equivalence
    private static final class HighlightingEntry {
        @NotNull
        private final Supplier<Color> colorResolver;

        HighlightingEntry(@NotNull Supplier<Color> colorResolver) {
            this.colorResolver = colorResolver;
        }

        @NotNull
        private Color getColor() {
            return colorResolver.get();
        }
    }

    @NotNull
    private static Supplier<Color> toColorResolver(@NotNull Color color) {
        if (color == ERDThemeSettings.instance.fkHighlightColor) {
            return () -> ERDThemeSettings.instance.fkHighlightColor;
        }
        if (color == ERDThemeSettings.instance.searchHighlightColor) {
            return () -> ERDThemeSettings.instance.searchHighlightColor;
        }
        return () -> color;
    }

    private final class PartHighlighter {
        @NotNull
        private final IFigure part;
        @NotNull
        private Color originalColor;
        private final boolean originalOpaque;
        @NotNull
        private final LinkedList<HighlightingEntry> highlightings = new LinkedList<>();

        public PartHighlighter(@NotNull IFigure part) {
            this.originalColor = part instanceof Connection ? part.getForegroundColor() : part.getBackgroundColor();
            this.originalOpaque = part.isOpaque();
            this.part = part;
        }

        private void refresh() {
            try {
                if (this.highlightings.isEmpty()) {
                    if (part instanceof ERDConnection connection) {
                        connection.setSelected(false);
                        part.setForegroundColor(originalColor);
                    } else {
                        part.setBackgroundColor(originalColor);
                    }
                    part.setOpaque(originalOpaque);
                } else {
                    if (part instanceof ERDConnection connection) {
                        connection.setSelected(true);
                        part.setForegroundColor(highlightings.getLast().getColor());
                    } else {
                        part.setBackgroundColor(highlightings.getLast().getColor());
                    }
                    part.setOpaque(true);
                }
                part.repaint();
            } catch (Throwable ex) {
                // any of the figure setters may internally use repaint(), and any of them could use
                // internal object model infrastructure of the Eclipse Graphics Editor, which might be partially invalidated
                // due to the underlying mechanics, which are out of the scope of the highlighting logic
                log.warn("Inconsistent highlighting management detected during figure props refresh.", ex);
            }
        }

        private void restoreOriginalColor() {
            if (part instanceof Connection) {
                part.setForegroundColor(originalColor);
            } else {
                part.setBackgroundColor(originalColor);
            }
            part.setOpaque(originalOpaque);
        }

        private void rebaseThemeColor() {
            originalColor = part instanceof Connection ? part.getForegroundColor() : part.getBackgroundColor();
            refresh();
        }

        @NotNull
        public ERDHighlightingHandle highlight(@NotNull Supplier<Color> colorResolver) {
            HighlightingEntry entry = new HighlightingEntry(colorResolver);
            highlightings.addLast(entry);
            this.refresh();
            
            return () -> {
                highlightings.remove(entry);
                if (highlightings.isEmpty()) {
                    highlightedParts.remove(part);
                }
                refresh();
            }; 
        }
        
    }

    @NotNull
    public ERDHighlightingHandle highlight(@NotNull IFigure part, @NotNull Color color) {
        return highlight(part, toColorResolver(color));
    }

    @NotNull
    private ERDHighlightingHandle highlight(@NotNull IFigure part, @NotNull Supplier<Color> colorResolver) {
        return highlightedParts.computeIfAbsent(part, PartHighlighter::new).highlight(colorResolver);
    }

    public void restoreOriginalColors() {
        highlightedParts.values().forEach(PartHighlighter::restoreOriginalColor);
    }

    public void setConnectionColor(@NotNull Connection connection, @NotNull Color color) {
        PartHighlighter highlighter = highlightedParts.get(connection);
        if (highlighter == null) {
            connection.setForegroundColor(color);
        } else {
            highlighter.originalColor = color;
            highlighter.refresh();
        }
    }

    public void reapplyHighlights() {
        highlightedParts.values().forEach(PartHighlighter::rebaseThemeColor);
    }

    @Nullable
    public ERDHighlightingHandle makeHighlightingGroupHandle(@Nullable ListNode<ERDHighlightingHandle> highlightings) {
        if (highlightings == null) {
            return null;
        } else {
            return () -> {
                for (ERDHighlightingHandle highlighting: highlightings) {
                    highlighting.release();
                }
            };
        }
    }

    @Nullable
    public ListNode<ERDHighlightingHandle> highlightRelatedAttributes(
        @NotNull AttributePart attributePart,
        @NotNull Color color
    ) {
        if (!(attributePart.getParent() instanceof EntityPart entityPart)) {
            return null;
        }
        ListNode<ERDHighlightingHandle> highlightings = null;
        for (AssociationPart associationPart : attributePart.getAssociatingBySource()) {
            if (associationPart.getAssociation().getSourceAttributes().contains(attributePart.getAttribute()) ||
                associationPart.getAssociation().getTargetAttributes().contains(attributePart.getAttribute())) {
                highlightings = ListNode.join(highlightings, highlightRelatedAttributes(associationPart, color));
            }
        }
        for (AssociationPart associationPart : attributePart.getAssociatingByTarget()) {
            if (associationPart.getAssociation().getSourceAttributes().contains(attributePart.getAttribute()) ||
                associationPart.getAssociation().getTargetAttributes().contains(attributePart.getAttribute())) {
                highlightings = ListNode.join(highlightings, highlightRelatedAttributes(associationPart, color));
            }
        }
        for (Object connection : entityPart.getSourceConnections()) {
            if (connection instanceof AssociationPart associationPart
                && (associationPart.getAssociation().getSourceAttributes().contains(attributePart.getAttribute()) ||
                associationPart.getAssociation().getTargetAttributes().contains(attributePart.getAttribute()))) {
                highlightings = ListNode.join(highlightings, highlightRelatedAttributes(associationPart, color));
            }
        }
        for (Object connection : entityPart.getTargetConnections()) {
            if (connection instanceof AssociationPart associationPart
                && (associationPart.getAssociation().getSourceAttributes().contains(attributePart.getAttribute()) ||
                associationPart.getAssociation().getTargetAttributes().contains(attributePart.getAttribute()))) {
                highlightings = ListNode.join(highlightings, highlightRelatedAttributes(associationPart, color));
            }
        }

        return highlightings;
    }

    /**
     * The method highlight association and attributes 
     *
     * @param associationPart - {@code AssociationPart}
     * @param color - {@code Color}
     * @return - {@code ListNode<ERDHighlightingHandle>} 
     */
    @Nullable
    public ListNode<ERDHighlightingHandle> highlightRelatedAttributes(
        @NotNull AssociationPart associationPart,
        @NotNull Color color
    ) {
        return highlightRelatedAttributes(associationPart, toColorResolver(color));
    }

    @Nullable
    private ListNode<ERDHighlightingHandle> highlightRelatedAttributes(
        @NotNull AssociationPart associationPart,
        @NotNull Supplier<Color> colorResolver
    ) {
        ListNode<ERDHighlightingHandle> highlightings = null;
        EntityPart sourceEntityPart = null;
        if (associationPart.getSource() instanceof EntityPart entityPartFromSource) {
            sourceEntityPart = entityPartFromSource;
        } else if (associationPart.getSource().getParent() instanceof EntityPart entityPartFromParent) {
            sourceEntityPart = entityPartFromParent;
        }
        List<AttributePart> sourcePartAttributes = getEntityAttributes(
            sourceEntityPart,
            associationPart.getAssociation().getSourceAttributes());
        for (AttributePart attrPart : sourcePartAttributes) {
            highlightings = ListNode.push(highlightings, highlight(attrPart.getFigure(), colorResolver));
        }
        if (associationPart.getSource() instanceof EntityPart entityPart) {
            for (AttributePart attrPart : getEntityAttributes(entityPart, associationPart.getAssociation().getSourceAttributes())) {
                highlightings = ListNode.push(highlightings, highlight(attrPart.getFigure(), colorResolver));
            }
        }

        EntityPart targetEntityPart = null;
        if (associationPart.getTarget() instanceof EntityPart entityPartFromSource) {
            targetEntityPart = entityPartFromSource;
        } else if (associationPart.getTarget().getParent() instanceof EntityPart entityPartFromParent) {
            targetEntityPart = entityPartFromParent;
        }
        List<AttributePart> targetPartAttributes = getEntityAttributes(
            targetEntityPart,
            associationPart.getAssociation().getTargetAttributes());
        for (AttributePart attrPart : targetPartAttributes) {
            highlightings = ListNode.push(highlightings, highlight(attrPart.getFigure(), colorResolver));
        }

        if (associationPart.getTarget() instanceof EntityPart entityPart) {
            for (AttributePart attrPart : getEntityAttributes(entityPart, associationPart.getAssociation().getTargetAttributes())) {
                highlightings = ListNode.push(highlightings, highlight(attrPart.getFigure(), colorResolver));
            }
        }
        return highlightings;
    }


    /**
     * The method highlight association by AssociationPart
     *
     * @param associationPart - {@code AssociationPart}
     * @param color - {@code Color}
     * @return - {@code ListNode<ERDHighlightingHandle>}
     */
    @Nullable
    public ListNode<ERDHighlightingHandle> highlightAssociation(
        @Nullable ListNode<ERDHighlightingHandle> highlightings,
        @NotNull AssociationPart associationPart,
        @NotNull Color color
    ) {
        return highlightAssociation(highlightings, associationPart, toColorResolver(color));
    }

    @Nullable
    public ERDHighlightingHandle highlightSelectedAssociation(
        @NotNull AssociationPart associationPart,
        @NotNull Supplier<Color> colorResolver
    ) {
        ListNode<ERDHighlightingHandle> highlightings = highlightRelatedAttributes(associationPart, colorResolver);
        return makeHighlightingGroupHandle(highlightAssociation(highlightings, associationPart, colorResolver));
    }

    @Nullable
    private ListNode<ERDHighlightingHandle> highlightAssociation(
        @Nullable ListNode<ERDHighlightingHandle> highlightings,
        @NotNull AssociationPart associationPart,
        @NotNull Supplier<Color> colorResolver
    ) {
        if (associationPart.getConnectionFigure() instanceof ERDConnection erdConnection) {
            erdConnection.setSelected(!erdConnection.isSelected());
        }
        highlightings = ListNode.push(highlightings, highlight(associationPart.getFigure(), colorResolver));
        return highlightings;
    }


    /**
     * The method highlight association by AttributePart
     *
     * @param attributePart - {@code AttributePart}
     * @param color - {@code Color}
     * @return - {@code ListNode<ERDHighlightingHandle>}
     */
    @Nullable
    public ListNode<ERDHighlightingHandle> highlightAssociation(
        @Nullable ListNode<ERDHighlightingHandle> highlightings,
        @NotNull AttributePart attributePart, 
        @NotNull Color color
    ) {
        List<AssociationPart> associatingBySource = attributePart.getAssociatingBySource();
        if (associatingBySource == null || associatingBySource.isEmpty()) {
            if (attributePart.getParent() instanceof EntityPart entityPart) {
                associatingBySource = (List<AssociationPart>) entityPart.getSourceConnections();
            }
        }
        for (AssociationPart associationPart : associatingBySource) {
            if (associationPart.getAssociation().getSourceAttributes().contains(attributePart.getAttribute()) ||
                associationPart.getAssociation().getTargetAttributes().contains(attributePart.getAttribute())) {
                highlightings = ListNode.push(highlightings, this.highlight(associationPart.getFigure(), color));
            }
        }
        List<AssociationPart> associatingByTarget = attributePart.getAssociatingByTarget();
        if (associatingByTarget == null || associatingByTarget.isEmpty()) {
            if (attributePart.getParent() instanceof EntityPart entityPart) {
                associatingByTarget = (List<AssociationPart>) entityPart.getTargetConnections();
            }
        }
        for (AssociationPart associationPart : associatingByTarget) {
            if (associationPart.getAssociation().getSourceAttributes().contains(attributePart.getAttribute()) ||
                associationPart.getAssociation().getTargetAttributes().contains(attributePart.getAttribute())) {
                highlightings = ListNode.push(highlightings, this.highlight(associationPart.getFigure(), color));
            }
        }
        return highlightings;
    }

    @NotNull
    private List<AttributePart> getEntityAttributes(@NotNull EntityPart source, @NotNull List<ERDEntityAttribute> columns) {
        List<AttributePart> result = new ArrayList<>(columns.size());
        for (Object attrPart : source.getChildren()) {
            if (attrPart instanceof AttributePart && columns.contains(((AttributePart) attrPart).getAttribute())) {
                result.add((AttributePart) attrPart);
            }
        }
        return result;
    }
    
}
