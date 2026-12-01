package dev.xdark.aethertv.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsInputHdmi
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon

enum class TvOsSymbol {
    ControlCenter,
    Hdmi,
    Wallpaper,
    Screensaver,
    Settings,
    Eye,
    Wifi,
    Pin,
    MoveLeft,
    MoveRight,
    Info,
    Power,
    Audio,
    SleepTimer,
    Search,
    Home,
    Folder,
    Play,
    Pause,
    SkipNext,
    Edit,
    Trash,
    Sliders,
    Cloud,
    Refresh,
    Plus,
    AppsGrid,
    Move,
    Star,
}

private fun TvOsSymbol.toImageVector(): ImageVector = when (this) {
    TvOsSymbol.ControlCenter -> Icons.Rounded.Widgets
    TvOsSymbol.Hdmi -> Icons.Rounded.SettingsInputHdmi
    TvOsSymbol.Wallpaper -> Icons.Rounded.Wallpaper
    TvOsSymbol.Screensaver -> Icons.Rounded.Bedtime
    TvOsSymbol.Settings -> Icons.Rounded.Settings
    TvOsSymbol.Eye -> Icons.Rounded.Visibility
    TvOsSymbol.Wifi -> Icons.Rounded.Wifi
    TvOsSymbol.Pin -> Icons.Rounded.PushPin
    TvOsSymbol.MoveLeft -> Icons.Rounded.ChevronLeft
    TvOsSymbol.MoveRight -> Icons.Rounded.ChevronRight
    TvOsSymbol.Info -> Icons.Rounded.Info
    TvOsSymbol.Power -> Icons.Rounded.PowerSettingsNew
    TvOsSymbol.Audio -> Icons.AutoMirrored.Rounded.VolumeUp
    TvOsSymbol.SleepTimer -> Icons.Rounded.Timer
    TvOsSymbol.Search -> Icons.Rounded.Search
    TvOsSymbol.Home -> Icons.Rounded.Home
    TvOsSymbol.Folder -> Icons.Rounded.Folder
    TvOsSymbol.Play -> Icons.Rounded.PlayArrow
    TvOsSymbol.Pause -> Icons.Rounded.Pause
    TvOsSymbol.SkipNext -> Icons.Rounded.SkipNext
    TvOsSymbol.Edit -> Icons.Rounded.Edit
    TvOsSymbol.Trash -> Icons.Rounded.DeleteOutline
    TvOsSymbol.Sliders -> Icons.Rounded.Tune
    TvOsSymbol.Cloud -> Icons.Rounded.Cloud
    TvOsSymbol.Refresh -> Icons.Rounded.Refresh
    TvOsSymbol.Plus -> Icons.Rounded.Add
    TvOsSymbol.AppsGrid -> Icons.Rounded.Apps
    TvOsSymbol.Move -> Icons.Rounded.OpenWith
    TvOsSymbol.Star -> Icons.Rounded.Star
}

@Composable
fun TvOsIcon(
    symbol: TvOsSymbol,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    Icon(
        imageVector = symbol.toImageVector(),
        contentDescription = null,
        tint = tint,
        modifier = modifier.size(size),
    )
}
