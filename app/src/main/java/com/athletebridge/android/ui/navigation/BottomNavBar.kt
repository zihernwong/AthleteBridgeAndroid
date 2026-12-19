package com.athletebridge.android.ui.navigation

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.athletebridge.android.ui.theme.LogoGreen

@Composable
fun BottomNavBar(
    tabs: List<BottomNavItem>,
    selectedRoute: String,
    onTabSelected: (Screen) -> Unit,
    modifier: Modifier = Modifier
) {
    NavigationBar(modifier = modifier) {
        tabs.forEach { item ->
            NavigationBarItem(
                selected = selectedRoute == item.screen.route,
                onClick = { onTabSelected(item.screen) },
                icon = {
                    if (item.badgeCount > 0) {
                        BadgedBox(
                            badge = {
                                Badge { Text(item.badgeCount.toString()) }
                            }
                        ) {
                            Icon(item.icon, contentDescription = item.label)
                        }
                    } else {
                        Icon(item.icon, contentDescription = item.label)
                    }
                },
                label = { TabLabel(item.label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = LogoGreen,
                    selectedTextColor = LogoGreen,
                    indicatorColor = LogoGreen.copy(alpha = 0.12f)
                )
            )
        }
    }
}

/** Smallest a tab label shrinks to before it's cut off instead. */
private val MinLabelSize = 9.sp

/**
 * A tab label on one line. With six tabs on a narrow phone (the client bar), labels such as "Messages" and
 * "Payments" used to wrap onto two lines while the short ones stayed on one, so the row looked misaligned.
 * The label now never wraps: if it doesn't fit, its text shrinks a step at a time until it does.
 */
@Composable
private fun TabLabel(text: String) {
    val baseStyle = MaterialTheme.typography.labelMedium
    var fontSize by remember(text, baseStyle) { mutableStateOf(baseStyle.fontSize) }
    var fits by remember(text, baseStyle) { mutableStateOf(false) }
    Text(
        text = text,
        style = baseStyle.copy(fontSize = fontSize, lineHeight = TextUnit.Unspecified),
        maxLines = 1,
        softWrap = false,
        textAlign = TextAlign.Center,
        // Draw only once the size is settled, so the label doesn't visibly shrink.
        modifier = Modifier.drawWithContent { if (fits) drawContent() },
        onTextLayout = { layout ->
            if (layout.didOverflowWidth && fontSize > MinLabelSize) {
                fontSize = maxOf(fontSize.value * 0.9f, MinLabelSize.value).sp
            } else {
                fits = true
            }
        }
    )
}
