package app.tasca

/** Switches for whole features, set here in the code; changing one means editing its line and rebuilding the app. */
object Features {
    /**
     * The investment breakdown: Investments › Breakdown, a holding's fund details, Update fund data and the breakdown
     * widgets. Off, the stored fund data stays as it is. A `var` only so tests can turn it off; the app never
     * assigns it.
     */
    var investmentBreakdown = true

    /**
     * The net worth chart at the top of Stats. Off, the card is gone, while the daily points are still taken and kept
     * in the backup. A `var` only so tests can turn it off; the app never assigns it.
     */
    var netWorthChart = true
}
