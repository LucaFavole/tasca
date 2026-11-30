package app.tasca

import app.tasca.data.FundProfile
import app.tasca.domain.AssetClass
import app.tasca.domain.Sector
import app.tasca.io.HttpResponse

// Yahoo's quoteSummary answers of 2026-11-30, cut down to the fields the parser reads.
internal const val SWDA_JSON = """{"quoteSummary":{"result":[{"assetProfile":{},"fundProfile":{"legalType":"Exchange Traded Fund","feesExpensesInvestment":{"annualReportExpenseRatio":{"raw":0.002,"fmt":"0.20%"}}},"topHoldings":{"cashPosition":{"raw":0.0046,"fmt":"0.46%"},"stockPosition":{"raw":0.995,"fmt":"99.50%"},"bondPosition":{"raw":0.0,"fmt":"0.00%"},"otherPosition":{"raw":4.0E-4,"fmt":"0.04%"},"preferredPosition":{"raw":0.0,"fmt":"0.00%"},"convertiblePosition":{"raw":0.0,"fmt":"0.00%"},"sectorWeightings":[{"realestate":{"raw":0.0161,"fmt":"1.61%"}},{"consumer_cyclical":{"raw":0.0861,"fmt":"8.61%"}},{"basic_materials":{"raw":0.03,"fmt":"3.00%"}},{"consumer_defensive":{"raw":0.052699998,"fmt":"5.27%"}},{"technology":{"raw":0.306,"fmt":"30.60%"}},{"communication_services":{"raw":0.0729,"fmt":"7.29%"}},{"financial_services":{"raw":0.16,"fmt":"16.00%"}},{"utilities":{"raw":0.024300002,"fmt":"2.43%"}},{"industrials":{"raw":0.1039,"fmt":"10.39%"}},{"energy":{"raw":0.0461,"fmt":"4.61%"}},{"healthcare":{"raw":0.1019,"fmt":"10.19%"}}]},"quoteType":{"exchange":"MIL","quoteType":"ETF","symbol":"SWDA.MI","longName":"iShares Core MSCI World UCITS ETF USD (Acc)"}}],"error":null}}"""

internal const val VWCE_JSON = """{"quoteSummary":{"result":[{"assetProfile":{},"fundProfile":{"legalType":"Exchange Traded Fund","feesExpensesInvestment":{"annualReportExpenseRatio":{}}},"topHoldings":{"cashPosition":{"raw":0.0,"fmt":"0.00%"},"stockPosition":{"raw":0.9995,"fmt":"99.95%"},"bondPosition":{"raw":0.0,"fmt":"0.00%"},"otherPosition":{"raw":2.9999999E-4,"fmt":"0.03%"},"preferredPosition":{"raw":2.0E-4,"fmt":"0.02%"},"convertiblePosition":{"raw":0.0,"fmt":"0.00%"},"sectorWeightings":[{"realestate":{"raw":0.0176,"fmt":"1.76%"}},{"consumer_cyclical":{"raw":0.0867,"fmt":"8.67%"}},{"basic_materials":{"raw":0.0336,"fmt":"3.36%"}},{"consumer_defensive":{"raw":0.0494,"fmt":"4.94%"}},{"technology":{"raw":0.3149,"fmt":"31.49%"}},{"communication_services":{"raw":0.070700005,"fmt":"7.07%"}},{"financial_services":{"raw":0.16549999,"fmt":"16.55%"}},{"utilities":{"raw":0.024300002,"fmt":"2.43%"}},{"industrials":{"raw":0.100600004,"fmt":"10.06%"}},{"energy":{"raw":0.0448,"fmt":"4.48%"}},{"healthcare":{"raw":0.0921,"fmt":"9.21%"}}]},"quoteType":{"exchange":"GER","quoteType":"ETF","symbol":"VWCE.DE","longName":"Vanguard FTSE All-World UCITS ETF USD Accumulation"}}],"error":null}}"""

internal const val AGGH_JSON = """{"quoteSummary":{"result":[{"assetProfile":{},"fundProfile":{"legalType":"Exchange Traded Fund","feesExpensesInvestment":{"annualReportExpenseRatio":{"raw":0.001,"fmt":"0.10%"}}},"topHoldings":{"cashPosition":{"raw":0.0085,"fmt":"0.85%"},"stockPosition":{"raw":0.0,"fmt":"0.00%"},"bondPosition":{"raw":0.9915,"fmt":"99.15%"},"otherPosition":{"raw":0.0,"fmt":"0.00%"},"preferredPosition":{"raw":0.0,"fmt":"0.00%"},"convertiblePosition":{"raw":1.0E-4,"fmt":"0.01%"},"sectorWeightings":[]},"quoteType":{"exchange":"MIL","quoteType":"ETF","symbol":"AGGH.MI","longName":"iShares Core Global Aggregate Bond UCITS ETF EUR Hedged (Acc)"}}],"error":null}}"""

internal const val ENEL_JSON = """{"quoteSummary":{"result":[{"assetProfile":{"country":"Italy","sector":"Utilities","sectorKey":"utilities"},"summaryDetail":{"marketCap":{"raw":95912976384,"fmt":"95.91B"},"currency":"EUR"},"quoteType":{"exchange":"MIL","quoteType":"EQUITY","symbol":"ENEL.MI","longName":"Enel SpA"}}],"error":null}}"""

internal const val INVALID_CRUMB_JSON = """{"finance":{"result":null,"error":{"code":"Unauthorized","description":"Invalid Crumb"}}}"""

internal const val UNKNOWN_JSON = """{"quoteSummary":{"result":null,"error":{"code":"Not Found","description":"Quote not found for symbol: NOPE123XYZ.MI"}}}"""

internal val SWDA_PROFILE = FundProfile(
    type = "ETF",
    assets = mapOf(AssetClass.STOCKS to 0.995, AssetClass.CASH to 0.0046, AssetClass.OTHER to 4.0E-4),
    sectors = mapOf(
        Sector.REAL_ESTATE to 0.0161, Sector.CONSUMER_CYCLICAL to 0.0861, Sector.BASIC_MATERIALS to 0.03,
        Sector.CONSUMER_DEFENSIVE to 0.052699998, Sector.TECHNOLOGY to 0.306, Sector.COMMUNICATION_SERVICES to 0.0729,
        Sector.FINANCIAL_SERVICES to 0.16, Sector.UTILITIES to 0.024300002, Sector.INDUSTRIALS to 0.1039,
        Sector.ENERGY to 0.0461, Sector.HEALTHCARE to 0.1019,
    ),
    country = "",
    yahooTerPct = 0.2,
)

internal val ENEL_PROFILE = FundProfile(
    "EQUITY", emptyMap(), mapOf(Sector.UTILITIES to 1.0), "Italy", null, marketCap = 95_912_976_384.0, marketCapCurrency = "EUR",
)

internal fun chartJson(symbol: String, price: Double) =
    """{"chart":{"result":[{"meta":{"symbol":"$symbol","currency":"EUR","regularMarketPrice":$price}}]}}"""

/** An answer that sets no cookie. */
internal fun body(json: String) = HttpResponse(json, emptyList())

internal const val SESSION_URL = "https://fc.yahoo.com"
internal const val CRUMB_URL = "https://query2.finance.yahoo.com/v1/test/getcrumb"

internal fun quoteSummaryUrl(symbol: String, crumb: String) =
    "https://query2.finance.yahoo.com/v10/finance/quoteSummary/$symbol?modules=quoteType,topHoldings,fundProfile,assetProfile,summaryDetail&crumb=$crumb"
