package com.kos.views

import kotlin.test.Test
import kotlin.test.assertTrue

class ViewIdTest {

    @Test
    fun `a view id is 8 alphanumeric characters`() {
        repeat(1000) {
            val id = newViewId()
            assertTrue(id.matches(Regex("[a-zA-Z0-9]{8}")), id)
        }
    }
}
