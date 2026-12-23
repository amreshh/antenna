package com.antenna.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.Executors

/** Backing up and restoring go on to their end when you leave Settings meanwhile (launchToEnd). */
class SettingsRestoreTest {

    @Test
    fun `leaving the screen while a backup is put aside doesn't stop it, nor make it a failure`() {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            runBlocking {
                val screen = CoroutineScope(main + Job())
                val began = CompletableDeferred<Unit>()
                val left = CompletableDeferred<Unit>()
                val did = mutableListOf<String>()
                val job = withContext(main) {
                    screen.launchToEnd {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                began.complete(Unit)
                                left.await()
                            }
                        }.onSuccess { did += "restart" }.onFailure { did += "failed: $it" }
                    }
                }
                began.await()
                screen.cancel()
                left.complete(Unit)
                job.join()
                assertEquals(listOf("restart"), did)
            }
        }
    }
}
