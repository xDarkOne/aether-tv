package dev.xdark.aethertv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.xdark.aethertv.model.MediaCard
import dev.xdark.aethertv.model.PosterStyle
import dev.xdark.aethertv.ui.theme.TvOsColors
import dev.xdark.aethertv.ui.theme.TvOsTokens

/**
 * Full-bleed crossfading movie/show hero backdrop rendered behind the Top Shelf and Liquid Glass Dock
 * whenever the focused Dock app (or focused Top Shelf card) has rich media artwork.
 */
@Composable
fun TopShelfMediaBackdrop(
    heroCard: MediaCard?,
    dimmedForGrid: Boolean,
    modifier: Modifier = Modifier,
) {
    val gridDim by animateFloatAsState(
        targetValue = if (dimmedForGrid) 0.72f else 0.0f,
        animationSpec = tween(320),
        label = "heroGridDim",
    )

    AnimatedContent(
        targetState = heroCard?.bestBackdropUrl,
        transitionSpec = { fadeIn(tween(420)) togetherWith fadeOut(tween(340)) },
        label = "topShelfHeroCrossfade",
        modifier = modifier.fillMaxSize(),
    ) { url ->
        if (url != null) {
            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = url,
                    contentDescription = heroCard?.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // Cinematic Apple TV left-to-right readability gradient
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to Color(0xFF04060B).copy(alpha = 0.78f),
                                0.42f to Color(0xFF050810).copy(alpha = 0.36f),
                                1.0f to Color.Transparent,
                            ),
                        ),
                )
                // Smooth bottom vignette leading into the Liquid Glass Dock
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.22f),
                                0.45f to Color.Transparent,
                                0.76f to Color(0xFF04060B).copy(alpha = 0.56f),
                                1.0f to Color(0xFF030509).copy(alpha = 0.88f),
                            ),
                        ),
                )
                if (gridDim > 0.01f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF05070C).copy(alpha = gridDim)),
                    )
                }
            }
        }
    }
}

/**
 * Interactive tvOS 27 Top Shelf Deck sitting inside the 66% Top Shelf Zone above the Liquid Glass Dock.
 * Displays cinematic hero metadata for the focused Dock app / media item and a focusable horizontal
 * strip reachable by pressing UP from the Dock.
 */
@Composable
fun TopShelfMediaDeck(
    sectionLabel: String,
    heroCard: MediaCard,
    items: List<MediaCard>,
    posterStyle: PosterStyle,
    topShelfFocusRequester: FocusRequester,
    dockFocusRequester: FocusRequester,
    isTopShelfFocused: Boolean,
    onCardFocused: (MediaCard) -> Unit,
    onCardClick: (MediaCard) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(top = 34.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        // Hero typography block (Apple TV style, left aligned)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.60f)
                .padding(horizontal = TvOsTokens.ScreenHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.26f), CircleShape)
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = sectionLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.94f),
                        maxLines = 1,
                    )
                }
                heroCard.yearText?.let { year ->
                    Text(
                        text = year,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.72f),
                    )
                }
                heroCard.ratingText?.let { rating ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFFFFB800).copy(alpha = 0.22f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = "★ $rating",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFFFD666),
                        )
                    }
                }
            }

            Text(
                text = heroCard.title,
                fontSize = 27.sp,
                lineHeight = 31.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = androidx.compose.ui.text.TextStyle(
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.65f),
                        offset = Offset(0f, 3f),
                        blurRadius = 14f,
                    ),
                ),
            )

            heroCard.subtitle?.takeIf { it.isNotBlank() }?.let { desc ->
                Text(
                    text = desc,
                    fontSize = 13.sp,
                    lineHeight = 17.sp,
                    color = Color.White.copy(alpha = 0.76f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (heroCard.progressFraction != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .width(120.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(heroCard.progressFraction)
                                .clip(CircleShape)
                                .background(Color.White),
                        )
                    }
                    Text(
                        text = "${(heroCard.progressFraction * 100).toInt()}% просмотрено",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.70f),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Interactive Top Shelf card strip (press UP from Dock to focus & browse)
        val usePortrait = posterStyle == PosterStyle.PORTRAIT_2_3
        val cardWidth = if (usePortrait) 92.dp else 166.dp
        val cardHeight = if (usePortrait) 132.dp else 94.dp

        @OptIn(ExperimentalComposeUiApi::class)
        LazyRow(
            contentPadding = PaddingValues(horizontal = TvOsTokens.ScreenHorizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(cardHeight + 18.dp)
                .focusRequester(topShelfFocusRequester)
                .focusRestorer(),
        ) {
            val deckItems = items.take(12)
            itemsIndexed(deckItems, key = { _, item -> item.id }) { idx, item ->
                TvOsPosterCard(
                    card = item,
                    width = cardWidth,
                    height = cardHeight,
                    showTitleBelow = false,
                    modifier = Modifier
                        .focusProperties {
                            down = dockFocusRequester
                            if (idx == 0) left = FocusRequester.Cancel
                            if (idx == deckItems.lastIndex) right = FocusRequester.Cancel
                        },
                    onFocused = { onCardFocused(item) },
                    onClick = { onCardClick(item) },
                )
            }
        }
    }
}

/**
 * Reusable Apple TV horizontal media row placed below the Dock for Balanced "Continue Watching"
 * and live App Channels (Кинопоиск, LAMPA, VK Видео, RUTUBE).
 */
@Composable
fun TvOsMediaRowSection(
    title: String,
    subtitle: String?,
    items: List<MediaCard>,
    posterStyle: PosterStyle,
    onCardFocused: (MediaCard) -> Unit,
    onCardClick: (MediaCard) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val usePortrait = posterStyle == PosterStyle.PORTRAIT_2_3
    val cardW = if (usePortrait) 114.dp else 196.dp
    val cardH = if (usePortrait) 168.dp else 112.dp

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = TvOsTokens.ScreenHorizontalPadding),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = TvOsColors.TextPrimary.copy(alpha = 0.94f),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = TvOsColors.TextSecondary.copy(alpha = 0.72f),
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = TvOsTokens.ScreenHorizontalPadding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            itemsIndexed(items, key = { _, item -> item.id }) { idx, item ->
                TvOsPosterCard(
                    card = item,
                    width = cardW,
                    height = cardH,
                    showTitleBelow = true,
                    onFocused = { onCardFocused(item) },
                    onClick = { onCardClick(item) },
                    modifier = Modifier.focusProperties {
                        if (idx == 0) left = FocusRequester.Cancel
                        if (idx == items.lastIndex) right = FocusRequester.Cancel
                    },
                )
            }
        }
    }
}

@Composable
fun TvOsPosterCard(
    card: MediaCard,
    width: Dp,
    height: Dp,
    showTitleBelow: Boolean,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }

    val scaleState = animateFloatAsState(
        targetValue = if (isFocused) 1.09f else 1.0f,
        animationSpec = TvOsTokens.focusSpring(),
        label = "posterScale",
    )
    val shape = remember { RoundedCornerShape(16.dp) }

    Column(
        modifier = modifier
            .width(width)
            .onFocusChanged {
                isFocused = it.isFocused
                if (!it.isFocused) sawDown = false
                if (it.isFocused) onFocused()
            }
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                val isOk = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
                    native.keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
                if (!isOk) return@onPreviewKeyEvent false
                when (native.action) {
                    AndroidKeyEvent.ACTION_DOWN -> {
                        if (native.repeatCount == 0) sawDown = true
                        true
                    }
                    AndroidKeyEvent.ACTION_UP -> {
                        val fire = sawDown
                        sawDown = false
                        if (fire) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .width(width)
                .height(height)
                .graphicsLayer {
                    val s = scaleState.value
                    scaleX = s
                    scaleY = s
                }
                .clip(shape)
                .background(Color(0xFF141824)),
        ) {
            val imgUrl = card.bestCardUrl
            if (imgUrl != null) {
                AsyncImage(
                    model = imgUrl,
                    contentDescription = card.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF1E2942), Color(0xFF0E1320)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = card.title,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            // Bottom subtle gradient for badge/progress readability
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height * 0.42f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.72f),
                        ),
                    ),
            )

            // App source chip (top-left, subtle)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.52f))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    text = card.appLabel,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.90f),
                    maxLines = 1,
                )
            }

            // Optional playback progress bar at bottom edge
            card.progressFraction?.let { progress ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                        .height(3.5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.28f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress)
                            .clip(CircleShape)
                            .background(Color.White),
                    )
                }
            }

            // Specular tvOS glass border
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(
                        width = if (isFocused) 2.dp else 0.8.dp,
                        color = if (isFocused) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.16f),
                        shape = shape,
                    ),
            )
        }

        if (showTitleBelow) {
            Text(
                text = card.title,
                fontSize = 12.sp,
                fontWeight = if (isFocused) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isFocused) Color.White else TvOsColors.TextSecondary.copy(alpha = 0.82f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
    }
}
