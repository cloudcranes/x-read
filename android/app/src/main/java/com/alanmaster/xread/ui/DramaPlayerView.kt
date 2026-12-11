package com.alanmaster.xread.ui

import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.view.MotionEvent
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.io.File

/**
 * Media3 player view used by the short-drama player.
 *
 * The Compose layer still owns all controls and gestures; this view only wraps
 * ExoPlayer and exposes the small surface the existing player code expects.
 */
@OptIn(UnstableApi::class)
class DramaPlayerView(context: Context) : PlayerView(context) {

    private val appContext = context.applicationContext
    private val exoPlayer = ExoPlayer.Builder(context).build()
    private var preparedListener: ((DramaPlayerView) -> Unit)? = null
    private var completionListener: ((DramaPlayerView) -> Unit)? = null
    private var errorListener: ((DramaPlayerView, Int, Int) -> Boolean)? = null
    private var mediaTransitionListener: ((DramaPlayerView) -> Unit)? = null
    private var prepared = false
    private var currentPath: String? = null
    private var currentUri: Uri? = null
    private var nextPath: String? = null
    // 递增令牌：异步 sanitize 回调回来时若令牌已被更新（用户在等待期间又切了集），
    // 丢弃这次迟到结果，避免旧请求把播放器拽回上一个视频。
    private var sanitizeToken = 0

    override fun onTouchEvent(event: MotionEvent): Boolean = false

    init {
        useController = false
        isClickable = false
        isFocusable = false
        setOnTouchListener { _, _ -> false }
        setShowBuffering(SHOW_BUFFERING_NEVER)
        setShutterBackgroundColor(Color.BLACK)
        keepScreenOn = true
        player = exoPlayer
        exoPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        prepared = true
                        preparedListener?.invoke(this@DramaPlayerView)
                    }
                    Player.STATE_ENDED -> completionListener?.invoke(this@DramaPlayerView)
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                errorListener?.invoke(this@DramaPlayerView, error.errorCode, 0)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
                val uri = mediaItem?.localConfiguration?.uri
                currentUri = uri
                // Compose 传入的是绝对文件路径，而 MediaItem 的 Uri.toString() 会带
                // file:// 前缀。这里保存归一化后的路径，避免自动切集后 update() 误判
                // 成不同的视频并重新 prepare，破坏无缝衔接。
                currentPath = if (uri?.scheme == "file") uri.path else uri?.toString()
                nextPath = null
                mediaTransitionListener?.invoke(this@DramaPlayerView)
            }
        })
    }

    fun setOnPreparedListener(listener: (DramaPlayerView) -> Unit) {
        preparedListener = listener
        if (prepared) listener(this)
    }

    fun setOnCompletionListener(listener: (DramaPlayerView) -> Unit) {
        completionListener = listener
    }

    fun setOnErrorListener(listener: (DramaPlayerView, Int, Int) -> Boolean) {
        errorListener = listener
    }

    fun setOnMediaItemTransitionListener(listener: (DramaPlayerView) -> Unit) {
        mediaTransitionListener = listener
    }

    fun setVideoPath(path: String) {
        if (path.isEmpty()) return
        val token = ++sanitizeToken
        if (path.startsWith("http://") || path.startsWith("https://")) {
            applyVideoPath(path, Uri.parse(path))
            return
        }
        // 本地文件：sanitize 异步执行（整文件读改写不占主线程），完成后回主线程应用。
        Mp4Sanitizer.sanitizeAsync(appContext, path.removePrefix("file://")) { playablePath ->
            // 令牌已过期说明用户又切了集，丢弃这次迟到结果。
            if (token != sanitizeToken) return@sanitizeAsync
            val uri = if (playablePath.startsWith("file://")) {
                Uri.parse(playablePath)
            } else {
                Uri.fromFile(File(playablePath))
            }
            applyVideoPath(path, uri)
        }
    }

    private fun applyVideoPath(path: String, uri: Uri) {
        if ((currentPath == path || currentUri == uri) && exoPlayer.playbackState != Player.STATE_IDLE) {
            exoPlayer.playWhenReady = true
            return
        }
        currentPath = path
        currentUri = uri
        nextPath = null
        prepared = false
        exoPlayer.setMediaItem(MediaItem.fromUri(uri))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    /** Queue the next episode behind the current item so Media3 can buffer it in advance. */
    fun setNextVideoPath(path: String?) {
        if (path.isNullOrBlank()) {
            clearNextVideo()
            return
        }
        if (path == nextPath || path == currentPath) return
        // 预加载是叠加下一项而非立即播放，异步 sanitize 不会卡主线程；
        // 回调时若已是别的 nextPath 或该路径已被播过则丢弃。
        val enqueue = { uri: Uri ->
            // 预加载期间该集已被切走/播过就丢弃（nextPath 是占位，这里只比对 currentPath 与是否仍是同一目标）。
            if (path != currentPath) {
                val firstNext = exoPlayer.currentMediaItemIndex + 1
                if (exoPlayer.mediaItemCount > firstNext) {
                    exoPlayer.removeMediaItems(firstNext, exoPlayer.mediaItemCount)
                }
                if (exoPlayer.mediaItemCount == 0) {
                    // 当前项还没就绪，无法叠加下一项，放弃预加载（播放主流程会重设）。
                } else {
                    exoPlayer.addMediaItem(MediaItem.fromUri(uri))
                    nextPath = path
                    android.util.Log.i("DramaPlayer", "preloaded next path=$path items=${exoPlayer.mediaItemCount}")
                }
            }
        }
        if (path.startsWith("http://") || path.startsWith("https://")) {
            enqueue(Uri.parse(path))
            return
        }
        nextPath = path // 先占位，防止重复排队同一目标
        Mp4Sanitizer.sanitizeAsync(appContext, path.removePrefix("file://")) { playablePath ->
            val uri = if (playablePath.startsWith("file://")) {
                Uri.parse(playablePath)
            } else {
                Uri.fromFile(File(playablePath))
            }
            enqueue(uri)
        }
    }

    fun clearNextVideo() {
        val firstNext = exoPlayer.currentMediaItemIndex + 1
        if (exoPlayer.mediaItemCount > firstNext) {
            exoPlayer.removeMediaItems(firstNext, exoPlayer.mediaItemCount)
        }
        nextPath = null
    }

    val currentPosition: Int
        get() = exoPlayer.currentPosition.coerceAtLeast(0L).toInt()

    val duration: Int
        get() = if (exoPlayer.duration == C.TIME_UNSET) 0 else exoPlayer.duration.coerceAtLeast(0L).toInt()

    val isPlaying: Boolean
        get() = exoPlayer.isPlaying

    fun seekTo(positionMs: Int) {
        exoPlayer.seekTo(positionMs.coerceAtLeast(0).toLong())
    }

    fun start() {
        exoPlayer.play()
    }

    fun pause() {
        exoPlayer.pause()
    }

    fun setPlaybackSpeed(speed: Float) {
        exoPlayer.setPlaybackSpeed(speed)
    }

    fun release() {
        exoPlayer.release()
    }
}
