package app.tasca.io

import kotlin.coroutines.cancellation.CancellationException

/** A GET to a url with an optional Cookie header; the market clients make every request through one. */
typealias Http = (url: String, cookie: String?) -> HttpResponse

/** The body of a response, error bodies too, the cookies it set as "name=value", and its HTTP status. */
class HttpResponse(val body: String, val cookies: List<String>, val status: Int = 200)

/** A GET to [url] with a browser user agent, 10 second timeouts and [cookie] as its Cookie header. */
internal expect fun httpGet(url: String, cookie: String?): HttpResponse

/** A source gave no answer at all, or no session; asking it again in the same update is pointless. */
internal open class SourceUnavailable(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/** A request got no response at all: no network, or no server reached. */
internal class NoResponse(message: String, cause: Throwable) : SourceUnavailable(message, cause)

/** [url]'s response, whatever its status. A request that gets none throws [NoResponse]. */
internal fun Http.answer(url: String, cookie: String? = null): HttpResponse = try {
    this(url, cookie)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    throw NoResponse(e.message ?: "No response from $url", e)
}

/**
 * [url]'s JSON answer. No response ([NoResponse]), a status that is neither 2xx nor one of [answers], or a body that
 * is not a JSON object, as a rate limit's or a gateway's error page, throws [SourceUnavailable].
 */
internal fun Http.fetch(url: String, cookie: String? = null, answers: Set<Int> = emptySet()): HttpResponse {
    val response = answer(url, cookie)
    if ((response.status !in 200..299 && response.status !in answers) || !response.body.trimStart().startsWith('{')) {
        throw SourceUnavailable("$url answered ${response.status} without data")
    }
    return response
}
