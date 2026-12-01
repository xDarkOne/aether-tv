package dev.xdark.aethertv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import dev.xdark.aethertv.model.MediaCard
import dev.xdark.aethertv.model.PosterStyle
import dev.xdark.aethertv.ui.theme.TvOsTokens

/**
 * Fullscreen Apple tvOS 27 Top Shelf Showcase (matches Reference Screenshot 7):
 * Full-bleed movie hero artwork, crisp Apple typography, "▶ Возобновить" capsule CTA,
 * playback progress bar, and horizontal Continue Watching / Channel strip below.
 */
@Composable
fun FullscreenTopShelfOverlay(
    visible: Boolean,
    sectionTitle: String,
    initialHero: MediaCard?,
    items: List<MediaCard>,
    posterStyle: PosterStyle,
    onPlayCard: (MediaCard) -> Unit,
    onDismiss: () -> Unit,
    onDismissToDock: () -> Unit = onDismiss,
) {
    var activeHero by remember(visible, initialHero?.id) { mutableStateOf(initialHero ?: items.firstOrNull()) }
    val playBtnFocus = remember { FocusRequester() }
    val firstRowCardFocus = remember { FocusRequester() }

    LaunchedEffect(visible) {
        if (visible) runCatching { playBtnFocus.requestFocus() }
    }

    AnimatedVisibility(
        visible = visible && activeHero != null,
        enter = fadeIn(tween(240)),
        exit = fadeOut(tween(180)),
    ) {
        val hero = activeHero ?: return@AnimatedVisibility
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF05070C))
                .onPreviewKeyEvent { ev ->
                    val native = ev.nativeKeyEvent
                    if (native.action == AndroidKeyEvent.ACTION_UP &&
                        (native.keyCode == AndroidKeyEvent.KEYCODE_BACK || native.keyCode == AndroidKeyEvent.KEYCODE_ESCAPE)
                    ) {
                        onDismiss()
                        true
                    } else {
                        false
                    }
                },
        ) {
            // Fullscreen crossfading cinema artwork
            AnimatedContent(
                targetState = hero.bestBackdropUrl,
                transitionSpec = { fadeIn(tween(360)) togetherWith fadeOut(tween(260)) },
                label = "fsTopShelfArt",
                modifier = Modifier.fillMaxSize(),
            ) { url ->
                if (url != null) {
                    AsyncImage(
                        model = url,
                        contentDescription = hero.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Left & Bottom cinema gradients
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to Color(0xD804060B),
                            0.52f to Color(0x6604060B),
                            1.0f to Color.Transparent,
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0x3304060B),
                            0.45f to Color.Transparent,
                            0.80f to Color(0xCC04060B),
                            1.0f to Color(0xF504060B),
                        ),
                    ),
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 48.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Hero Details + "▶ Возобновить" CTA
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.56f)
                        .padding(horizontal = TvOsTokens.ScreenHorizontalPadding + 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.18f))
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = hero.appLabel,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        hero.yearText?.let {
                            Text(text = it, color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp)
                        }
                        hero.ratingText?.let {
                            Text(
                                text = "★ $it",
                                color = Color(0xFFFFD666),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    Text(
                        text = hero.title,
                        color = Color.White,
                        fontSize = 36.sp,
                        lineHeight = 40.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    hero.subtitle?.takeIf { it.isNotBlank() }?.let { desc ->
                        Text(
                            text = desc,
                            color = Color.White.copy(alpha = 0.80f),
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    hero.progressFraction?.let { progress ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(150.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.24f)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(progress)
                                        .clip(CircleShape)
                                        .background(Color.White),
                                )
                            }
                            Text(
                                text = "${(progress * 100).toInt()}% просмотрено",
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 12.sp,
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    HeroPlayCtaButton(
                        label = if (hero.progressFraction != null) "Возобновить" else "Смотреть",
                        modifier = Modifier
                            .focusRequester(playBtnFocus)
                            .focusProperties {
                                up = FocusRequester.Cancel
                                left = FocusRequester.Cancel
                                right = FocusRequester.Cancel
                                down = if (items.isNotEmpty()) firstRowCardFocus else FocusRequester.Cancel
                            },
                        onClick = {
                            onDismiss()
                            onPlayCard(hero)
                        },
                    )
                }

                // Bottom Continue Watching / Channel Row
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = sectionTitle,
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = TvOsTokens.ScreenHorizontalPadding + 10.dp),
                    )
                    val isPortrait = posterStyle == PosterStyle.PORTRAIT_2_3
                    val cardW = if (isPortrait) 106.dp else 192.dp
                    val cardH = if (isPortrait) 156.dp else 108.dp

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = TvOsTokens.ScreenHorizontalPadding + 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        itemsIndexed(items, key = { _, it -> it.id }) { idx, card ->
                            TvOsPosterCard(
                                card = card,
                                width = cardW,
                                height = cardH,
                                showTitleBelow = true,
                                modifier = Modifier
                                    .then(if (idx == 0) Modifier.focusRequester(firstRowCardFocus) else Modifier)
                                    .focusProperties {
                                        up = playBtnFocus
                                        if (idx == 0) left = FocusRequester.Cancel
                                        if (idx == items.lastIndex) right = FocusRequester.Cancel
                                    }
                                    .onPreviewKeyEvent { ev ->
                                        val native = ev.nativeKeyEvent
                                        if (native.action == AndroidKeyEvent.ACTION_DOWN &&
                                            native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN
                                        ) {
                                            onDismissToDock()
                                            true
                                        } else {
                                            false
                                        }
                                    },
                                onFocused = { activeHero = card },
                                onClick = {
                                    onDismiss()
                                    onPlayCard(card)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroPlayCtaButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    var sawDown by remember { mutableStateOf(false) }
    val bg by animateColorAsState(
        targetValue = if (focused) Color.White else Color.White.copy(alpha = 0.22f),
        animationSpec = tween(140),
        label = "ctaBg",
    )
    val fg = if (focused) Color(0xFF0A0D14) else Color.White

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.2.dp, Color.White.copy(alpha = if (focused) 1f else 0.35f), CircleShape)
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) sawDown = false
            }
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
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
                        val valid = sawDown
                        sawDown = false
                        if (valid) onClick()
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        TvOsIcon(symbol = TvOsSymbol.Play, tint = fg, size = 16.dp)
        Text(
            text = label,
            color = fg,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
