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
import org.jkiss.junit.DBeaverUnitTest;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;

public class AggregateFunctionsTest extends DBeaverUnitTest {
    @NotNull
    private Number createFiniteFallbackNumber() {
        return new Number() {
            @Override
            public int intValue() {
                return 2;
            }

            @Override
            public long longValue() {
                return 2L;
            }

            @Override
            public float floatValue() {
                return 2.0f;
            }

            @Override
            public double doubleValue() {
                return 2.0;
            }

            @NotNull
            @Override
            public String toString() {
                return "not-a-decimal";
            }
        };
    }

    @Test
    public void testSumPreservesBigIntegerPrecision() {
        FunctionSum sum = new FunctionSum();
        BigInteger value = new BigInteger("18446744073709551615");

        sum.accumulate(value, false);

        Assertions.assertEquals(new BigDecimal("18446744073709551615"), sum.getResult(1));
    }

    @Test
    public void testSumPreservesBigDecimalPrecision() {
        FunctionSum sum = new FunctionSum();

        sum.accumulate(new BigDecimal("12345678901234567890.12345"), false);
        sum.accumulate(new BigDecimal("0.00005"), false);

        Assertions.assertEquals(new BigDecimal("12345678901234567890.12350"), sum.getResult(2));
    }

    @Test
    public void testAveragePreservesBigIntegerPrecision() {
        FunctionAvg average = new FunctionAvg();
        BigInteger value = new BigInteger("18446744073709551615");

        average.accumulate(value, false);

        Assertions.assertEquals(new BigDecimal("18446744073709551615"), average.getResult(1));
    }

    @Test
    public void testAverageWithBigDecimalValues() {
        FunctionAvg average = new FunctionAvg();

        average.accumulate(new BigDecimal("10.5"), false);
        average.accumulate(new BigDecimal("20.5"), false);

        Assertions.assertEquals(new BigDecimal("15.5"), average.getResult(2));
    }

    @Test
    public void testEmptySumReturnsNull() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertNull(sum.getResult(0));
    }

    @Test
    public void testEmptyAverageReturnsNull() {
        FunctionAvg average = new FunctionAvg();

        Assertions.assertNull(average.getResult(0));
    }

    @Test
    public void testSumAcceptsNaNString() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate("NaN", false));

        Assertions.assertNull(sum.getResult(1));
    }

    @Test
    public void testSumAcceptsInfinityString() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate("Infinity", false));

        Assertions.assertEquals(Double.POSITIVE_INFINITY, sum.getResult(1));
    }

    @Test
    public void testAverageAcceptsNaNString() {
        FunctionAvg average = new FunctionAvg();

        Assertions.assertTrue(average.accumulate("NaN", false));

        Assertions.assertNull(average.getResult(1));
    }

    @Test
    public void testAverageAcceptsInfinityString() {
        FunctionAvg average = new FunctionAvg();

        Assertions.assertTrue(average.accumulate("Infinity", false));

        Assertions.assertEquals(Double.POSITIVE_INFINITY, average.getResult(1));
    }

    @Test
    public void testSumWithMixedNumericTypes() {
        FunctionSum sum = new FunctionSum();

        sum.accumulate(10, false);
        sum.accumulate(new BigDecimal("20.50"), false);
        sum.accumulate(0.25, false);

        Assertions.assertEquals(
            new BigDecimal("30.75"),
            sum.getResult(3)
        );
    }

    @Test
    public void testAverageWithMixedNumericTypes() {
        FunctionAvg average = new FunctionAvg();

        average.accumulate(10, false);
        average.accumulate(new BigDecimal("20.50"), false);
        average.accumulate(0.25, false);

        Assertions.assertEquals(
            new BigDecimal("10.25"),
            average.getResult(3)
        );
    }

    @Test
    public void testAverageWithNonTerminatingDecimal() {
        FunctionAvg average = new FunctionAvg();

        average.accumulate(new BigDecimal("1"), false);
        average.accumulate(new BigDecimal("0"), false);
        average.accumulate(new BigDecimal("0"), false);

        Assertions.assertEquals(
            0,
            ((BigDecimal) average.getResult(3))
                .compareTo(new BigDecimal("0.3333333333333333333333333333333333"))
        );
    }

    @Test
    public void testSumPreservesPrecisionAcrossMultipleBigIntegers() {
        FunctionSum sum = new FunctionSum();

        sum.accumulate(new BigInteger("18446744073709551615"), false);
        sum.accumulate(new BigInteger("18446744073709551615"), false);

        Assertions.assertEquals(
            new BigDecimal("36893488147419103230"),
            sum.getResult(2)
        );
    }

    @Test
    public void testSumPreservesPrecisionWithNegativeBigInteger() {
        FunctionSum sum = new FunctionSum();

        sum.accumulate(new BigInteger("18446744073709551615"), false);
        sum.accumulate(new BigInteger("-18446744073709551614"), false);

        Assertions.assertEquals(
            BigDecimal.ONE,
            sum.getResult(2)
        );
    }

    @Test
    public void testSumWithLargeBigDecimalAndNegativeInfinity() {
        FunctionSum sum = new FunctionSum();

        sum.accumulate(new BigDecimal("1E+400"), false);
        sum.accumulate("-Infinity", false);

        Assertions.assertEquals(Double.NEGATIVE_INFINITY, sum.getResult(2));
    }

    @Test
    public void testSumWithWhitespacePaddedNumericStrings() {
        FunctionSum sum = new FunctionSum();

        sum.accumulate(" 1 ", false);
        sum.accumulate(" 2 ", false);

        Assertions.assertEquals(new BigDecimal("3"), sum.getResult(2));
    }

    @Test
    public void testAverageWithWhitespacePaddedNumericStrings() {
        FunctionAvg average = new FunctionAvg();

        average.accumulate(" 1 ", false);
        average.accumulate(" 2 ", false);

        Assertions.assertEquals(new BigDecimal("1.5"), average.getResult(2));
    }

    @Test
    public void testAveragePreservesLargeExactIntegerPrecision() {
        FunctionAvg average = new FunctionAvg();

        average.accumulate(
            new BigInteger("340282366920938463463374607431768211506"), false
        );
        average.accumulate(
            new BigInteger("340282366920938463463374607431768211508"), false
        );

        Assertions.assertEquals(
            new BigDecimal("340282366920938463463374607431768211507"),
            average.getResult(2)
        );
    }

    @Test
    public void testSumCombinesPreciseAndSpecialResults() {
        FunctionSum sum = new FunctionSum();

        sum.accumulate(new BigDecimal("3"), false);
        sum.accumulate(createFiniteFallbackNumber(), false);

        Assertions.assertEquals(
            new BigDecimal("5.0"),
            sum.getResult(2)
        );
    }

    @Test
    public void testAverageCombinesPreciseAndSpecialResults() {
        FunctionAvg average = new FunctionAvg();

        average.accumulate(new BigDecimal("3"), false);
        average.accumulate(createFiniteFallbackNumber(), false);

        Assertions.assertEquals(
            new BigDecimal("2.5"),
            average.getResult(2)
        );
    }

    @Test
    public void testSumPreservesFiniteFallbackPrecision() {
        FunctionSum sum = new FunctionSum();

        sum.accumulate("-1E16", false);
        sum.accumulate("1E16D", false);
        sum.accumulate("1D", false);

        Assertions.assertEquals(
            0,
            ((BigDecimal) sum.getResult(3)).compareTo(BigDecimal.ONE)
        );
    }

    @Test
    public void testAveragePreservesFiniteFallbackPrecision() {
        FunctionAvg average = new FunctionAvg();

        average.accumulate("-1E16", false);
        average.accumulate("1E16D", false);
        average.accumulate("1D", false);

        Assertions.assertEquals(
            0,
            ((BigDecimal) average.getResult(3)).compareTo(
                BigDecimal.ONE.divide(
                    BigDecimal.valueOf(3),
                    java.math.MathContext.DECIMAL128
                )
            )
        );
    }

    @Test
    public void testSumWithExtremeExponent() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate("1e2147483647", false));
        Assertions.assertTrue(sum.accumulate("0.1", false));

        Assertions.assertEquals(
            Double.POSITIVE_INFINITY,
            sum.getResult(2)
        );
    }

    @Test
    public void testAverageWithExtremeExponent() {
        FunctionAvg average = new FunctionAvg();

        Assertions.assertTrue(average.accumulate("1e2147483647", false));
        Assertions.assertTrue(average.accumulate("0.1", false));

        Assertions.assertEquals(
            Double.POSITIVE_INFINITY,
            average.getResult(2)
        );
    }

    @Test
    public void testSumRecoversAfterNaN() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate("NaN", false));
        Assertions.assertTrue(sum.accumulate(6, false));

        Assertions.assertEquals(
            new BigDecimal("6"),
            sum.getResult(2)
        );
    }

    @Test
    public void testAverageRecoversAfterNaN() {
        FunctionAvg average = new FunctionAvg();

        Assertions.assertTrue(average.accumulate("NaN", false));
        Assertions.assertTrue(average.accumulate(6, false));

        Assertions.assertEquals(
            new BigDecimal("3"),
            average.getResult(2)
        );
    }

    @Test
    public void testSumWithOppositeInfinities() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate("+Infinity", false));
        Assertions.assertTrue(sum.accumulate("-Infinity", false));

        Assertions.assertNull(sum.getResult(2));
    }

    @Test
    public void testAverageWithOppositeInfinities() {
        FunctionAvg average = new FunctionAvg();

        Assertions.assertTrue(average.accumulate("+Infinity", false));
        Assertions.assertTrue(average.accumulate("-Infinity", false));

        Assertions.assertNull(average.getResult(2));
    }

    @Test
    public void testSumWithNegativeInfinityAndFiniteValue() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate("-Infinity", false));
        Assertions.assertTrue(sum.accumulate(6, false));

        Assertions.assertEquals(
            Double.NEGATIVE_INFINITY,
            sum.getResult(2)
        );
    }

    @Test
    public void testAverageWithNegativeInfinityAndFiniteValue() {
        FunctionAvg average = new FunctionAvg();

        Assertions.assertTrue(average.accumulate("-Infinity", false));
        Assertions.assertTrue(average.accumulate(6, false));

        Assertions.assertEquals(
            Double.NEGATIVE_INFINITY,
            average.getResult(2)
        );
    }

    @Test
    public void testSumRecoversAfterOppositeInfinities() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate("+Infinity", false));
        Assertions.assertTrue(sum.accumulate("-Infinity", false));
        Assertions.assertTrue(sum.accumulate(6, false));

        Assertions.assertEquals(
            new BigDecimal("6"),
            sum.getResult(3)
        );
    }

    @Test
    public void testAverageRecoversAfterOppositeInfinities() {
        FunctionAvg average = new FunctionAvg();

        Assertions.assertTrue(average.accumulate("+Infinity", false));
        Assertions.assertTrue(average.accumulate("-Infinity", false));
        Assertions.assertTrue(average.accumulate(6, false));

        Assertions.assertEquals(
            new BigDecimal("2"),
            average.getResult(3)
        );
    }

    @Test
    public void testSumPreservesCancellationWithZero() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate("1e10001", false));
        Assertions.assertTrue(sum.accumulate("0.0", false));
        Assertions.assertTrue(sum.accumulate("-1e10001", false));
        Assertions.assertTrue(sum.accumulate("1", false));

        Assertions.assertEquals(
            0,
            ((BigDecimal) sum.getResult(4)).compareTo(BigDecimal.ONE)
        );
    }

    @Test
    public void testAveragePreservesCancellationWithZero() {
        FunctionAvg average = new FunctionAvg();

        Assertions.assertTrue(average.accumulate("1e10001", false));
        Assertions.assertTrue(average.accumulate("0.0", false));
        Assertions.assertTrue(average.accumulate("-1e10001", false));
        Assertions.assertTrue(average.accumulate("1", false));

        Assertions.assertEquals(
            0,
            ((BigDecimal) average.getResult(4))
                .compareTo(new BigDecimal("0.25"))
        );
    }

    @Test
    public void testSumPreservesExtremeDecimalAfterZero() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate("0.0", false));
        Assertions.assertTrue(sum.accumulate("1e10001", false));

        Assertions.assertEquals(
            new BigDecimal("1e10001"),
            sum.getResult(2)
        );
    }

    @Test
    public void testSumPreservesSingleExtremeDecimal() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate("1e1000000000", false));

        Assertions.assertEquals(
            new BigDecimal("1e1000000000"),
            sum.getResult(1)
        );
    }

    @Test
    public void testSumPreservesFloatPrecision() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate(1e9f, false));
        Assertions.assertTrue(sum.accumulate(-Math.nextUp(1e9f), false));

        Assertions.assertEquals(
            new BigDecimal("-64"),
            sum.getResult(2)
        );
    }

    @Test
    public void testAveragePreservesFloatPrecision() {
        FunctionAvg average = new FunctionAvg();

        Assertions.assertTrue(average.accumulate(1e9f, false));
        Assertions.assertTrue(average.accumulate(-Math.nextUp(1e9f), false));

        Assertions.assertEquals(
            new BigDecimal("-32"),
            average.getResult(2)
        );
    }

    @Test
    public void testSumPreservesDoublePrecision() {
        FunctionSum sum = new FunctionSum();

        Assertions.assertTrue(sum.accumulate(1e18, false));
        Assertions.assertTrue(sum.accumulate(-Math.nextUp(1e18), false));

        Assertions.assertEquals(
            new BigDecimal("-128"),
            sum.getResult(2)
        );
    }

    @Test
    public void testAveragePreservesDoublePrecision() {
        FunctionAvg average = new FunctionAvg();

        Assertions.assertTrue(average.accumulate(1e18, false));
        Assertions.assertTrue(average.accumulate(-Math.nextUp(1e18), false));

        Assertions.assertEquals(
            new BigDecimal("-64"),
            average.getResult(2)
        );
    }
}
