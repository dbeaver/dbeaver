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
package org.jkiss.dbeaver.ext.trino.model;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.DBException;
import org.jkiss.dbeaver.ext.generic.model.GenericDataSource;
import org.jkiss.dbeaver.ext.generic.model.GenericSQLDialect;
import org.jkiss.dbeaver.model.DBPDataSourceContainer;
import org.jkiss.dbeaver.model.exec.DBCQueryTransformType;
import org.jkiss.dbeaver.model.exec.DBCQueryTransformer;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.impl.sql.QueryTransformerLimit;
import org.jkiss.dbeaver.model.runtime.DBRProgressMonitor;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.utils.CommonUtils;

import java.util.Map;
import java.util.Set;

public class TrinoDataSource extends GenericDataSource {
    private static final Map<String, Set<Integer>> LAMBDA_ARGUMENTS = Map.ofEntries(
        Map.entry("ALL_MATCH", Set.of(2)),
        Map.entry("ANY_MATCH", Set.of(2)),
        Map.entry("ARRAY_SORT", Set.of(2)),
        Map.entry("FILTER", Set.of(2)),
        Map.entry("MAP_FILTER", Set.of(2)),
        Map.entry("MAP_ZIP_WITH", Set.of(3)),
        Map.entry("NONE_MATCH", Set.of(2)),
        Map.entry("REDUCE", Set.of(3, 4)),
        Map.entry("REGEXP_REPLACE", Set.of(3)),
        Map.entry("TRANSFORM", Set.of(2)),
        Map.entry("TRANSFORM_KEYS", Set.of(2)),
        Map.entry("TRANSFORM_VALUES", Set.of(2)),
        Map.entry("ZIP_WITH", Set.of(3))
    );

    private static final SQLDialectFeatures DIALECT_FEATURES = new AbstractSQLDialectFeatures() {
        @NotNull
        @Override
        public Map<String, Set<Integer>> getLambdaCallArgumentPositions() {
            return LAMBDA_ARGUMENTS;
        }

        @NotNull
        @Override
        public Set<String> getTypedLiteralPrefixes() {
            return Set.of("DECIMAL", "UUID", "IPADDRESS");
        }
    };

    TrinoDataSource(
        @NotNull DBRProgressMonitor monitor,
        @NotNull DBPDataSourceContainer container,
        @NotNull TrinoMetaModel metaModel
    ) throws DBException {
        super(monitor, container, metaModel, new TrinoDialect());
    }

    private static final class TrinoDialect extends GenericSQLDialect {
        private TrinoDialect() {
            super("Generic", GenericSQLDialect.GENERIC_DIALECT_ID);
            this.systemCatalog = GenericSQLDialect.INFORMATION_SCHEMA_IGNORE_CASE;
        }

        @NotNull
        @Override
        public SQLDialectFeatures getDialectFeatures() {
            return DIALECT_FEATURES;
        }
    }

    @NotNull
    @Override
    public ErrorType discoverErrorType(@NotNull Throwable error) {
        String message = error.getMessage();
        if (CommonUtils.isNotEmpty(message)) {
            if (message.contains("Connection is closed") || message.contains("Connection is already closed")) {
                return ErrorType.CONNECTION_LOST;
            }
            if (CommonUtils.isNotEmpty(message) && message.contains("SQL Error [13]:")) {
                // io.trino.spi.StandardErrorCode.NOT_SUPPORTED(13, USER_ERROR)
                return ErrorType.FEATURE_UNSUPPORTED;
            }
            if (CommonUtils.isNotEmpty(message) && message.contains("Error [22]:")) {
                // io.trino.spi.StandardErrorCode.TRANSACTION_ALREADY_ABORTED(22, USER_ERROR)
                return ErrorType.TRANSACTION_ABORTED;
            }
        }
        return super.discoverErrorType(error);
    }

    @Nullable
    @Override
    public DBCQueryTransformer createQueryTransformer(@NotNull DBCQueryTransformType type) {
        if (type == DBCQueryTransformType.RESULT_SET_LIMIT) {
            return new QueryTransformerLimit(false, false);
        }
        return null;
    }
}
