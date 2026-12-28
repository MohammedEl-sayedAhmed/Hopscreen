package io.github.mohammedelsayedahmed.hopscreen.carui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mohammedelsayedahmed.hopscreen.R

/** The music card of Home. It knows no song yet (#251), so it always has the look for "nothing plays". */
@Composable
internal fun MusicCard(modifier: Modifier, keys: MusicKeys) {
    val units = CarUi.units
    val colors = CarUi.colors
    Column(
        modifier.clip(RoundedCornerShape(CARD_CORNER.dp)).background(colors.card).padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CarText(stringResource(R.string.music_nothing_plays), CarType.title(units.pick(52f, 42f)), colors.text, align = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        CarText(stringResource(R.string.music_nothing_plays_hint), CarType.text(units.pick(34f, 28f)), colors.text2, align = TextAlign.Center)
        Spacer(Modifier.height(44.dp))
        MusicButtons(
            keys, R.drawable.ic_play_arrow,
            play = units.pick(168, 128), playIconSize = units.pick(100, 76), side = units.pick(116, 102), gap = units.pick(56, 18),
        )
    }
}

/** The corner of every card, in units. */
internal const val CARD_CORNER = 40
