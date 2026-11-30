package app.tasca

import app.tasca.io.FundName
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FundNameTest {
    @Test fun shareClassesOfOnePortfolioHaveTheSameName() {
        val same = listOf(
            "Vanguard FTSE All-World UCITS ETF USD Accumulation" to "Vanguard FTSE All-World UCITS ETF (Acc)",
            "iShares Core MSCI World UCITS ETF USD (Acc)" to "iShares Core MSCI World UCITS ETF USD Acc.",
            "Xtrackers MSCI World UCITS ETF 1C" to "Xtrackers MSCI World UCITS ETF (Acc)",
            "Xtrackers II EUR Overnight Rate Swap UCITS ETF 1C" to "Xtrackers EUR Overnight Rate Swap UCITS ETF (Acc)",
            "iShares Core S&P 500 UCITS ETF USD (Acc)" to "iShares Core S&P 500 UCITS ETF (Acc)",
        )
        for ((a, b) in same) assertTrue(FundName.same(a, b), "$a = $b")
    }

    @Test fun aHedgedClassIsTheSameOnlyHedgedToTheSameCurrency() {
        val same = listOf(
            "iShares Core Global Aggregate Bond UCITS ETF EUR Hedged (Acc)" to "iShares Core Global Aggregate Bond UCITS ETF EUR-Hedged",
            "iShares Core Global Aggregate Bond UCITS ETF EUR Hedged (Acc)" to "iShares Core Global Aggregate Bond UCITS ETF EUR Acc. Hedged",
            "iShares S&P 500 EUR Hedged UCITS ETF (Acc)" to "iShares S&P 500 EUR Hedged UCITS ETF Acc. Hedged",
        )
        for ((a, b) in same) assertTrue(FundName.same(a, b), "$a = $b")
        val different = listOf(
            "Amundi Core MSCI World UCITS ETF Acc" to "Amundi Core MSCI World UCITS ETF (Acc) EUR-Hedged",
            "Amundi Core MSCI World UCITS ETF Acc" to "Amundi Core MSCI World UCITS ETF EUR ACC Hedged",
            "iShares Core Global Aggregate Bond UCITS ETF EUR Hedged (Acc)" to "iShares Core Global Aggregate Bond UCITS ETF USD Hedged (Acc)",
            "Spyglass US Growth Fund (UCITS) - A EUR ACC H" to "Spyglass US Growth Fund (UCITS) - A GBP ACC H",
        )
        for ((a, b) in different) assertFalse(FundName.same(a, b), "$a != $b")
    }

    @Test fun anotherFundOrAnEmptyNameIsNeverTheSame() {
        assertFalse(FundName.same("iShares S&P 500 EUR Hedged UCITS ETF (Acc)", "iShares MSCI Emerging Markets Islamic UCITS ETF USD Dis."))
        assertFalse(FundName.same("iShares US Property Yield UCITS ETF USD (Dist)", "iShares J.P. Morgan EM Local Govt Bond UCITS ETF (Dist)"))
        assertFalse(FundName.same("UCITS ETF Acc", "UCITS ETF Dist"))
        assertFalse(FundName.same("", ""))
    }
}
