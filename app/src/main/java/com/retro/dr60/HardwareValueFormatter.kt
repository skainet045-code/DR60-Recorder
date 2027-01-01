package com.retro.dr60

import java.util.Locale

/** Formats Android microphone metadata without leaking sentinel float values. */
internal object HardwareValueFormatter {
    fun formatDb(value: Float): String =
        if (!value.isFinite() || value <= -1000f) {
            "N/A (Not reported)"
        } else {
            String.format(Locale.US, "%.1f", value)
        }
}
