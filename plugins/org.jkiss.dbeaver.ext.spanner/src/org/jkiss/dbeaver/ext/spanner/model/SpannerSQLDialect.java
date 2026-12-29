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
package org.jkiss.dbeaver.ext.spanner.model;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.ext.generic.model.GenericSQLDialect;
import org.jkiss.dbeaver.model.impl.sql.AbstractSQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;

import java.util.Set;

/**
 * Spanner dialect
 */
public class SpannerSQLDialect extends GenericSQLDialect {
    private static final SQLDialectFeatures DIALECT_FEATURES = new AbstractSQLDialectFeatures() {
        @NotNull
        @Override
        public Set<String> getTypedLiteralPrefixes() {
            return Set.of("JSON");
        }
    };

    public SpannerSQLDialect() {
        super("Spanner", "spanner");
        systemCatalog = systemSchemas(INFORMATION_SCHEMA_UPPER);
    }

    @NotNull
    @Override
    public SQLDialectFeatures getDialectFeatures() {
        return DIALECT_FEATURES;
    }

	@Override
	public String[][] getIdentifierQuoteStrings() {
	    return new String[][] {{"`", "`"}};
	}
}
