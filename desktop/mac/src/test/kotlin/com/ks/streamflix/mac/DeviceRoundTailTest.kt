package com.ks.streamflix.mac

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** scripts/device-round.sh shows the devices' logs with a `tail` of its own; it must end with the round. */
class DeviceRoundTailTest {
    // issue: SF-111
    @Test fun theRoundLeavesNoTailThatKeepsAReaderOfItsOutputWaiting() {
        if (!System.getProperty("os.name").startsWith("Mac")) return
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "ks-suite.json").exists() }
        val lines = File(root, "scripts/device-round.sh").readLines()
        val from = lines.indexOfFirst { it.startsWith("start_log_tail ") }
        val to = lines.indexOfFirst { "kill \"\$tailpid\"" in it }
        assertTrue(from in 0 until to, "the lines that start and end the tail are found")
        val out = Files.createTempDirectory("sf-round+").toFile()
        File(out, "tv.log").writeText("a check passed\n")
        File(out, "phone.log").writeText("")
        val script = "DEVICE_ROUND_LIB_ONLY=1 source \"${File(root, "scripts/device-round.sh").absolutePath}\"\n" +
            "out='$out'; log_files=(\"\$out/tv.log\" \"\$out/phone.log\"); pids=()\n" +
            "sleep 1 & pids+=(\$!)\n" + lines.subList(from, to + 1).joinToString("\n")
        val round = ProcessBuilder("bash", "-c", "$script\n").redirectErrorStream(true).start()
        try {
            // The output ends only when every process that holds it has ended.
            var shown = ""
            val reader = Thread { shown = round.inputStream.bufferedReader().readText() }.apply { isDaemon = true; start() }
            reader.join(TimeUnit.SECONDS.toMillis(20))
            assertTrue(!reader.isAlive, "something still holds the round's output")
            assertEquals("        a check passed", shown.trimEnd())
        } finally {
            round.descendants().forEach { it.destroyForcibly() }
            round.destroyForcibly()
            out.deleteRecursively()
        }
    }
}
