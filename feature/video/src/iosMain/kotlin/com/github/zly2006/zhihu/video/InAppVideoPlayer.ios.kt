/*
 * Zhihu-Hyperion - Free & Ad-Free Zhihu client for all platforms.
 * Copyright (C) 2026, eltavine <me@eltavine.com>
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation (version 3 only).
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.github.zly2006.zhihu.video

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitViewController
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.github.zly2006.zhihu.platform.SettingsStore
import kotlinx.cinterop.ExperimentalForeignApi
import org.koin.compose.koinInject
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.currentItem
import platform.AVFoundation.currentTime
import platform.AVFoundation.duration
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVKit.AVPlayerViewController
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSURL

actual val isInAppVideoPlaybackSupported: Boolean = true

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun InAppVideoPlayer(
    videoId: Long,
    playUrl: String,
) {
    val settings = koinInject<SettingsStore>()
    val progressKey = "video_progress_$videoId"
    val url = remember(playUrl) { NSURL.URLWithString(playUrl) }
    if (url == null) {
        Text("视频地址无效", color = Color.White)
        return
    }
    val player = remember(videoId, url) {
        AVPlayer(uRL = url)
    }

    fun pauseAndSave() {
        player.pause()
        val position = CMTimeGetSeconds(player.currentTime())
        val duration = CMTimeGetSeconds(player.currentItem?.duration ?: return)
        if (!position.isFinite() || !duration.isFinite() || position <= 1.0) return
        if (duration - position > 3.0) {
            settings.putLong(progressKey, (position * 1000).toLong())
        } else {
            settings.remove(progressKey)
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { pauseAndSave() }
    DisposableEffect(player) {
        val progress = settings.getLong(progressKey, 0L)
        if (progress > 0) player.seekToTime(CMTimeMake(progress, 1000))
        player.play()
        onDispose {
            pauseAndSave()
            player.replaceCurrentItemWithPlayerItem(null)
        }
    }
    key(player) {
        UIKitViewController(
            factory = {
                AVPlayerViewController().apply {
                    this.player = player
                    allowsPictureInPicturePlayback = false
                }
            },
            modifier = Modifier.fillMaxSize(),
            properties = UIKitInteropProperties(
                interactionMode = UIKitInteropInteractionMode.NonCooperative,
                isNativeAccessibilityEnabled = true,
            ),
            onRelease = { it.player = null },
        )
    }
}
