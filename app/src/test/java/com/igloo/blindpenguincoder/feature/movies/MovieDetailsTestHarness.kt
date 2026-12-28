package com.igloo.blindpenguincoder.feature.movies

import com.igloo.blindpenguincoder.MainDispatcherRule
import com.igloo.blindpenguincoder.data.repository.TestHttp
import com.igloo.blindpenguincoder.data.repository.castMemberJson
import com.igloo.blindpenguincoder.data.repository.crewMemberJson
import com.igloo.blindpenguincoder.data.repository.genreJson
import com.igloo.blindpenguincoder.data.repository.jsonResponse
import com.igloo.blindpenguincoder.data.repository.likeStatusJson
import com.igloo.blindpenguincoder.data.repository.likeToggleJson
import com.igloo.blindpenguincoder.data.repository.movieDetailsJson
import com.igloo.blindpenguincoder.data.repository.productionCompanyJson
import com.igloo.blindpenguincoder.data.repository.technicalDetailsJson
import com.igloo.blindpenguincoder.data.repository.watchProgressJson
import com.igloo.blindpenguincoder.data.repository.watchedUpdateJson
import io.ktor.client.engine.mock.MockRequestHandler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Rule

@OptIn(ExperimentalCoroutinesApi::class)
abstract class MovieDetailsTestHarness {
    @get:Rule
    val main = MainDispatcherRule()

    protected fun viewModel(
        http: TestHttp,
        onWatchedStateCommitted: () -> Unit = {},
        onLikeStateCommitted: () -> Unit = {},
        canPlayVideoMime: (String) -> Boolean = { true },
        canPlayAudioMime: (String, Int?) -> Boolean = { _, _ -> true },
    ) = MovieDetailsViewModel(
        http.movieRepository,
        http.serverUrl,
        onWatchedStateCommitted,
        onLikeStateCommitted,
        canPlayVideoMime = canPlayVideoMime,
        canPlayAudioMime = canPlayAudioMime,
    ).also { main.closeAfter(it::close) }

    /**
     * `open` fires five requests in parallel. The engine shares the caller's scheduler, or a thread
     * hop can resume after the test ends and fail whichever test is running by then. */
    protected fun TestScope.routedHttp(
        details: MockRequestHandler = { jsonResponse(populatedDetailsJson()) },
        technical: MockRequestHandler = { jsonResponse(technicalDetailsJson()) },
        progress: MockRequestHandler = { jsonResponse(watchProgressJson()) },
        likeStatus: MockRequestHandler = { jsonResponse(likeStatusJson()) },
        preroll: MockRequestHandler = { jsonResponse(prerollJson()) },
        likeToggle: MockRequestHandler = { jsonResponse(likeToggleJson()) },
        setWatched: MockRequestHandler = { jsonResponse(watchedUpdateJson()) },
    ) = TestHttp(UnconfinedTestDispatcher(testScheduler)) { request ->
        val path = request.url.encodedPath
        when {
            path.startsWith("/api/movies/details/") -> details(request)
            path.endsWith("/technical-details") -> technical(request)
            path.endsWith("/watch-progress/watched") -> setWatched(request)
            path.endsWith("/watch-progress") -> progress(request)
            path.endsWith("/like-status") -> likeStatus(request)
            path.endsWith("/preroll") -> preroll(request)
            path.endsWith("/like") -> likeToggle(request)
            else -> error("Unrouted path: $path")
        }
    }

    protected companion object {
        fun prerollJson(vararg youtubeKeys: String): String {
            val trailers = youtubeKeys.joinToString(",") {
                """{"title":"Movie $it","youtube_key":"$it","source":"library","movie_id":7,"tmdb_id":null}"""
            }
            return """{"error":false,"data":{"trailers":[$trailers]}}"""
        }

        fun populatedDetailsJson(id: Long = 1) = movieDetailsJson(
            id = id,
            cast = listOf(
                // Wire order is not cast order: the mapper must sort.
                castMemberJson(
                    id = 2,
                    castOrder = 1,
                    artistName = "Robert De Niro",
                    character = "Neil McCauley",
                    artistProfile = "/deniro.jpg",
                ),
                castMemberJson(
                    id = 1,
                    castOrder = 0,
                    artistName = "Al Pacino",
                    character = "Vincent Hanna",
                    artistProfile = "/pacino.jpg",
                ),
            ),
            crew = listOf(
                crewMemberJson(id = 1, job = "Director", department = "Directing", artistName = "Michael Mann"),
                crewMemberJson(id = 2, job = "Writer", department = "Writing", artistName = "Michael Mann"),
            ),
            genres = listOf(genreJson(id = 1, tag = "Crime"), genreJson(id = 2, tag = "Drama")),
            productionCompanies = listOf(
                productionCompanyJson(id = 1, name = "Regency Enterprises"),
                productionCompanyJson(id = 2, name = "Forward Pass"),
            ),
        )
    }
}
