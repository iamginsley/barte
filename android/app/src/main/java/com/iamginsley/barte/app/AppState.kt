package com.iamginsley.barte.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.iamginsley.barte.core.model.BarteLink
import com.iamginsley.barte.core.model.ChatMessage
import com.iamginsley.barte.core.model.InviteLink
import com.iamginsley.barte.core.model.Member
import com.iamginsley.barte.core.model.PaymentDetails
import com.iamginsley.barte.core.model.SplitGroup
import com.iamginsley.barte.core.repository.GroupRepository
import com.iamginsley.barte.core.service.AccountService
import com.iamginsley.barte.core.service.BarteException
import com.iamginsley.barte.core.service.Preferences
import com.iamginsley.barte.core.service.PushTokens
import com.iamginsley.barte.core.service.SignInResult
import com.iamginsley.barte.core.service.WidgetSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.UUID

/** The outcome of a write, with a message ready for a dialog when it failed. */
sealed interface Outcome<out T> {
    data class Done<T>(val value: T) : Outcome<T>
    data class Failed(val message: String) : Outcome<Nothing>
}

/** Null when it worked. */
val Outcome<*>.message: String? get() = (this as? Outcome.Failed)?.message

/** A place in the app that a link, a notification or the widget asked for. */
sealed interface Destination {
    data object Home : Destination
    data class Join(val code: String) : Destination
    data class Group(val id: UUID, val chat: Boolean, val settle: Boolean) : Destination

    companion object {
        fun of(link: String): Destination? {
            InviteLink.code(link)?.let { return Join(it) }
            BarteLink.groupId(link)?.let { return Group(it, BarteLink.opensChat(link), BarteLink.opensSettle(link)) }
            return if (link == BarteLink.HOME) Home else null
        }
    }
}

/**
 * App-wide state: sign-in, the list of groups and a link waiting to be opened.
 * Groups are refetched after every write and whenever the server reports a change.
 */
class AppState(
    /** Null in builds without local.properties. */
    val repository: GroupRepository?,
    private val account: AccountService?,
    private val scope: CoroutineScope,
    val preferences: Preferences = Preferences(),
    private val push: PushTokens? = null,
    private val showInWidget: suspend (WidgetSnapshot?) -> Unit = {},
) {
    enum class Phase { Launching, SignedOut, Ready }

    var phase by mutableStateOf(Phase.Launching)
        private set
    var groups by mutableStateOf<List<SplitGroup>>(emptyList())
        private set

    /** How people want to be paid, by user id. */
    private var payments by mutableStateOf<Map<UUID, PaymentDetails>>(emptyMap())
    var userId by mutableStateOf<UUID?>(null)
        private set

    /** The account name: the same in every group, changed only in "Über Barte". */
    var myName by mutableStateOf(preferences.myName)
        private set

    /** False until the first fetch finished, so the empty state doesn't flash. */
    var hasLoaded by mutableStateOf(false)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set

    /** Set when a link opens the app; the navigation goes there once the groups are loaded. */
    var pending by mutableStateOf<Destination?>(null)

    /** The chat on screen right now: its own pushes stay quiet. */
    var visibleChat: UUID? = null

    val isConfigured: Boolean get() = repository != null

    // Lifecycle

    /** Follows the sign-in state for as long as the app runs. */
    fun start() {
        if (account == null) {
            phase = Phase.SignedOut
            return
        }
        scope.launch {
            account.userId.collect { id -> if (id == null) signedOut() else if (id != userId) signedIn(id) }
        }
    }

    private fun signedIn(id: UUID) {
        userId = id
        phase = Phase.Ready
        scope.launch { syncMyName() }
    }

    private fun signedOut() {
        userId = null
        groups = emptyList()
        payments = emptyMap()
        hasLoaded = false
        loadError = null
        phase = Phase.SignedOut
        scope.launch { showInWidget(null) }
    }

    /** Runs [work] while someone is signed in, and starts over for the next person. */
    suspend fun whileSignedIn(work: suspend CoroutineScope.() -> Unit) {
        snapshotFlow { userId }.collectLatest { id -> if (id != null) coroutineScope(work) }
    }

    /** Reloads on every change on the server; runs while the app is on screen. */
    suspend fun followChanges() {
        // Several changes often arrive at once (an expense and its group); fetch once for all of them.
        repository?.changes()?.collectLatest {
            delay(250)
            reload()
        }
    }

    // Data

    suspend fun reload() {
        val repository = repository ?: return
        val user = userId ?: return
        try {
            val (fetchedGroups, fetchedPayments) = coroutineScope {
                // Payment details are a nice-to-have: groups still load without them.
                val details = async { attempt { repository.fetchPaymentDetails() } }
                repository.fetchGroups() to details.await()
            }
            // Someone may have signed out meanwhile.
            if (userId != user) return
            groups = fetchedGroups
            (fetchedPayments as? Outcome.Done)?.let { payments = it.value }
            loadError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (userId != user) return
            loadError = BarteException.from(error).text
        }
        hasLoaded = true
        if (loadError == null) showInWidget(WidgetSnapshot.of(groups, user))
    }

    private suspend fun <T> attempt(work: suspend () -> T): Outcome<T> = try {
        Outcome.Done(work())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        Outcome.Failed(BarteException.from(error).text)
    }

    /**
     * Runs a write and refreshes. The write belongs to the app, not to the screen that started it, so
     * leaving the screen doesn't stop it halfway.
     */
    suspend fun <T> run(work: suspend (GroupRepository) -> T): Outcome<T> = scope.async {
        val repository = repository ?: return@async Outcome.Failed(BarteException.NotSignedIn.text)
        attempt { work(repository) }.also { reload() }
    }.await()

    fun group(id: UUID?): SplitGroup? = groups.firstOrNull { it.id == id }

    /** How this member wants to be paid, if they use the app and set it up. */
    fun payment(member: Member?): PaymentDetails? = member?.userId?.let { payments[it] }

    val myPayment: PaymentDetails? get() = userId?.let { payments[it] }

    // Links

    fun open(link: String?) {
        link?.let(Destination::of)?.let { pending = it }
    }

    // Account name

    /** After sign-in and joining: the server's account name wins over what this phone remembers. */
    suspend fun syncMyName() {
        val repository = repository ?: return
        val synced = attempt { repository.syncMyName(preferences.myName.ifEmpty { null }) }
        (synced as? Outcome.Done)?.value?.let(::remember)
    }

    /** Renames this person in every group. Returns a message if it failed. */
    suspend fun setMyName(name: String): String? {
        val outcome = run { it.setMyName(name) }
        if (outcome is Outcome.Done) remember(outcome.value)
        return outcome.message
    }

    private fun remember(name: String) {
        preferences.myName = name
        myName = preferences.myName
    }

    // Chat

    private fun change(groupId: UUID, change: (SplitGroup) -> SplitGroup) {
        groups = groups.map { if (it.id == groupId) change(it) else it }
    }

    /** Clears the badge right away; the server agrees a moment later. */
    suspend fun markChatRead(groupId: UUID) {
        change(groupId) { it.copy(unreadMessages = 0) }
        attempt { repository?.markChatRead(groupId) }
    }

    suspend fun setChatMuted(muted: Boolean, groupId: UUID): String? {
        change(groupId) { it.copy(chatMuted = muted) }
        return run { it.setChatMuted(muted, groupId) }.message
    }

    /** "Antworten" in a chat notification; may run without any screen. False when it didn't go out. */
    suspend fun sendReply(text: String, groupId: UUID): Boolean {
        val body = ChatMessage.cleaned(text) ?: return false
        val repository = repository ?: return false
        return attempt { repository.sendMessage(UUID.randomUUID(), body, null, groupId) } is Outcome.Done
    }

    // Account

    /** Returns a message if it failed. */
    suspend fun signIn(activity: Context): String? = when (val result = account?.signIn(activity)) {
        is SignInResult.SignedIn -> {
            // Names accounts that don't have a name yet.
            if (preferences.myName.isEmpty()) {
                result.givenName?.let(::remember)
                syncMyName()
            }
            null
        }
        is SignInResult.Failed -> result.message
        SignInResult.Canceled -> null
        null -> BarteException.NotSignedIn.text
    }

    fun signOut(context: Context) {
        val app = context.applicationContext ?: context
        scope.launch {
            push?.unregister()
            account?.signOut(app)
        }
    }

    /** True while the same account is also used through Sign in with Apple on an iPhone. */
    val usesApple: Boolean get() = account?.usesApple() == true

    /** Returns a message if it failed. The person is signed out afterwards. */
    suspend fun deleteAccount(context: Context): String? {
        val repository = repository ?: return BarteException.NotSignedIn.text
        val app = context.applicationContext ?: context
        return scope.async {
            attempt {
                repository.deleteAccount()
                remember("")
                account?.signOut(app)
            }
        }.await().message
    }

    /** Hands this phone's push token to the server, when push is set up and allowed. */
    fun registerForPush() {
        if (userId != null) push?.let { scope.launch { it.register() } }
    }
}
