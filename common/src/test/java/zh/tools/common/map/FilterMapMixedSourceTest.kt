package zh.tools.common.map

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FilterMapMixedSourceTest {
    @Test
    fun buildsListFiltersFromLegacyMixedSourceDirectory() {
        val filter = FilterMap.newFilterMap().wrapList("\$or") { group ->
            group.add(FilterMap.newFilterMap().set("active", true))
        }
        val alternatives = filter["\$or"] as List<*>
        assertEquals(mapOf("active" to true), alternatives.single())
    }
}
