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
package org.jkiss.dbeaver.model.lsm;

import org.jkiss.code.NotNull;
import org.jkiss.dbeaver.model.sql.SQLDialect;
import org.jkiss.dbeaver.model.sql.SQLDialectFeatures;
import org.jkiss.dbeaver.model.sql.SQLSyntaxManager;

import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class LSMAnalyzerParameters {
    private final Map<String, String> knownIdentifierQuotes;
    private final boolean isSqlParametersEnabled;
    private final boolean isAnonymousSqlParametersEnabled;
    private final char anonymousParameterMark;
    private final List<Map.Entry<Integer, Set<String>>> namedParameterPrefixes;
    private final boolean hashLineCommentsEnabled;
    private final boolean slashLineCommentsEnabled;
    private final boolean nestedBlockCommentsSupported;
    private final boolean doubleAmpersandForLogicalAnd;
    private final boolean matchAgainstSupported;
    private final boolean limitBySupported;
    private final boolean clickHouseSelectModifiersSupported;
    private final boolean oracleBlockStatementsSupported;
    private final boolean unparenthesizedSelectSourceSupported;
    private final boolean postgreSQLSymbolicOperatorsSupported;
    private final Set<SQLDialectFeatures.VendorExpressionSyntax> vendorExpressionSyntax;
    private final SQLDialectFeatures.ProceduralSyntaxFamily proceduralSyntaxFamily;
    private final SQLDialectFeatures.TrailingSelectIntoSupport trailingSelectIntoSupport;
    private final Set<String> typeModifierKeywords;
    private final Set<String> typedLiteralPrefixes;
    private final boolean supportsArbitraryTypedLiteralPrefixes;
    private final SQLDialectFeatures.CollectionConstructorSyntax collectionConstructorSyntax;
    private final Set<String> signatureModifierKeywords;
    private final Set<String> knownTypeNames;
    private final SQLDialectFeatures.KnownValues knownValues;
    private final Map<String, Set<Integer>> lambdaCallArgumentPositions;

    private LSMAnalyzerParameters(
        @NotNull Map<String, String> knownIdentifierQuotes,
        boolean isSqlParametersEnabled,
        boolean isAnonymousSqlParametersEnabled,
        char anonymousParameterMark,
        @NotNull List<Map.Entry<Integer, Set<String>>> namedParameterPrefixes,
        boolean hashLineCommentsEnabled,
        boolean slashLineCommentsEnabled,
        boolean nestedBlockCommentsSupported,
        boolean doubleAmpersandForLogicalAnd,
        boolean matchAgainstSupported,
        boolean limitBySupported,
        boolean clickHouseSelectModifiersSupported,
        boolean oracleBlockStatementsSupported,
        boolean unparenthesizedSelectSourceSupported,
        boolean postgreSQLSymbolicOperatorsSupported,
        @NotNull Set<SQLDialectFeatures.VendorExpressionSyntax> vendorExpressionSyntax,
        @NotNull SQLDialectFeatures.ProceduralSyntaxFamily proceduralSyntaxFamily,
        @NotNull SQLDialectFeatures.TrailingSelectIntoSupport trailingSelectIntoSupport,
        @NotNull Set<String> typeModifierKeywords,
        @NotNull Set<String> typedLiteralPrefixes,
        boolean supportsArbitraryTypedLiteralPrefixes,
        @NotNull SQLDialectFeatures.CollectionConstructorSyntax collectionConstructorSyntax,
        @NotNull Set<String> signatureModifierKeywords,
        @NotNull Set<String> knownTypeNames,
        @NotNull SQLDialectFeatures.KnownValues knownValues,
        @NotNull Map<String, Set<Integer>> lambdaCallArgumentPositions
    ) {
        this.knownIdentifierQuotes = knownIdentifierQuotes;
        this.isSqlParametersEnabled = isSqlParametersEnabled;
        this.isAnonymousSqlParametersEnabled = isAnonymousSqlParametersEnabled;
        this.anonymousParameterMark = anonymousParameterMark;
        this.namedParameterPrefixes = namedParameterPrefixes;
        this.hashLineCommentsEnabled = hashLineCommentsEnabled;
        this.slashLineCommentsEnabled = slashLineCommentsEnabled;
        this.nestedBlockCommentsSupported = nestedBlockCommentsSupported;
        this.doubleAmpersandForLogicalAnd = doubleAmpersandForLogicalAnd;
        this.matchAgainstSupported = matchAgainstSupported;
        this.limitBySupported = limitBySupported;
        this.clickHouseSelectModifiersSupported = clickHouseSelectModifiersSupported;
        this.oracleBlockStatementsSupported = oracleBlockStatementsSupported;
        this.unparenthesizedSelectSourceSupported = unparenthesizedSelectSourceSupported;
        this.postgreSQLSymbolicOperatorsSupported = postgreSQLSymbolicOperatorsSupported;
        this.vendorExpressionSyntax = Set.copyOf(vendorExpressionSyntax);
        this.proceduralSyntaxFamily = proceduralSyntaxFamily;
        this.trailingSelectIntoSupport = trailingSelectIntoSupport;
        this.typeModifierKeywords = typeModifierKeywords;
        this.typedLiteralPrefixes = typedLiteralPrefixes;
        this.supportsArbitraryTypedLiteralPrefixes = supportsArbitraryTypedLiteralPrefixes;
        this.collectionConstructorSyntax = collectionConstructorSyntax;
        this.signatureModifierKeywords = signatureModifierKeywords;
        this.knownTypeNames = knownTypeNames;
        this.knownValues = knownValues;
        this.lambdaCallArgumentPositions = lambdaCallArgumentPositions;
    }

    @NotNull
    public Map<String, String> knownIdentifierQuotes() {
        return this.knownIdentifierQuotes;
    }

    public boolean isSqlParametersEnabled() {
        return this.isSqlParametersEnabled;
    }

    public boolean isAnonymousSqlParametersEnabled() {
        return this.isAnonymousSqlParametersEnabled;
    }

    public char anonymousParameterMark() {
        return this.anonymousParameterMark;
    }

    @NotNull
    public List<Map.Entry<Integer, Set<String>>> namedParameterPrefixes() {
        return this.namedParameterPrefixes;
    }

    public boolean hashLineCommentsEnabled() {
        return this.hashLineCommentsEnabled;
    }

    public boolean slashLineCommentsEnabled() {
        return this.slashLineCommentsEnabled;
    }

    public boolean supportsNestedBlockComments() {
        return this.nestedBlockCommentsSupported;
    }

    public boolean usesDoubleAmpersandForLogicalAnd() {
        return this.doubleAmpersandForLogicalAnd;
    }

    public boolean supportsMatchAgainst() {
        return this.matchAgainstSupported;
    }

    public boolean supportsLimitBy() {
        return this.limitBySupported;
    }

    public boolean supportsClickHouseSelectModifiers() {
        return this.clickHouseSelectModifiersSupported;
    }

    public boolean supportsOracleBlockStatements() {
        return this.oracleBlockStatementsSupported;
    }

    public boolean supportsUnparenthesizedSelectSource() {
        return this.unparenthesizedSelectSourceSupported;
    }

    public boolean supportsPostgreSQLSymbolicOperators() {
        return this.postgreSQLSymbolicOperatorsSupported;
    }

    @NotNull
    public Set<SQLDialectFeatures.VendorExpressionSyntax> vendorExpressionSyntax() {
        return this.vendorExpressionSyntax;
    }

    @NotNull
    public SQLDialectFeatures.ProceduralSyntaxFamily proceduralSyntaxFamily() {
        return this.proceduralSyntaxFamily;
    }

    @NotNull
    public SQLDialectFeatures.TrailingSelectIntoSupport trailingSelectIntoSupport() {
        return this.trailingSelectIntoSupport;
    }

    @NotNull
    public Set<String> typeModifierKeywords() {
        return this.typeModifierKeywords;
    }

    @NotNull
    public Set<String> typedLiteralPrefixes() {
        return this.typedLiteralPrefixes;
    }

    public boolean supportsArbitraryTypedLiteralPrefixes() {
        return this.supportsArbitraryTypedLiteralPrefixes;
    }

    @NotNull
    public SQLDialectFeatures.CollectionConstructorSyntax collectionConstructorSyntax() {
        return this.collectionConstructorSyntax;
    }

    @NotNull
    public Set<String> signatureModifierKeywords() {
        return this.signatureModifierKeywords;
    }

    @NotNull
    public Set<String> knownTypeNames() {
        return this.knownTypeNames;
    }

    @NotNull
    public SQLDialectFeatures.KnownValues knownValues() {
        return this.knownValues;
    }

    @NotNull
    public Map<String, Set<Integer>> lambdaCallArgumentPositions() {
        return this.lambdaCallArgumentPositions;
    }

    @NotNull
    public static LSMAnalyzerParameters forDialect(@NotNull SQLDialect dialect, @NotNull SQLSyntaxManager syntaxManager) {
        String[][] identifierQuotes = dialect.getIdentifierQuoteStrings();
        Map<String, String> identifierQuotPairs = Stream.of(identifierQuotes == null ? new String[0][] : identifierQuotes)
            .collect(Collectors.toUnmodifiableMap(q -> q[0], q -> q[1]));

        List<Map.Entry<Integer, Set<String>>> namedParameterPrefixes = Stream.of(Objects.requireNonNull(syntaxManager.getNamedParameterPrefixes()))
            .collect(Collectors.groupingBy(String::length, Collectors.toSet())).entrySet().stream()
            .sorted(Comparator.comparingInt(Map.Entry::getKey))
            .collect(Collectors.toList());

        Set<String> knownTypeNames = dialect.getDataTypes(null).stream()
            .map(name -> name.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT))
            .filter(name -> !name.isEmpty())
            .collect(Collectors.toUnmodifiableSet());

        SQLDialectFeatures features = dialect.getDialectFeatures();
        List<String> lineComments = Arrays.asList(Objects.requireNonNullElseGet(dialect.getSingleLineComments(), () -> new String[0]));
        return new LSMAnalyzerParameters(
            identifierQuotPairs,
            syntaxManager.isParametersEnabled(),
            syntaxManager.isAnonymousParametersEnabled(),
            syntaxManager.getAnonymousParameterMark(),
            namedParameterPrefixes,
            lineComments.contains("#"),
            lineComments.contains("//"),
            dialect.supportsNestedComments(),
            features.usesDoubleAmpersandForLogicalAnd(),
            features.supportsMatchAgainst(),
            features.supportsLimitBy(),
            features.supportsClickHouseSelectModifiers(),
            features.supportsOracleBlockStatements(),
            features.supportsUnparenthesizedSelectSource(),
            features.supportsPostgreSQLSymbolicOperators(),
            features.getVendorExpressionSyntax(),
            features.getProceduralSyntaxFamily(),
            features.getTrailingSelectIntoSupport(),
            features.getTypeModifierKeywords(),
            features.getTypedLiteralPrefixes(),
            features.supportsArbitraryTypedLiteralPrefixes(),
            features.getCollectionConstructorSyntax(),
            features.getSignatureModifierKeywords(),
            knownTypeNames,
            features.getKnownValues(),
            features.getLambdaCallArgumentPositions()
        );
    }
}
