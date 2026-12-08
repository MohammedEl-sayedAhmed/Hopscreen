package io.github.mohammedelsayedahmed.hopscreen.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mohammedelsayedahmed.hopscreen.R
import io.github.mohammedelsayedahmed.hopscreen.ui.theme.Dash

/**
 * Text inside a drawing keeps its size when the phone's font is larger, as the drawing does.
 * Screen readers skip the drawings; the same words are next to them at full size.
 */
@Composable
private fun pictureText(size: Float): TextStyle = with(LocalDensity.current) {
    TextStyle(fontSize = size.dp.toSp(), lineHeight = (size * 1.3f).dp.toSp(), letterSpacing = 0.dp.toSp())
}

/**
 * What the car's screen shows: nothing from the phone, the link being made, a linked car that does not show
 * the picture yet, or Android Auto.
 */
enum class CarView { OFF, SEARCHING, WAITING, LINKED }

/**
 * A drawing of the car's screen in its dashboard, showing what the car shows now.
 * It only repeats the state in words next to it, so screen readers skip it.
 */
@Composable
fun CarScreenPicture(view: CarView, label: String, modifier: Modifier = Modifier) {
    val dash = Dash.Dim
    Column(modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .aspectRatio(2.1f)
                .clip(RoundedCornerShape(18.dp))
                .background(Dash.Tile)
                .border(1.5.dp, Dash.TileBorder, RoundedCornerShape(18.dp))
                .padding(10.dp),
        ) {
            Box(
                Modifier.fillMaxSize().clip(SmallShape).background(if (view == CarView.LINKED) Dash.Raised else Dash.Background),
                contentAlignment = Alignment.Center,
            ) {
                if (view == CarView.LINKED) {
                    AndroidAutoSketch()
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            painterResource(R.drawable.ic_hop_mark),
                            contentDescription = null,
                            tint = if (view == CarView.OFF) Dash.Dim else Dash.Text,
                            modifier = Modifier.size(36.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        if (view == CarView.SEARCHING || view == CarView.WAITING) {
                            SlidingDash()
                            Spacer(Modifier.height(10.dp))
                        }
                        Text(label, color = Dash.Muted, style = pictureText(12f), textAlign = TextAlign.Center)
                    }
                }
            }
        }
        // The dashboard the screen sits in.
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val path = Path().apply {
                moveTo(0f, size.height)
                quadraticBezierTo(size.width / 2, 0f, size.width, size.height)
            }
            drawPath(path, dash, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** The logo's dash, moving to and fro while the phone looks for the car, and while Home waits for a linked car to show the picture. */
@Composable
private fun SlidingDash() {
    val motion = rememberInfiniteTransition(label = "search")
    val at by motion.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "dash")
    val track = Dash.Track
    val ink = Dash.Text
    Canvas(Modifier.width(44.dp).height(3.dp)) {
        val y = size.height / 2
        val bar = 18.dp.toPx()
        drawLine(track, Offset(0f, y), Offset(size.width, y), size.height, StrokeCap.Round)
        val x = at * (size.width - bar)
        drawLine(ink, Offset(x, y), Offset(x + bar, y), size.height, StrokeCap.Round)
    }
}

/** Android Auto on the car screen, as plain shapes: a rail and a grid of apps. */
@Composable
private fun BoxScope.AndroidAutoSketch() {
    Row(Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier.width(18.dp).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(Dash.Dim).padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            repeat(3) { Box(Modifier.size(6.dp).background(Dash.Muted, CircleShape)) }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(2) { row ->
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(3) { col ->
                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(SmallShape)
                                .background(Dash.Muted.copy(alpha = 0.35f + 0.1f * (row * 3 + col))),
                        )
                    }
                }
            }
        }
    }
}

/** The top of a phone, cut off by a fade, to hold a step's picture. */
@Composable
fun PhoneTop(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val paper = Dash.Background
    Box(modifier.width(240.dp).height(176.dp).clearAndSetSemantics {}) {
        Column(
            Modifier.fillMaxSize().clip(shape).background(Dash.Tile).border(1.5.dp, Dash.TileBorder, shape).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.padding(top = 10.dp).width(36.dp).height(4.dp).background(Dash.Track, CircleShape).align(Alignment.CenterHorizontally))
            content()
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(48.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, paper))),
        )
    }
}

/** A grey line standing for text in a picture. */
@Composable
private fun Line(modifier: Modifier = Modifier, color: Color = Dash.Track) {
    Box(modifier.height(8.dp).clip(CircleShape).background(color))
}

/** Step 1: three permissions, each switched on. */
@Composable
fun PermissionsPicture() {
    PhoneTop {
        val rows: List<Painter> = listOf(
            rememberVectorPainter(Icons.Rounded.Notifications),
            rememberVectorPainter(Icons.Rounded.LocationOn),
            painterResource(R.drawable.ic_mic),
        )
        rows.forEach { icon ->
            Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = Dash.Secondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Line(Modifier.weight(1f))
                Spacer(Modifier.width(16.dp))
                MiniSwitch()
            }
        }
    }
}

@Composable
private fun MiniSwitch() {
    Box(Modifier.width(30.dp).height(18.dp).background(Dash.Text, CircleShape).padding(3.dp), contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.size(12.dp).background(Dash.Background, CircleShape))
    }
}

/** Step 2: Android Auto's settings list, its last row tapped ten times. */
@Composable
fun DevModePicture() {
    PhoneTop {
        Line(Modifier.width(96.dp), Dash.Dim)
        repeat(2) { Line(Modifier.fillMaxWidth()) }
        Row(
            Modifier.fillMaxWidth().height(36.dp).clip(SmallShape).background(Dash.Raised).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Line(Modifier.width(64.dp), Dash.Secondary)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.size(28.dp).border(1.5.dp, Dash.Text, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Text("×10", color = Dash.Text, style = pictureText(10f), fontWeight = FontWeight.Medium, maxLines = 1) }
        }
        Line(Modifier.fillMaxWidth())
    }
}

/** Step 3: the ⋮ menu in Android Auto, open at Start head unit server. */
@Composable
fun ServerMenuPicture() {
    PhoneTop {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Line(Modifier.width(80.dp), Dash.Dim)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(28.dp).border(1.5.dp, Dash.Text, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MoreVert, contentDescription = null, tint = Dash.Text, modifier = Modifier.size(18.dp))
            }
        }
        Column(
            Modifier
                .align(Alignment.End)
                .offset(x = 4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Dash.Raised)
                .border(1.dp, Dash.TileBorder, RoundedCornerShape(10.dp))
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.width(150.dp).height(30.dp).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                Line(Modifier.width(72.dp))
            }
            Text(
                stringResource(R.string.menu_start_server),
                color = Dash.Background,
                style = pictureText(12f),
                maxLines = 1,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.width(150.dp).clip(RoundedCornerShape(6.dp)).background(Dash.Text).padding(horizontal = 8.dp, vertical = 7.dp),
            )
        }
    }
}
