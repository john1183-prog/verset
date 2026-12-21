package com.johndev.verset.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeContrastTest {

    @Test
    fun primaryAndSecondaryTextColorsMeetWcagAaOnTheirSurfaces() {
        val lightSurface = Color.White
        val darkSurface = Color(0xFF1B2A4A)
        val lightBackground = VersetCream
        val darkBackground = Color(0xFF10182B)

        assertAa("Light primary on cream", VersetNavy, lightBackground)
        assertAa("Light primary on white", VersetNavy, lightSurface)
        assertAa("Light secondary on cream", VersetBronze, lightBackground)
        assertAa("Light secondary on white", VersetBronze, lightSurface)
        assertAa("Dark primary on background", VersetGold, darkBackground)
        assertAa("Dark primary on surface", VersetGold, darkSurface)
        assertAa("Dark secondary on background", VersetLightBlue, darkBackground)
        assertAa("Dark secondary on surface", VersetLightBlue, darkSurface)
    }

    private fun assertAa(label: String, foreground: Color, background: Color) {
        val ratio = contrastRatio(foreground, background)
        assertTrue("$label contrast was ${"%.2f".format(ratio)}:1, expected at least 4.5:1", ratio >= 4.5)
    }

    private fun contrastRatio(first: Color, second: Color): Double {
        val lighter = maxOf(luminance(first), luminance(second))
        val darker = minOf(luminance(first), luminance(second))
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun luminance(color: Color): Double {
        fun linear(channel: Float): Double {
            val value = channel.toDouble()
            return if (value <= 0.04045) value / 12.92
            else Math.pow((value + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear(color.red) +
            0.7152 * linear(color.green) +
            0.0722 * linear(color.blue)
    }
}
