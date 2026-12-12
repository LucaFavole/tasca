package app.tasca

import app.tasca.data.Goal
import app.tasca.data.Ledger
import app.tasca.io.Cell
import app.tasca.io.LedgerSheets
import app.tasca.io.Sheet
import app.tasca.io.Xlsx
import app.tasca.ui.importMessage
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.YearMonth
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GoalTest {
    private val ledger = inMemoryLedger()

    @AfterTest fun close() = ledger.close()

    private suspend fun Ledger.add(name: String, cents: Long, due: YearMonth, done: Boolean = false): Long {
        assertTrue(saveGoal(Goal(name = name, amountCents = cents, due = due, done = done)))
        return dao.goals().single { it.name == name.trim() }.id
    }

    /** The goals as the screen lists them: name, amount, month and done, in order. */
    private suspend fun Ledger.listed() = dao.goals().map { listOf(it.name, it.amountCents, it.due, it.done) }

    @Test fun aNewGoalGoesLastAndAnEditKeepsItsPlace() = runTest {
        val wedding = ledger.add("  Wedding ", 1_200_000, YearMonth(2027, 9))
        ledger.add("New car", 900_000, YearMonth(2028, 6))
        ledger.add("Kitchen", 600_000, YearMonth(2029, 3))
        assertEquals(listOf("Wedding" to 0, "New car" to 1, "Kitchen" to 2), ledger.dao.goals().map { it.name to it.position })

        val stale = ledger.dao.goals().first().copy(amountCents = 1_500_000, position = 7)
        assertTrue(ledger.saveGoal(stale))
        assertEquals(Goal(wedding, "Wedding", 1_500_000, YearMonth(2027, 9), 0), ledger.dao.goals().first())
    }

    @Test fun aNameAnotherGoalHasIsRefusedInAnyCase() = runTest {
        val wedding = ledger.add("Wedding", 1_200_000, YearMonth(2027, 9))
        assertFalse(ledger.saveGoal(Goal(name = " wedding", amountCents = 1, due = YearMonth(2030, 1))))
        val car = ledger.add("Car", 900_000, YearMonth(2028, 6))
        assertFalse(ledger.saveGoal(Goal(car, "WEDDING", 900_000, YearMonth(2028, 6))))
        assertTrue(ledger.saveGoal(Goal(wedding, "WEDDING", 1_200_000, YearMonth(2027, 9))), "a goal may change its own name's case")
        assertEquals(listOf("WEDDING", "Car"), ledger.dao.goals().map { it.name })
    }

    @Test fun moveGoalsReordersTheOpenGoalsAndDoneOnesKeepTheirPlaces() = runTest {
        val a = ledger.add("A", 100, YearMonth(2027, 1))
        val b = ledger.add("B", 100, YearMonth(2027, 1), done = true)
        val c = ledger.add("C", 100, YearMonth(2027, 1))
        ledger.moveGoals(listOf(c, a))
        assertEquals(listOf("C", "B", "A"), ledger.dao.goals().map { it.name })

        val restored = ledger.dao.goals().single { it.id == b }.copy(done = false)
        ledger.saveGoal(restored)
        assertEquals(listOf("C" to false, "B" to false, "A" to false), ledger.dao.goals().map { it.name to it.done }, "B comes back where it was")
    }

    @Test fun moveGoalsKeepsAnOpenGoalItWasNotGivenAfterTheOthers() = runTest {
        val a = ledger.add("A", 100, YearMonth(2027, 1))
        ledger.add("B", 100, YearMonth(2027, 1))
        val c = ledger.add("C", 100, YearMonth(2027, 1))
        ledger.moveGoals(listOf(c, a))
        assertEquals(listOf("C" to 0, "A" to 1, "B" to 2), ledger.dao.goals().map { it.name to it.position })
    }

    @Test fun undoPutsADeletedGoalBackInItsPlaceUnlessAnotherGoalTookItsNameMeanwhile() = runTest {
        ledger.add("Wedding", 1_200_000, YearMonth(2027, 9))
        ledger.add("Car", 900_000, YearMonth(2028, 6))
        ledger.add("Kitchen", 600_000, YearMonth(2029, 3))
        val car = ledger.dao.goals().single { it.name == "Car" }
        ledger.dao.deleteGoal(car.id)
        assertTrue(ledger.saveGoal(car))
        assertEquals(listOf("Wedding", "Car", "Kitchen"), ledger.dao.goals().map { it.name })
        assertEquals(car, ledger.dao.goals()[1])

        ledger.dao.deleteGoal(car.id)
        ledger.add("car", 1_000_000, YearMonth(2030, 1))
        assertFalse(ledger.saveGoal(car))
        assertEquals(listOf("Wedding", "Kitchen", "car"), ledger.dao.goals().map { it.name })
    }

    @Test fun eraseAllClearsTheGoals() = runTest {
        ledger.add("Wedding", 1_200_000, YearMonth(2027, 9))
        ledger.eraseAll()
        assertEquals(emptyList(), ledger.dao.goals())
    }

    @Test fun aBackupBringsTheGoalsBackInOrderAndImportingItAgainChangesNothing() = runTest {
        val wedding = ledger.add("Wedding", 1_200_000, YearMonth(2027, 9))
        ledger.add("Sofa", 80_050, YearMonth(2026, 3), done = true)
        val car = ledger.add("New car", 900_000, YearMonth(2028, 6))
        ledger.moveGoals(listOf(car, wedding))
        val parsed = LedgerSheets.read(Xlsx.read(Xlsx.write(ledger.exportBook("EUR"))))
        assertEquals(emptyList(), parsed.problems)
        val backedUp = ledger.listed()

        val phone = inMemoryLedger()
        try {
            val first = phone.import(parsed)
            assertEquals(backedUp, phone.listed())
            assertEquals(listOf(0, 1, 2), phone.dao.goals().map { it.position })
            assertEquals(3 to 0, first.newGoals to first.replacedGoals)

            val again = phone.import(parsed)
            assertEquals(backedUp, phone.listed())
            assertEquals(0 to 0, again.newGoals to again.replacedGoals)
            assertFalse("Goals" in importMessage(again, 0), importMessage(again, 0))
        } finally {
            phone.close()
        }
    }

    /** A "Goals" sheet alone, as a person might type it, with one row each of [rows]. */
    private fun goalsOnly(vararg rows: List<Cell>) = LedgerSheets.read(Xlsx.read(Xlsx.write(listOf(Sheet(
        "Goals",
        listOf(listOf(Cell.Text("goals")), listOf("Name", "Amount", "By", "Order", "Done").map { Cell.Text(it) }) + rows,
    )))))

    @Test fun anImportReplacesAGoalOfTheSameNameInItsPlaceAndAddsTheOthersAfterInTheFilesOrder() = runTest {
        ledger.add("Wedding", 1_200_000, YearMonth(2027, 9))
        ledger.add("New car", 900_000, YearMonth(2028, 6))
        val parsed = goalsOnly(
            listOf(Cell.Text("Kitchen"), Cell.Num(6_000.0), Cell.Text("2029-03"), Cell.Num(3.0), Cell.Empty),
            listOf(Cell.Text("new CAR"), Cell.Num(9_500.0), Cell.Text("2028-09"), Cell.Num(1.0), Cell.Text("yes")),
            listOf(Cell.Text("Bike"), Cell.Num(1_200.0), Cell.Text("2027-04"), Cell.Num(2.0), Cell.Empty),
        )
        val result = ledger.import(parsed)
        assertEquals(
            listOf(
                listOf("Wedding", 1_200_000L, YearMonth(2027, 9), false),
                listOf("New car", 950_000L, YearMonth(2028, 9), true),
                listOf("Bike", 120_000L, YearMonth(2027, 4), false),
                listOf("Kitchen", 600_000L, YearMonth(2029, 3), false),
            ),
            ledger.listed(),
            "the car keeps its name and place and takes the file's figures; the new goals follow in the file's order",
        )
        assertEquals(2 to 1, result.newGoals to result.replacedGoals)
        assertTrue(importMessage(result, 0).endsWith(". Goals: 2 added, 1 replaced"), importMessage(result, 0))
    }

    @Test fun aNameTheFileHasTwiceTakesItsLastRowInThePlaceOfItsFirst() = runTest {
        ledger.import(goalsOnly(
            listOf(Cell.Text("Car"), Cell.Num(1_000.0), Cell.Text("2028-01"), Cell.Num(1.0), Cell.Empty),
            listOf(Cell.Text("Bike"), Cell.Num(500.0), Cell.Text("2027-01"), Cell.Num(2.0), Cell.Empty),
            listOf(Cell.Text("car"), Cell.Num(2_000.0), Cell.Text("2029-01"), Cell.Num(3.0), Cell.Empty),
        ))
        assertEquals(
            listOf(listOf("car", 200_000L, YearMonth(2029, 1), false), listOf("Bike", 50_000L, YearMonth(2027, 1), false)),
            ledger.listed(),
        )
    }
}
