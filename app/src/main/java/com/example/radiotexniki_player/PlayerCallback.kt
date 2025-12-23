package com.example.radiotexniki_player

interface PlayerCallback {
    fun onTrackPrepared(duration: Int)
    fun onTrackCompleted()
}