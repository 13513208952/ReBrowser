package io.rebrowser

import android.app.*
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.media.session.PlaybackState.*
import android.os.SystemClock
import io.rebrowser.reui.R.drawable as I

/** The OS session is only published following a playback request, never on launch. */
internal class MusicSession(private val host: PlayerService) : MediaSession.Callback() {
    private val channel = "remusic.audio"
    private val manager = host.getSystemService(NotificationManager::class.java)
    private val open = PendingIntent.getActivity(host, 0, Intent(host, Music::class.java), PendingIntent.FLAG_IMMUTABLE)
    private val session = MediaSession(host, "ReMusic").apply {
        setSessionActivity(open)
        setCallback(this@MusicSession)
    }
    private var foreground = false
    private var displayed: Song? = null
    private var length = -1L
    init { manager.createNotificationChannel(NotificationChannel(channel, "ReMusic 播放", NotificationManager.IMPORTANCE_LOW)) }
    override fun onPlay() = host.play()
    override fun onPause() = host.pause()
    override fun onStop() = host.stop()
    override fun onSkipToNext() = host.skip(1)
    override fun onSkipToPrevious() = host.skip(-1)
    override fun onSeekTo(pos: Long) = host.seek(pos)

    private fun action(name: String, label: String, icon: Int): Notification.Action {
        val intent = Intent(host, PlayerService::class.java).setAction(name)
        return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(host, icon), label,
            PendingIntent.getService(host, 0, intent, PendingIntent.FLAG_IMMUTABLE)).build()
    }
    fun publish() {
        val s = host.library.song
        if (displayed != s || length != host.duration) {
            displayed = s
            length = host.duration
            session.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, s.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist).putLong(MediaMetadata.METADATA_KEY_DURATION, length).build())
        }
        val state = when { host.playing -> STATE_PLAYING; host.requested -> STATE_BUFFERING; else -> STATE_PAUSED }
        session.setPlaybackState(PlaybackState.Builder().setActions(ACTION_PLAY or ACTION_PAUSE or ACTION_PLAY_PAUSE or
            ACTION_SKIP_TO_NEXT or ACTION_SKIP_TO_PREVIOUS or ACTION_SEEK_TO or ACTION_STOP)
            .setState(state, host.position, if (host.playing) 1f else 0f, SystemClock.elapsedRealtime()).build())
        session.isActive = true
        val notification = Notification.Builder(host, channel).setSmallIcon(I.i_music_2).setContentIntent(open)
            .setContentTitle(s.title).setContentText(s.artist).setOnlyAlertOnce(true).setOngoing(host.requested)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .addAction(action("previous", "上一首", android.R.drawable.ic_media_previous))
            .addAction(if (host.requested) action("pause", "暂停", I.i_pause) else action("play", "播放", I.i_play))
            .addAction(action("next", "下一首", android.R.drawable.ic_media_next)).addAction(action("stop", "停止", I.i_x)).build()
        if (!foreground) {
            host.startForeground(1731, notification)
            foreground = true
        } else manager.notify(1731, notification)
    }
    fun close() {
        session.release()
        if (foreground) host.stopForeground(Service.STOP_FOREGROUND_REMOVE)
    }
}
