package com.my.kizzy.gateway

import com.my.kizzy.gateway.entities.presence.Presence
import io.ktor.websocket.CloseReason
import io.ktor.websocket.DefaultWebSocketSession
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketExtension
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.SocketException
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext

class DiscordWebSocketExceptionTest {

    private class FailingOutgoingWebSocketSession(
        failure: Throwable,
    ) : DefaultWebSocketSession {
        private val job = Job()
        override val coroutineContext: CoroutineContext = job + Dispatchers.Default
        private val incomingChannel = Channel<Frame>(Channel.UNLIMITED)
        private val outgoingChannel = Channel<Frame>(Channel.UNLIMITED).apply { close(failure) }
        private val reason = CompletableDeferred<CloseReason>().apply { completeExceptionally(failure) }

        override var masking: Boolean = true
        override var maxFrameSize: Long = Long.MAX_VALUE
        override var pingIntervalMillis: Long = 0L
        override var timeoutMillis: Long = 0L
        override val incoming: ReceiveChannel<Frame> get() = incomingChannel
        override val outgoing: SendChannel<Frame> get() = outgoingChannel
        override val extensions: List<WebSocketExtension<*>> = emptyList()
        override val closeReason: Deferred<CloseReason> get() = reason

        @OptIn(io.ktor.utils.io.InternalAPI::class)
        override fun start(negotiatedExtensions: List<WebSocketExtension<*>>) = Unit

        override suspend fun flush() = Unit

        override fun terminate() {
            job.cancel()
        }
    }

    @Test
    fun heartbeatJobSurvivesOutgoingSocketExceptionWithoutUncaughtCrash() = runBlocking {
        val gateway = DiscordWebSocket(token = "test-token")
        val uncaught = AtomicReference<Throwable?>(null)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, throwable ->
            uncaught.compareAndSet(null, throwable)
        }
        try {
            val session = FailingOutgoingWebSocketSession(
                SocketException("Software caused connection abort"),
            )
            gateway.attachSessionForTest(session, ready = true)

            val job = gateway.startHeartbeatForTest(interval = 60_000L)
            assertNotNull(job)
            withTimeout(5_000L) { job!!.join() }

            assertNull("Expected no uncaught exception", uncaught.get())
            assertFalse("Expected dead socket to be dropped", gateway.isWebSocketConnected())
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previousHandler)
            gateway.close()
        }
    }

    @Test
    fun heartbeatJobIgnoresNonPositiveInterval() {
        val gateway = DiscordWebSocket(token = "test-token")
        try {
            assertNull(gateway.startHeartbeatForTest(0L))
            assertNull(gateway.startHeartbeatForTest(-100L))
        } finally {
            gateway.close()
        }
    }

    @Test
    fun sendPresenceCatchesSocketExceptionAndPreservesReplayEligibility() = runBlocking {
        val gateway = DiscordWebSocket(token = "test-token")
        try {
            val session = FailingOutgoingWebSocketSession(
                SocketException("Connection reset"),
            )
            gateway.attachSessionForTest(session, ready = true)

            gateway.sendPresenceForTest(Presence(activities = emptyList()))

            assertNull(gateway.deliveredPresenceForTest())
            assertFalse(gateway.isWebSocketConnected())
        } finally {
            gateway.close()
        }
    }

    @Test
    fun sendPresenceSwallowsForeignSocketCancellationWithoutAbortingActiveCaller() = runBlocking {
        val gateway = DiscordWebSocket(token = "test-token")
        try {
            val session = FailingOutgoingWebSocketSession(
                CancellationException("Underlying Ktor socket closed"),
            )
            gateway.attachSessionForTest(session, ready = true)

            gateway.sendPresenceForTest(Presence(activities = emptyList()))

            assertNull(gateway.deliveredPresenceForTest())
            assertFalse(gateway.isWebSocketConnected())
        } finally {
            gateway.close()
        }
    }
}
