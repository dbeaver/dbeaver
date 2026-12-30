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
package org.jkiss.dbeaver.ext.duckdb.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.ext.generic.model.GenericSQLDialect;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.parser.rules.SQLDollarQuoteRule;
import org.jkiss.dbeaver.model.text.parser.TPRule;
import org.jkiss.dbeaver.model.text.parser.TPRuleProvider;
import org.jkiss.utils.CommonUtils;

import java.util.List;
import java.util.Locale;

public final class DuckDBSQLDialect extends GenericSQLDialect implements TPRuleProvider {

    public DuckDBSQLDialect() {
        systemCatalog = (schema, table) -> DuckMetaModel.SYSTEM_SCHEMA_NAMES.contains(schema.toLowerCase(Locale.ROOT));
    }

    private static final List<String> DUCKDB_KEYWORDS = List.of(
        "INSTALL",
        "LOAD"
    );

    private static final SQLDialectFeatures DIALECT_FEATURES = new AbstractSQLDialectFeatures() {
        @NotNull
        @Override
        public CollectionConstructorSyntax getCollectionConstructorSyntax() {
            return CollectionConstructorSyntax.DUCKDB;
        }
    };

    @NotNull
    @Override
    public SQLDialectFeatures getDialectFeatures() {
        return DIALECT_FEATURES;
    }

    @Override
    public void initDriverSettings(@NotNull JDBCSession session, @NotNull JDBCDataSource dataSource, @NotNull JDBCDatabaseMetaData metaData) {
        super.initDriverSettings(session, dataSource, metaData);
        addSQLKeywords(DUCKDB_KEYWORDS);
    }

    @NotNull
    @Override
    public TPRule[] extendRules(@Nullable DBPDataSourceContainer dataSource, @NotNull TPRuleProvider.RulePosition position) {
        if (position == TPRuleProvider.RulePosition.INITIAL || position == TPRuleProvider.RulePosition.PARTITION) {
            boolean ddPlain = false;
            boolean ddTag = false;
            if (dataSource != null) {
                ddPlain = CommonUtils.getBoolean(dataSource.getConnectionConfiguration().getProviderProperty(DuckDBConstants.PROP_DD_PLAIN_STRING), false);
                ddTag = CommonUtils.getBoolean(dataSource.getConnectionConfiguration().getProviderProperty(DuckDBConstants.PROP_DD_TAG_STRING), false);
            }

            return new TPRule[] {
                new SQLDollarQuoteRule(
                    position == RulePosition.PARTITION,
                    true,
                    ddTag,
                    ddPlain
                )
            };
        }
        return new TPRule[0];
    }

    @Override
    public boolean supportsAliasInSelect() {
        return true;
    }
}
