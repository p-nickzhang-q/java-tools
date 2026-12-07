package zh.tools.common.filterparse.enums;

import cn.hutool.core.bean.DynaBean;
import lombok.Getter;
import zh.tools.common.filterparse.ParseStrategy;
import zh.tools.common.filterparse.filterparse.*;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Getter
public enum Operator {
    START("$start",
            StartParse.class), GE("$ge",
            GreaterEqualParse.class), GT("$gt",
            GreaterThanParse.class), LT("$lt",
            LessThanParse.class), END("$end",
            EndParse.class), LE("$le",
            LessEqualParse.class), BETWEEN("$between",
            BetweenParse.class), NE("$ne",
            NotEqualParse.class), EQ("$eq",
            EqualParse.class), OR("$or"), AND("$and"), N("$n",
            NullParse.class), NN("$nn",
            NotNullParse.class), Fuzzy(FuzzyParse.class), List(ListParse.class), Map(MapParse.class), Base(BaseParse.class),
    ;

    private String operator;
    private Class<?> parseClass;

    private static final Map<String, Operator> OPERATORS_BY_TOKEN = createOperatorLookup();

    private static Map<String, Operator> createOperatorLookup() {
        Map<String, Operator> operators = new HashMap<>();
        for (Operator value : values()) {
            // Keep first-match semantics, including null resolving to Fuzzy.
            operators.putIfAbsent(value.getOperator(), value);
        }
        return Collections.unmodifiableMap(operators);
    }

    Operator(String operator) {
        this.operator = operator;
    }

    Operator(Class<?> parseClass) {
        this.parseClass = parseClass;
    }

    Operator(String operator, Class<?> parseClass) {
        this.operator = operator;
        this.parseClass = parseClass;
    }

    public static Optional<Operator> getByOperator(String operator) {
        return Optional.ofNullable(OPERATORS_BY_TOKEN.get(operator));
    }

    public void getParseInstanceAndParse(String key, Object childValue, ParseStrategy parseStrategy) {
        DynaBean dynaBean = DynaBean.create(getParseClass(),
                parseStrategy);
        dynaBean.invoke("parse",
                key,
                childValue);
    }

    public void getParseInstanceAndParse(String key, ParseStrategy parseStrategy) {
        DynaBean dynaBean = DynaBean.create(getParseClass(),
                parseStrategy);
        dynaBean.invoke("parse",
                key);
    }

    public boolean isAndOr() {
        return is(OR) || is(AND);
    }

    public boolean is(Operator operator) {
        return this.equals(operator);
    }
}
