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
import java.math.MathContext;

/**
 * FunctionAvg
 */
public class FunctionAvg extends FunctionNumeric {

    private final FunctionSum sum = new FunctionSum();

    @Override
    public boolean accumulate(@Nullable Object value, boolean aggregateAsStrings) {
        return sum.accumulate(value, aggregateAsStrings);
    }

    @Nullable
    @Override
    public Object getResult(int valueCount) {
        if (valueCount <= 0) {
            return null;
        }

        Object result = sum.getResult(valueCount);

        if (result instanceof BigDecimal decimal) {
            BigDecimal divisor = BigDecimal.valueOf(valueCount);

            try {
                return decimal.divide(divisor);
            } catch (ArithmeticException e) {
                try {
                    return decimal.divide(divisor, MathContext.DECIMAL128);
                } catch (ArithmeticException ignored) {
                    return decimal.doubleValue() / valueCount;
                }
            }
        }

        if (result instanceof Number number) {
            return number.doubleValue() / valueCount;
        }

        return null;
    }
}
