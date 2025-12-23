package com.example.radiotexniki_player

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri

class AudioPlayer(private val context: Context) {

    var mediaPlayer: MediaPlayer? = null
    var callback: PlayerCallback? = null

    fun playAudio(uri: Uri) {
        mediaPlayer?.release()
        mediaPlayer = MediaPlayer().apply {
            setDataSource(context, uri)
            prepareAsync()
            setOnPreparedListener {
                callback?.onTrackPrepared(duration)
                start()
            }
            setOnCompletionListener { callback?.onTrackCompleted() }
        }
    }

    fun pauseAudio() {
        mediaPlayer?.pause()
    }

    fun resumeAudio() {
        mediaPlayer?.start()
    }

    fun stopAudio() {
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null
    }
}