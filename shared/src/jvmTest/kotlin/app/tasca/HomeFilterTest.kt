package app.tasca

import app.tasca.data.CategoryKind
import app.tasca.ui.AppViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

/** Home's list narrowed to one category, when that category goes. */
class HomeFilterTest {
    @Test fun deletingTheCategoryHomeShowsShowsEverythingAgain() = runBlocking<Unit> {
        val ledger = inMemoryLedger()
        ledger.ensureSeeded()
        val (food, other, kept) = ledger.dao.categories().filter { it.kind == CategoryKind.EXPENSE }.map { it.id }
        val vm = AppViewModel(ledger, tempSettings())

        vm.homeCategory.value = kept
        vm.deleteCategory(other, null)
        withTimeout(10_000) { vm.categories.first { cs -> cs.isNotEmpty() && cs.none { it.id == other } } }
        assertEquals(kept, vm.homeCategory.value, "deleting another category leaves the filter alone")

        vm.homeCategory.value = food
        vm.deleteCategory(food, kept)
        withTimeout(10_000) { vm.homeCategory.first { it == null } }
    }

    @Test fun erasingEverythingShowsEverythingAgain() = runBlocking<Unit> {
        val ledger = inMemoryLedger()
        ledger.ensureSeeded()
        val food = ledger.dao.categories().first { it.kind == CategoryKind.EXPENSE }.id
        val vm = AppViewModel(ledger, tempSettings())

        vm.homeCategory.value = food
        vm.eraseAll()
        withTimeout(10_000) { vm.homeCategory.first { it == null } }
    }
}
