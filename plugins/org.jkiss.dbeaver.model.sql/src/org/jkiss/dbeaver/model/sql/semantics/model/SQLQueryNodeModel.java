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
package org.jkiss.dbeaver.model.sql.semantics.model;

import org.antlr.v4.runtime.misc.Interval;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.sql.semantics.SQLQueryLexicalScope;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolClass;
import org.jkiss.dbeaver.model.sql.semantics.SQLQuerySymbolOrigin;
import org.jkiss.dbeaver.model.stm.STMTreeNode;
import org.jkiss.dbeaver.model.stm.STMUtils;
import org.jkiss.dbeaver.utils.ListNode;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Represents a query model part in the source text. Connects model with syntax tree and text region.
 */
public abstract class SQLQueryNodeModel {

    @NotNull
    private final Interval region;
    @NotNull
    private final STMTreeNode syntaxNode;
    @Nullable
    private List<SQLQueryNodeModel> subnodes; // TODO validate that subnodes are being registered correctly for all nodes
    @Nullable
    private List<SQLQueryLexicalScope> lexicalScopes = null;
    @Nullable
    private SQLQuerySymbolOrigin tailOrigin = null;

    protected SQLQueryNodeModel(@NotNull Interval region, @NotNull STMTreeNode syntaxNode, @Nullable SQLQueryNodeModel... subnodes) {
        this.region = region;
        this.syntaxNode = syntaxNode;

        if (subnodes == null || subnodes.length == 0) {
            this.subnodes = null;
        } else {
            this.subnodes = Stream.of(subnodes)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(() -> new ArrayList<>(subnodes.length)));
            this.subnodes.sort(Comparator.comparingInt(n -> n.region.a));
        }
    }

    @Nullable
    public SQLQuerySymbolClass getAssociatedSymbolClass() {
        return null;
    }

    protected void setTailOrigin(SQLQuerySymbolOrigin tailOrigin) {
        this.tailOrigin = tailOrigin;
    }

    @Nullable
    public SQLQuerySymbolOrigin getTailOrigin() {
        return this.tailOrigin;
    }

    /**
     * Register lexical scopes, if they haven't been registered yet
     */
    public void registerLexicalScope(@NotNull SQLQueryLexicalScope lexicalScope) {
        List<SQLQueryLexicalScope> scopes = this.lexicalScopes;
        if (scopes == null) {
            this.lexicalScopes = scopes = new ArrayList<>();
        }
        scopes.add(lexicalScope);
    }

    /**
     * Returns lexical scope for the text part in the corresponding position
     */
    public SQLQueryLexicalScope findLexicalScope(int position) {
        List<SQLQueryLexicalScope> scopes = this.lexicalScopes;
        if (scopes != null) {
            for (SQLQueryLexicalScope s : scopes) {
                Interval region = s.getInterval();
                if (region.a <= position && region.b >= position) {
                    return s;
                }
            }
        }

        return null;
    }

    protected void registerSubnode(@NotNull SQLQueryNodeModel subnode) {
        this.subnodes = STMUtils.orderedInsert(this.subnodes, n -> n.region.a, subnode, Comparator.comparingInt(x -> x));
    }

    @NotNull
    public final Interval getInterval() {
        return this.region;
    }

    @NotNull
    public final STMTreeNode getSyntaxNode() {
        return this.syntaxNode;
    }

    /**
     * Apply the visitor
     */
    public final <T, R> R apply(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, @NotNull T arg) {
        return this.applyImpl(visitor, arg);
    }

    protected abstract <R, T> R applyImpl(@NotNull SQLQueryNodeModelVisitor<T, R> visitor, T arg);

    protected SQLQueryNodeModel findChildNodeContaining(int position) { // TODO check it
        return this.findChildNodeContaining(position, false);
    }

    /**
     * Unlike ordinary node lookup, lexical lookup also follows a child's scope in the gap
     * between its parsed interval and the next child (e.g. after an empty JOIN ON condition).
     */
    protected SQLQueryNodeModel findChildNodeForLexicalContext(int position) {
        return this.findChildNodeContaining(position, true);
    }

    private SQLQueryNodeModel findChildNodeContaining(int position, boolean includeTrailingScope) {
        if (this.subnodes != null) {
            if (this.subnodes.size() == 1) {
                // ...[node:...]...
                //    │          └── tail scope of the one and only node
                //    └── region.a of this node
                SQLQueryNodeModel node = this.subnodes.get(0);
                return node.region.a <= position ? node : null;
            } else {
                int index = STMUtils.binarySearchByKey(this.subnodes, n -> n.region.a, position, Comparator.comparingInt(x -> x));
                if (index >= 0) { // Index belongs to the node in question.
                    // ...[...]...[node:...]...[...]...
                    //            └── exact region.a position match
                    SQLQueryNodeModel node = this.subnodes.get(index);
                    int i = index + 1;
                    while (i < this.subnodes.size()) {
                        // Excluding overlapping regions by following forward through unwanted ones.
                        // May happen when range.a position shared between a few nodes for some reason.
                        // For example scenarios with 0-width regions [][..] due to parse errors for incomplete queries.
                        SQLQueryNodeModel next = this.subnodes.get(i++);
                        if (next.region.a > position - 1) {
                            break;
                        } else {
                            node = next;
                            i++;
                        }
                    }
                    return node;
                } else { // Insertion point index belongs to the next node after the node in question.
                    if (~index == 0) {
                        // When the insertion point is the first node:
                        //  - either no nodes presented at all,
                        //  - or all the children nodes' range.a>position,
                        //  so no children node covering the position.
                        return null;
                    } else if (~index == this.subnodes.size()) {
                        // When the insertion point is after the last existing node, the node in question is the last one.
                        // ...[...]...[...]...[node:...]...
                        //                           │   └── position belongs to the tail scope of the last node
                        //                           └── or the actually covered region
                        // So taking the last node.
                        SQLQueryNodeModel node = this.subnodes.getLast();
                        return node.region.a <= position ? node : null;
                    } else {
                        // When the insertion point belongs to the existing index, the node in question is the previous one,
                        // because the existing would have been to the right of the inserted at the insertion point itself.
                        // So taking existing at indexToInsertAt-1.
                        // ...[...]...[node:...]...[]...[...]...
                        //                   └── position belongs to the actually covered region
                        // Ordinary lookup ignores tail scopes inside a known text fragment;
                        // lexical lookup can follow a scope extending into the gap instead.
                        for (int i = ~index - 1; i >= 0; i--) {
                            SQLQueryNodeModel node = this.subnodes.get(i);
                            if (node.region.a <= position && node.region.b >= position - 1) { // if it actually contains position, then ok
                                return node;
                            } else if (node.region.b < position) { // if not, then its region actually ends earlier than the position
                                if (includeTrailingScope && node.findLexicalScope(position) != null) {
                                    return node;
                                }
                                break;
                            }
                            // otherwise try previous, because the current one may be of zero-length
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * The query model node having extra control over its children traverse handling
     */
    public interface NodeSubtreeTraverseControl<N extends SQLQueryNodeModel, C>  {
        /**
         * Handle only the first child immediately, queue others until the first traverse is finished
         */
        default boolean delayRestChildren() {
            return false;
        }

        /**
         * Returns "logical" children of the current node, not necessarily actual children
         */
        @Nullable
        default List<SQLQueryNodeModel> getChildren() {
            return null;
        }

        /**
         * Returns true when non-default query context should be used for the specified child subtree
         */
        default boolean overridesContextForChild(@NotNull N child) {
            return false;
        }

        /**
         * Returns query context for the specified child subtree
         */
        @Nullable
        default C getContextForChild(@NotNull N child, @Nullable C defaultContext) {
            return defaultContext;
        }
    }

    private record NodeExtraContext<N extends SQLQueryNodeModel, C>(
        @NotNull NodeSubtreeTraverseControl<N, C> provider,
        @NotNull N key
    ) {
    }

    private record NodeEntry<N extends SQLQueryNodeModel, C>(
        @Nullable NodeExtraContext<N, C> context,
        @NotNull N node
    ){
    }

    protected static <N extends SQLQueryNodeModel, C> boolean tryTraverseSubtreeSmart(
        @NotNull N subroot,
        @NotNull Class<N> childrenType,
        @Nullable C context,
        @NotNull BiConsumer<N, C> action,
        @NotNull BooleanSupplier cancellationChecker
    ) {
        Set<SQLQueryNodeModel> queued = new HashSet<>();
        queued.add(subroot);
        ListNode<NodeEntry<N, C>> queue = ListNode.of(new NodeEntry<>(null, subroot));

        while (queue != null && !cancellationChecker.getAsBoolean()) {
            ListNode<NodeEntry<N, C>>  stack = ListNode.of(queue.data);
            queue = queue.next;
            while (stack != null && !cancellationChecker.getAsBoolean()) {
                if (stack.data != null) {  // first time handling node
                    NodeEntry<N, C> entry = stack.data;
                    N node = entry.node;
                    List<SQLQueryNodeModel> subnodes = ((SQLQueryNodeModel) node).subnodes;
                    if (subnodes != null) { // children presented, push and handle them at first
                        stack = ListNode.push(stack, null); // push null to separate parent-to-handle from its already processed children
                        boolean delayChildren;
                        List<SQLQueryNodeModel> children;
                        NodeSubtreeTraverseControl<N, C> localContextProvider;
                        if (node instanceof NodeSubtreeTraverseControl<?, ?> c) {
                            //noinspection unchecked
                            localContextProvider = (NodeSubtreeTraverseControl<N, C>) c;
                            delayChildren = c.delayRestChildren();
                            children = c.getChildren();
                            if (children == null) {
                                children = subnodes;
                            }
                        } else {
                            localContextProvider = null;
                            delayChildren = false;
                            children = subnodes;
                        }
                        if (!delayChildren) {
                            children = new ArrayList<>(children);
                            Collections.reverse(children);
                        }
                        int index = 0;
                        for (SQLQueryNodeModel childNode : children) {
                            if (childrenType.isInstance(childNode)) {
                                //noinspection unchecked
                                N child = (N) childNode;
                                NodeExtraContext<N, C> extraContext = localContextProvider != null && localContextProvider.overridesContextForChild(child)
                                    ? new NodeExtraContext<N, C>(localContextProvider, child)
                                    : entry.context;
                                NodeEntry<N, C> childEntry = new NodeEntry<>(extraContext, child);
                                if (delayChildren) {
                                    if (index == 0) {
                                        stack = ListNode.push(stack, childEntry);
                                    } else {
                                        if (queued.add(child)) {
                                            queue = ListNode.push(queue, childEntry);
                                        }
                                    }
                                } else {
                                    stack = ListNode.push(stack, childEntry);
                                }
                            }
                            index++;
                        }
                    } else { // no children, handle immediately
                        applyActionForNode(stack.data, context, action);
                        stack = stack.next;
                    }
                } else { // children already handled, handle the node
                    stack = stack.next;
                    applyActionForNode(stack.data, context, action);
                    stack = stack.next;
                }
            }
        }
        return queue == null && !cancellationChecker.getAsBoolean();
    }

    private static <N extends SQLQueryNodeModel, C> void applyActionForNode(
        @NotNull NodeEntry<N, C> entry,
        @Nullable C context,
        @NotNull BiConsumer<N, C> action
    ) {
        C currContext = entry.context == null ? context : entry.context.provider.getContextForChild(entry.context.key, context);
        action.accept(entry.node, currContext);
    }


    @Nullable
    protected final List<SQLQueryNodeModel> getSubnodes() {
        return this.subnodes;
    }

    /**
     * Just traverse the tree to call action on each node
     */
    protected static <N extends SQLQueryNodeModel, C> boolean tryTraverseSubtreeSimple(
        @NotNull N subroot,
        @NotNull Class<N> childrenType,
        @NotNull Consumer<N> action,
        @NotNull BooleanSupplier cancellationChecker
    ) {
        ListNode<N> stack = ListNode.of(subroot);
        while (stack != null && !cancellationChecker.getAsBoolean()) {
            if (stack.data != null) {  // first time handling node
                SQLQueryNodeModel node = stack.data;
                if (node.subnodes != null) { // children presented, push and handle them at first
                    stack = ListNode.push(stack, null);
                    for (SQLQueryNodeModel child : node.subnodes) {
                        if (childrenType.isInstance(child)) {
                            //noinspection unchecked
                            stack = ListNode.push(stack, (N) child);
                        }
                    }
                } else { // no children, handle immediately
                    action.accept(stack.data);
                    stack = stack.next;
                }
            } else { // children already handled, handle the node
                stack = stack.next;
                action.accept(stack.data);
                stack = stack.next;
            }
        }
        return stack == null && !cancellationChecker.getAsBoolean();
    }
}
