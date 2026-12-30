package io.github.abdullahamr871.neuropad.bridge

import android.os.Looper
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ShellCloseTest {
    private var closedOn: Thread? = null
    private val closed = CountDownLatch(1)
    private val connection = AutoCloseable {
        closedOn = Thread.currentThread()
        closed.countDown()
    }

    /** Android throws on network use there, which left the driver and its virtual controller running. */
    @Test
    fun neverClosesOnTheMainThread() {
        assertSame("the test runs on the main thread", Looper.getMainLooper(), Looper.myLooper())
        Shell.closeQuietly(connection)
        assertTrue(closed.await(5, TimeUnit.SECONDS))
        assertNotSame(Looper.getMainLooper().thread, closedOn)
    }

    /** Elsewhere it is closed when the call returns, so that a restart does not meet the old driver. */
    @Test
    fun closesRightAwayOnAWorker() {
        val worker = Thread { Shell.closeQuietly(connection) }
        worker.start()
        worker.join(5000)
        assertSame(worker, closedOn)
    }
}
