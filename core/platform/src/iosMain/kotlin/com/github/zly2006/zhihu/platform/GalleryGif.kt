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

package com.github.zly2006.zhihu.platform

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.request.maxBitmapSize
import coil3.size.pxOrElse
import com.github.zly2006.zhihu.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.encodeUtf8
import org.jetbrains.skia.AnimationDisposalMode
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image
import org.jetbrains.skia.impl.use
import kotlin.time.TimeSource

/** 只在全屏预览中解码动图。保留一份合成画布和当前帧，不展开整张 GIF 到内存。 */
internal class GalleryGif private constructor(
    private val codec: Codec,
    private val pixels: Bitmap,
) : coil3.Image {
    private var frame by mutableStateOf(Image.makeFromBitmap(pixels))
    override val width = pixels.width
    override val height = pixels.height
    override val size = width.toLong() * height * 8
    override val shareable = false

    override fun draw(canvas: Canvas) {
        canvas.drawImage(frame, 0f, 0f)
    }

    suspend fun play() {
        codec.use {
            pixels.use {
                val count = codec.frameCount
                val repeats = codec.repetitionCount
                var index = 0
                var loops = 0
                while (true) {
                    val start = TimeSource.Monotonic.markNow()
                    val info = codec.getFrameInfo(index)
                    val next = (index + 1) % count
                    if (next == 0) {
                        if (loops == repeats) break
                        loops++
                    }
                    val decoded = suspendRunCatching {
                        withContext(Dispatchers.Default) {
                            // 还原到上一帧的 GIF 不能直接用当前画布合成下一帧，交由 Skia 重建。
                            val reuse = info.disposalMethod != AnimationDisposalMode.RESTORE_PREVIOUS &&
                                codec.getFrameInfo(next).requiredFrame >= 0
                            codec.readPixels(pixels, next, if (reuse) index else -1)
                            Image.makeFromBitmap(pixels)
                        }
                    }.getOrNull() ?: break
                    try {
                        delay(info.duration.coerceAtLeast(20) - start.elapsedNow().inWholeMilliseconds)
                    } catch (cancelled: CancellationException) {
                        decoded.close()
                        throw cancelled
                    }
                    val previous = frame
                    frame = decoded
                    previous.close()
                    index = next
                }
            }
        }
    }

    companion object : Decoder.Factory {
        private val header = "GIF8".encodeUtf8()

        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            val source = result.source.source()
            if (!source.rangeEquals(0, header)) return null
            // GIF 的逻辑画布宽高位于文件头之后。超出 Coil 解码上限时沿用其缩放路径。
            val dimensions = source.peek()
            dimensions.skip(6)
            val width = dimensions.readShortLe().toUShort().toInt()
            val height = dimensions.readShortLe().toUShort().toInt()
            if (width > options.maxBitmapSize.width.pxOrElse { Int.MAX_VALUE } ||
                height > options.maxBitmapSize.height.pxOrElse { Int.MAX_VALUE }
            ) {
                return null
            }
            return Decoder {
                val codec = Data.makeFromBytes(source.readByteArray()).use { Codec.makeFromData(it) }
                val pixels = codec.readPixels()
                val image = if (codec.frameCount > 1) {
                    GalleryGif(codec, pixels)
                } else {
                    codec.close()
                    pixels.asImage()
                }
                DecodeResult(image, isSampled = false)
            }
        }
    }
}
