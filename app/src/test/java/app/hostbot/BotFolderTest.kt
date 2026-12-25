package app.hostbot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BotFolderTest {
    @Test fun parsesListingFoldersFirst() {
        // bm90ZXMuZGI= notes.db, ZGF0YQ== data
        val got = parseListing("F\t12288\tbm90ZXMuZGI=\nD\t0\tZGF0YQ==\ngarbage\n")
        assertEquals(listOf(Entry(true, 0, "data"), Entry(false, 12288, "notes.db")), got)
    }

    @Test fun binaryFilesAreNotShownAsText() {
        assertNull(previewText(byteArrayOf(83, 81, 76, 0, 1)))
        assertEquals("hi", previewText("hi".toByteArray()))
    }

    /** Dumps the shell scripts so they can be run against a real bash. */
    @Test fun dumpScripts() {
        val out = File("build/scripts").apply { mkdirs() }
        File(out, "write.sh").writeText(Termux.WRITE_FILES)
        File(out, "list.sh").writeText(Termux.listScript(1, "", "n1"))
        File(out, "view.sh").writeText(Termux.viewScript(1, "a b/it's.txt", "n2"))
    }
}
