package com.tunelle.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.tunelle.data.model.MoodGenre
import com.tunelle.data.model.artworkAt
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Covers for the mood tiles, as the phone finds them: one from the playlists
 * on each mood's page, fetched as its tile shows, a few at a time, and kept
 * while the app runs.
 */
internal object MoodCovers {
    private val cache = ConcurrentHashMap<String, String>()
    private val gate = Semaphore(3)

    private fun key(mood: MoodGenre) = "${mood.browseId}|${mood.params}"

    fun cached(mood: MoodGenre): String? = mood.thumbnailUrl ?: cache[key(mood)]

    suspend fun load(mood: MoodGenre): String? = cached(mood) ?: gate.withPermit {
        val covers = runCatching { Pages.shelves(mood.browseId, mood.params) }.getOrDefault(emptyList())
            .flatMap { shelf -> shelf.items.mapNotNull { it.thumbnailUrl } }
        synchronized(cache) { pick(covers, cache.values.toSet())?.also { cache[key(mood)] = it } }
    }

    /** The first cover no other mood has taken, so two that share a playlist still look different. */
    internal fun pick(covers: List<String>, taken: Set<String>): String? = covers.firstOrNull { it !in taken } ?: covers.firstOrNull()

    /** A mood's own colour, from its name, so it keeps it; names that land close together are spread around the wheel. */
    internal fun colour(title: String): Color = Color.hsv(((title.hashCode() and 0x7fffffff) % 360 * 137 % 360).toFloat(), 0.65f, 0.55f)
}

/**
 * A mood or genre, as the phone draws it: a cover from its playlists under a
 * wash of the mood's own colour, its name at the foot. The colour alone
 * carries it until the cover arrives. [modifier] gives its size.
 */
@Composable
internal fun MoodTile(mood: MoodGenre, modifier: Modifier, onClick: () -> Unit) {
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val zoom by animateFloatAsState(if (hovered) 1.07f else 1f, tween(420), label = "mood zoom")
    val colour = remember(mood.title) { MoodCovers.colour(mood.title) }
    val cover by produceState(MoodCovers.cached(mood), mood) { if (value == null) value = MoodCovers.load(mood) }
    val context = LocalPlatformContext.current
    Box(
        modifier.hoverLift(hover, 1.03f).clip(RoundedCornerShape(16.dp)).background(colour)
            .clickable(interactionSource = hover, indication = null, onClick = onClick),
    ) {
        cover?.let { url ->
            AsyncImage(
                model = remember(url) { ImageRequest.Builder(context).data(url.artworkAt(480)).crossfade(400).build() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize().graphicsLayer { scaleX = zoom; scaleY = zoom },
            )
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(colour.copy(alpha = 0.05f), colour.copy(alpha = 0.55f), colour.copy(alpha = 0.95f)))))
        Text(
            mood.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(14.dp),
        )
    }
}
