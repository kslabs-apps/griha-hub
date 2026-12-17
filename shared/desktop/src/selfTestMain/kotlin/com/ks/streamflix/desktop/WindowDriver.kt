package com.ks.streamflix.desktop

import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import com.ks.utility.selftest.Box
import com.ks.utility.selftest.LayoutAudit
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skiko.SkiaLayer
import java.awt.Component
import java.awt.Container
import java.awt.event.WindowEvent
import java.io.File
import java.util.concurrent.FutureTask
import javax.swing.SwingUtilities

/** Runs [block] on the window's thread and gives back what it gave or threw. */
internal fun <T> onWindowThread(block: () -> T): T {
    val task = FutureTask(block)
    SwingUtilities.invokeLater(task)
    return try {
        task.get()
    } catch (e: java.util.concurrent.ExecutionException) {
        throw e.cause ?: e
    }
}

/** Waits until [check] gives something, for at most [seconds]; [what] is what did not happen. */
internal fun <T : Any> eventually(what: String, seconds: Int = 20, check: () -> T?): T {
    val end = System.nanoTime() + seconds * 1_000_000_000L
    while (true) {
        check()?.let { return it }
        check(System.nanoTime() < end) { "not within $seconds s: $what" }
        Thread.sleep(100)
    }
}

/**
 * Uses the app's window as a person does, through what it tells a screen reader (Compose's semantics): no mouse, no keyboard,
 * no focus, and it works while the window is behind others.
 */
@OptIn(androidx.compose.runtime.tooling.ComposeToolingApi::class)
internal class WindowDriver(@Volatile var window: ComposeWindow) {
    private fun nodes(merged: Boolean = true): List<SemanticsNode> = window.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = merged) }

    private fun <T> SemanticsNode.get(key: SemanticsPropertyKey<T>): T? = config.getOrNull(key)

    /** What the node says, without the invisible break marks a long name carries. */
    private fun SemanticsNode.texts(): List<String> = (get(SemanticsProperties.Text).orEmpty().map { it.text } + listOfNotNull(get(SemanticsProperties.EditableText)?.text))
        .map { t -> t.filter { it.category != CharCategory.FORMAT } }

    private fun SemanticsNode.tag(): String? = get(SemanticsProperties.TestTag)

    private fun SemanticsNode.name(): String = (texts().firstOrNull { it.isNotBlank() } ?: tag() ?: "node $id").take(40)

    /** Every text in the window now. */
    fun texts(): List<String> = onWindowThread { nodes().flatMap { it.texts() }.filter { it.isNotBlank() } }

    fun waitForText(text: String) {
        eventually("\"$text\" in the window, which shows ${texts().take(30)}") { texts().takeIf { it.any { t -> text in t } } }
    }

    private fun press(what: String, match: (SemanticsNode) -> Boolean) {
        eventually("$what to press, in a window that shows ${texts().take(30)}") {
            onWindowThread { nodes().firstOrNull { it.get(SemanticsProperties.Disabled) == null && it.get(SemanticsActions.OnClick) != null && match(it) }?.get(SemanticsActions.OnClick)?.action?.invoke() }
        }
    }

    /** Presses the button or card that says [text]. */
    fun press(text: String) = press("\"$text\"") { n -> n.texts().any { it == text } }

    fun pressTagged(tag: String) = press(tag) { it.tag() == tag }

    fun waitForTag(tag: String) {
        eventually("$tag in a window that shows ${texts().take(30)}") { onWindowThread { nodes().firstOrNull { it.tag() == tag } } }
    }

    /** Gives the window a size in dp, or what the screen has room for; the app's minimum holds. */
    fun resize(width: Int, height: Int) {
        val (w, h) = onWindowThread {
            val screen = window.graphicsConfiguration
            val taken = window.toolkit.getScreenInsets(screen)
            minOf(width, screen.bounds.width - taken.left - taken.right) to minOf(height, screen.bounds.height - taken.top - taken.bottom)
        }
        onWindowThread { window.setSize(w, h) }
        eventually("a window of $w x $h, drawn at that size") {
            onWindowThread {
                val root = window.semanticsOwners.first().rootSemanticsNode.size
                val drawn = window.graphicsConfiguration.defaultTransform.scaleX
                val content = window.contentPane.size
                // Windows may count the content in pixels already.
                val laidOut = listOf(1.0, drawn).any { near(root.width, content.width * it) && near(root.height, content.height * it) }
                (near(window.width, w.toDouble()) && near(window.height, h.toDouble()) && laidOut).takeIf { it }
            }
        }
    }

    private fun near(a: Int, b: Double) = kotlin.math.abs(a - b) <= 2

    /**
     * What is wrong with the layout, over the whole height of the screen: it is scrolled down a piece at a time, then back.
     * Something cut by a scrolling edge is looked at when it is scrolled in.
     */
    fun layoutProblems(): List<String> {
        val problems = LinkedHashSet<String>()
        for (piece in 0 until MAX_PIECES) {
            problems += onWindowThread { shownProblems() }
            if (!scroll(forward = true)) break
        }
        while (scroll(forward = false)) Unit
        return problems.toList()
    }

    /** The part of the screen that scrolls up and down, and where it is. Looked up anew each time: the screen may have been drawn again. */
    private fun scroller() = nodes().firstOrNull { it.get(SemanticsProperties.VerticalScrollAxisRange) != null && it.get(SemanticsActions.ScrollBy) != null }

    private fun SemanticsNode.scrolled() = get(SemanticsProperties.VerticalScrollAxisRange)!!.value()

    /** False: it was at the end already, or nothing scrolls. */
    private fun scroll(forward: Boolean): Boolean {
        val before = onWindowThread {
            scroller()?.let { node -> node.scrolled().also { node.get(SemanticsActions.ScrollBy)?.action?.invoke(0f, node.boundsInRoot.height * if (forward) 0.6f else -10f) } }
        } ?: return false
        // The scroll is animated: it has ended once two looks agree.
        var last = before
        repeat(40) {
            Thread.sleep(100)
            val now = onWindowThread { scroller()?.scrolled() } ?: return false
            if (now == last && it > 2) return now != before
            last = now
        }
        return false
    }

    private fun shownProblems(): List<String> {
        val root = window.semanticsOwners.first().rootSemanticsNode
        val windowBox = Box("window", 0f, 0f, root.size.width.toFloat(), root.size.height.toFloat())
        val issues = LayoutAudit.audit(windowBox, Box("root", 0f, 0f, windowBox.right, windowBox.bottom, root.children.flatMap { boxes(it) }))
        // A text larger than its place that does not end in an ellipsis is cut off.
        val cut = nodes(merged = false).filter { node ->
            val results = mutableListOf<TextLayoutResult>()
            node.get(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            results.any(::isCut)
        }
        return issues.map { it.toString() } + cut.map { "CUT OFF ${it.name()}" }
    }

    /** Measured on the drawn lines: Compose's own hasVisualOverflow also counts the rounding of a whole text to whole pixels. */
    private fun isCut(r: TextLayoutResult): Boolean {
        val lines = 0 until r.lineCount
        if (r.lineCount == 0 || lines.any(r::isLineEllipsized)) return false
        val unfinished = r.getLineEnd(r.lineCount - 1) < r.layoutInput.text.length
        return unfinished || r.multiParagraph.height > r.size.height + SLACK || lines.any { r.getLineRight(it) - r.getLineLeft(it) > r.size.width + SLACK }
    }

    private fun boxes(node: SemanticsNode): List<Box> {
        val at = node.positionInRoot
        val size = node.size
        val seen = node.boundsInRoot
        val down = node.scroller(SemanticsProperties.VerticalScrollAxisRange)
        val across = node.scroller(SemanticsProperties.HorizontalScrollAxisRange)
        if (down && seen.height < size.height - 1 || across && seen.width < size.width - 1) return emptyList()
        val scrolls = node.get(SemanticsProperties.VerticalScrollAxisRange) != null || node.get(SemanticsProperties.HorizontalScrollAxisRange) != null
        val inside = node.children.flatMap { boxes(it) }
        // A grouping with nothing to see or press of its own: only what is in it counts.
        if (size.width == 0 && size.height == 0 && node.texts().isEmpty()) return inside
        return listOf(
            Box(
                node.name(), at.x, at.y, at.x + size.width, at.y + size.height, inside,
                scrollable = scrolls, layered = node.get(SemanticsActions.OnClick) != null,
            ),
        )
    }

    /** Whether something around the node scrolls along [axis]. */
    private fun SemanticsNode.scroller(axis: SemanticsPropertyKey<androidx.compose.ui.semantics.ScrollAxisRange>) =
        generateSequence(parent) { it.parent }.any { it.get(axis) != null }

    /** How bright the window's background is, from 0 (black) to 1 (white), as it was drawn. */
    fun brightness(): Float? = onWindowThread {
        picture()?.let { b -> b.getColor(BACKGROUND_AT, BACKGROUND_AT).let { c -> ((c shr 16 and 255) + (c shr 8 and 255) + (c and 255)) / 765f } }
    }

    /** The window's own drawing; nothing else on the screen is read. */
    private fun picture(): Bitmap? {
        fun find(c: Component): SkiaLayer? = c as? SkiaLayer ?: (c as? Container)?.components?.firstNotNullOfOrNull(::find)
        return find(window)?.screenshot()
    }

    fun save(file: File): Boolean = onWindowThread {
        val data = picture()?.let { Image.makeFromBitmap(it).encodeToData(EncodedImageFormat.PNG) } ?: return@onWindowThread false
        file.parentFile?.mkdirs()
        file.writeBytes(data.bytes)
        true
    }

    /** The window's close button. */
    fun close() = onWindowThread { window.dispatchEvent(WindowEvent(window, WindowEvent.WINDOW_CLOSING)) }

    val isShown: Boolean get() = onWindowThread { window.isShowing }
    val hasFocus: Boolean get() = onWindowThread { window.isActive || window.isFocused }

    private companion object {
        const val MAX_PIECES = 30
        /** Pixels of rounding. */
        const val SLACK = 2f
        /** A point in the screen's margin. */
        const val BACKGROUND_AT = 5
    }
}
