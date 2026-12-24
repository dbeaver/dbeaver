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
package org.jkiss.dbeaver.model.sql.semantics.completion;

import org.eclipse.jface.text.BadLocationException;
import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.DBIcon;
import org.jkiss.dbeaver.model.DBPImage;
import org.jkiss.dbeaver.model.DBPObject;
import org.jkiss.dbeaver.model.DBValueFormatting;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableParametrized;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionAnalyzer;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionContext;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionHelper;
import org.jkiss.dbeaver.model.sql.completion.SQLCompletionRequest;
import org.jkiss.dbeaver.model.sql.semantics.context.SQLQueryConnectionDummyContext;
import org.jkiss.dbeaver.model.stm.LSMInspections;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.utils.Pair;

import java.lang.reflect.InvocationTargetException;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;


public class SQLQueryCompletionAnalyzer implements DBRRunnableParametrized<DBRProgressMonitor> {

    private static final Log log = Log.getLog(SQLCompletionAnalyzer.class);

    @NotNull
    private final Function<DBRProgressMonitor, SQLQueryCompletionContext> completionContextSupplier;
    @NotNull
    protected final SQLCompletionRequest request;
    @NotNull
    private final Supplier<Integer> currentCompletionOffsetSupplier;
    @NotNull
    private final AtomicReference<Pair<Integer, List<SQLQueryCompletionProposal>>> result = new AtomicReference<>(Pair.of(
        null,
        Collections.emptyList()
    ));
    private SQLQueryCompletionProposalContext proposalContext;
    private boolean tablePartitionsHidden;

    public SQLQueryCompletionAnalyzer(
        @NotNull Function<DBRProgressMonitor, SQLQueryCompletionContext> completionContextSupplier,
        @NotNull SQLCompletionRequest request,
        @NotNull Supplier<Integer> currentCompletionOffsetSupplier
    ) {
        this.completionContextSupplier = completionContextSupplier;
        this.request = request;
        this.currentCompletionOffsetSupplier = currentCompletionOffsetSupplier;
    }

    @Override
    public void run(@NotNull DBRProgressMonitor monitor) throws InvocationTargetException, InterruptedException {
        this.tablePartitionsHidden = false;
        SQLQueryCompletionContext completionContext = this.completionContextSupplier.apply(monitor);
        //        while (completionContext.getRequestOffset() != this.completionRequestPostion.getOffset()) {
        //            // Context preparation was initiated after the parsing when the user stopped typing,
        //            // but then he started typing again, before the context preparation was finished.
        //            // No need to proceed with actual proposals preparation, we can just repeat the completion context preparation.
        //            completionContext = this.editor.obtainCompletionContext(this.completionRequestPostion);
        //        }

        Pair<Integer, List<SQLQueryCompletionProposal>> result;
        SQLCompletionContext requestContext = this.request.getContext();
        if (completionContext != null && requestContext.getDataSource() != null && requestContext.getExecutionContext() != null) {
            // TODO don't we want to be able to accomplish subqueries and such even without the connection?
            this.proposalContext = this.createProposalContext(completionContext);
            List<SQLQueryCompletionProposal> proposals = this.prepareContextfulCompletion(monitor, completionContext);
            result = Pair.of(completionContext.getRequestOffset(), proposals);
        } else {
            int completionRequestPosition = completionContext != null
                ? completionContext.getRequestOffset()
                : this.currentCompletionOffsetSupplier.get();
            result = Pair.of(completionRequestPosition, Collections.emptyList());
        }

        this.result.set(result);
    }

    @NotNull
    protected SQLQueryCompletionProposalContext createProposalContext(@NotNull SQLQueryCompletionContext completionContext) {
        return new SQLQueryCompletionProposalContext(this.request, completionContext.getRequestOffset());
    }

    @Nullable
    private String getTextFragmentAt(int offset, int length) {
        if (offset >= 0 && offset + length <= this.request.getDocument().getLength()) {
            try {
                return this.request.getDocument().get(offset, length);
            } catch (BadLocationException e) {
                return null;
            }
        } else {
            return null;
        }
    }

    @NotNull
    private List<SQLQueryCompletionProposal> prepareContextfulCompletion(
        @NotNull DBRProgressMonitor monitor,
        @NotNull SQLQueryCompletionContext completionContext
    ) {
        Collection<SQLQueryCompletionSet> completionSets = completionContext.prepareProposal(monitor, this.request);
        SQLQueryCompletionTextProvider textProvider = new SQLQueryCompletionTextProvider(this.request, completionContext, monitor);
        boolean hasNonPartitionTableOrView = completionSets.stream()
            .flatMap(set -> set.getItems().stream())
            .filter(SQLQueryCompletionItem.SQLTableNameCompletionItem.class::isInstance)
            .map(SQLQueryCompletionItem::getObject)
            .filter(object -> !SQLQueryConnectionDummyContext.isDummyObject(object))
            .anyMatch(SQLCompletionHelper::isNonPartitionTableOrView);

        List<SQLQueryCompletionProposal> proposals = new LinkedList<>();

        // FIXME forcibly exclude duplicated completions for now;
        //  correct fix requires better completion scenarios distinguishing to not prepare unnecessary items at all
        Set<String> texts = new HashSet<>();
        for (SQLQueryCompletionSet completionSet : completionSets) {
            for (SQLQueryCompletionItem item : completionSet.getItems()) {
                DBSObject object = SQLQueryConnectionDummyContext.isDummyObject(item.getObject()) ? null : item.getObject();
                boolean unreferencedPartition = isUnreferencedPartition(item, object);
                if (hasNonPartitionTableOrView && unreferencedPartition) {
                    this.tablePartitionsHidden = true;
                    continue;
                }
                String text = item.apply(textProvider);
                if (texts.add(text)) {
                    String decoration = item.apply(SQLQueryCompletionExtraTextProvider.INSTANCE);
                    String description = item.apply(SQLQueryCompletionDescriptionProvider.INSTANCE);
                    String replacementString = this.prepareReplacementString(item, text, completionContext);
                    SQLQueryCompletionProposal proposal = this.createProposal(
                        item.getKind(),
                        object,
                        this.prepareProposalImage(item),
                        text,
                        decoration,
                        description,
                        replacementString,
                        completionSet.getReplacementPosition(),
                        completionSet.getReplacementLength(),
                        item.getFilterInfo(),
                        item.getScore()
                    );
                    proposal.setUnreferencedPartition(unreferencedPartition);
                    proposals.add(proposal);
                }
            }
        }

        return proposals;
    }

    /**
     * Checks whether the item proposes a table partition which is not referenced in the query yet.
     * Partitions already used in the query are always proposed, so they can be used as qualifiers.
     */
    private static boolean isUnreferencedPartition(@NotNull SQLQueryCompletionItem item, @Nullable DBSObject object) {
        return item instanceof SQLQueryCompletionItem.SQLTableNameCompletionItem tableItem
            && !tableItem.isUsed
            && SQLCompletionHelper.isTablePartition(object);
    }

    @NotNull
    protected SQLQueryCompletionProposal createProposal(
        @NotNull SQLQueryCompletionItemKind itemKind,
        @Nullable DBSObject object,
        @Nullable DBPImage image,
        @Nullable String displayString,
        @Nullable String decorationString,
        @NotNull String description,
        @NotNull String replacementString,
        int replacementOffset,
        int replacementLength,
        @Nullable SQLQueryWordEntry filterString,
        int proposalScore
    ) {
        return new SQLQueryCompletionProposal(
            this.proposalContext,
            itemKind,
            object,
            image,
            displayString,
            decorationString,
            description,
            replacementString,
            replacementOffset,
            replacementLength,
            filterString,
            proposalScore
        );
    }

    @NotNull
    private String prepareReplacementString(
        @NotNull SQLQueryCompletionItem item,
        @NotNull String text,
        @NotNull SQLQueryCompletionContext completionContext
    ) {
        LSMInspections.SyntaxInspectionResult inspectionResult = completionContext.getInspectionResult();
        boolean whitespaceNeeded = item.getKind() == SQLQueryCompletionItemKind.RESERVED || (
            !text.endsWith(" ") && this.proposalContext.isInsertSpaceAfterProposal() && (
                (inspectionResult.expectingTableReference() && item.getKind().isTableName) ||
                    ((inspectionResult.expectingColumnReference() || inspectionResult.expectingColumnName()) && item.getKind().isColumnName) ||
                    item.getKind() == SQLQueryCompletionItemKind.SCRIPT_VARIABLE ||
                    item.getKind() == SQLQueryCompletionItemKind.LOCAL_VARIABLE
            )
        );
        return whitespaceNeeded ? text + " " : text;
    }

    @NotNull
    public List<? extends SQLQueryCompletionProposal> getResult() {
        return this.result.get().getSecond();
    }

    public Integer getActualContextOffset() {
        return this.result.get().getFirst();
    }

    public boolean hasHiddenTablePartitions() {
        return this.tablePartitionsHidden;
    }

    @NotNull
    protected DBPImage prepareProposalImage(@NotNull SQLQueryCompletionItem item) {
        return switch (item.getKind()) {
            case SCHEMA, CATALOG, UNKNOWN -> DBValueFormatting.getObjectImage(item.getObject());
            case TYPE -> item.getObject() == null ? DBIcon.TREE_DATA_TYPE : DBValueFormatting.getObjectImage(item.getObject());
            case RESERVED -> DBIcon.SQL_TEXT;
            case SUBQUERY_ALIAS, RELATED_SUBQUERY_ALIAS -> DBIcon.TREE_TABLE_ALIAS;
            case DERIVED_COLUMN_NAME -> DBIcon.TREE_DERIVED_COLUMN;
            case NEW_TABLE_NAME, USED_TABLE_NAME, RELATED_TABLE_NAME -> {
                DBPObject object = item.getObject();
                yield object == null ? DBIcon.TREE_TABLE : DBValueFormatting.getObjectImage(object);
            }
            case TABLE_COLUMN_NAME -> DBIcon.TREE_COLUMN;
            case GLOBAL_PSEUDO_COLUMN, SCRIPT_VARIABLE, LOCAL_VARIABLE -> DBIcon.TREE_ATTRIBUTE;
            case COMPOSITE_FIELD_NAME -> DBIcon.TREE_DATA_TYPE;
            case JOIN_CONDITION -> DBIcon.TREE_CONSTRAINT;
            case PROCEDURE -> item.getObject() == null ? DBIcon.TREE_FUNCTION : DBValueFormatting.getObjectImage(item.getObject());
            default -> throw new IllegalStateException("Unexpected completion item kind " + item.getKind());
        };
    }
}
