package com.sonora.music.core.player

import com.sonora.music.core.model.RepeatMode
import com.sonora.music.core.model.Track
import kotlin.random.Random

class QueueManager(
    private val random: Random = Random.Default,
) {
    private var originalQueue: MutableList<Track> = mutableListOf()
    private var activeQueue: MutableList<Track> = mutableListOf()
    var currentIndex: Int = -1
        private set
    var shuffleEnabled: Boolean = false
        private set
    var repeatMode: RepeatMode = RepeatMode.OFF
        private set

    val currentTrack: Track?
        get() = activeQueue.getOrNull(currentIndex)

    val queue: List<Track>
        get() = activeQueue.toList()

    fun setQueue(tracks: List<Track>, startIndex: Int = 0) {
        originalQueue = tracks.toMutableList()
        if (tracks.isEmpty()) {
            activeQueue.clear()
            currentIndex = -1
            return
        }
        val clampedStart = startIndex.coerceIn(0, tracks.lastIndex)
        if (shuffleEnabled) {
            val selected = tracks[clampedStart]
            val rest = tracks.filterIndexed { idx, _ -> idx != clampedStart }.shuffled(random)
            activeQueue = (listOf(selected) + rest).toMutableList()
            currentIndex = 0
        } else {
            activeQueue = tracks.toMutableList()
            currentIndex = clampedStart
        }
    }

    fun restore(
        queueTracks: List<Track>,
        currentTrackId: String?,
        shuffle: Boolean,
        repeat: RepeatMode,
    ) {
        shuffleEnabled = shuffle
        repeatMode = repeat
        originalQueue = queueTracks.toMutableList()
        activeQueue = queueTracks.toMutableList()
        currentIndex = if (currentTrackId != null) {
            activeQueue.indexOfFirst { it.id == currentTrackId }
                .takeIf { it >= 0 } ?: if (activeQueue.isNotEmpty()) 0 else -1
        } else if (activeQueue.isNotEmpty()) {
            0
        } else {
            -1
        }
    }

    fun toggleShuffle(): Boolean = setShuffle(!shuffleEnabled)

    fun setShuffle(enabled: Boolean): Boolean {
        if (shuffleEnabled == enabled) return shuffleEnabled
        val active = currentTrack
        shuffleEnabled = enabled
        if (activeQueue.isEmpty()) return shuffleEnabled

        if (enabled) {
            if (active != null) {
                val others = originalQueue.filter { it.id != active.id }.shuffled(random)
                activeQueue = (listOf(active) + others).toMutableList()
                currentIndex = 0
            } else {
                activeQueue = originalQueue.shuffled(random).toMutableList()
                currentIndex = 0
            }
        } else {
            activeQueue = originalQueue.toMutableList()
            currentIndex = if (active != null) {
                activeQueue.indexOfFirst { it.id == active.id }.coerceAtLeast(0)
            } else {
                0
            }
        }
        return shuffleEnabled
    }

    fun cycleRepeatMode(): RepeatMode {
        repeatMode = repeatMode.next()
        return repeatMode
    }

    fun setRepeatMode(mode: RepeatMode) {
        repeatMode = mode
    }

    fun next(fromAutoComplete: Boolean = false): Track? {
        if (activeQueue.isEmpty()) return null
        if (fromAutoComplete && repeatMode == RepeatMode.ONE && currentIndex in activeQueue.indices) {
            return activeQueue[currentIndex]
        }
        val nextIndex = currentIndex + 1
        return when {
            nextIndex < activeQueue.size -> {
                currentIndex = nextIndex
                activeQueue[currentIndex]
            }
            repeatMode == RepeatMode.ALL -> {
                currentIndex = 0
                activeQueue[0]
            }
            else -> null
        }
    }

    fun previous(currentPositionMs: Long): PreviousResult {
        if (activeQueue.isEmpty() || currentIndex !in activeQueue.indices) {
            return PreviousResult.None
        }
        if (currentPositionMs > 3_000L) {
            return PreviousResult.RestartCurrent(activeQueue[currentIndex])
        }
        val prevIndex = currentIndex - 1
        return when {
            prevIndex >= 0 -> {
                currentIndex = prevIndex
                PreviousResult.TrackChanged(activeQueue[currentIndex])
            }
            repeatMode == RepeatMode.ALL -> {
                currentIndex = activeQueue.lastIndex
                PreviousResult.TrackChanged(activeQueue[currentIndex])
            }
            else -> PreviousResult.RestartCurrent(activeQueue[currentIndex])
        }
    }

    fun jumpToIndex(index: Int): Track? {
        if (index !in activeQueue.indices) return null
        currentIndex = index
        return activeQueue[index]
    }

    fun playNext(track: Track) {
        if (activeQueue.isEmpty()) {
            setQueue(listOf(track), 0)
            return
        }
        val insertIndex = (currentIndex + 1).coerceIn(0, activeQueue.size)
        activeQueue.add(insertIndex, track)
        val origIdx = currentTrack?.let { ct -> originalQueue.indexOfFirst { it.id == ct.id } } ?: originalQueue.lastIndex
        originalQueue.add((origIdx + 1).coerceIn(0, originalQueue.size), track)
    }

    fun addToQueue(track: Track) {
        if (activeQueue.isEmpty()) {
            setQueue(listOf(track), 0)
            return
        }
        activeQueue.add(track)
        originalQueue.add(track)
    }

    fun removeAt(index: Int): Boolean {
        if (index !in activeQueue.indices || index == currentIndex) return false
        val removed = activeQueue.removeAt(index)
        originalQueue.remove(removed)
        if (index < currentIndex) {
            currentIndex -= 1
        }
        return true
    }

    fun moveItem(fromIndex: Int, toIndex: Int): Boolean {
        if (fromIndex !in activeQueue.indices || toIndex !in activeQueue.indices || fromIndex == toIndex) {
            return false
        }
        val item = activeQueue.removeAt(fromIndex)
        activeQueue.add(toIndex, item)
        currentIndex = when {
            fromIndex == currentIndex -> toIndex
            fromIndex < currentIndex && toIndex >= currentIndex -> currentIndex - 1
            fromIndex > currentIndex && toIndex <= currentIndex -> currentIndex + 1
            else -> currentIndex
        }
        if (!shuffleEnabled) {
            originalQueue = activeQueue.toMutableList()
        }
        return true
    }

    fun clearUpcoming() {
        val current = currentTrack ?: return
        activeQueue = mutableListOf(current)
        originalQueue = mutableListOf(current)
        currentIndex = 0
    }

    fun updateTrackMetadata(
        updatedById: Map<String, Track>,
        updatedByExternalKey: Map<Pair<String, String>, Track> = emptyMap(),
    ) {
        fun resolve(track: Track): Track {
            updatedById[track.id]?.let { return it }
            val prov = track.effectiveProviderId
            val extId = track.externalId
            if (prov != null && !extId.isNullOrBlank()) {
                updatedByExternalKey[prov to extId]?.let { return it }
            }
            return track
        }
        activeQueue = activeQueue.map(::resolve).toMutableList()
        originalQueue = originalQueue.map(::resolve).toMutableList()
    }
}

sealed interface PreviousResult {
    data object None : PreviousResult
    data class RestartCurrent(val track: Track) : PreviousResult
    data class TrackChanged(val track: Track) : PreviousResult
}
