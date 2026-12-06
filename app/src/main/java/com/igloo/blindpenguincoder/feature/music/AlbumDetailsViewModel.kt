package com.igloo.blindpenguincoder.feature.music

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.data.repository.MusicRepository
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.ReadOnlyDetailsLoader
import kotlinx.coroutines.flow.StateFlow

class AlbumDetailsViewModel(
    private val music: MusicRepository,
) : ViewModel() {

    private val loader = ReadOnlyDetailsLoader(
        scope = viewModelScope,
        createState = { AlbumDetailsUiState(openAlbumId = it) },
        openId = AlbumDetailsUiState::openAlbumId,
        details = AlbumDetailsUiState::details,
        withDetails = { state, details -> state.copy(details = details) },
        fetch = music::albumDetails,
        toUi = ::toAlbumDetailsUi,
    )
    val uiState: StateFlow<AlbumDetailsUiState> = loader.uiState

    fun open(id: Long) = loader.open(id)
    fun close() = loader.close()
    fun retry() = loader.retry()
    fun refresh() = loader.refresh()
}

data class AlbumDetailsUiState(
    val openAlbumId: Long? = null,
    val details: DetailsState<AlbumDetailsUi> = DetailsState.Loading,
)
