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

import org.jkiss.code.NotNull;
import org.jkiss.code.Nullable;

import java.math.BigDecimal;

/**
 * FunctionSum
 */
public class FunctionSum extends FunctionNumeric {

    private static final int MAX_SCALE_DIFFERENCE = 10_000;

    private Number result;

    @Override
    public boolean accumulate(@Nullable Object value, boolean aggregateAsStrings) {
        Number num = getNumericForAggregation(value);
        if (num == null) {
            return false;
        }

        if (result == null
            || (result instanceof Double special && Double.isNaN(special))) {
            result = num;
            return true;
        }

        if (result instanceof BigDecimal current
            && num instanceof BigDecimal decimal) {
            result = addDecimals(current, decimal);
        } else if (result instanceof BigDecimal) {
            result = num;
        } else if (num instanceof Double) {
            result = result.doubleValue() + num.doubleValue();
        } else if (Double.isFinite(result.doubleValue())) {
            result = addDecimals(
                BigDecimal.valueOf(result.doubleValue()),
                (BigDecimal) num
            );
        }

        return true;
    }

    @NotNull
    private static Number addDecimals(
        @NotNull BigDecimal current,
        @NotNull BigDecimal decimal
    ) {
        long scaleDifference = Math.abs(
            (long) current.scale() - decimal.scale()
        );

        // Avoid excessive memory allocation when aligning extreme decimal scales.
        if (scaleDifference > MAX_SCALE_DIFFERENCE) {
            if (current.signum() == 0) {
                return decimal;
            }
            if (decimal.signum() == 0) {
                return current;
            }

            // Fall back to double arithmetic when exact addition is impractical.
            return current.doubleValue() + decimal.doubleValue();
        }

        try {
            return current.add(decimal);
        } catch (ArithmeticException e) {
            return current.doubleValue() + decimal.doubleValue();
        }
    }

    @Override
    @Nullable
    public Object getResult(int valueCount) {
        if (result instanceof Double special && Double.isNaN(special)) {
            return null;
        }

        return result;
    }
}
