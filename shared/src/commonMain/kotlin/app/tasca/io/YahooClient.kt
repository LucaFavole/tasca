package app.tasca.io

import app.tasca.data.FundProfile

/** Yahoo Finance over the network: symbol search (by ISIN, ticker or name), last prices and fund make-up. */
class YahooClient(private val http: (url: String, cookie: String?) -> HttpResponse = ::httpGet) {
    /** The cookie and crumb the fund endpoint asks for. */
    private class Session(val cookie: String, val crumb: String)

    /** Kept for the life of the client, until Yahoo refuses its crumb. */
    private var session: Session? = null

    private fun get(url: String): String = http(url, null).body

    /**
     * An ISIN search often returns only a foreign listing, so the fund's name is searched too and the
     * listings are merged with euro exchanges first.
     */
    fun search(query: String): List<SymbolHit> {
        val q = query.trim()
        val direct = Yahoo.parseSearch(get(SEARCH + Yahoo.enc(q)))
        if (!ISIN.matches(q.uppercase()) || direct.isEmpty()) return direct
        val byName = runCatching { Yahoo.parseSearch(get(SEARCH + Yahoo.enc(direct.first().name))) }.getOrDefault(emptyList())
        return Yahoo.rank(direct + byName)
    }

    fun price(symbol: String): Price =
        Yahoo.parseChart(get("https://query1.finance.yahoo.com/v8/finance/chart/${Yahoo.enc(symbol)}?range=1d&interval=1d"))

    /** How many units of [to] one unit of [from] is worth. */
    fun rate(from: String, to: String): Double = if (from == to) 1.0 else price("$from$to=X").price

    /**
     * The make-up of [symbol]; empty when Yahoo has no such quote. When Yahoo refuses the crumb, a new session is
     * fetched once and the call retried; [SessionRefused] means there is no session to be had.
     */
    fun fundProfile(symbol: String): FundProfile {
        val url = "https://query2.finance.yahoo.com/v10/finance/quoteSummary/${Yahoo.enc(symbol)}" +
            "?modules=quoteType,topHoldings,fundProfile,assetProfile&crumb="
        fun ask(s: Session) = Yahoo.parseFundProfile(http(url + Yahoo.enc(s.crumb), s.cookie).body)
        val s = session ?: newSession()
        return try {
            ask(s)
        } catch (e: SessionRefused) {
            ask(newSession())
        }
    }

    private fun newSession(): Session {
        session = null
        val fresh = runCatching {
            val cookie = http("https://fc.yahoo.com", null).cookies.firstOrNull { it.startsWith("A3=") }
                ?: error("Yahoo gave no session cookie")
            val crumb = http("https://query2.finance.yahoo.com/v1/test/getcrumb", cookie).body.trim()
            check(crumb.isNotEmpty() && crumb.none { it.isWhitespace() || it == '{' }) { "Yahoo gave no crumb" }
            Session(cookie, crumb)
        }.getOrElse { throw SessionRefused(it.message ?: "Yahoo gave no session", it) }
        session = fresh
        return fresh
    }

    private companion object {
        const val SEARCH = "https://query2.finance.yahoo.com/v1/finance/search?quotesCount=10&newsCount=0&q="
        val ISIN = Regex("^[A-Z]{2}[A-Z0-9]{9}[0-9]$")
    }
}

/** Yahoo gave no session, or refused the crumb of a fresh one; no fund call works until it gives one. */
internal class SessionRefused(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

/** The body of a response, error bodies too, and the cookies it set as "name=value". */
class HttpResponse(val body: String, val cookies: List<String>)

/** A GET to [url] with a browser user agent, 10 second timeouts and [cookie] as its Cookie header. */
internal expect fun httpGet(url: String, cookie: String?): HttpResponse
