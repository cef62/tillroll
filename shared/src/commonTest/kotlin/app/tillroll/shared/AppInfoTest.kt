package app.tillroll.shared

import kotlin.test.Test
import kotlin.test.assertEquals

// Proves the shared test pipeline runs in CI; real domain tests replace it in step 2.0a.
class AppInfoTest {
    @Test
    fun nameIsTillroll() {
        assertEquals("NotTillroll", AppInfo.NAME)
    }
}
