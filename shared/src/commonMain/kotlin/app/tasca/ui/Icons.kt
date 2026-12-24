package app.tasca.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.DeliveryDining
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.FamilyRestroom
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.LocalBar
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.MoneyOff
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.material.icons.outlined.Work
import androidx.compose.ui.graphics.vector.ImageVector

/** An icon's [drawing], and the [name] a screen reader says for it in the icon picker. */
class AppIcon(val drawing: ImageVector, val name: String)

/** Icon keys stored in the database, mapped to their icons. Unknown keys fall back to a generic drawing. */
object AppIcons {
    val all: Map<String, AppIcon> = linkedMapOf(
        "home" to AppIcon(Icons.Outlined.Home, "Home"),
        "cart" to AppIcon(Icons.Outlined.ShoppingCart, "Shopping cart"),
        "restaurant" to AppIcon(Icons.Outlined.Restaurant, "Restaurant"),
        "coffee" to AppIcon(Icons.Outlined.LocalCafe, "Coffee"),
        "delivery" to AppIcon(Icons.Outlined.DeliveryDining, "Delivery"),
        "bar" to AppIcon(Icons.Outlined.LocalBar, "Cocktail"),
        "celebration" to AppIcon(Icons.Outlined.Celebration, "Party"),
        "movie" to AppIcon(Icons.Outlined.Movie, "Film"),
        "bus" to AppIcon(Icons.Outlined.DirectionsBus, "Bus"),
        "car" to AppIcon(Icons.Outlined.DirectionsCar, "Car"),
        "fuel" to AppIcon(Icons.Outlined.LocalGasStation, "Fuel"),
        "flight" to AppIcon(Icons.Outlined.Flight, "Plane"),
        "health" to AppIcon(Icons.Outlined.LocalHospital, "Hospital"),
        "fitness" to AppIcon(Icons.Outlined.FitnessCenter, "Gym"),
        "school" to AppIcon(Icons.Outlined.School, "School"),
        "gift" to AppIcon(Icons.Outlined.CardGiftcard, "Gift"),
        "family" to AppIcon(Icons.Outlined.FamilyRestroom, "Family"),
        "child" to AppIcon(Icons.Outlined.ChildCare, "Child"),
        "clothes" to AppIcon(Icons.Outlined.Checkroom, "Clothes hanger"),
        "shopping" to AppIcon(Icons.Outlined.ShoppingBag, "Shopping bag"),
        "pets" to AppIcon(Icons.Outlined.Pets, "Pets"),
        "phone" to AppIcon(Icons.Outlined.Smartphone, "Phone"),
        "bolt" to AppIcon(Icons.Outlined.Bolt, "Lightning"),
        "subscriptions" to AppIcon(Icons.Outlined.Subscriptions, "Subscriptions"),
        "receipt" to AppIcon(Icons.Outlined.Receipt, "Receipt"),
        "money_off" to AppIcon(Icons.Outlined.MoneyOff, "No money"),
        "work" to AppIcon(Icons.Outlined.Work, "Briefcase"),
        "bank" to AppIcon(Icons.Outlined.AccountBalance, "Bank"),
        "savings" to AppIcon(Icons.Outlined.Savings, "Piggy bank"),
        "invest" to AppIcon(Icons.Outlined.TrendingUp, "Rising chart"),
        "wallet" to AppIcon(Icons.Outlined.AccountBalanceWallet, "Wallet"),
        "card" to AppIcon(Icons.Outlined.CreditCard, "Card"),
        "cash" to AppIcon(Icons.Outlined.Payments, "Cash"),
        "category" to AppIcon(Icons.Outlined.Category, "Shapes"),
        "other" to AppIcon(Icons.Outlined.HelpOutline, "Question mark"),
    )

    operator fun get(key: String?): ImageVector = all[key]?.drawing ?: Icons.Outlined.Category
}
