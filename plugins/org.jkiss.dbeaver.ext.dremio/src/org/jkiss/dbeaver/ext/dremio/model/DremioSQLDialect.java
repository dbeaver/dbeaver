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
package org.jkiss.dbeaver.ext.dremio.model;

import org.jkiss.dbeaver.ext.generic.model.GenericSQLDialect;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCDatabaseMetaData;
import org.jkiss.dbeaver.model.exec.jdbc.JDBCSession;
import org.jkiss.dbeaver.model.impl.jdbc.JDBCDataSource;
import org.jkiss.dbeaver.model.sql.SQLDialect;

import java.util.List;

/**
 * Dremio SQL dialect.
 */
public class DremioSQLDialect extends GenericSQLDialect {

    private static final String[][] DREMIO_QUOTE_STRINGS = {
        {"\"", "\""}
    };

    private static final List<String> DREMIO_KEYWORDS = List.of(
        "BRANCH",
        "CATALOG",
        "CONVERT_FROM",
        "CONVERT_TO",
        "EXPIRE",
        "FLATTEN",
        "FOLDER",
        "ICEBERG",
        "METADATA",
        "OPTIMIZE",
        "PARQUET",
        "PDS",
        "QUALIFY",
        "REFLECTION",
        "REFRESH",
        "RETAIN",
        "SNAPSHOTS",
        "SPACE",
        "TAG",
        "VACUUM",
        "VDS",
        "VERSION"
    );

    @Override
    public void initDriverSettings(JDBCSession session, JDBCDataSource dataSource, JDBCDatabaseMetaData metaData) {
        super.initDriverSettings(session, dataSource, metaData);
        addSQLKeywords(DREMIO_KEYWORDS);
    }

    @Override
    public String[][] getIdentifierQuoteStrings() {
        return DREMIO_QUOTE_STRINGS;
    }

    @Override
    public boolean supportsAliasInSelect() {
        return true;
    }

    @Override
    public int getCatalogUsage() {
        return SQLDialect.USAGE_NONE;
    }

    @Override
    public int getSchemaUsage() {
        return SQLDialect.USAGE_ALL;
    }
}
