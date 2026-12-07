package zh.tools.mybatisplus;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import zh.tools.common.map.FilterMap;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class FilterParserTest {

    @Test
    void bindsScalarValuesAndConvertsCamelCaseColumns() {
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap().set("displayName", "Alice"));
        assertEquals("(display_name = ?)", sql(query));
        assertEquals(Arrays.asList("Alice"), parameters(query));
    }

    @ParameterizedTest
    @CsvSource({"$eq, =", "$ne, <>", "$gt, >", "$ge, >=", "$lt, <", "$le, <="})
    void bindsExplicitComparisonValues(String operator, String sqlOperator) {
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap()
                .wrapper("age", value -> value.set(operator, 20)));
        assertEquals("(age " + sqlOperator + " ?)", sql(query));
        assertEquals(Arrays.asList(20), parameters(query));
    }

    @Test
    void bindsMembershipValues() {
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap().set("age", Arrays.asList(18, 25)));
        assertEquals("(age IN (?,?))", sql(query));
        assertEquals(Arrays.asList(18, 25), parameters(query));
    }

    @Test
    void bindsRangeEndpoints() {
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap()
                .wrapper("age", value -> value.set("$between", Arrays.asList(18, 25))));
        assertEquals("(age BETWEEN ? AND ?)", sql(query));
        assertEquals(Arrays.asList(18, 25), parameters(query));
    }

    @ParameterizedTest
    @CsvSource({"$start, >=, '2024-01-01 00:00:00'", "$end, <=, '2024-01-01 23:59:59'"})
    void expandsDateBoundaryValues(String operator, String sqlOperator, String expected) {
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap()
                .wrapper("birthDate", value -> value.set(operator, "2024-01-01")));
        assertEquals("(birth_date " + sqlOperator + " ?)", sql(query));
        assertEquals(Arrays.asList(expected), parameters(query));
    }

    @ParameterizedTest
    @CsvSource({"Alice%, %Alice%", "%Alice, %Alice%", "A%lice, %Alice%"})
    void retainsExistingContainsSemanticsForAnyWildcard(String input, String expected) {
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap().set("name", input));
        assertEquals("(name LIKE ?)", sql(query));
        assertEquals(Arrays.asList(expected), parameters(query));
    }

    @ParameterizedTest
    @CsvSource({"$n, IS NULL", "$nn, IS NOT NULL"})
    void emitsNullPredicatesWithoutParameters(String operator, String predicate) {
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap().set("nickname", operator));
        assertEquals("(nickname " + predicate + ")", sql(query));
        assertTrue(parameters(query).isEmpty());
    }

    @Test
    void ignoresNullAndBlankScalars() {
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap()
                .set("name", " ").set("age", null));
        assertEquals("", sql(query));
        assertTrue(parameters(query).isEmpty());
    }

    @Test
    void preservesListOrGroupParentheses() {
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap().wrapList("$or", group -> {
            group.add(FilterMap.newFilterMap().set("name", "Alice"));
            group.add(FilterMap.newFilterMap().set("age", 25));
        }));
        assertEquals("((name = ? OR age = ?))", sql(query));
        assertEquals(Arrays.asList("Alice", 25), parameters(query));
    }

    @Test
    void preservesNestedLogicalGroups() {
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap().wrapList("$and", group -> {
            group.add(FilterMap.newFilterMap().set("active", true));
            group.add(FilterMap.newFilterMap().wrapList("$or", alternatives -> {
                alternatives.add(FilterMap.newFilterMap().set("age", 18));
                alternatives.add(FilterMap.newFilterMap().set("age", 25));
            }));
        }));
        assertEquals("((active = ? AND (age = ? OR age = ?)))", sql(query));
        assertEquals(Arrays.asList(true, 18, 25), parameters(query));
    }

    @ParameterizedTest
    @CsvSource({"$and, AND", "$or, OR"})
    void preservesMapLogicalGroups(String operator, String connector) {
        java.util.Map<String, Object> group = new java.util.LinkedHashMap<>();
        group.put("displayName", "Alice");
        group.put("age", 25);
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap().set(operator, group));
        assertEquals("((display_name = ? " + connector + " age = ?))", sql(query));
        assertEquals(Arrays.asList("Alice", 25), parameters(query));
    }

    @Test
    void bindsUntrustedValuesRatherThanInterpolatingThem() {
        String value = "Alice' OR 1=1 --";
        QueryWrapper<Object> query = parse(FilterMap.newFilterMap().set("name", value));
        assertEquals("(name = ?)", sql(query));
        assertEquals(Arrays.asList(value), parameters(query));
        assertFalse(query.getSqlSegment().contains(value));
    }

    @ParameterizedTest
    @CsvSource({"displayName, display_name", "URLValue, _u_r_l_value", "already_snake, already_snake",
            "aAA, a_a_a", "Department.name, _department.name", "ABCabcA, _a_b_cabc_a"})
    void preservesColumnNamingCompatibility(String input, String expected) {
        assertEquals(expected, MyBatisPlusStrategy.humpToUnderline(input));
    }

    private static QueryWrapper<Object> parse(FilterMap<String, Object> filter) {
        return new FilterParser<>().parseFilter(filter);
    }

    private static String sql(QueryWrapper<?> query) {
        return query.getSqlSegment().replaceAll("#\\{[^}]+}", "?");
    }

    private static List<Object> parameters(QueryWrapper<?> query) {
        query.getSqlSegment();
        return query.getParamNameValuePairs().entrySet().stream()
                .sorted(java.util.Comparator.comparingInt(entry ->
                        Integer.parseInt(entry.getKey().substring("MPGENVAL".length()))))
                .map(java.util.Map.Entry::getValue)
                .collect(Collectors.toList());
    }
}
