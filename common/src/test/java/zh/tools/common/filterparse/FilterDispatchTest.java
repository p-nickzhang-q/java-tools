package zh.tools.common.filterparse;

import cn.hutool.core.exceptions.ValidateException;
import cn.hutool.core.exceptions.UtilException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import zh.tools.common.filterparse.enums.Operator;
import zh.tools.common.filterparse.filterparse.BaseParse;
import zh.tools.common.filterparse.filterparse.ListParse;
import zh.tools.common.filterparse.filterparse.MapParse;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FilterDispatchTest {

    private final ParseStrategy strategy = mock(ParseStrategy.class);

    @ParameterizedTest
    @CsvSource({
            "$start, START", "$ge, GE", "$gt, GT", "$lt, LT", "$end, END",
            "$le, LE", "$between, BETWEEN", "$ne, NE", "$eq, EQ",
            "$or, OR", "$and, AND", "$n, N", "$nn, NN"
    })
    void resolvesExplicitOperatorTokens(String token, Operator expected) {
        assertEquals(expected, Operator.getByOperator(token).orElse(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "$unknown", "$GT", " $eq", "Fuzzy"})
    void doesNotNormalizeUnknownTokens(String token) {
        assertFalse(Operator.getByOperator(token).isPresent());
    }

    @Test
    void nullTokenResolvesToFirstUnnamedOperatorForCompatibility() {
        assertEquals(Operator.Fuzzy, Operator.getByOperator(null).orElse(null));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t", "\r\n"})
    void ignoresNullAndBlankScalarValues(String value) {
        new BaseParse(strategy).parse("name", value);
        verifyNoInteractions(strategy);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\u3000", "\u00a0", "\u2003"})
    void preservesExistingUnicodeBlankHandling(String value) {
        new BaseParse(strategy).parse("name", value);
        verifyNoInteractions(strategy);
    }

    @Test
    void preservesNonBlankStringWhitespace() {
        new BaseParse(strategy).parse("name", " Alice ");
        verify(strategy).equal("name", " Alice ");
        verifyNoMoreInteractions(strategy);
    }

    @Test
    void unknownTokenIsALiteralValue() {
        new BaseParse(strategy).parse("name", "$unknown");
        verify(strategy).equal("name", "$unknown");
        verifyNoMoreInteractions(strategy);
    }

    @ParameterizedTest
    @ValueSource(strings = {"%Alice%", "Alice%", "%Alice", "%", "100% ready"})
    void preservesWildcardStrings(String value) {
        new BaseParse(strategy).parse("name", value);
        verify(strategy).fuzzy("name", value);
        verifyNoMoreInteractions(strategy);
    }

    @ParameterizedTest
    @MethodSource("scalarValues")
    void preservesNonStringScalarValues(Object value) {
        new BaseParse(strategy).parse("age", value);
        verify(strategy).equal(eq("age"), same(value));
        verifyNoMoreInteractions(strategy);
    }

    static Stream<Object> scalarValues() {
        return Stream.of(0, 18L, false, new Object());
    }

    @Test
    void nullMarkersUseTheNoValueParserOverload() {
        new BaseParse(strategy).parse("deletedAt", "$n");
        new BaseParse(strategy).parse("createdAt", "$nn");
        verify(strategy).nullProcess("deletedAt");
        verify(strategy).notNull("createdAt");
        verifyNoMoreInteractions(strategy);
    }

    @Test
    void dispatchesExplicitComparisonsWithoutConvertingValues() {
        Object value = new Object();
        List<Object> range = Arrays.asList(10, 20);
        Operator.EQ.getParseInstanceAndParse("age", value, strategy);
        Operator.NE.getParseInstanceAndParse("age", value, strategy);
        Operator.GT.getParseInstanceAndParse("age", value, strategy);
        Operator.GE.getParseInstanceAndParse("age", value, strategy);
        Operator.LT.getParseInstanceAndParse("age", value, strategy);
        Operator.LE.getParseInstanceAndParse("age", value, strategy);
        Operator.BETWEEN.getParseInstanceAndParse("age", range, strategy);
        verify(strategy).equal("age", value);
        verify(strategy).notEqual("age", value);
        verify(strategy).greaterThan("age", value);
        verify(strategy).greaterEqual("age", value);
        verify(strategy).lessThan("age", value);
        verify(strategy).lessEqual("age", value);
        verify(strategy).between(eq("age"), same(range));
        verifyNoMoreInteractions(strategy);
    }

    @Test
    void dateBoundaryParsersConvertNonNullValuesToStrings() {
        Operator.START.getParseInstanceAndParse("date", 20260101, strategy);
        Operator.END.getParseInstanceAndParse("date", "2026-01-31", strategy);
        Operator.START.getParseInstanceAndParse("date", null, strategy);
        Operator.END.getParseInstanceAndParse("date", null, strategy);
        verify(strategy).start("date", "20260101");
        verify(strategy).end("date", "2026-01-31");
        verifyNoMoreInteractions(strategy);
    }

    @Test
    void listDispatchDistinguishesMembershipAndLogicalGroups() {
        List<Object> values = Arrays.asList(10, 20);
        ListParse parser = new ListParse(strategy);
        parser.parse("age", values);
        parser.parse("$and", values);
        parser.parse("$or", values);
        verify(strategy).in(eq("age"), same(values));
        verify(strategy).and(same(values));
        verify(strategy).or(same(values));
        verifyNoMoreInteractions(strategy);
    }

    @Test
    void mapDispatchPreservesComparisonAndLogicalGroupValues() {
        Map<String, Object> comparisons = new LinkedHashMap<>();
        comparisons.put("$ge", 10);
        comparisons.put("$lt", 20);
        Map<String, Object> group = Collections.singletonMap("active", true);
        MapParse parser = new MapParse(strategy);
        parser.parse("age", comparisons);
        parser.parse("$and", group);
        parser.parse("$or", group);
        verify(strategy).greaterEqual("age", 10);
        verify(strategy).lessThan("age", 20);
        verify(strategy).and(same(group));
        verify(strategy).or(same(group));
        verifyNoMoreInteractions(strategy);
    }

    @Test
    void forwardsNestedEntityMapWithoutCopying() {
        Map<String, Object> child = Collections.singletonMap("name", "IT");
        new MapParse(strategy).parse("department", child);
        verify(strategy).childEntityProcess(eq("department"), same(child));
        verifyNoMoreInteractions(strategy);
    }

    @Test
    void recognizedNonLogicalFieldsRemainIgnoredForContainers() {
        new ListParse(strategy).parse("$eq", Arrays.asList(10, 20));
        new MapParse(strategy).parse("$eq", Collections.singletonMap("name", "Alice"));
        verifyNoInteractions(strategy);
    }

    @Test
    void scalarValueOperatorStillRequiresAnArgument() {
        UtilException exception = assertThrows(UtilException.class,
                () -> new BaseParse(strategy).parse("age", "$gt"));
        assertTrue(hasCause(exception, ValidateException.class));
        verifyNoInteractions(strategy);
    }

    @Test
    void explicitEqualityStillForwardsNullInsteadOfIgnoringIt() {
        Operator.EQ.getParseInstanceAndParse("age", null, strategy);
        verify(strategy).equal("age", null);
        verifyNoMoreInteractions(strategy);
    }

    @Test
    void nullMarkersWithAValueStillUseTheUnsupportedOverload() {
        UtilException exception = assertThrows(UtilException.class,
                () -> Operator.N.getParseInstanceAndParse("age", 18, strategy));
        assertTrue(hasCause(exception, ValidateException.class));
        verifyNoInteractions(strategy);
    }

    @Test
    void preservesReflectiveWrappingOfAdapterFailures() {
        IllegalStateException failure = new IllegalStateException("adapter failure");
        doThrow(failure).when(strategy).equal("age", 18);
        UtilException exception = assertThrows(UtilException.class,
                () -> Operator.EQ.getParseInstanceAndParse("age", 18, strategy));
        assertTrue(hasCause(exception, IllegalStateException.class));
    }

    private static boolean hasCause(Throwable exception, Class<? extends Throwable> type) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }
}
