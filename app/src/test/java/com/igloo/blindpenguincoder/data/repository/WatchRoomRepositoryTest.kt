package com.igloo.blindpenguincoder.data.repository

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.data.model.CreateWatchRoomRequest
import com.igloo.blindpenguincoder.data.model.UpdateWatchRoomSettingsRequest
import com.igloo.blindpenguincoder.data.model.UserSummary
import com.igloo.blindpenguincoder.data.model.WatchRoomClientEvent
import com.igloo.blindpenguincoder.data.model.WatchRoomCommandType
import com.igloo.blindpenguincoder.data.model.WatchRoomEventType
import com.igloo.blindpenguincoder.data.model.WatchRoomPlaybackState
import com.igloo.blindpenguincoder.data.model.WatchRoomServerEvent
import com.igloo.blindpenguincoder.data.model.WatchRoomSettings
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.playback.hls.HlsManifestResult
import com.igloo.blindpenguincoder.playback.hls.HlsSessionSpec
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.WATCH_ROOM_TRACKS_CHANGED_MESSAGE
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchRoomRepositoryTest {

    @Test
    fun `watch rooms hits the contract path with the bearer token and no query`() = runTest {
        var request: HttpRequestData? = null
        val http = TestHttp {
            request = it
            jsonResponse(watchRoomsJson())
        }
        http.profiles.setPending("igd_test")

        val result = http.watchRoomRepository.watchRooms()

        val captured = requireNotNull(request)
        assertEquals("/api/watch-rooms", captured.url.encodedPath)
        assertTrue(captured.url.parameters.isEmpty())
        assertEquals("Bearer igd_test", captured.headers[HttpHeaders.Authorization])
        assertEquals(emptyList<Any>(), (result as ApiResult.Success).value)
    }

    @Test
    fun `a room decodes its movie, its owner and its members in order`() = runTest {
        val maria = userSummaryJson(id = 1, name = "Maria", avatar = "/api/static/avatars/1.jpg")
        val jorge = userSummaryJson(id = 2, name = "Jorge", avatar = null)
        val http = TestHttp {
            jsonResponse(
                watchRoomsJson(
                    watchRoomJson(id = 7, movieTitle = "Heat", owner = maria, members = listOf(maria, jorge)),
                    watchRoomJson(id = 8, movieTitle = "Unmatched", moviePoster = null, isOwner = false),
                ),
            )
        }

        val rooms = (http.watchRoomRepository.watchRooms() as ApiResult.Success).value

        assertEquals(listOf(7L, 8L), rooms.map { it.id })
        val first = rooms.first()
        assertEquals("Heat", first.movieTitle)
        assertEquals("/heat.jpg", first.moviePoster)
        assertEquals("Maria", first.owner.name)
        assertEquals(listOf("Maria", "Jorge"), first.members.map { it.name })
        assertEquals("/api/static/avatars/1.jpg", first.members.first().avatar)
        assertNull(first.members.last().avatar)
        assertTrue(first.isOwner)
        assertNull(rooms.last().moviePoster)
        assertFalse(rooms.last().isOwner)
    }

    @Test
    fun `a room's details carry its movie, mode and fixed tracks`() = runTest {
        var request: HttpRequestData? = null
        val http = TestHttp {
            request = it
            jsonResponse(watchRoomDetailJson(id = 7, movieId = 42, playbackMode = "1080p_8mbps", audioTrack = 1, subtitleTrack = 2))
        }

        val room = (http.watchRoomRepository.watchRoom(7) as ApiResult.Success).value

        assertEquals("/api/watch-rooms/7", requireNotNull(request).url.encodedPath)
        assertEquals(42L, room.movieId)
        assertEquals("1080p_8mbps", room.playbackMode)
        assertEquals(1L, room.audioTrack)
        assertEquals(2L, room.subtitleTrack)
    }

    @Test
    fun `a room without subtitles decodes a null track`() = runTest {
        val http = TestHttp { jsonResponse(watchRoomDetailJson(subtitleTrack = null)) }

        val room = (http.watchRoomRepository.watchRoom(1) as ApiResult.Success).value

        assertNull(room.subtitleTrack)
    }

    @Test
    fun `create posts the room's wire body and returns the new id`() = runTest {
        var request: HttpRequestData? = null
        var body = ""
        val http = TestHttp {
            request = it
            body = it.body.toByteArray().decodeToString()
            jsonResponse(createWatchRoomJson(), HttpStatusCode.Created)
        }

        val result = http.watchRoomRepository.create(
            CreateWatchRoomRequest(
                movieId = 42,
                mode = "remux",
                audioTrack = 1,
                subtitleTrack = null,
                invitedUserIds = listOf(2, 3),
            ),
        )

        val captured = requireNotNull(request)
        assertEquals(HttpMethod.Post, captured.method)
        assertEquals("/api/watch-rooms", captured.url.encodedPath)
        // A null subtitle is left out, which the server reads as "no subtitles".
        assertEquals(
            JsonObject(
                mapOf(
                    "movie_id" to JsonPrimitive(42),
                    "mode" to JsonPrimitive("remux"),
                    "audio_track" to JsonPrimitive(1),
                    "invited_user_ids" to Json.parseToJsonElement("[2,3]"),
                ),
            ),
            Json.parseToJsonElement(body).jsonObject,
        )
        assertEquals(12L, (result as ApiResult.Success).value)
    }

    @Test
    fun `join and delete hit their routes and ignore the body`() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val http = TestHttp {
            requests += it
            jsonResponse("""{"error":false,"data":{"room_id":7,"joined":true}}""")
        }

        assertEquals(ApiResult.Success(Unit), http.watchRoomRepository.join(7))
        assertEquals(ApiResult.Success(Unit), http.watchRoomRepository.delete(7))

        assertEquals(
            listOf(HttpMethod.Post to "/api/watch-rooms/7/join", HttpMethod.Delete to "/api/watch-rooms/7"),
            requests.map { it.method to it.url.encodedPath },
        )
    }

    @Test
    fun `update members puts the invitee list and leave posts to its route`() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val bodies = mutableListOf<String>()
        val http = TestHttp {
            requests += it
            bodies += String(it.body.toByteArray())
            jsonResponse("""{"error":false,"data":{"left":true}}""")
        }

        assertEquals(ApiResult.Success(Unit), http.watchRoomRepository.updateMembers(7, listOf(3, 2)))
        assertEquals(ApiResult.Success(Unit), http.watchRoomRepository.leave(7))

        assertEquals(
            listOf(HttpMethod.Put to "/api/watch-rooms/7/members", HttpMethod.Post to "/api/watch-rooms/7/leave"),
            requests.map { it.method to it.url.encodedPath },
        )
        assertEquals("""{"invited_user_ids":[3,2]}""", bodies.first())
    }

    @Test
    fun `update settings puts all three, off being an absent subtitle`() = runTest {
        var request: HttpRequestData? = null
        var body = ""
        val http = TestHttp {
            request = it
            body = String(it.body.toByteArray())
            jsonResponse(watchRoomDetailJson(id = 7, settingsVersion = 1_766_836_800_123))
        }

        val result = http.watchRoomRepository.updateSettings(
            7,
            UpdateWatchRoomSettingsRequest(mode = "1080p_8mbps", audioTrack = 1, subtitleTrack = null),
        )

        val saved = (result as ApiResult.Success).value
        assertEquals(7L to 1_766_836_800_123, saved.id to saved.settingsVersion)
        assertEquals(HttpMethod.Put to "/api/watch-rooms/7/settings", request!!.method to request!!.url.encodedPath)
        assertEquals("""{"mode":"1080p_8mbps","audio_track":1}""", body)
    }

    @Test
    fun `a replaced file's event decodes`() {
        assertEquals(
            WatchRoomServerEvent(type = WatchRoomEventType.MovieFileChanged),
            decodeRoomEvent("""{"type":"movie_file_changed","room_id":7}"""),
        )
    }

    @Test
    fun `a settings change decodes its settings`() {
        assertEquals(
            WatchRoomServerEvent(
                type = WatchRoomEventType.SettingsChanged,
                playback = WatchRoomPlaybackState(paused = false, positionSec = 3600.2),
                settings = WatchRoomSettings(playbackMode = "remux", audioTrack = 1, subtitleTrack = null, version = 1_766_836_800_123),
            ),
            decodeRoomEvent(
                """{"type":"settings_changed","room_id":7,""" +
                    """"settings":{"playback_mode":"remux","audio_track":1,"subtitle_track":null,"version":1766836800123},""" +
                    """"playback":{"paused":false,"position_sec":3600.2,"updated_at":"2026-12-27T12:00:00Z"}}""",
            ),
        )
    }

    @Test
    fun `member list and revoked access frames decode`() {
        assertEquals(
            WatchRoomServerEvent(
                type = WatchRoomEventType.MembersChanged,
                members = listOf(UserSummary(id = 1, name = "Jose", avatar = null)),
            ),
            decodeRoomEvent(
                """{"type":"members_changed","room_id":7,"members":[{"id":1,"name":"Jose","avatar":null}]}""",
            ),
        )
        assertEquals(
            WatchRoomServerEvent(type = WatchRoomEventType.RoomAccessRevoked),
            decodeRoomEvent("""{"type":"room_access_revoked","room_id":7}"""),
        )
        assertEquals(
            WatchRoomServerEvent(
                type = WatchRoomEventType.StreamChanged,
                playback = WatchRoomPlaybackState(paused = true, positionSec = 3_600.0),
                stream = WatchRoomStream(window = 1_766_836_800_123, startSec = 3_590),
            ),
            decodeRoomEvent(
                """{"type":"stream_changed","room_id":7,"playback":{"paused":true,"position_sec":3600,""" +
                    """"updated_at":"2026-12-27T18:30:00Z"},"stream":{"window":1766836800123,"start_sec":3590}}""",
            ),
        )
    }

    @Test
    fun `invite users decodes everyone the server offers`() = runTest {
        var request: HttpRequestData? = null
        val http = TestHttp {
            request = it
            jsonResponse(
                inviteUsersJson(
                    """{"id":2,"name":"Jorge","email":"jorge@example.com","avatar":null}""",
                    """{"id":3,"name":"Ana","email":"ana@example.com","avatar":"/api/static/avatars/3.jpg"}""",
                ),
            )
        }

        val users = (http.watchRoomRepository.inviteUsers() as ApiResult.Success).value

        assertEquals("/api/users", requireNotNull(request).url.encodedPath)
        assertEquals(listOf(2L to "Jorge", 3L to "Ana"), users.map { it.id to it.name })
        assertEquals("/api/static/avatars/3.jpg", users.last().avatar)
    }

    @Test
    fun `a snapshot frame decodes where the room is and who is connected`() {
        val event = decodeRoomEvent(
            """{"type":"room_snapshot","room_id":7,"playback":{"paused":false,"position_sec":61.5,""" +
                """"updated_at":"2026-11-13T18:30:00.123456789Z","changed_at":"2026-11-13T18:29:00.5Z"},""" +
                """"connected_user_ids":[1,3]}""",
        )

        assertEquals(
            WatchRoomServerEvent(
                type = WatchRoomEventType.RoomSnapshot,
                playback = WatchRoomPlaybackState(
                    paused = false,
                    positionSec = 61.5,
                    changedAt = "2026-11-13T18:29:00.5Z",
                ),
                connectedUserIds = listOf(1, 3),
            ),
            event,
        )
    }

    @Test
    fun `member and deletion frames decode with only the fields the server sends`() {
        assertEquals(
            WatchRoomServerEvent(
                type = WatchRoomEventType.MemberJoined,
                member = UserSummary(id = 3, name = "Ana", avatar = null),
                connectedUserIds = listOf(1, 3),
            ),
            decodeRoomEvent(
                """{"type":"member_joined","room_id":7,"member":{"id":3,"name":"Ana","avatar":null},""" +
                    """"connected_user_ids":[1,3]}""",
            ),
        )
        assertEquals(
            WatchRoomServerEvent(type = WatchRoomEventType.RoomDeleted),
            decodeRoomEvent("""{"type":"room_deleted","room_id":7}"""),
        )
    }

    @Test
    fun `a frame this build cannot read is skipped rather than ending the socket`() {
        assertNull(decodeRoomEvent("""{"type":"chat_message","room_id":7,"text":"hi"}"""))
        assertNull(decodeRoomEvent("not json"))
    }

    @Test
    fun `a command encodes its contract type and the sender's position`() {
        assertEquals(
            """{"type":"seek","position_sec":3725.5}""",
            encodeRoomCommand(WatchRoomClientEvent(WatchRoomCommandType.Seek, 3725.5)),
        )
        assertEquals(
            """{"type":"pause","position_sec":0.0}""",
            encodeRoomCommand(WatchRoomClientEvent(WatchRoomCommandType.Pause, 0.0)),
        )
    }

    private val movieSessionSpec = HlsSessionSpec(
        media = PlaybackMediaRef.Movie(101),
        profileId = "remux",
        audioTypeIndex = 0,
        startSec = 600,
        sessionUuid = "uuid",
    )

    @Test
    fun `the room's manifest is a plain request whose media starts at 0`() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val http = TestHttp {
            requests += it
            respond("#EXTM3U", HttpStatusCode.OK)
        }
        val session = http.watchRoomRepository.hlsSession(7, http.videoPlaybackRepository)

        val start = session.fetchHlsManifest(movieSessionSpec, keepalive = false)
        val keepalive = session.fetchHlsManifest(movieSessionSpec, keepalive = true)

        assertEquals(listOf("/api/watch-rooms/7/hls/playlist.m3u8"), requests.map { it.url.encodedPath }.distinct())
        assertTrue(requests.all { it.url.parameters.isEmpty() })
        assertEquals(HlsManifestResult.Ready(effectiveProfileId = "remux", actualStartSec = 0.0), start)
        assertEquals(start, keepalive)
        assertEquals("$TEST_SERVER/watch-rooms/7/hls/playlist.m3u8", session.hlsPlaylistUrl(movieSessionSpec))
    }

    @Test
    fun `the room's manifest reads a replaced file as its own state`() = runTest {
        val http = TestHttp { respond("", HttpStatusCode.Conflict) }
        val session = http.watchRoomRepository.hlsSession(7, http.videoPlaybackRepository)

        assertEquals(
            HlsManifestResult.Failed(WATCH_ROOM_TRACKS_CHANGED_MESSAGE),
            session.fetchHlsManifest(movieSessionSpec),
        )
    }

    @Test
    fun `leaving the room never stops its session and subtitles stay the movie's`() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val http = TestHttp {
            requests += it
            respond("", HttpStatusCode.OK)
        }
        val session = http.watchRoomRepository.hlsSession(7, http.videoPlaybackRepository)

        session.stopHlsSession(PlaybackMediaRef.Movie(101), "uuid")

        assertTrue(requests.isEmpty())
        assertEquals(
            "$TEST_SERVER/movies/101/subtitles/2/stream.mkv",
            session.subtitleStreamUrl(PlaybackMediaRef.Movie(101), trackIndex = 2, startSec = 0.0),
        )
        assertEquals("$TEST_SERVER/watch-rooms/7/stream", http.watchRoomRepository.streamUrl(7))
    }

    private val roomSpec = movieSessionSpec.copy(roomStream = WatchRoomStream(window = 10, startSec = 590))

    @Test
    fun `a named window is asked for and an unmeasured start is the one the room asked for`() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val http = TestHttp {
            requests += it
            respond("#EXTM3U", HttpStatusCode.OK)
        }
        val session = http.watchRoomRepository.hlsSession(7, http.videoPlaybackRepository)

        assertEquals(
            HlsManifestResult.Ready(effectiveProfileId = "remux", actualStartSec = 590.0),
            session.fetchHlsManifest(roomSpec),
        )
        assertEquals("$TEST_SERVER/watch-rooms/7/hls/playlist.m3u8?window=10", requests.single().url.toString())
        assertEquals("$TEST_SERVER/watch-rooms/7/hls/playlist.m3u8?window=10", session.hlsPlaylistUrl(roomSpec))
    }

    @Test
    fun `a window that is over is looked up in the room, but not by a keepalive`() = runTest {
        var stream = """{"window":11,"start_sec":3590}"""
        val requests = mutableListOf<String>()
        val http = TestHttp { request ->
            requests += request.url.encodedPath
            if (request.url.encodedPath.endsWith("playlist.m3u8")) {
                respond("", HttpStatusCode.NotFound)
            } else {
                jsonResponse(watchRoomDetailJson(stream = stream))
            }
        }
        val session = http.watchRoomRepository.hlsSession(7, http.videoPlaybackRepository)

        assertEquals(
            HlsManifestResult.Moved(WatchRoomStream(window = 11, startSec = 3_590)),
            session.fetchHlsManifest(roomSpec),
        )
        stream = """{"window":10,"start_sec":590}"""
        assertEquals(HlsManifestResult.Lost, session.fetchHlsManifest(roomSpec))
        requests.clear()
        assertEquals(HlsManifestResult.Lost, session.fetchHlsManifest(roomSpec, keepalive = true))
        assertEquals(listOf("/api/watch-rooms/7/hls/playlist.m3u8"), requests)
    }
}
