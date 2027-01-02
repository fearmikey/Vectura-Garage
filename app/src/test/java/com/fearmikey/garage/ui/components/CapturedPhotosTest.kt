package com.fearmikey.garage.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class CapturedPhotosTest {
    @Test
    fun `photos are named by time and numbered within the same second`() {
        val time = LocalDateTime.of(2026, 12, 31, 14, 30, 12)
        assertEquals("receipt_20261231_143012.jpg", CapturedPhotos.fileName(time) { false })
        val taken = setOf("receipt_20261231_143012.jpg", "receipt_20261231_143012_2.jpg")
        assertEquals("receipt_20261231_143012_3.jpg", CapturedPhotos.fileName(time) { it in taken })
    }
}
