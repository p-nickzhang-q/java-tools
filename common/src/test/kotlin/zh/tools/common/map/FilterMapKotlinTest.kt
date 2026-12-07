package zh.tools.common.map

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FilterMapKotlinTest {
    @Test
    fun buildsNestedFiltersFromKotlin() {
        val filter = FilterMap.newFilterMap().wrapper("age") { it.set("\$ge", 18) }
        assertEquals(18, filter.getMap("age")["\$ge"])
    }
}
