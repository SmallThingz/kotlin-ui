package smallthingz.ui.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class IntRenderBindingTest {
    @Test fun buildsOnlyOnTransitionsIncludingFirstZero() {
        val built = mutableListOf<String>()
        val binding = IntRenderBinding { built.add("count $it") }
        for (count in listOf(0, 1, 2000, Int.MIN_VALUE, 0)) {
            repeat(10000) { binding.bind(count) }
        }
        assertEquals(listOf("count 0", "count 1", "count 2000", "count -2147483648", "count 0"), built)
    }

    @Test fun sameCountRestoresClearedSummaryOnce() {
        var visible = false
        var renders = 0
        val binding = IntRenderBinding {
            visible = it > 1
            renders++
        }
        binding.bind(2)
        visible = false
        binding.invalidate()
        binding.bind(2)
        binding.bind(2)
        assertEquals(true, visible)
        assertEquals(2, renders)
    }

    @Test fun partialFailureLeavesNeitherKeyValid() {
        val attempts = mutableListOf<Int>()
        var fail = false
        val binding = IntRenderBinding {
            attempts.add(it)
            check(!fail)
        }
        binding.bind(1)
        fail = true
        assertThrows(IllegalStateException::class.java) { binding.bind(2) }
        assertThrows(IllegalStateException::class.java) { binding.bind(2) }
        fail = false
        binding.bind(1)
        assertEquals(listOf(1, 2, 2, 1), attempts)
    }
}
