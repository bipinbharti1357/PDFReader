package com.example.pdfreader.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.pdfreader.MainActivity
import com.example.pdfreader.R
import com.example.pdfreader.VoiceReaderApp
import com.example.pdfreader.tts.PlayerState
import com.example.pdfreader.tts.PlayerStatus
import com.example.pdfreader.tts.ReadingPlayer
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps reading aloud while the app is in the background and exposes
 * transport controls through a MediaSession (lock screen, headset buttons, notification).
 */
class PlaybackService : Service() {

    private val scope = MainScope()
    private lateinit var session: MediaSessionCompat
    private lateinit var player: ReadingPlayer
    private var isForeground = false
    private var noisyRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) player.pause()
        }
    }

    override fun onCreate() {
        super.onCreate()
        player = (application as VoiceReaderApp).container.player
        createChannel()
        session = MediaSessionCompat(this, "VoiceReader").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = player.play()
                override fun onPause() = player.pause()
                override fun onStop() = player.stop()
                override fun onSkipToNext() = player.nextParagraph()
                override fun onSkipToPrevious() = player.previousParagraph()
                override fun onFastForward() = player.nextPage()
                override fun onRewind() = player.previousPage()
            })
            setSessionActivity(contentIntent(null))
            isActive = true
        }
        scope.launch {
            player.state
                .map { NotificationKey(it.documentId, it.title, it.status, it.position.page, it.position.paragraph, it.totalPages) }
                .distinctUntilChanged()
                .collect { render(player.state.value) }
        }
    }

    private data class NotificationKey(
        val id: Long?, val title: String, val status: PlayerStatus, val page: Int, val paragraph: Int, val total: Int,
    )

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must enter the foreground promptly after startForegroundService().
        if (!isForeground) goForeground(buildNotification(player.state.value))
        when (intent?.action) {
            ACTION_TOGGLE -> player.togglePlayPause()
            ACTION_NEXT -> player.nextParagraph()
            ACTION_PREVIOUS -> player.previousParagraph()
            ACTION_STOP -> player.stop()
        }
        render(player.state.value)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep reading if the user swipes the app away while playing; otherwise clean up.
        if (!player.state.value.isPlaying) {
            player.stop()
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        unregisterNoisy()
        session.isActive = false
        session.release()
        super.onDestroy()
    }

    private fun render(state: PlayerState) {
        updateSession(state)
        when (state.status) {
            PlayerStatus.PLAYING -> {
                registerNoisy()
                goForeground(buildNotification(state))
            }
            PlayerStatus.PAUSED -> {
                unregisterNoisy()
                if (state.documentId == null) { shutdown(); return }
                // Keep the notification so the user can resume, but allow it to be dismissed.
                if (isForeground) {
                    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
                    isForeground = false
                }
                notify(buildNotification(state))
            }
            PlayerStatus.IDLE, PlayerStatus.STOPPED, PlayerStatus.COMPLETED -> shutdown()
        }
    }

    private fun shutdown() {
        unregisterNoisy()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        isForeground = false
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        stopSelf()
    }

    private fun goForeground(notification: Notification) {
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
            )
            isForeground = true
        } catch (e: Exception) {
            // Background start restrictions (Android 12+): fall back to a normal notification.
            notify(notification)
        }
    }

    @SuppressLint("MissingPermission")
    private fun notify(notification: Notification) {
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification) }
    }

    private fun updateSession(state: PlayerState) {
        val playing = state.status == PlayerStatus.PLAYING
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_FAST_FORWARD or PlaybackStateCompat.ACTION_REWIND
                )
                .setState(
                    when (state.status) {
                        PlayerStatus.PLAYING -> PlaybackStateCompat.STATE_PLAYING
                        PlayerStatus.PAUSED -> PlaybackStateCompat.STATE_PAUSED
                        else -> PlaybackStateCompat.STATE_STOPPED
                    },
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN,
                    if (playing) state.speechRate else 0f,
                )
                .build()
        )
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, state.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, pageLabel(state))
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, getString(R.string.app_name))
                .build()
        )
    }

    private fun pageLabel(state: PlayerState) =
        getString(R.string.page_of, state.position.page + 1, state.totalPages.coerceAtLeast(1))

    private fun buildNotification(state: PlayerState): Notification {
        val playing = state.status == PlayerStatus.PLAYING
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_reader)
            .setContentTitle(state.title.ifBlank { getString(R.string.app_name) })
            .setContentText(pageLabel(state))
            .setContentIntent(contentIntent(state.documentId))
            .setDeleteIntent(actionIntent(ACTION_STOP))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(playing)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .addAction(R.drawable.ic_skip_previous, getString(R.string.previous_paragraph), actionIntent(ACTION_PREVIOUS))
            .addAction(
                if (playing) R.drawable.ic_pause else R.drawable.ic_play,
                getString(if (playing) R.string.pause else R.string.play),
                actionIntent(ACTION_TOGGLE),
            )
            .addAction(R.drawable.ic_skip_next, getString(R.string.next_paragraph), actionIntent(ACTION_NEXT))
            .addAction(R.drawable.ic_stop, getString(R.string.stop), actionIntent(ACTION_STOP))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun contentIntent(documentId: Long?): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            documentId?.let { putExtra(MainActivity.EXTRA_DOCUMENT_ID, it) }
        }
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun actionIntent(action: String): PendingIntent =
        PendingIntent.getService(
            this, action.hashCode(), Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.playback_channel), NotificationManager.IMPORTANCE_LOW).apply {
            description = getString(R.string.playback_channel_description)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        ContextCompat.registerReceiver(
            this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyRegistered = true
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        runCatching { unregisterReceiver(noisyReceiver) }
        noisyRegistered = false
    }

    companion object {
        private const val CHANNEL_ID = "playback"
        private const val NOTIFICATION_ID = 42
        private const val ACTION_TOGGLE = "com.example.pdfreader.action.TOGGLE"
        private const val ACTION_NEXT = "com.example.pdfreader.action.NEXT"
        private const val ACTION_PREVIOUS = "com.example.pdfreader.action.PREVIOUS"
        private const val ACTION_STOP = "com.example.pdfreader.action.STOP"

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java))
            }
        }
    }
}
