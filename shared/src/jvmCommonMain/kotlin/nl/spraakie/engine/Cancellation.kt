package nl.spraakie.engine

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs a blocking native call on [Dispatchers.Default] and calls [abort] if the
 * calling coroutine is cancelled while the native call is still running.
 */
internal suspend fun <T> runAbortable(abort: () -> Unit, block: () -> T): T = coroutineScope {
    val finished = AtomicBoolean(false)
    val watcher = launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            awaitCancellation()
        } finally {
            if (!finished.get()) abort()
        }
    }
    try {
        withContext(Dispatchers.Default) { block() }
    } finally {
        finished.set(true)
        watcher.cancel()
    }
}
