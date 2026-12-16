package com.ks.streamflix.windows

import java.io.File

/** A file of the repository with `\n` line ends: Git on Windows checks text out with `\r\n`. */
internal fun File.text() = readText().replace("\r\n", "\n")
