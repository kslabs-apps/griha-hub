import java.io.File
import java.util.zip.ZipFile

// ProGuard rewrites class entries inside every JAR listed in jars-config.pro. For cryptographically
// signed JARs (such as Bouncy Castle's bcprov/bcpkix/bcutil), rewriting breaks the META-INF/*.SF
// SHA-256 digests and causes SecurityException at class load time. Restore any signed input JAR
// verbatim over its ProGuard output so signatures stay intact while every other JAR stays shrunk.
val jarsConfigFile = layout.buildDirectory.file("compose/tmp/proguardReleaseJars/jars-config.pro")

tasks.matching { it.name == "proguardReleaseJars" }.configureEach {
    val task = this
    val configProvider = jarsConfigFile
    doLast {
        val configFile = configProvider.get().asFile
        if (!configFile.isFile) return@doLast
        val lines = configFile.readLines()
        var pendingIn: File? = null
        val entryPattern = Regex("^-(injars|outjars)\\s+'(.*)'\\s*$")
        var restored = 0
        for (line in lines) {
            val match = entryPattern.matchEntire(line) ?: continue
            val kind = match.groupValues[1]
            val path = File(match.groupValues[2].replace("''", "'"))
            if (kind == "injars") {
                pendingIn = path
            } else {
                val src = pendingIn
                pendingIn = null
                if (src != null && src.isFile && path.parentFile != null) {
                    val isSigned = runCatching {
                        ZipFile(src).use { zip ->
                            zip.entries().asSequence().any { entry ->
                                val name = entry.name.uppercase()
                                name.startsWith("META-INF/") && (
                                    name.endsWith(".SF") || name.endsWith(".RSA") ||
                                        name.endsWith(".DSA") || name.endsWith(".EC")
                                    )
                            }
                        }
                    }.getOrDefault(false)
                    if (isSigned) {
                        src.copyTo(path, overwrite = true)
                        restored++
                        task.logger.lifecycle("Preserved signed JAR verbatim after ProGuard: ${src.name}")
                    }
                }
            }
        }
        if (restored > 0) task.logger.lifecycle("Restored $restored signed JAR(s) verbatim.")
    }
}
