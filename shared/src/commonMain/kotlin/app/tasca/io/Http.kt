package app.tasca.io

import kotlin.coroutines.cancellation.CancellationException

/** A GET to a url with an optional Cookie header; the market clients make every request through one. */
typealias Http = (url: String, cookie: String?) -> HttpResponse

/** The body of a response, error bodies too, and the cookies it set as "name=value". */
class HttpResponse(val body: String, val cookies: List<String>)

/** A GET to [url] with a browser user agent, 10 second timeouts and [cookie] as its Cookie header. */
internal expect fun httpGet(url: String, cookie: String?): HttpResponse

/** A source gave no answer at all, or no session; asking it again in the same update is pointless. */
internal open class SourceUnavailable(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/** [url]'s response; a request that gets no response throws [SourceUnavailable]. */
internal fun Http.fetch(url: String, cookie: String? = null): HttpResponse = try {
    this(url, cookie)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    throw SourceUnavailable(e.message ?: "No response from $url", e)
}
