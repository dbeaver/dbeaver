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
package org.jkiss.dbeaver.ext.postgresql.model.jdbc;

import com.dbeaver.jdbc.wrapper.JDBCDriverWrapper;
import com.dbeaver.jdbc.wrapper.JDBCWrapperLoader;
import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.exec.DBCTransactionManager.TransactionState;

import java.sql.Connection;
import java.sql.SQLException;

/** Native pgJDBC operations loaded with the connection's driver. */
public interface PostgreDriverWrapper extends JDBCDriverWrapper {
    @NotNull
    static PostgreDriverWrapper load(@NotNull ClassLoader driverLoader) throws SQLException {
        return JDBCWrapperLoader.load(PostgreDriverWrapper.class, driverLoader, PostgreDriverWrapper.class,
            "org.jkiss.dbeaver.ext.postgresql.model.jdbc.internal.PostgreDriverWrapperImpl");
    }

    @NotNull
    TransactionState getTransactionState(@NotNull Connection connection) throws SQLException;
}
