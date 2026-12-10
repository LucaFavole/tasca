package app.tasca.io

import app.tasca.data.FundProfile
import app.tasca.domain.Isin

/** Yahoo Finance over the network: symbol search (by ISIN, ticker or name), last prices and fund make-up. */
class YahooClient(private val http: Http = ::httpGet) {
    /** The cookie and crumb the fund endpoint asks for. */
    private class Session(val cookie: String, val crumb: String)

    /** Kept for the life of the client, until Yahoo refuses its crumb. */
    private var session: Session? = null

    /** [url]'s body, error bodies too; [NoResponse] when no answer came at all. */
    private fun get(url: String): String = http.answer(url).body

    /**
     * An ISIN search often returns only a foreign listing, so the fund's name is searched too and the
     * listings are merged with euro exchanges first. Only the listings found by the ISIN itself carry it: the name
     * search can add sibling funds, such as a fund's High Dividend Yield version.
     */
    fun search(query: String): List<SymbolHit> {
        val q = query.trim()
        val direct = Yahoo.parseSearch(get(SEARCH + Yahoo.enc(q)))
        val isin = Isin.parse(q)
        if (isin == null || direct.isEmpty()) return direct
        val byName = runCatching { Yahoo.parseSearch(get(SEARCH + Yahoo.enc(direct.first().name))) }.getOrDefault(emptyList())
        return Yahoo.rank(direct.map { it.copy(isin = isin) } + byName)
    }

    fun price(symbol: String): Price =
        Yahoo.parseChart(get("https://query1.finance.yahoo.com/v8/finance/chart/${Yahoo.enc(symbol)}?range=1d&interval=1d"))

    /** How many units of [to] one unit of [from] is worth. */
    fun rate(from: String, to: String): Double = if (from == to) 1.0 else price("$from$to=X").price

    /**
     * The make-up of [symbol]; empty when Yahoo has no such quote. When Yahoo refuses the crumb, a new session is
     * fetched once and the call retried; [SessionRefused] means there is no session to be had, and
     * [SourceUnavailable] that Yahoo did not answer.
     */
    fun fundProfile(symbol: String): FundProfile {
        val url = "https://query2.finance.yahoo.com/v10/finance/quoteSummary/${Yahoo.enc(symbol)}" +
            "?modules=quoteType,topHoldings,fundProfile,assetProfile,summaryDetail&crumb="
        fun ask(s: Session) = Yahoo.parseFundProfile(http.fetch(url + Yahoo.enc(s.crumb), s.cookie, NOT_FOUND_OR_REFUSED).body)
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
        /** "Quote not found" comes as a 404 and "Invalid Crumb" as a 401, both with a JSON body. */
        val NOT_FOUND_OR_REFUSED = setOf(401, 404)
        const val SEARCH = "https://query2.finance.yahoo.com/v1/finance/search?quotesCount=10&newsCount=0&q="
    }
}

/** Yahoo gave no session, or refused the crumb of a fresh one; no fund call works until it gives one. */
internal class SessionRefused(message: String, cause: Throwable? = null) : SourceUnavailable(message, cause)
