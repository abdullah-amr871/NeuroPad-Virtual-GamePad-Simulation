package io.github.abdullahamr871.neuropad.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.abdullahamr871.neuropad.R

/**
 * NeuroPad's colours. Violet is the heavy left motor and cyan the light right one, here and in the
 * logo; everything else stays quiet.
 */
object Np {
    val Background = Color(0xFF0E1326)
    val Surface = Color(0xFF171E38)
    val SurfaceHigh = Color(0xFF232C4C)
    val Outline = Color(0xFF3A4670)
    val Violet = Color(0xFF8F73FF)
    val Cyan = Color(0xFF2CD5EE)
    val Action = Color(0xFF6A4DF5)
    val Green = Color(0xFF3DDC97)
    val Amber = Color(0xFFFFC44D)
    val Red = Color(0xFFFF8080)
    val Text = Color(0xFFF2F4FB)
    val TextDim = Color(0xFFA8B2D1)
}

private val Scheme = darkColorScheme(
    primary = Np.Violet,
    onPrimary = Color.White,
    primaryContainer = Np.Action,
    onPrimaryContainer = Color.White,
    secondary = Np.Cyan,
    onSecondary = Np.Background,
    secondaryContainer = Np.Action,
    onSecondaryContainer = Color.White,
    tertiary = Np.Green,
    background = Np.Background,
    onBackground = Np.Text,
    surface = Np.Surface,
    onSurface = Np.Text,
    surfaceVariant = Np.SurfaceHigh,
    onSurfaceVariant = Np.TextDim,
    surfaceContainer = Np.Surface,
    surfaceContainerHigh = Np.SurfaceHigh,
    surfaceContainerHighest = Np.SurfaceHigh,
    surfaceContainerLow = Np.Surface,
    outline = Np.Outline,
    outlineVariant = Np.Outline,
    error = Np.Red,
)

private val Rubik = FontFamily(
    Font(R.font.rubik_regular, FontWeight.Normal),
    Font(R.font.rubik_medium, FontWeight.Medium),
    Font(R.font.rubik_semibold, FontWeight.SemiBold),
)

private val NpTypography = Typography().run {
    fun TextStyle.rubik() = copy(fontFamily = Rubik, letterSpacing = 0.sp)
    Typography(
        displayLarge.rubik(), displayMedium.rubik(), displaySmall.rubik(),
        headlineLarge.rubik(), headlineMedium.rubik(), headlineSmall.rubik(),
        titleLarge.rubik(), titleMedium.rubik(), titleSmall.rubik(),
        bodyLarge.rubik(), bodyMedium.rubik(), bodySmall.rubik(),
        labelLarge.rubik(), labelMedium.rubik(), labelSmall.rubik(),
    )
}

@Composable
fun NeuroPadTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = NpTypography) {
        CompositionLocalProvider(LocalContentColor provides Np.Text, content = content)
    }
}

/** The standard container of a section. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    title: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Np.Surface).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (title != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                trailing?.invoke()
            }
        }
        content()
    }
}

/** A section that stays folded until it is needed. [summary] says what is chosen inside. */
@Composable
fun FoldingPanel(title: String, summary: String? = null, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Np.Surface)) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = if (open) "Hide" else "Show") { open = !open }
                .heightIn(min = 60.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (summary != null) Text(summary, color = Np.TextDim, fontSize = 15.sp, modifier = Modifier.padding(end = 6.dp))
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = Np.TextDim)
        }
        if (open) {
            Column(
                Modifier.padding(start = 18.dp, end = 18.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content,
            )
        }
    }
}

/** The one thing to do next on a screen. */
@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Np.Action, contentColor = Color.White),
        modifier = modifier.fillMaxWidth().heightIn(min = 54.dp),
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
}

/** Something that can be done, but does not have to be. */
@Composable
fun SideButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Np.SurfaceHigh, contentColor = Np.Text),
        modifier = modifier.fillMaxWidth().heightIn(min = 50.dp),
    ) { Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center) }
}

enum class Tone(val color: Color) { GOOD(Np.Green), WARN(Np.Amber), BAD(Np.Red), IDLE(Np.TextDim), INFO(Np.Cyan) }

@Composable
fun StatusDot(tone: Tone, modifier: Modifier = Modifier) {
    Box(modifier.size(10.dp).clip(CircleShape).background(tone.color))
}

@Composable
fun Pill(text: String, tone: Tone) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(tone.color.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(tone, Modifier.size(7.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = tone.color, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** A labelled status line: coloured dot, title, detail underneath. */
@Composable
fun StatusRow(title: String, detail: String, tone: Tone) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StatusDot(tone)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            Text(detail, color = Np.TextDim, fontSize = 14.sp)
        }
    }
}

/** A line that opens another page. */
@Composable
fun OpenRow(title: String, detail: String? = null, icon: ImageVector? = null, tint: Color = Np.TextDim, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            if (detail != null) Text(detail, color = Np.TextDim, fontSize = 14.sp)
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Np.TextDim)
    }
}

@Composable
fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // The whole row switches, not only the small switch at its end.
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            Hint(detail)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
fun Hint(text: String) {
    Text(text, color = Np.TextDim, fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
fun Warning(text: String, tone: Tone = Tone.WARN) {
    Text(text, color = tone.color, fontSize = 14.sp, lineHeight = 20.sp)
}

enum class StepState { DONE, NOW, LATER }

/** The mark in front of a step: its number, or a tick once it is done. */
@Composable
fun StepMark(number: Int, state: StepState) {
    val color = when (state) {
        StepState.DONE -> Np.Green
        StepState.NOW -> Np.Action
        StepState.LATER -> Np.SurfaceHigh
    }
    Box(
        Modifier.size(28.dp).clip(CircleShape).background(if (state == StepState.DONE) color.copy(alpha = 0.18f) else color),
        contentAlignment = Alignment.Center,
    ) {
        if (state == StepState.DONE) {
            Icon(Icons.Rounded.Check, contentDescription = "Done", tint = color, modifier = Modifier.size(18.dp))
        } else {
            Text(
                "$number", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                color = if (state == StepState.NOW) Color.White else Np.TextDim,
            )
        }
    }
}

/** One step of a guided setup. Only the step to do now shows what to do. */
@Composable
fun SetupStep(number: Int, state: StepState, title: String, last: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().drawBehind {
            // Joins this step to the next one.
            val x = 14.dp.toPx()
            if (!last) drawLine(Np.SurfaceHigh, Offset(x, 32.dp.toPx()), Offset(x, size.height - 4.dp.toPx()), 2.dp.toPx())
        },
    ) {
        StepMark(number, state)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                title, fontSize = 16.sp,
                fontWeight = if (state == StepState.NOW) FontWeight.SemiBold else FontWeight.Normal,
                color = if (state == StepState.NOW) Np.Text else Np.TextDim,
                modifier = Modifier.padding(top = 3.dp),
            )
            if (state == StepState.NOW) content()
        }
    }
}

/** True while the screen is laid out as two side-by-side panes. */
val LocalTwoPane = compositionLocalOf { false }

/** How high a column of [TwoPane] is. Phones held sideways leave little. */
val LocalPaneHeight = compositionLocalOf { Dp.Unspecified }

/**
 * The layout of the main screens. On a narrow window (a phone held upright) [first] and [second]
 * are stacked in one scrolling column. From 600 dp of width (a phone held sideways, a foldable, a
 * tablet) they become two columns that scroll independently, so the main control of a screen stays
 * in view while the details are browsed.
 */
@Composable
fun TwoPane(first: @Composable () -> Unit, second: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth >= 600.dp || maxWidth >= 480.dp && maxWidth > maxHeight) {
            CompositionLocalProvider(LocalTwoPane provides true, LocalPaneHeight provides maxHeight) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    for (pane in listOf(first, second)) {
                        Column(
                            Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                                .padding(vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) { pane() }
                    }
                }
            }
        } else {
            OnePane {
                first()
                second()
            }
        }
    }
}

/** One scrolling column, not wider than is comfortable to read. */
@Composable
fun OnePane(content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
    }
}
