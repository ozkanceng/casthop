package io.github.ozkanceng.yansit.whiteboard

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import io.github.ozkanceng.yansit.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

/** Something that takes a while. [total] is 0 if its length is not known. */
data class Work(@param:StringRes val label: Int, val done: Int = 0, val total: Int = 0, val cancellable: Boolean = false)

/** The chosen tool and what each tool draws with. */
data class ToolChoice(
    val tool: Tool = Tool.PEN,
    val penColor: Int = 3,
    val markerColor: Int = 0,
    val penWidth: Int = 1,
    val markerWidth: Int = 1,
    val eraserWidth: Int = 1,
) {
    val colors: List<Int> get() = if (tool == Tool.HIGHLIGHTER) MARKER_COLORS else PEN_COLORS
    val color: Int get() = if (tool == Tool.HIGHLIGHTER) markerColor else penColor
    val width: Int get() = when (tool) {
        Tool.PEN -> penWidth
        Tool.HIGHLIGHTER -> markerWidth
        Tool.ERASER -> eraserWidth
    }

    fun withColor(index: Int) = if (tool == Tool.HIGHLIGHTER) copy(markerColor = index) else copy(penColor = index)
    fun withWidth(index: Int) = when (tool) {
        Tool.PEN -> copy(penWidth = index)
        Tool.HIGHLIGHTER -> copy(markerWidth = index)
        Tool.ERASER -> copy(eraserWidth = index)
    }

    val brush: Brush get() = Brush(
        tool,
        colors[color],
        when (tool) {
            Tool.PEN -> PEN_WIDTHS
            Tool.HIGHLIGHTER -> MARKER_WIDTHS
            Tool.ERASER -> ERASER_WIDTHS
        }[width],
    )

    companion object {
        // The colours and widths of the pen on the board (receiver/src/qml/Theme.qml, InkScreen.qml). Markers are mixed
        // with white here, because they are laid over the page by multiplying.
        val PEN_COLORS = listOf(0xFFE02424, 0xFF1259C3, 0xFF12803C, 0xFF111111).map { it.toInt() }
        val MARKER_COLORS = listOf(0xFFFFF18C, 0xFFBCF6A4, 0xFFFFBADD, 0xFFA6E5FF).map { it.toInt() }
        val PEN_WIDTHS = listOf(3.6f, 6.75f, 12.6f)
        val MARKER_WIDTHS = listOf(20f, 32f, 50f)
        val ERASER_WIDTHS = listOf(32f, 63f, 117f)
    }
}

/**
 * The whiteboards on this device and the open one. Every change is written at once, so a killed app loses nothing that
 * was finished. All files are written by one thread, in order; pictures are drawn by another one.
 */
class WhiteboardViewModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val store = WhiteboardStore(File(app.filesDir, "whiteboards"))
    private val fileThread = Executors.newSingleThreadExecutor()
    private val pictureThread = Executors.newSingleThreadExecutor()
    private val files = fileThread.asCoroutineDispatcher()
    private val pictures = pictureThread.asCoroutineDispatcher()
    private val prefs = app.getSharedPreferences("whiteboard", Context.MODE_PRIVATE)

    /** Newest first; null until they are read. */
    var boards by mutableStateOf<List<Whiteboard>?>(null)
        private set
    var board by mutableStateOf<Whiteboard?>(null)
        private set

    /** The lines of the open page; null until they are read. */
    var ink by mutableStateOf<InkPage?>(null)
        private set

    /** Grows with every change of the lines, which are not observable themselves. */
    var changes by mutableIntStateOf(0)
        private set

    /** The page shown and its neighbours, no more: a long PDF must not fill the memory. */
    var backgrounds by mutableStateOf<Map<Long, Bitmap>>(emptyMap())
        private set
    var detail by mutableStateOf<PageDetail?>(null)
        private set
    var work by mutableStateOf<Work?>(null)
        private set

    @get:StringRes
    var problem by mutableStateOf<Int?>(null)

    /** A finished PDF, waiting for the share sheet. */
    var shared by mutableStateOf<File?>(null)

    var tools by mutableStateOf(readTools())
        private set
    var penOnly by mutableStateOf(prefs.getBoolean(KEY_PEN_ONLY, false))
        private set

    private var inks = HashMap<Long, InkPage>()
    private var images: PageImages? = null
    private val unsaved = LinkedHashMap<Pair<String, Long>, List<Stroke>>()
    private var viewWidth = 0
    private var viewHeight = 0
    private var backgroundJob: Job? = null
    private var detailJob: Job? = null
    private var workJob: Job? = null

    init {
        fileThread.execute { store.removeUnfinished(System.currentTimeMillis()) }
        refresh()
        saved.get<String>(KEY_BOARD)?.let(::open)
    }

    fun thumbnail(board: Whiteboard): File = store.thumbnail(board.id)

    private fun refresh() {
        viewModelScope.launch { boards = withContext(files) { store.list() } }
    }

    // --- Whiteboards ---

    fun createBlank() {
        val title = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date())
        val board = Whiteboard(store.newId(), title, System.currentTimeMillis(), listOf(PageInfo(1)))
        viewModelScope.launch {
            try {
                withContext(files) { store.save(board) }
                start(board)
            } catch (_: IOException) {
                problem = R.string.whiteboard_err_save
            }
        }
    }

    fun open(id: String) {
        viewModelScope.launch {
            try {
                start(withContext(files) { store.load(id).also(store::removeUnused) })
            } catch (_: IOException) {
                saved.remove<String>(KEY_BOARD)
                problem = R.string.whiteboard_err_open
            }
        }
    }

    private fun start(opened: Whiteboard) {
        release()
        images = PageImages(store.folder(opened.id))
        saved[KEY_BOARD] = opened.id
        board = opened
        showPage()
    }

    /** Back to the list. */
    fun close() {
        save()
        release()
        saved.remove<String>(KEY_BOARD)
        board = null
        refresh()
    }

    private fun release() {
        backgroundJob?.cancel()
        detailJob?.cancel()
        images?.let { old -> pictureThread.execute(old::close) }
        images = null
        inks = HashMap()
        ink = null
        backgrounds = emptyMap()
        detail = null
    }

    fun delete(id: String) {
        viewModelScope.launch {
            try {
                withContext(files) { store.delete(id) }
            } catch (_: IOException) {
                problem = R.string.whiteboard_err_delete
            }
            refresh()
        }
    }

    // --- Pages ---

    fun goTo(index: Int) {
        val current = board ?: return
        if (index == current.currentPage || index !in current.pages.indices) return
        change(current.copy(currentPage = index))
    }

    fun addPage() {
        val current = board ?: return
        insert(current, listOf(PageInfo(current.nextPageId)))
    }

    fun deletePage() {
        val current = board ?: return
        if (current.pages.size < 2) return
        val page = current.pages[current.currentPage]
        val pages = current.pages - page
        inks.remove(page.id)
        synchronized(unsaved) { unsaved.remove(current.id to page.id) }
        change(current.copy(pages = pages, currentPage = min(current.currentPage, pages.lastIndex)))
        // Its number may be given to a new page. The list without it is saved first.
        fileThread.execute { store.deleteInk(current.id, page.id) }
    }

    private fun insert(current: Whiteboard, pages: List<PageInfo>) {
        val at = current.currentPage + 1
        change(current.copy(pages = current.pages.take(at) + pages + current.pages.drop(at), currentPage = at))
    }

    private fun change(next: Whiteboard) {
        val changed = next.copy(modifiedMs = System.currentTimeMillis())
        board = changed
        saveBoard(changed)
        showPage()
    }

    private fun showPage() {
        val current = board ?: return
        val page = current.pages[current.currentPage]
        detailJob?.cancel()
        detail = null
        ink = inks[page.id]
        changes++
        if (ink == null) {
            viewModelScope.launch {
                try {
                    val strokes = withContext(files) { store.loadInk(current.id, page.id) }
                    if (board?.id != current.id) return@launch
                    val loaded = inks.getOrPut(page.id) { InkPage(strokes) }
                    if (board?.run { pages[currentPage].id } == page.id) {
                        ink = loaded
                        changes++
                    }
                } catch (_: IOException) {
                    problem = R.string.whiteboard_err_open
                }
            }
        }
        loadBackgrounds()
    }

    // --- Lines ---

    fun inkChanged(page: InkPage) {
        val current = board ?: return
        // The page may have been turned while the line was finished.
        val id = inks.entries.firstOrNull { it.value === page }?.key ?: return
        changes++
        synchronized(unsaved) { unsaved[current.id to id] = page.strokes }
        fileThread.execute(::writeInk)
    }

    fun undo() = edit(InkPage::undo)
    fun redo() = edit(InkPage::redo)
    fun clearPage() = edit(InkPage::clear)

    private fun edit(action: (InkPage) -> Unit) {
        val page = ink ?: return
        action(page)
        inkChanged(page)
    }

    /** On the file thread. Several quick changes of a page are written once. */
    private fun writeInk() {
        while (true) {
            val (key, strokes) = synchronized(unsaved) {
                val first = unsaved.entries.firstOrNull() ?: return
                unsaved.remove(first.key)
                first.key to first.value
            }
            try {
                store.saveInk(key.first, key.second, strokes)
            } catch (_: IOException) {
                // Tried again with the next change, unless there is a newer one already.
                synchronized(unsaved) { unsaved.putIfAbsent(key, strokes) }
                problem = R.string.whiteboard_err_save
                return
            }
        }
    }

    private fun saveBoard(board: Whiteboard) = fileThread.execute {
        try {
            store.save(board)
        } catch (_: IOException) {
            problem = R.string.whiteboard_err_save
        }
    }

    /** The app goes to the background or the whiteboard is closed: the place in the list and its picture. */
    fun save() {
        val current = board ?: return
        fileThread.execute(::writeInk)
        val page = current.pages[current.currentPage]
        val strokes = (inks[page.id] ?: return).strokes
        val edited = inks.values.any { it.canUndo || it.canRedo }
        val background = backgrounds[page.id]
        // An imported page whose picture is not there yet would look empty in the list.
        if (page.source != null && background == null) return
        val next = if (edited) current.copy(modifiedMs = System.currentTimeMillis()).also { board = it } else current
        fileThread.execute {
            try {
                WhiteboardStore.writeFile(store.thumbnail(next.id)) {
                    drawPage(page, background, strokes).compress(Bitmap.CompressFormat.JPEG, THUMBNAIL_QUALITY, it)
                }
                store.save(next)
            } catch (_: IOException) {
                problem = R.string.whiteboard_err_save
            }
        }
    }

    private fun drawPage(page: PageInfo, background: Bitmap?, strokes: List<Stroke>): Bitmap {
        val scale = THUMBNAIL_LONG_SIDE / PAGE_LONG_SIDE
        val bitmap = Bitmap.createBitmap(
            (page.width * scale).roundToInt().coerceAtLeast(1),
            (page.height * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.scale(scale, scale)
        val area = RectF(0f, 0f, page.width, page.height)
        background?.let { canvas.drawBitmap(it, null, area, Paint(Paint.FILTER_BITMAP_FLAG)) }
        val renderer = InkRenderer()
        canvas.saveLayer(null, Paint().apply { blendMode = BlendMode.MULTIPLY })
        renderer.draw(canvas, strokes, highlighter = true)
        canvas.restore()
        renderer.draw(canvas, strokes, highlighter = false)
        return bitmap
    }

    // --- Pictures of the pages ---

    fun viewSize(width: Int, height: Int) {
        if (width == viewWidth && height == viewHeight) return
        viewWidth = width
        viewHeight = height
        backgrounds = emptyMap()
        loadBackgrounds()
    }

    private fun loadBackgrounds() {
        backgroundJob?.cancel()
        val current = board ?: return
        val images = images ?: return
        if (viewWidth == 0 || viewHeight == 0) return
        val at = current.currentPage
        val wanted = listOf(at, at + 1, at - 1).mapNotNull(current.pages::getOrNull).filter { it.source != null }
        backgrounds = backgrounds.filterKeys { id -> wanted.any { it.id == id } }
        backgroundJob = viewModelScope.launch {
            for (page in wanted) {
                if (page.id in backgrounds) continue
                val fit = min(viewWidth / page.width, viewHeight / page.height)
                val longSide = (fit * PAGE_LONG_SIDE).roundToInt().coerceIn(1, MAX_BACKGROUND)
                try {
                    val bitmap = withContext(pictures) { images.page(page, longSide) }
                    backgrounds = backgrounds + (page.id to bitmap)
                } catch (_: IOException) {
                    problem = R.string.whiteboard_err_open
                }
            }
        }
    }

    /** The page came to rest. A zoomed PDF is drawn again in the pixels of the screen. */
    fun settled(id: Long, part: RectF, scale: Float, zoomed: Boolean) {
        detailJob?.cancel()
        val page = board?.pages?.firstOrNull { it.id == id } ?: return
        val images = images ?: return
        if (!zoomed || !page.isPdf || part.isEmpty) {
            detail = null
            return
        }
        detailJob = viewModelScope.launch {
            try {
                detail = PageDetail(id, withContext(pictures) { images.detail(page, part, scale) }, part)
            } catch (_: IOException) {
                detail = null
            }
        }
    }

    // --- PDF and photos ---

    fun importPdf(uri: Uri) = import(uri) { folder, name, firstId ->
        PageImages.importPdf(app().contentResolver, uri, folder, name, firstId)
    }

    fun importPhoto(uri: Uri) = import(uri) { folder, name, firstId ->
        listOf(PageImages.importPhoto(app().contentResolver, uri, folder, name, firstId))
    }

    /** Into the open whiteboard after the page shown, or as a new one. */
    private fun import(uri: Uri, read: (folder: File, name: String, firstId: Long) -> List<PageInfo>) {
        if (work != null) return
        val current = board
        val id = current?.id ?: store.newId()
        work = Work(R.string.whiteboard_opening)
        workJob = viewModelScope.launch {
            try {
                val name = "source-" + store.newId()
                val pages = withContext(pictures) { read(store.folder(id), name, current?.nextPageId ?: 1) }
                if (current != null) {
                    board?.takeIf { it.id == id }?.let { insert(it, pages) }
                } else {
                    val title = withContext(files) { PageImages.displayName(app().contentResolver, uri) }
                    val created = Whiteboard(
                        id,
                        title ?: app().getString(R.string.whiteboard),
                        System.currentTimeMillis(),
                        pages,
                    )
                    withContext(files) { store.save(created) }
                    start(created)
                }
            } catch (_: LockedPdfException) {
                problem = R.string.whiteboard_err_locked
            } catch (_: IOException) {
                problem = R.string.whiteboard_err_import
            } catch (_: SecurityException) {
                // The app that owns the file took the permission back.
                problem = R.string.whiteboard_err_import
            } finally {
                work = null
            }
        }
    }

    fun share() {
        val current = board ?: return
        val images = images ?: return
        if (work != null) return
        // Lines that are open now; the other pages are read from their files.
        val open = inks.mapValues { it.value.strokes }
        val total = current.pages.size
        work = Work(R.string.whiteboard_exporting, 0, total, cancellable = true)
        workJob = viewModelScope.launch {
            val folder = File(app().cacheDir, "shared")
            val file = File(folder, fileName(current.title))
            try {
                withContext(pictures) {
                    folder.deleteRecursively()
                    if (!folder.mkdirs()) throw IOException("cannot create the folder")
                    PdfWriter(file.outputStream().buffered()).use { pdf ->
                        current.pages.forEachIndexed { i, page ->
                            // Lets the page on the screen be drawn in between, and stops when cancelled.
                            yield()
                            val strokes = open[page.id] ?: withContext(files) { store.loadInk(current.id, page.id) }
                            pdf.page(page, pageJpeg(current, page, images), strokes)
                            work = Work(R.string.whiteboard_exporting, i + 1, total, cancellable = true)
                        }
                    }
                }
                shared = file
            } catch (e: CancellationException) {
                file.delete()
                throw e
            } catch (_: IOException) {
                file.delete()
                problem = R.string.whiteboard_err_export
            } finally {
                work = null
            }
        }
    }

    fun cancelWork() {
        workJob?.cancel()
    }

    private fun pageJpeg(board: Whiteboard, page: PageInfo, images: PageImages): PageJpeg? {
        val source = page.source ?: return null
        if (page.isPdf) {
            val bitmap = images.page(page, EXPORT_LONG_SIDE)
            return PageImages.jpeg(bitmap, EXPORT_QUALITY).also { bitmap.recycle() }
        }
        // A photo is a JPEG already.
        val file = File(store.folder(board.id), source)
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, size)
        if (size.outWidth <= 0) throw IOException("unreadable picture")
        return PageJpeg(file.readBytes(), size.outWidth, size.outHeight)
    }

    // --- Tools ---

    fun choose(next: ToolChoice) {
        tools = next
        prefs.edit {
            putString(KEY_TOOL, next.tool.name)
            putInt(KEY_PEN_COLOR, next.penColor)
            putInt(KEY_MARKER_COLOR, next.markerColor)
            putInt(KEY_PEN_WIDTH, next.penWidth)
            putInt(KEY_MARKER_WIDTH, next.markerWidth)
            putInt(KEY_ERASER_WIDTH, next.eraserWidth)
        }
    }

    fun choosePenOnly(on: Boolean) {
        penOnly = on
        prefs.edit { putBoolean(KEY_PEN_ONLY, on) }
    }

    /** Whoever has a pen writes with it: the hand is ignored from now on, unless the teacher decided otherwise. */
    fun stylusUsed() {
        if (!penOnly && !prefs.contains(KEY_PEN_ONLY)) choosePenOnly(true)
    }

    private fun readTools(): ToolChoice {
        fun index(key: String, default: Int, size: Int) = prefs.getInt(key, default).coerceIn(0, size - 1)
        val default = ToolChoice()
        return ToolChoice(
            tool = Tool.entries.firstOrNull { it.name == prefs.getString(KEY_TOOL, null) } ?: default.tool,
            penColor = index(KEY_PEN_COLOR, default.penColor, ToolChoice.PEN_COLORS.size),
            markerColor = index(KEY_MARKER_COLOR, default.markerColor, ToolChoice.MARKER_COLORS.size),
            penWidth = index(KEY_PEN_WIDTH, default.penWidth, ToolChoice.PEN_WIDTHS.size),
            markerWidth = index(KEY_MARKER_WIDTH, default.markerWidth, ToolChoice.MARKER_WIDTHS.size),
            eraserWidth = index(KEY_ERASER_WIDTH, default.eraserWidth, ToolChoice.ERASER_WIDTHS.size),
        )
    }

    override fun onCleared() {
        save()
        release()
        // What is queued is still done.
        fileThread.shutdown()
        pictureThread.shutdown()
    }

    private fun app(): Application = getApplication()

    companion object {
        private const val KEY_BOARD = "board"
        private const val KEY_PEN_ONLY = "pen_only"
        private const val KEY_TOOL = "tool"
        private const val KEY_PEN_COLOR = "pen_color"
        private const val KEY_MARKER_COLOR = "marker_color"
        private const val KEY_PEN_WIDTH = "pen_width"
        private const val KEY_MARKER_WIDTH = "marker_width"
        private const val KEY_ERASER_WIDTH = "eraser_width"
        private const val MAX_BACKGROUND = 3000
        private const val THUMBNAIL_LONG_SIDE = 480f
        private const val THUMBNAIL_QUALITY = 85

        /** About 170 dpi on A4: print stays readable, and 50 pages fit into a mail. */
        private const val EXPORT_LONG_SIDE = 2000
        private const val EXPORT_QUALITY = 85

        /** A title as a file name that every system takes. */
        fun fileName(title: String): String {
            val clean = title.map { if (it in "\\/:*?\"<>|" || it.isISOControl()) '-' else it }.joinToString("")
            return clean.trim(' ', '.').take(80).ifEmpty { "CastHop" } + ".pdf"
        }
    }
}
