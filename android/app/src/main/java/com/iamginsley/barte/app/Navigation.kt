package com.iamginsley.barte.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.iamginsley.barte.R
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.design.EmptyState
import com.iamginsley.barte.design.FormScreen
import com.iamginsley.barte.design.Leave
import com.iamginsley.barte.design.Loading
import com.iamginsley.barte.feature.about.AboutScreen
import com.iamginsley.barte.feature.chat.ChatScreen
import com.iamginsley.barte.feature.expense.ExpenseEditorScreen
import com.iamginsley.barte.feature.groupdetail.GroupDetailScreen
import com.iamginsley.barte.feature.groups.GroupEditorScreen
import com.iamginsley.barte.feature.groups.GroupsScreen
import com.iamginsley.barte.feature.history.HistoryScreen
import com.iamginsley.barte.feature.join.JoinScreen
import com.iamginsley.barte.feature.payment.PaymentDetailsScreen
import com.iamginsley.barte.feature.settleup.SettleUpScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.util.UUID

// Every screen. Ids travel as text, so a restored app finds its way back.

@Serializable
object GroupsRoute

@Serializable
data class GroupRoute(val id: String, val invites: Boolean = false)

/** Without [id] a new group. */
@Serializable
data class GroupEditorRoute(val id: String? = null)

/** Without [expenseId] a new expense. */
@Serializable
data class ExpenseRoute(val groupId: String, val expenseId: String? = null)

@Serializable
data class SettleUpRoute(val groupId: String)

/** With [expenseId] the next message is about that expense, and expenses don't open from there. */
@Serializable
data class ChatRoute(val groupId: String, val expenseId: String? = null)

@Serializable
data class HistoryRoute(val groupId: String, val expenseId: String? = null)

@Serializable
data class JoinRoute(val code: String? = null)

@Serializable
object PaymentRoute

@Serializable
object AboutRoute

private fun String.id(): UUID = UUID.fromString(this)

@Composable
fun BarteNavigation(app: AppState, start: DebugStart?) {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }

    fun openGroup(id: UUID) = nav.navigate(GroupRoute(id.toString())) { popUpTo<GroupsRoute>() }

    NavHost(nav, startDestination = GroupsRoute) {
        composable<GroupsRoute> {
            GroupsScreen(
                app, onOpen = { nav.navigate(GroupRoute(it.toString())) }, onNew = { nav.navigate(GroupEditorRoute()) },
                onJoin = { nav.navigate(JoinRoute()) }, onAbout = { nav.navigate(AboutRoute) },
            )
        }
        composable<GroupRoute> { entry ->
            val route = entry.toRoute<GroupRoute>()
            WithGroup(app, route.id, back) { group ->
                GroupDetailScreen(app, group, startsWithInvite = route.invites, onBack = back) { nav.navigate(it) }
            }
        }
        composable<GroupEditorRoute> { entry ->
            val id = entry.toRoute<GroupEditorRoute>().id
            if (id == null) {
                GroupEditorScreen(app, null, onClose = back, onSaved = ::openGroup)
            } else {
                WithGroup(app, id, back) { GroupEditorScreen(app, it, onClose = back, onSaved = { back() }) }
            }
        }
        composable<ExpenseRoute> { entry ->
            val route = entry.toRoute<ExpenseRoute>()
            WithGroup(app, route.groupId, back) { group ->
                ExpenseEditorScreen(app, group, route.expenseId?.id(), onClose = back) { nav.navigate(it) }
            }
        }
        composable<SettleUpRoute> { entry ->
            WithGroup(app, entry.toRoute<SettleUpRoute>().groupId, back) { group ->
                SettleUpScreen(app, group, onBack = back, onPaymentDetails = { nav.navigate(PaymentRoute) })
            }
        }
        composable<ChatRoute> { entry ->
            val route = entry.toRoute<ChatRoute>()
            WithGroup(app, route.groupId, back) { group ->
                ChatScreen(app, group, route.expenseId?.id(), onBack = back) { nav.navigate(ExpenseRoute(route.groupId, it.toString())) }
            }
        }
        composable<HistoryRoute> { entry ->
            val route = entry.toRoute<HistoryRoute>()
            WithGroup(app, route.groupId, back) { HistoryScreen(app, it, route.expenseId?.id(), onBack = back) }
        }
        composable<JoinRoute> { entry ->
            JoinScreen(app, entry.toRoute<JoinRoute>().code, onClose = back, onJoined = ::openGroup)
        }
        composable<PaymentRoute> { PaymentDetailsScreen(app, onClose = back) }
        composable<AboutRoute> { AboutScreen(app, onBack = back, onPaymentDetails = { nav.navigate(PaymentRoute) }) }
    }

    // A link, a notification or the widget asked for something; go there once the groups are known.
    LaunchedEffect(app.pending, app.hasLoaded) {
        val destination = app.pending
        if (destination == null || !app.hasLoaded) return@LaunchedEffect
        // A group I was just added to may not be here yet.
        if (destination is Destination.Group && app.group(destination.id) == null) app.reload()
        app.pending = null
        nav.follow(destination, app)
    }

    LaunchedEffect(app.hasLoaded) {
        if (start == null || !app.hasLoaded) return@LaunchedEffect
        nav.open(start, app)
        start.extras()
    }
}

private fun NavController.follow(destination: Destination, app: AppState) {
    when (destination) {
        Destination.Home -> popBackStack<GroupsRoute>(inclusive = false)
        is Destination.Join -> navigate(JoinRoute(destination.code)) { popUpTo<GroupsRoute>() }
        is Destination.Group -> {
            if (app.group(destination.id) == null) return
            val id = destination.id.toString()
            navigate(GroupRoute(id)) { popUpTo<GroupsRoute>() }
            if (destination.chat) navigate(ChatRoute(id))
            if (destination.settle) navigate(SettleUpRoute(id))
        }
    }
}

/** Debug builds: straight to one screen. */
private fun NavController.open(start: DebugStart, app: AppState) {
    val group = start.group?.let(app.groups::getOrNull)
    if (group != null) {
        val id = group.id.toString()
        navigate(GroupRoute(id, invites = start.screen == "invite")) { popUpTo<GroupsRoute>() }
        when (start.screen) {
            "settle" -> navigate(SettleUpRoute(id))
            "expense" -> navigate(ExpenseRoute(id))
            "edit" -> navigate(ExpenseRoute(id, group.expenses.firstOrNull { !it.isSettlement }?.id?.toString()))
            "history" -> navigate(HistoryRoute(id))
            "chat" -> navigate(ChatRoute(id))
            "group" -> navigate(GroupEditorRoute(id))
        }
    } else {
        when (start.screen) {
            "group" -> navigate(GroupEditorRoute())
            "about" -> navigate(AboutRoute)
            "payment" -> navigate(PaymentRoute)
            "join" -> navigate(JoinRoute("KROATIEN"))
            "code" -> navigate(JoinRoute())
        }
    }
}

/** Shows [content] once the group is there; explains itself while it isn't. */
@Composable
private fun WithGroup(app: AppState, id: String, onBack: () -> Unit, content: @Composable (SplitGroup) -> Unit) {
    val group = app.group(id.id())
    if (group != null) {
        content(group)
        return
    }
    FormScreen("Barte", Leave.Back, onBack) {
        val error = app.loadError
        when {
            !app.hasLoaded -> Loading()
            error != null -> NoConnection(error) { app.reload() }
            else -> EmptyState(Icons.Filled.SearchOff, stringResource(R.string.group_not_found), null)
        }
    }
}

/** A failed fetch, with a way to try again. */
@Composable
fun NoConnection(message: String, retry: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    EmptyState(Icons.Filled.CloudOff, stringResource(R.string.no_connection), message) {
        OutlinedButton(onClick = { scope.launch { retry() } }) { Text(stringResource(R.string.try_again)) }
    }
}
