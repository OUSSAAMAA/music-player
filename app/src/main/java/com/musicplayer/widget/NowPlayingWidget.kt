package com.musicplayer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.musicplayer.MainActivity
import com.musicplayer.R
import com.musicplayer.player.MusicService
import com.musicplayer.player.NowPlayingInfo
import com.musicplayer.player.PlaybackStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Home-screen widget: cover, title, artist and previous / play-pause / next.
 *
 * [MusicService] pushes updates while it runs; otherwise the widget shows the last song
 * saved by [PlaybackStateStore]. Play/pause goes through Media3's MediaButtonReceiver, which
 * can start the service and resume the last queue. Media3 ignores other keys when the
 * service might not be running, so previous/next talk to the session with a short-lived
 * MediaController instead.
 */
class NowPlayingWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try {
                push(context, PlaybackStateStore(context.applicationContext).nowPlaying())
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_NEXT, ACTION_PREVIOUS -> skip(context, next = intent.action == ACTION_NEXT)
            else -> super.onReceive(context, intent)
        }
    }

    private fun skip(context: Context, next: Boolean) {
        val pending = goAsync()
        val token = SessionToken(context, ComponentName(context, MusicService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            val controller = runCatching { future.get() }.getOrNull()
            try {
                controller?.run { if (next) seekToNextMediaItem() else seekToPreviousMediaItem() }
            } finally {
                controller?.release()
                pending.finish()
            }
        }, MoreExecutors.directExecutor())
    }

    companion object {
        private const val ACTION_NEXT = "com.musicplayer.widget.NEXT"
        private const val ACTION_PREVIOUS = "com.musicplayer.widget.PREVIOUS"
        private const val ART_SIZE_PX = 256

        /** Redraws every placed widget with [info] (null = nothing played yet). */
        suspend fun push(context: Context, info: NowPlayingInfo?) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, NowPlayingWidget::class.java))
            if (ids.isEmpty()) return
            val art = info?.artUri?.let { withContext(Dispatchers.IO) { loadArt(context, it) } }
            manager.updateAppWidget(ids, views(context, info, art))
        }

        /** Asks the widgets to redraw themselves from the saved state. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, NowPlayingWidget::class.java))
            if (ids.isEmpty()) return
            context.sendBroadcast(
                Intent(context, NowPlayingWidget::class.java)
                    .setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            )
        }

        private fun views(context: Context, info: NowPlayingInfo?, art: Bitmap?) =
            RemoteViews(context.packageName, R.layout.widget_now_playing).apply {
                setTextViewText(R.id.widget_title, info?.title ?: context.getString(R.string.widget_nothing_playing))
                setTextViewText(
                    R.id.widget_artist,
                    when {
                        info == null -> context.getString(R.string.widget_tap_to_open)
                        info.artist.isBlank() -> context.getString(R.string.unknown_artist)
                        else -> info.artist
                    },
                )
                if (art != null) setImageViewBitmap(R.id.widget_art, art)
                else setImageViewResource(R.id.widget_art, R.drawable.ic_widget_music)

                val playing = info?.isPlaying == true
                setImageViewResource(
                    R.id.widget_play_pause,
                    if (playing) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                )
                setContentDescription(
                    R.id.widget_play_pause,
                    context.getString(if (playing) R.string.pause else R.string.play),
                )

                setOnClickPendingIntent(R.id.widget_root, openApp(context))
                setOnClickPendingIntent(R.id.widget_play_pause, playPause(context))
                setOnClickPendingIntent(R.id.widget_next, skipIntent(context, ACTION_NEXT, 1))
                setOnClickPendingIntent(R.id.widget_prev, skipIntent(context, ACTION_PREVIOUS, 2))
            }

        private fun openApp(context: Context) = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun playPause(context: Context) = PendingIntent.getBroadcast(
            context, 3,
            Intent(Intent.ACTION_MEDIA_BUTTON)
                .setClassName(context, "androidx.media3.session.MediaButtonReceiver")
                .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun skipIntent(context: Context, action: String, requestCode: Int) = PendingIntent.getBroadcast(
            context, requestCode,
            Intent(context, NowPlayingWidget::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Album art scaled to [ART_SIZE_PX] with rounded corners, or null if there is none. */
        private fun loadArt(context: Context, uri: Uri): Bitmap? = runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0) return null
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= ART_SIZE_PX) sample *= 2
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return null
            rounded(decoded)
        }.getOrNull()

        private fun rounded(src: Bitmap): Bitmap {
            val side = minOf(src.width, src.height)
            val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
            val scaled = Bitmap.createScaledBitmap(square, ART_SIZE_PX, ART_SIZE_PX, true)
            val out = Bitmap.createBitmap(ART_SIZE_PX, ART_SIZE_PX, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(scaled, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            val radius = ART_SIZE_PX * 0.2f
            Canvas(out).drawRoundRect(RectF(0f, 0f, ART_SIZE_PX.toFloat(), ART_SIZE_PX.toFloat()), radius, radius, paint)
            return out
        }
    }
}
