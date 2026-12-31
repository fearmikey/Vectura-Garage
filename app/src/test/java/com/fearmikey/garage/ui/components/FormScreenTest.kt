package com.fearmikey.garage.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormScreenTest {
    @Test
    fun `common phones show pairs at the default font size`() {
        assertTrue(formFieldsFitSideBySide(windowWidthDp = 360f, fontScale = 1f))
        assertTrue(formFieldsFitSideBySide(windowWidthDp = 412f, fontScale = 1f))
    }

    @Test
    fun `narrow windows stack`() {
        assertFalse(formFieldsFitSideBySide(windowWidthDp = 320f, fontScale = 1f))
    }

    @Test
    fun `larger text stacks on the same phone`() {
        assertTrue(formFieldsFitSideBySide(windowWidthDp = 412f, fontScale = 1.15f))
        assertFalse(formFieldsFitSideBySide(windowWidthDp = 412f, fontScale = 1.3f))
        assertFalse(formFieldsFitSideBySide(windowWidthDp = 360f, fontScale = 1.15f))
    }

    @Test
    fun `smaller text never squeezes fields into a narrow window`() {
        assertFalse(formFieldsFitSideBySide(windowWidthDp = 320f, fontScale = 0.85f))
    }

    @Test
    fun `a wide window counts only the form's own width`() {
        assertTrue(formFieldsFitSideBySide(windowWidthDp = 1200f, fontScale = 1.5f))
        assertFalse(formFieldsFitSideBySide(windowWidthDp = 1200f, fontScale = 2f))
    }
}
