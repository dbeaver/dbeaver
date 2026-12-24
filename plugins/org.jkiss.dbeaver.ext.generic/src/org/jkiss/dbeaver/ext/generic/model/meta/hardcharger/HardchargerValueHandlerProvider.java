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
package org.jkiss.dbeaver.ext.generic.model.meta.hardcharger;

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;
import org.jkiss.dbeaver.model.DBPDataKind;
import org.jkiss.dbeaver.model.DBPDataSource;
import org.jkiss.dbeaver.model.data.DBDFormatSettings;
import org.jkiss.dbeaver.model.data.DBDValueHandler;
import org.jkiss.dbeaver.model.data.DBDValueHandlerProvider;
import org.jkiss.dbeaver.model.impl.jdbc.data.handlers.JDBCNumberValueHandler;
import org.jkiss.dbeaver.model.impl.jdbc.data.handlers.JDBCStringValueHandler;
import org.jkiss.dbeaver.model.struct.DBSTypedObject;

import java.math.BigDecimal;
import java.sql.Types;

/**
 * Hardcharger value handlers
 */
public class HardchargerValueHandlerProvider implements DBDValueHandlerProvider {

    @Nullable
    @Override
    public DBDValueHandler getValueHandler(
        @NotNull DBPDataSource dataSource,
        @NotNull DBDFormatSettings preferences,
        @NotNull DBSTypedObject typedObject
    ) {
        if (typedObject.getTypeID() == Types.DECIMAL) {
            return new DecimalValueHandler(typedObject, preferences);
        }
        // BIT, INTERVAL and UUID have the JDBC type OTHER, which has no standard handler
        return typedObject.getDataKind() == DBPDataKind.STRING ? JDBCStringValueHandler.INSTANCE : null;
    }

    /**
     * The standard handler parses decimals with a scale as doubles, which rounds values longer than 15-17 digits.
     */
    private static class DecimalValueHandler extends JDBCNumberValueHandler {
        DecimalValueHandler(@NotNull DBSTypedObject type, @NotNull DBDFormatSettings formatSettings) {
            super(type, formatSettings);
        }

        @NotNull
        @Override
        public Class<? extends Number> getNumberType(@NotNull DBSTypedObject type) {
            return BigDecimal.class;
        }
    }
}
