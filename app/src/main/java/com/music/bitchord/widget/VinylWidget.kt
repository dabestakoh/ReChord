package com.music.bitchord.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.core.DataStore
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionSendBroadcast
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.music.bitchord.MainActivity
import com.music.bitchord.R
import com.music.bitchord.playback.PlayerDeepLink
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.io.File

/**
 * A record player for the home screen: the turntable is the widget, and the track,
 * the buttons and the queue sit on it.
 *
 * Glance lays it out. What it can't do is animate, so the deck itself is a plain
 * layout whose animations the launcher runs; see [DeckVariant].
 */
internal object VinylWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition: GlanceStateDefinition<VinylWidgetModel> = VinylWidgetState

    override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent {
        Turntable(currentState<VinylWidgetModel>())
    }
}

/** Glance asks this for what to draw, at the start of a session and on every update. Nothing is stored. */
private object VinylWidgetState : GlanceStateDefinition<VinylWidgetModel> {
    override suspend fun getDataStore(context: Context, fileKey: String) = object : DataStore<VinylWidgetModel> {
        override val data: Flow<VinylWidgetModel> = flow { emit(VinylWidgetUpdater.current(context)) }

        override suspend fun updateData(transform: suspend (t: VinylWidgetModel) -> VinylWidgetModel) =
            error("VinylWidgetUpdater decides what the widget shows")
    }

    /** Glance deletes this when a widget is removed, and a file that isn't there is fine. */
    override fun getLocation(context: Context, fileKey: String) = File(context.cacheDir, "vinyl_widget_$fileKey")
}

class VinylWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget get() = VinylWidget

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        VinylWidgetUpdater.onResized(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        // Finds no widgets left, and puts everything away.
        VinylWidgetUpdater.refresh(context)
    }
}

@Composable
private fun Turntable(model: VinylWidgetModel) {
    val context = LocalContext.current
    val size = LocalSize.current
    val spec = VinylWidgetSpec.of(size.width.value, size.height.value, context.resources.configuration.fontScale)
    val ink = if (TurntablePlinth.darkInk(model.style)) Color(0xFF17181B) else Color.White
    val ui = DeckUi(context, model, spec, ink)
    Box(GlanceModifier.fillMaxSize().clickable(ui.open)) {
        Image(
            provider = ImageProvider(
                VinylWidgetArt.plinth(context, size.width.value, size.height.value, model.style),
            ),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxSize(),
        )
        Box(GlanceModifier.fillMaxSize().padding(spec.padding.dp)) {
            when (spec.tier) {
                VinylTier.SMALL -> Small(ui)
                VinylTier.WIDE -> Wide(ui)
                VinylTier.TALL -> Tall(ui)
                VinylTier.LARGE -> Large(ui)
            }
        }
    }
}

/** What every size has in common. */
private class DeckUi(
    private val context: Context,
    val model: VinylWidgetModel,
    val spec: VinylWidgetSpec,
    val ink: Color,
) {
    val snapshot get() = model.snapshot

    /** As the other widgets open it; see `MediaWidget.openPlayer` for why there is no action on it. */
    val open: Action = actionStartActivity(
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(PlayerDeepLink.EXTRA_OPEN_PLAYER, true),
    )

    /** With nothing played there is nothing to control, so every button opens the app instead. */
    fun action(name: String): Action =
        if (snapshot.hasTrack) actionSendBroadcast(MediaWidgetActions.intent(context, name)) else open

    fun play(row: UpNext): Action = actionSendBroadcast(MediaWidgetActions.upNextIntent(context, row))

    fun text(id: Int, vararg args: Any): String = context.getString(id, *args)
}

@Composable
private fun Small(ui: DeckUi) = Column(GlanceModifier.fillMaxSize()) {
    Box(GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.Center) { Deck(ui) }
    Row(GlanceModifier.fillMaxWidth().height(BUTTON), verticalAlignment = Alignment.CenterVertically) {
        Title(ui, GlanceModifier.defaultWeight().padding(start = 4.dp))
        PlayButton(ui)
    }
}

@Composable
private fun Wide(ui: DeckUi) = Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
    Deck(ui)
    Spacer(GlanceModifier.width(GAP))
    Column(GlanceModifier.defaultWeight().fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
        TrackAndTransport(ui)
        if (ui.spec.showsQueue) {
            Text(
                ui.snapshot.upNext.firstOrNull()?.let { ui.text(R.string.widget_vinyl_next_up, it.title) }.orEmpty(),
                GlanceModifier.fillMaxWidth(),
                style(ui.ink.copy(alpha = 0.72f), 12f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun Tall(ui: DeckUi) = Column(GlanceModifier.fillMaxSize()) {
    Box(GlanceModifier.fillMaxWidth().height(ui.spec.deckHeight.dp), contentAlignment = Alignment.Center) { Deck(ui) }
    TrackAndTransport(ui)
    if (ui.spec.showsQueue) Queue(ui, GlanceModifier.fillMaxWidth().defaultWeight())
}

@Composable
private fun Large(ui: DeckUi) = Column(GlanceModifier.fillMaxSize()) {
    Row(
        GlanceModifier.fillMaxWidth().height(ui.spec.deckRowHeight.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Deck(ui)
        Spacer(GlanceModifier.width(GAP))
        Column(GlanceModifier.defaultWeight(), verticalAlignment = Alignment.CenterVertically) { TrackAndTransport(ui) }
    }
    Row(GlanceModifier.fillMaxWidth().height(BUTTON), verticalAlignment = Alignment.CenterVertically) {
        Text(
            ui.text(R.string.widget_vinyl_up_next),
            GlanceModifier.defaultWeight().padding(start = 6.dp),
            style(ui.ink.copy(alpha = 0.8f), 13f, FontWeight.Medium),
            maxLines = 1,
        )
        LikeButton(ui)
        ShuffleButton(ui)
    }
    Queue(ui, GlanceModifier.fillMaxWidth().defaultWeight())
}

/** The moving part. The launcher keeps it going across updates as long as its layout stays the same. */
@Composable
private fun Deck(ui: DeckUi) {
    val deck = ui.model.deck
    val views = RemoteViews(LocalContext.current.packageName, deck.state.variant.layout).apply {
        setImageViewBitmap(R.id.deck_base, deck.base)
        setImageViewBitmap(R.id.deck_record, deck.art.record)
        setImageViewBitmap(R.id.deck_gloss, deck.art.gloss)
        setImageViewBitmap(R.id.deck_arm, deck.arm)
        deck.oldArt?.let {
            setImageViewBitmap(R.id.deck_old_record, it.record)
            setImageViewBitmap(R.id.deck_old_gloss, it.gloss)
        }
    }
    AndroidRemoteViews(views, GlanceModifier.size(ui.spec.deckWidth.dp, ui.spec.deckHeight.dp))
}

@Composable
private fun TrackAndTransport(ui: DeckUi) {
    val snapshot = ui.snapshot
    Title(ui, GlanceModifier.fillMaxWidth())
    // Always there, if empty: a layout that comes and goes is rebuilt, and the record would start over.
    if (ui.spec.showsArtist) Text(
        snapshot.artist,
        GlanceModifier.fillMaxWidth(),
        style(ui.ink.copy(alpha = 0.72f), 13f),
        maxLines = 1,
    )
    Row(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Button(
            ui, R.drawable.ic_widget_previous, ui.text(R.string.widget_previous),
            ui.action(MediaWidgetActions.ACTION_PREVIOUS), inset = 10.dp, enabled = snapshot.hasTrack && snapshot.hasPrevious,
        )
        PlayButton(ui)
        Button(
            ui, R.drawable.ic_widget_next, ui.text(R.string.widget_next),
            ui.action(MediaWidgetActions.ACTION_NEXT), inset = 10.dp, enabled = snapshot.hasTrack && snapshot.hasNext,
        )
    }
}

@Composable
private fun Title(ui: DeckUi, modifier: GlanceModifier) = Text(
    if (ui.snapshot.hasTrack) ui.snapshot.title else ui.text(R.string.widget_nothing_played),
    modifier,
    style(ui.ink, 15f, FontWeight.Medium),
    maxLines = 1,
)

@Composable
private fun PlayButton(ui: DeckUi) {
    val playing = ui.snapshot.isPlaying
    Button(
        ui,
        if (playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
        ui.text(if (playing) R.string.widget_pause else R.string.widget_play),
        ui.action(MediaWidgetActions.ACTION_TOGGLE),
        inset = 6.dp,
        enabled = ui.snapshot.hasTrack,
    )
}

@Composable
private fun LikeButton(ui: DeckUi) {
    val liked = ui.snapshot.isLiked
    Button(
        ui,
        if (liked) R.drawable.ic_widget_star_filled else R.drawable.ic_widget_star,
        ui.text(if (liked) R.string.remove_from_liked else R.string.like),
        ui.action(MediaWidgetActions.ACTION_LIKE),
        inset = 13.dp,
        enabled = ui.snapshot.hasTrack && ui.snapshot.canLike,
    )
}

@Composable
private fun ShuffleButton(ui: DeckUi) {
    val on = ui.snapshot.shuffleEnabled
    Button(
        ui,
        R.drawable.ic_widget_shuffle,
        ui.text(if (on) R.string.shuffle_on else R.string.shuffle_off),
        ui.action(MediaWidgetActions.ACTION_SHUFFLE),
        inset = 12.dp,
        enabled = ui.snapshot.hasTrack,
        dim = !on,
    )
}

@Composable
private fun Button(
    ui: DeckUi,
    @DrawableRes icon: Int,
    label: String,
    action: Action,
    inset: Dp,
    enabled: Boolean,
    dim: Boolean = false,
) = Image(
    provider = ImageProvider(icon),
    contentDescription = label,
    // Not in the tint: a tint's own transparency lets the icon's white through instead of the turntable.
    alpha = if (!enabled) 0.32f else if (dim) 0.6f else 1f,
    modifier = GlanceModifier.size(BUTTON).clickable(action).padding(inset),
    colorFilter = ColorFilter.tint(ColorProvider(ui.ink)),
)

@Composable
private fun Queue(ui: DeckUi, modifier: GlanceModifier) =
    Box(modifier.background(ImageProvider(R.drawable.widget_vinyl_panel)).padding(horizontal = 4.dp)) {
        LazyColumn(GlanceModifier.fillMaxSize()) {
            items(ui.snapshot.upNext) { row ->
                Column(
                    GlanceModifier
                        .fillMaxWidth()
                        .clickable(ui.play(row))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                        .semantics {
                            contentDescription = ui.text(R.string.widget_vinyl_play_row, row.title, row.artist)
                        },
                ) {
                    Text(row.title, style = style(ui.ink, 13f, FontWeight.Medium), maxLines = 1)
                    if (row.artist.isNotBlank()) {
                        Text(row.artist, style = style(ui.ink.copy(alpha = 0.68f), 11f), maxLines = 1)
                    }
                }
            }
        }
    }

private fun style(color: Color, size: Float, weight: FontWeight = FontWeight.Normal) =
    TextStyle(color = ColorProvider(color), fontSize = size.sp, fontWeight = weight)

private val BUTTON = VinylWidgetSpec.BUTTON.dp
private val GAP = VinylWidgetSpec.GAP.dp
