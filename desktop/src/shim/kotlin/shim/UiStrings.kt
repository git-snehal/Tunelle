// What the shared interface files take from the phone's theme package. Label
// translation reads Android string resources there; the desktop is in English,
// so a label is itself. See Downloads.kt for why this
// file sits here.
package com.tunelle.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/** True in looks with Signal's details, as the phone's Theme.kt has it; set by DesktopTheme. */
val LocalDotTitles = staticCompositionLocalOf { false }

@Composable
fun tr(text: String): String = text
