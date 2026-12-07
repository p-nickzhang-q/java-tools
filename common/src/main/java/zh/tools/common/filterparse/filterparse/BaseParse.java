package zh.tools.common.filterparse.filterparse;

import cn.hutool.core.util.StrUtil;
import zh.tools.common.filterparse.BaseFilterParse;
import zh.tools.common.filterparse.ParseStrategy;
import zh.tools.common.filterparse.enums.Operator;

import java.util.Optional;

public class BaseParse extends BaseFilterParse {


    public BaseParse(ParseStrategy parseStrategy) {
        super(parseStrategy);
    }

    @Override
    public void parse(String field, Object value) {
        if (value == null) {
            return;
        }
        if (!(value instanceof String)) {
            Operator.EQ.getParseInstanceAndParse(field, value, parseStrategy);
            return;
        }

        String valueString = (String) value;
        if (StrUtil.isBlank(valueString)) {
            return;
        }

        Optional<Operator> operator = Operator.getByOperator(valueString);
        if (operator.isPresent()) {
            operator.get().getParseInstanceAndParse(field, parseStrategy);
            return;
        }

        Operator valueOperator = valueString.contains("%") ? Operator.Fuzzy : Operator.EQ;
        valueOperator.getParseInstanceAndParse(field, valueString, parseStrategy);
    }
}
