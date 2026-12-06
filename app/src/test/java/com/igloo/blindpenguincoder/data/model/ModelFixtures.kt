package com.igloo.blindpenguincoder.data.model

/** A nullable column as Go's `sql.Null*` sends it: invalid when null. */
fun String?.sqlString() = SqlNullString(value = orEmpty(), valid = this != null)

fun Long?.sqlInt() = SqlNullInt64(value = this ?: 0, valid = this != null)

/** Browser-safe 8-bit 4:2:0 H.264, the one the server's direct-room rule lets through. */
fun videoStream(
    codec: String = "h264",
    width: Long = 1920,
    height: Long = 800,
    bitDepth: Long? = 8,
    pixelFormat: String? = "yuv420p",
    codecProfile: String? = "High",
    fieldOrder: String? = "progressive",
) = VideoStream(
    codec = codec,
    width = width,
    height = height,
    codecProfile = codecProfile.sqlString(),
    bitDepth = bitDepth.sqlInt(),
    pixelFormat = pixelFormat.sqlString(),
    fieldOrder = fieldOrder.sqlString(),
)

fun audioStream(
    id: Long = 1,
    streamIndex: Long = 1,
    codec: String = "dts",
    codecProfile: String? = null,
    channels: Long = 6,
    channelLayout: String? = "5.1(side)",
    language: String? = "eng",
    isDefault: Boolean = false,
) = AudioStream(
    id = id,
    streamIndex = streamIndex,
    codec = codec,
    codecProfile = codecProfile.sqlString(),
    channels = channels,
    channelLayout = channelLayout.sqlString(),
    language = language.sqlString(),
    isDefault = isDefault,
)

fun subtitle(
    id: Long = 1,
    streamIndex: Long = 2,
    codec: String = "subrip",
    language: String? = "eng",
    title: String? = null,
    isForced: Boolean = false,
    isDefault: Boolean = false,
) = Subtitle(
    id = id,
    streamIndex = streamIndex,
    codec = codec,
    language = language.sqlString(),
    title = title.sqlString(),
    isForced = isForced,
    isDefault = isDefault,
)

fun technical(
    mimeType: String = "video/x-matroska",
    video: List<VideoStream> = emptyList(),
    audio: List<AudioStream> = listOf(audioStream(isDefault = true)),
    subtitles: List<Subtitle> = emptyList(),
    chapters: List<Chapter> = emptyList(),
) = MovieTechnicalDetailsData(
    movie = MovieTechnicalFile(mimeType = mimeType),
    videoStreams = video,
    audioStreams = audio,
    subtitles = subtitles,
    chapters = chapters,
)

/** A `/music/tracks` row; a null [album] or [musician] sends that side's id as invalid too. */
fun trackListItem(
    id: Long,
    title: String = "Track $id",
    durationMs: Long = 125_000,
    musician: String? = "The Beatles",
    album: String? = "Help!",
    cover: String? = album?.let { "https://i.scdn.co/image/help.jpg" },
) = TrackListItem(
    id = id,
    title = title,
    duration = durationMs,
    albumId = album?.let { 11L }.sqlInt(),
    albumTitle = album.sqlString(),
    albumCover = cover.sqlString(),
    musicianId = musician?.let { 4L }.sqlInt(),
    musicianName = musician.sqlString(),
)
