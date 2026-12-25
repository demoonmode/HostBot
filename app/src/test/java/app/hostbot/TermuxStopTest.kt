package app.hostbot

import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

/** Dumps the stop command HostBot sends to Termux so it can be run in real bash. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TermuxStopTest {
    @Test fun dumpStopScript() {
        val app = RuntimeEnvironment.getApplication()
        Store.init(app)
        Termux.stop(app, 5L)
        val i = Shadows.shadowOf(app).nextStartedService
        val args = i.getStringArrayExtra("com.termux.RUN_COMMAND_ARGUMENTS")!!
        assertTrue(args[0] == "-c")
        File("/tmp/hb_stop.sh").writeText(args[1])
    }
}
