package com.example.radiotexniki_player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import java.util.Locale

enum class ShutterAction(val friendlyName: String) {
    PLAY_PAUSE("Play/Pause"),
    NEXT_TRACK("Next Track"),
    PREVIOUS_TRACK("Previous Track"),
    STOP("Stop"),
    DO_NOTHING("No Action (Default)")
}

class MainActivity : AppCompatActivity(), PlayerCallback {

    private lateinit var audioPlayer: AudioPlayer
    private val playlist = mutableListOf<Uri>()
    private var currentTrackIndex = -1
    private lateinit var seekBar: SeekBar
    private lateinit var textCurrentTime: TextView
    private lateinit var textTotalTime: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var isUserSeeking = false
    private lateinit var buttonSelectAudio: Button
    private lateinit var textSelectedFile: TextView
    private lateinit var buttonPlay: Button
    private lateinit var buttonStop: Button
    private lateinit var buttonNext: Button
    private lateinit var buttonPrevious: Button
    private lateinit var mediaSession: MediaSessionCompat
    private var shutterAction: ShutterAction = ShutterAction.DO_NOTHING
    private lateinit var buttonShutterSettings: ImageButton

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        audioPlayer = AudioPlayer(this)
        audioPlayer.callback = this

        setupMediaSession()
        bindViews()
        setupListeners()
        loadPlaylist()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP && event?.repeatCount == 0) {
            executeShutterAction()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun bindViews() {
        buttonSelectAudio = findViewById(R.id.button_select_audio)
        textSelectedFile = findViewById(R.id.text_selected_file)
        buttonPlay = findViewById(R.id.button_play)
        buttonStop = findViewById(R.id.button_stop)
        buttonNext = findViewById(R.id.button_next)
        buttonPrevious = findViewById(R.id.button_previous)
        seekBar = findViewById(R.id.seek_bar)
        textCurrentTime = findViewById(R.id.text_current_time)
        textTotalTime = findViewById(R.id.text_total_time)
        buttonShutterSettings = findViewById(R.id.button_shutter_settings)
    }

    private fun setupListeners() {
        buttonSelectAudio.setOnClickListener { checkPermissionAndOpenPicker() }
        textSelectedFile.setOnClickListener { showPlaylistDialog() }
        buttonShutterSettings.setOnClickListener { showShutterActionDialog() }

        buttonPlay.setOnClickListener {
            if (audioPlayer.mediaPlayer?.isPlaying == true) {
                audioPlayer.pauseAudio()
                buttonPlay.text = getString(R.string.play_icon)
            } else {
                if (audioPlayer.mediaPlayer != null) audioPlayer.resumeAudio() else playCurrentTrack()
                buttonPlay.text = getString(R.string.pause_icon)
            }
            updateMediaSessionState()
        }

        buttonStop.setOnClickListener {
            audioPlayer.stopAudio()
            resetUI()
            updateMediaSessionState()
        }

        buttonNext.setOnClickListener { playNextTrack() }
        buttonPrevious.setOnClickListener { playPreviousTrack() }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) textCurrentTime.text = formatTime(progress)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) { isUserSeeking = true }
            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isUserSeeking = false
                audioPlayer.mediaPlayer?.seekTo(seekBar?.progress ?: 0)
            }
        })
    }

    private fun executeShutterAction() {
        when (shutterAction) {
            ShutterAction.PLAY_PAUSE -> buttonPlay.performClick()
            ShutterAction.NEXT_TRACK -> playNextTrack()
            ShutterAction.PREVIOUS_TRACK -> playPreviousTrack()
            ShutterAction.STOP -> buttonStop.performClick()
            ShutterAction.DO_NOTHING -> { /* No action */ }
        }
        if (shutterAction != ShutterAction.DO_NOTHING) {
            Toast.makeText(this, getString(R.string.shutter_action_changed, shutterAction.friendlyName), Toast.LENGTH_SHORT).show()
        }
    }

    private fun showShutterActionDialog() {
        val actions = ShutterAction.entries
        val actionNames = actions.map { it.friendlyName }.toTypedArray()
        val currentActionIndex = actions.indexOf(shutterAction)

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_shutter_title))
            .setSingleChoiceItems(actionNames, currentActionIndex) { dialog, which ->
                shutterAction = actions[which]
                savePlaylist()
                Toast.makeText(this, getString(R.string.shutter_action_changed, shutterAction.friendlyName), Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.dialog_cancel), null)
            .show()
    }

    private fun savePlaylist() {
        val sharedPreferences = getSharedPreferences("MyMusicPlayer", MODE_PRIVATE)
        sharedPreferences.edit {
            val playlistAsString = playlist.map { it.toString() }.toSet()
            putStringSet("playlist", playlistAsString)
            putInt("current_track_index", currentTrackIndex)
            putString("shutter_action", shutterAction.name)
        }
    }

    private fun loadPlaylist() {
        val sharedPreferences = getSharedPreferences("MyMusicPlayer", MODE_PRIVATE)
        val playlistAsString = sharedPreferences.getStringSet("playlist", null)
        playlist.clear()
        playlistAsString?.forEach { uriString ->
            playlist.add(uriString.toUri())
        }
        currentTrackIndex = sharedPreferences.getInt("current_track_index", -1)

        shutterAction = ShutterAction.DO_NOTHING

        updateUI()
    }

    private fun setupMediaSession() {
        mediaSession = MediaSessionCompat(this, "MyMusicPlayerSession", null, null)

        mediaSession.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() {
                if (audioPlayer.mediaPlayer?.isPlaying != true) {
                    if (audioPlayer.mediaPlayer != null) audioPlayer.resumeAudio() else playCurrentTrack()
                    buttonPlay.text = getString(R.string.pause_icon)
                    updateMediaSessionState()
                }
            }

            override fun onPause() {
                if (audioPlayer.mediaPlayer?.isPlaying == true) {
                    audioPlayer.pauseAudio()
                    buttonPlay.text = getString(R.string.play_icon)
                    updateMediaSessionState()
                }
            }
            override fun onSkipToNext() { playNextTrack() }
            override fun onSkipToPrevious() { playPreviousTrack() }
            override fun onStop() {
                audioPlayer.stopAudio()
                resetUI()
                updateMediaSessionState()
            }
        })
        mediaSession.isActive = true
    }

    private fun updateMediaSessionState() {
        val stateBuilder = PlaybackStateCompat.Builder()
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or PlaybackStateCompat.ACTION_STOP
            )

        val state = if (audioPlayer.mediaPlayer?.isPlaying == true) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED
        stateBuilder.setState(state, audioPlayer.mediaPlayer?.currentPosition?.toLong() ?: 0L, 1.0f)
        mediaSession.setPlaybackState(stateBuilder.build())

        if (currentTrackIndex != -1 && playlist.isNotEmpty()) {
            val metadataBuilder = MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, getFileName(playlist[currentTrackIndex]))
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, audioPlayer.mediaPlayer?.duration?.toLong() ?: 0L)
            mediaSession.setMetadata(metadataBuilder.build())
        }
    }

    private fun playCurrentTrack() {
        if (playlist.isNotEmpty() && currentTrackIndex != -1) {
            val trackUri = playlist[currentTrackIndex]
            audioPlayer.playAudio(trackUri)
            buttonPlay.text = getString(R.string.pause_icon)
            updateUI()
        } else if (playlist.isNotEmpty()) {
            currentTrackIndex = 0
            playCurrentTrack()
        } else {
            Toast.makeText(this, getString(R.string.playlist_empty), Toast.LENGTH_SHORT).show()
        }
    }

    private fun playNextTrack() {
        if (playlist.isNotEmpty()) {
            currentTrackIndex++
            if (currentTrackIndex >= playlist.size) currentTrackIndex = 0
            playCurrentTrack()
        }
    }

    private fun playPreviousTrack() {
        if (playlist.isNotEmpty()) {
            currentTrackIndex--
            if (currentTrackIndex < 0) currentTrackIndex = playlist.size - 1
            playCurrentTrack()
        }
    }

    override fun onTrackPrepared(duration: Int) {
        seekBar.max = duration
        textTotalTime.text = formatTime(duration)
        handler.post(updateRunnable)
        updateMediaSessionState()
    }

    override fun onTrackCompleted() {
        playNextTrack()
    }

    private fun deleteTrackAt(position: Int) {
        if (position < 0 || position >= playlist.size) return
        val wasPlaying = audioPlayer.mediaPlayer?.isPlaying ?: false
        playlist.removeAt(position)
        Toast.makeText(this, getString(R.string.track_deleted), Toast.LENGTH_SHORT).show()
        if (playlist.isEmpty()) {
            audioPlayer.stopAudio()
            currentTrackIndex = -1
            resetUI()
            updateMediaSessionState()
            return
        }
        if (position < currentTrackIndex) {
            currentTrackIndex--
        } else if (position == currentTrackIndex) {
            currentTrackIndex--
            if (wasPlaying) {
                playNextTrack()
            } else {
                audioPlayer.stopAudio()
                resetUI()
                updateMediaSessionState()
            }
        }
        updateUI()
    }

    private val updateRunnable = object : Runnable {
        override fun run() {
            audioPlayer.mediaPlayer?.let {
                if (!isUserSeeking && it.isPlaying) {
                    val currentPosition = it.currentPosition
                    seekBar.progress = currentPosition
                    textCurrentTime.text = formatTime(currentPosition)
                    updateMediaSessionState()
                }
            }
            handler.postDelayed(this, 1000)
        }
    }

    private fun formatTime(ms: Int): String {
        val totalSeconds = ms / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
    }

    private fun resetUI() {
        buttonPlay.text = getString(R.string.play_icon)
        seekBar.progress = 0
        textCurrentTime.text = getString(R.string.time_default)
        textTotalTime.text = getString(R.string.time_default)
        handler.removeCallbacks(updateRunnable)
        updateUI()
    }

    private fun updateUI() {
        if (currentTrackIndex != -1 && playlist.isNotEmpty()) {
            val fileName = getFileName(playlist[currentTrackIndex]) ?: ""
            textSelectedFile.text = getString(R.string.playing_now, fileName)
            textSelectedFile.setTypeface(null, Typeface.BOLD)
        } else {
            textSelectedFile.text = getString(R.string.track_count, playlist.size)
            textSelectedFile.setTypeface(null, Typeface.NORMAL)
        }
    }

    private fun showPlaylistDialog() {
        if (playlist.isEmpty()) {
            Toast.makeText(this, getString(R.string.playlist_empty), Toast.LENGTH_SHORT).show()
            return
        }

        val trackNames = playlist.map { getFileName(it) ?: getString(R.string.unknown_file) }

        val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, trackNames) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent) as TextView
                if (position == currentTrackIndex) {
                    view.setTypeface(null, Typeface.BOLD)
                    view.setTextColor(ContextCompat.getColor(context, R.color.purple_200))
                } else {
                    view.setTypeface(null, Typeface.NORMAL)
                    view.setTextColor(ContextCompat.getColor(context, android.R.color.white))
                }
                return view
            }
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_playlist_title))
            .setAdapter(adapter) { _, which ->
                currentTrackIndex = which
                playCurrentTrack()
            }
            .setNegativeButton(getString(R.string.dialog_cancel), null)
            .create()

        dialog.listView.setOnItemLongClickListener { _, _, position, _ ->
            val trackNameToDelete = trackNames[position]
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.dialog_delete_title))
                .setMessage(getString(R.string.dialog_delete_message, trackNameToDelete))
                .setPositiveButton(getString(R.string.dialog_delete_confirm)) { _, _ ->
                    dialog.dismiss()
                    deleteTrackAt(position)
                }
                .setNegativeButton(getString(R.string.dialog_cancel), null)
                .show()
            return@setOnItemLongClickListener true
        }
        dialog.show()
    }

    private val pickAudioLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            if (result.data?.clipData != null) {
                val clipData = result.data!!.clipData!!
                for (i in 0 until clipData.itemCount) { playlist.add(clipData.getItemAt(i).uri) }
            } else if (result.data?.data != null) {
                playlist.add(result.data!!.data!!)
            }
            if (playlist.isNotEmpty() && currentTrackIndex == -1) { currentTrackIndex = 0 }
            updateUI()
        }
    }

    private fun checkPermissionAndOpenPicker() {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        when {
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED -> openAudioPicker()
            else -> requestPermissionLauncher.launch(permission)
        }
    }

    private val requestPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) openAudioPicker() else Toast.makeText(this, getString(R.string.permission_required), Toast.LENGTH_LONG).show()
    }

    private fun openAudioPicker() {
        val intent = Intent(Intent.ACTION_GET_CONTENT)
        intent.type = "audio/*"
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        pickAudioLauncher.launch(intent)
    }

    private fun getFileName(uri: Uri): String? {
        var fileName: String? = null
        contentResolver.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) {
                val nameIndex = it.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                if (nameIndex != -1) fileName = it.getString(nameIndex)
            }
        }
        return fileName
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(updateRunnable)
        savePlaylist()
    }

    override fun onDestroy() {
        super.onDestroy()
        audioPlayer.stopAudio()
        mediaSession.release()
    }
}
