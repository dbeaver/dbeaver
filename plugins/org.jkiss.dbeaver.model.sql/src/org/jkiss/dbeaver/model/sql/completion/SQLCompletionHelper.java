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
package org.jkiss.dbeaver.model.sql.completion;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.Log;
import org.jkiss.dbeaver.model.*;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.runtime.DBRRunnableWithProgress;
import org.jkiss.dbeaver.model.sql.SQLHelpProvider;
import org.jkiss.dbeaver.model.sql.SQLHelpTopic;
import org.jkiss.dbeaver.model.sql.parser.SQLIdentifierDetector;
import org.jkiss.dbeaver.model.struct.DBSObject;
import org.jkiss.dbeaver.model.struct.DBSObjectFilter;
import org.jkiss.dbeaver.model.struct.DBSObjectReference;
import org.jkiss.dbeaver.model.struct.rdb.DBSTable;
import org.jkiss.dbeaver.model.struct.rdb.DBSTablePartition;
import org.jkiss.dbeaver.model.struct.rdb.DBSView;
import org.jkiss.dbeaver.model.text.TextUtils;
import org.jkiss.dbeaver.utils.RuntimeUtils;
import org.jkiss.utils.CommonUtils;

import java.util.Locale;

/**
 * SQL Completion proposal
 */
public class SQLCompletionHelper {

    private static final Log log = Log.getLog(SQLCompletionHelper.class);

    public static final int ADDITIONAL_INFO_WAIT_TIMEOUT = 3000;

    public static boolean matchesNavigatorFilter(
        @NotNull DBPDataSourceContainer container,
        @NotNull Class<?> objectType,
        @Nullable DBSObject parent,
        @NotNull String name
    ) {
        DBSObjectFilter filter = container.getObjectFilter(objectType, parent, true);
        return filter == null || !filter.isEnabled() || filter.matches(name);
    }

    /**
     * Checks the typed name component independently of any qualifier or alias in the proposal's replacement text.
     */
    public static boolean matchesLegacyObjectName(
        @Nullable DBPNamedObject object,
        @NotNull String identifier,
        @NotNull SQLIdentifierDetector detector,
        boolean searchInsideNames
    ) {
        if (object == null) {
            return false;
        }
        String name = object.getName();
        if (object instanceof DBSObjectReference) {
            // Assistant table completion uses a literal catalog mask rather than a fuzzy metadata match.
            String prefix = detector.removeQuotes(identifier);
            if (!detector.isQuoted(identifier)) {
                name = name.toLowerCase(Locale.ROOT);
                prefix = prefix.toLowerCase(Locale.ROOT);
            }
            return searchInsideNames ? name.contains(prefix) : name.startsWith(prefix);
        }
        String prefix = getLegacyLocalSearchPrefix(identifier, detector);
        return prefix.isEmpty() || (searchInsideNames
            ? TextUtils.fuzzyScore(name, prefix) > 0
            : CommonUtils.startsWithIgnoreCase(name, prefix));
    }

    @NotNull
    static String getLegacyLocalSearchPrefix(@NotNull String identifier, @NotNull SQLIdentifierDetector detector) {
        String prefix = detector.removeQuotes(identifier).toUpperCase(Locale.ENGLISH);
        return prefix.substring(prefix.lastIndexOf(detector.getStructSeparator()) + 1);
    }

    /**
     * Checks whether the given object is a table partition.
     * <p>
     * Unresolved references are classified by the partition flag they provide,
     * see {@link #isTablePartitionReference(DBSObjectReference)}.
     */
    public static boolean isTablePartition(@Nullable DBPNamedObject object) {
        if (object instanceof DBSObjectReference reference) {
            return Boolean.TRUE.equals(isTablePartitionReference(reference));
        }
        return object instanceof DBSTablePartition
            || (object instanceof DBSTable table && table.isPartition());
    }

    /**
     * Checks whether the given object is a table or a view which is not a partition.
     * <p>
     * Unresolved references are classified by the partition flag they provide,
     * see {@link #isTablePartitionReference(DBSObjectReference)}.
     */
    public static boolean isNonPartitionTableOrView(@Nullable DBPNamedObject object) {
        if (object instanceof DBSObjectReference reference) {
            return Boolean.FALSE.equals(isTablePartitionReference(reference))
                && isTableOrViewClass(reference.getObjectClass());
        }
        return (object instanceof DBSTable || object instanceof DBSView) && !isTablePartition(object);
    }

    private static boolean isTableOrViewClass(@Nullable Class<?> objectClass) {
        return objectClass != null
            && (DBSTable.class.isAssignableFrom(objectClass) || DBSView.class.isAssignableFrom(objectClass));
    }

    /**
     * Classifies a table or view reference for partition filtering.
     * Uses the partition flag provided by the reference when available.
     * Returns {@code null} when the reference does not provide this information,
     * so the caller can keep it as a fallback without resolving it.
     */
    @Nullable
    public static Boolean isTablePartitionReference(@NotNull DBSObjectReference reference) {
        Boolean tablePartition = reference.isTablePartition();
        if (tablePartition != null) {
            return tablePartition;
        }
        Class<?> objectClass = reference.getObjectClass();
        if (objectClass != null && DBSTablePartition.class.isAssignableFrom(objectClass)) {
            return true;
        }
        return null;
    }

    /**
     * @param monitor monitor
     * @param context completion context
     * @param object object to get information from
     * @param keywords list of keywords
     * @param keywordType type of keyword
     *
     * @return Information about the object
     */
    @Nullable
    public static String readAdditionalProposalInfo(
        @Nullable DBRProgressMonitor monitor,
        @NotNull SQLCompletionContext context,
        @Nullable DBPNamedObject object,
        String[] keywords,
        @Nullable DBPKeywordType keywordType
    ) {
        if (object != null) {
            if (monitor == null) {
                String[] desc = new String[1];
                RuntimeUtils.runTask(monitor1 ->
                    desc[0] = DBInfoUtils.makeObjectDescription(
                        monitor1,
                        object, true),
                    "Extract object properties info",
                    ADDITIONAL_INFO_WAIT_TIMEOUT);
                return desc[0];
            } else {
                return DBInfoUtils.makeObjectDescription(monitor, object, true);
            }
        } else if (keywordType != null && context.getDataSource() != null && context.isShowServerHelp()) {
            HelpReader helpReader = new HelpReader(context.getDataSource(), keywordType, keywords);
            if (monitor == null) {
                RuntimeUtils.runTask(helpReader, "Read help topic", ADDITIONAL_INFO_WAIT_TIMEOUT);
            } else {
                helpReader.run(monitor);
            }

            return helpReader.info;
        } else {
            return keywords.length == 0 ? null : keywords[0];
        }
    }

    private static String readDataSourceHelp(DBRProgressMonitor monitor, DBPDataSource dataSource, DBPKeywordType keywordType, String keyword) {
        final SQLHelpProvider helpProvider = DBUtils.getAdapter(SQLHelpProvider.class, dataSource);
        if (helpProvider == null) {
            return null;
        }
        final SQLHelpTopic helpTopic = helpProvider.findHelpTopic(monitor, keyword, keywordType);
        if (helpTopic == null) {
            return null;
        }
        if (!CommonUtils.isEmpty(helpTopic.getContents())) {
            return helpTopic.getContents();
        } else if (!CommonUtils.isEmpty(helpTopic.getUrl())) {
            return "<a href=\"" + helpTopic.getUrl() + "\">" + keyword + "</a>";
        } else {
            return null;
        }
    }


    private static class HelpReader implements DBRRunnableWithProgress {
        private final DBPDataSource dataSource;
        private final DBPKeywordType keywordType;
        private final String[] keywords;
        private String info;

        public HelpReader(DBPDataSource dataSource, DBPKeywordType keywordType, String[] keywords) {
            this.dataSource = dataSource;
            this.keywordType = keywordType;
            this.keywords = keywords;
        }

        @Override
        public void run(DBRProgressMonitor monitor) {
            for (String keyword : keywords) {
                info = readDataSourceHelp(monitor, dataSource, keywordType, keyword);
                if (info != null) {
                    break;
                }
            }
            if (CommonUtils.isEmpty(info)) {
                info = "<b>" + keywords[0] + "</b> (" + keywordType.name() + ")";
            }
        }
    }

}
