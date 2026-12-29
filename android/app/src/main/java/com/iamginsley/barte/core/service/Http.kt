package com.iamginsley.barte.core.service

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/** The two things Barte needs from the network; swapped out in tests. */
interface Http {
    data class Answer(val status: Int, val body: String) {
        val isSuccess: Boolean get() = status in 200..299
    }

    /** POSTs JSON. Throws [IOException] when the server can't be reached. */
    suspend fun post(url: String, body: String, accessToken: String? = null): Answer

    /** An open WebSocket. [received] ends when the server closes it, and fails when the connection breaks. */
    interface Socket {
        val received: ReceiveChannel<String>
        fun send(text: String)
        fun close()
    }

    fun openSocket(url: String, protocol: String): Socket
}

class OkHttp : Http {
    private val client = OkHttpClient.Builder()
        // Notices a dead connection (tunnel, Wi-Fi change) instead of waiting for updates forever.
        .pingInterval(20.seconds.toJavaDuration())
        .build()

    override suspend fun post(url: String, body: String, accessToken: String?): Http.Answer {
        val request = Request.Builder().url(url).post(body.toRequestBody(JSON))
        if (accessToken != null) request.header("Authorization", "Bearer $accessToken")
        val call = client.newCall(request.build())
        return suspendCancellableCoroutine { waiting ->
            waiting.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = waiting.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) {
                    val answer = runCatching { response.use { Http.Answer(it.code, it.body.string()) } }
                    answer.fold(waiting::resume, waiting::resumeWithException)
                }
            })
        }
    }

    override fun openSocket(url: String, protocol: String): Http.Socket {
        val frames = Channel<String>(Channel.UNLIMITED)
        val request = Request.Builder().url(url).header("Sec-WebSocket-Protocol", protocol).build()
        val socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                frames.trySend(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                frames.close()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                frames.close(t)
            }
        })
        return object : Http.Socket {
            override val received = frames
            override fun send(text: String) {
                socket.send(text)
            }

            override fun close() {
                if (!socket.close(1000, null)) socket.cancel()
                frames.cancel()
            }
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}
