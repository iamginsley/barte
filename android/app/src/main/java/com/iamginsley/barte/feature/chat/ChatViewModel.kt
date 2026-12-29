package com.iamginsley.barte.feature.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.iamginsley.barte.app.AppState
import com.iamginsley.barte.core.model.ChatMessage
import com.iamginsley.barte.core.model.ChatTimeline
import com.iamginsley.barte.core.model.Expense
import com.iamginsley.barte.core.model.GroupEvent
import com.iamginsley.barte.core.model.OutgoingMessage
import com.iamginsley.barte.core.service.BarteException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

/**
 * One group's chat: the messages, the history in between, and what is being written.
 * Sent messages show at once and turn solid when the server has them; failed ones can be retried.
 */
class ChatViewModel(private val app: AppState, private val groupId: UUID, reference: Expense?) : ViewModel() {
    private var messages by mutableStateOf<List<ChatMessage>>(emptyList())
    private var events by mutableStateOf<List<GroupEvent>>(emptyList())
    private var outbox by mutableStateOf<List<OutgoingMessage>>(emptyList())
    var hasLoaded by mutableStateOf(false)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var draft by mutableStateOf("")
        private set

    /** The expense the next message is about. */
    var reference by mutableStateOf(reference)
    var actionError by mutableStateOf<String?>(null)

    /** The newest message from someone else that was marked as read. */
    private var markedRead: UUID? = null

    val canSend: Boolean get() = ChatMessage.cleaned(draft) != null

    val entries: List<ChatTimeline.Entry> get() = ChatTimeline.entries(messages, outbox, events, app.userId)

    fun write(text: String) {
        draft = text.take(ChatMessage.MAX_LENGTH)
    }

    /** Keeps the chat up to date while it is on screen, and marks it as read. */
    suspend fun follow() {
        app.visibleChat = groupId
        try {
            coroutineScope {
                launch { refresh() }
                app.repository?.chatChanges(groupId)?.collectLatest { refresh() }
            }
        } finally {
            if (app.visibleChat == groupId) app.visibleChat = null
        }
    }

    suspend fun refresh() {
        load()
        val newest = messages.lastOrNull { it.authorId != app.userId }?.id
        // Once per new message, so the read mark goes out only when needed.
        if ((newest != null && newest != markedRead) || (app.group(groupId)?.unreadMessages ?: 0) > 0) {
            markedRead = newest
            app.markChatRead(groupId)
        }
    }

    private suspend fun load() {
        val repository = app.repository ?: return
        try {
            coroutineScope {
                val fetchedEvents = async { repository.fetchHistory(groupId) }
                messages = repository.fetchChat(groupId)
                events = fetchedEvents.await()
            }
            val sent = messages.mapTo(HashSet()) { it.id }
            outbox = outbox.filter { it.message.id !in sent }
            loadError = null
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Keep showing what is there; only an empty chat shows the error.
            loadError = BarteException.from(error).text
        }
        hasLoaded = true
    }

    fun send() {
        val body = ChatMessage.cleaned(draft) ?: return
        val userId = app.userId ?: return
        val message = ChatMessage(UUID.randomUUID(), app.group(groupId)?.me(userId), userId, body, reference?.id, Instant.now())
        draft = ""
        reference = null
        outbox = outbox + OutgoingMessage(message, failed = false)
        viewModelScope.launch { deliver(message) }
    }

    fun retry(message: ChatMessage) {
        mark(message.id, failed = false)
        viewModelScope.launch { deliver(message) }
    }

    fun discard(message: ChatMessage) {
        outbox = outbox.filter { it.message.id != message.id }
    }

    fun delete(message: ChatMessage) {
        viewModelScope.launch {
            actionError = attempt { app.repository?.deleteMessage(message.id) }
            load()
        }
    }

    fun setMuted(muted: Boolean) {
        viewModelScope.launch { actionError = app.setChatMuted(muted, groupId) }
    }

    private fun mark(id: UUID, failed: Boolean) {
        outbox = outbox.map { if (it.message.id == id) it.copy(failed = failed) else it }
    }

    private suspend fun deliver(message: ChatMessage) {
        val repository = app.repository ?: return mark(message.id, failed = true)
        val error = attempt { repository.sendMessage(message.id, message.body.orEmpty(), message.expenseId, groupId) }
        if (error == null) load() else mark(message.id, failed = true)
    }

    private suspend fun attempt(work: suspend () -> Unit): String? = try {
        work()
        null
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        BarteException.from(error).text
    }
}
