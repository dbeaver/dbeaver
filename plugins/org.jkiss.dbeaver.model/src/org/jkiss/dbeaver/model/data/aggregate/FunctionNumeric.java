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
package org.jkiss.dbeaver.model.data.aggregate;

import org.jkiss.code.Nullable;

import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * FunctionSum
 */
public abstract class FunctionNumeric implements IAggregateFunction {

    @Nullable
    protected static Number getNumeric(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof Number)) {
            String strValue = value.toString();
            if (strValue == null) {
                return null;
            }
            try {
                value = Double.parseDouble(strValue);
            } catch (NumberFormatException e) {
                // Not a number. Its ok, do not warn
            }
        }
        if (value instanceof Number number) {
            return number;
        }
        return null;
    }

    @Nullable
    protected static Comparable<?> getComparable(@Nullable Object value, boolean aggregateAsStrings) {
        if (!aggregateAsStrings) {
            Number num = FunctionNumeric.getNumeric(value);
            if (num != null) {
                value = num;
            }
        }
        if (value instanceof Comparable<?> comparable) {
            return comparable;
        }
        return null;
    }

    @Nullable
    protected static Number getNumericForAggregation(@Nullable Object value) {
        if (value == null) {
            return null;
        }

        if (value instanceof BigDecimal decimal) {
            return decimal;
        }

        if (value instanceof BigInteger integer) {
            return new BigDecimal(integer);
        }

        if (value instanceof Byte || value instanceof Short
            || value instanceof Integer || value instanceof Long) {
            return BigDecimal.valueOf(((Number) value).longValue());
        }

        if (value instanceof Float || value instanceof Double) {
            double numericValue = ((Number) value).doubleValue();

            if (!Double.isFinite(numericValue)) {
                return numericValue;
            }

            // Preserve the exact stored floating-point value.
            return new BigDecimal(numericValue);
        }

        String strValue = value.toString();

        if (strValue == null) {
            return null;
        }

        try {
            return new BigDecimal(strValue.trim());
        } catch (NumberFormatException e) {
            double numericValue;

            if (value instanceof Number number) {
                numericValue = number.doubleValue();
            } else {
                try {
                    numericValue = Double.parseDouble(strValue);
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }

            if (Double.isFinite(numericValue)) {
                return BigDecimal.valueOf(numericValue);
            }

            return numericValue;
        }
    }
}
