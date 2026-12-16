package co.voik.agesandtheart.client

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.age.word.WordNames
import co.voik.agesandtheart.age.readout.ReadoutWriting
import co.voik.agesandtheart.book.BookBeingRead
import co.voik.agesandtheart.book.BookFinderBlockEntity
import co.voik.agesandtheart.book.BookStandAskPayload
import co.voik.agesandtheart.book.StandAsked
import co.voik.agesandtheart.book.BookHeldOpen
import co.voik.agesandtheart.book.BookPage
import co.voik.agesandtheart.book.LecternBookPayload
import co.voik.agesandtheart.book.LecternBooks
import co.voik.agesandtheart.book.LinkFromAnOpenBook
import co.voik.agesandtheart.book.LinkRequest
import co.voik.agesandtheart.client.panel.OpenBookPanels
import co.voik.agesandtheart.client.panel.LinkingPanel
import co.voik.agesandtheart.client.panel.PanelComposite
import co.voik.agesandtheart.client.panel.PanelPicture
import co.voik.agesandtheart.client.panel.PanelTarget
import co.voik.agesandtheart.client.ui.ParchmentSurface
import co.voik.agesandtheart.client.ui.Rect
import co.voik.agesandtheart.content.AgeComponents
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.CommonComponents
import net.minecraft.core.BlockPos
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.util.FormattedCharSequence
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack

/** Opens the book, kept apart so the item never names a client class directly. */
object BookScreenOpener {
    fun open(stack: ItemStack, hand: InteractionHand) {
        Minecraft.getInstance().setScreenAndShow(BookScreen(stack, BookBeingRead.InHand(hand)))
    }

    /** One on something moving, which can be read and linked from and is neither taken nor shut from here. */
    fun openFromSomethingCarried(stack: ItemStack, held: BookBeingRead.OnSomethingCarried) {
        Minecraft.getInstance().setScreenAndShow(BookScreen(stack, held))
    }

    fun openFromLectern(stack: ItemStack, pos: BlockPos) {
        Minecraft.getInstance().setScreenAndShow(BookScreen(stack, BookBeingRead.OnALectern(pos)))
    }
}

/**
 * A book of ours, held open at one spread.
 *
 * A descriptive book's first spread is the linking panel and the opening page of writing; every spread after
 * it is two pages of writing. A linking book is one spread with its panel on the right and nothing facing it.
 * Clicking the panel goes — nothing else does, because linking spends the book and can strand you — and clicking
 * a page turns it: the right page forward, the left page back.
 *
 * The panel asks for its Age while the book is open and gives it back when it closes (design §7.8.1), which
 * is what makes a live panel affordable at all. **The screen always has a live panel, and outranks every
 * lectern** (§7.8.2): it covers most of the world, so the panel being looked at is the one that has to be
 * current. A book read off a lectern takes up that lectern's panel, and the lectern goes on showing the same
 * picture.
 */
class BookScreen(
    private val book: ItemStack,
    val held: BookBeingRead,
) : Screen(book.hoverName) {

    /**
     * Whether clicking the panel links: in a hand, and lying open on a lectern or a stand of ours (Jonah, 2026-11-19),
     * where it links as a click on the book in the world does, and leaves the book where it lies.
     */
    private val linksFromThePanel = held is BookBeingRead.InHand || held is BookBeingRead.OnALectern || held is BookBeingRead.OnAStand ||
        held is BookBeingRead.OnSomethingCarried

    /** Which leaf the panel is on: a descriptive book's left, beside its writing, and a linking book's right. */
    private val panelPage = LecternBooks.panelPageOf(book) ?: BookPage.LEFT

    /** Which spread is open. Nought is the panel and the first page of writing. */
    private var spread = 0

    /** When this book was opened, which is what the panel's wait is measured against. */
    private val openedAt = System.nanoTime()

    /**
     * The writing, wrapped and cut into pages. Paginated once: the font is fixed, the column is fixed, and
     * doing it per frame would re-wrap the whole book sixty times a second.
     */
    private val pages: List<List<Line>> by lazy { paginate() }

    /** Asks for the Age as the screen opens, so the ring is already arriving by the first frame. */
    override fun init() {
        super.init()
        // Learned locally on this frame rather than after the server has rolled an Age (design §4.5). The
        // server still teaches authoritatively, and its payload adds nothing when it lands.
        KnownWords.readFrom(book.get(AgeComponents.BOOK_WORDS).orEmpty())
        LinkingPanel.ask(held)
        if (held is BookBeingRead.OnALectern) addTheLecternsButtons(held.pos)
        if (held is BookBeingRead.OnAStand) addTheStandsButtons(held)
        // Once, not on every `init`, which a resized window calls again and would open the book in hand again.
        if (held is BookBeingRead.InHand && !hasToldTheServerItIsOpen) {
            sendToServer(BookHeldOpen(held.hand))
            hasToldTheServerItIsOpen = true
        }
    }

    /** Whether the server has been told this book is open in its reader's hand, which draws it open there. */
    private var hasToldTheServerItIsOpen = false

    /**
     * Under a lectern's book, as under vanilla's: **Done**, **Take Book** and **Close Book**, the last telling the
     * shortcut that shuts it without opening it, in whatever keys the player has bound.
     */
    private fun addTheLecternsButtons(pos: BlockPos) {
        val row = LinearLayout.horizontal().spacing(BUTTON_GAP)
        Button.builder(CommonComponents.GUI_DONE) { onClose() }.width(BUTTON_WIDTH).build().also(row::addChild)
        Button.builder(Component.translatable(TAKE_BOOK)) { asked(pos, LecternBooks.Asked.TAKE) }
            .width(BUTTON_WIDTH).build().also(row::addChild)
        val shortcut = Component.translatable(CLOSE_BOOK_SHORTCUT, Component.keybind(SNEAK_KEY), Component.keybind(USE_KEY))
        Button.builder(Component.translatable(CLOSE_BOOK)) { asked(pos, LecternBooks.Asked.CLOSE) }
            .width(BUTTON_WIDTH).tooltip(Tooltip.create(shortcut)).build().also(row::addChild)
        row.arrangeElements()
        row.setPosition((width - row.width) / 2, (height + HEIGHT) / 2 + UNDER_THE_BOOK)
        row.visitWidgets(::addRenderableWidget)
    }

    /**
     * Under a book lying open on a stand of ours, as under a lectern's: **Done**, **Take Book**, and **Close Book** — or
     * on a book finder, **Send Back**, which shuts it and files it home.
     */
    private fun addTheStandsButtons(onAStand: BookBeingRead.OnAStand) {
        val row = LinearLayout.horizontal().spacing(BUTTON_GAP)
        Button.builder(CommonComponents.GUI_DONE) { onClose() }.width(BUTTON_WIDTH).build().also(row::addChild)
        Button.builder(Component.translatable(TAKE_BOOK)) { askedTheStand(onAStand, StandAsked.TAKE) }
            .width(BUTTON_WIDTH).build().also(row::addChild)
        val isAFinder = Minecraft.getInstance().level?.getBlockEntity(onAStand.pos) is BookFinderBlockEntity
        val (closes, shortcutKey) = if (isAFinder) SEND_BACK to SEND_BACK_SHORTCUT else CLOSE_BOOK to CLOSE_BOOK_SHORTCUT
        val shortcut = Component.translatable(shortcutKey, Component.keybind(SNEAK_KEY), Component.keybind(USE_KEY))
        Button.builder(Component.translatable(closes)) { askedTheStand(onAStand, StandAsked.CLOSE) }
            .width(BUTTON_WIDTH).tooltip(Tooltip.create(shortcut)).build().also(row::addChild)
        row.arrangeElements()
        row.setPosition((width - row.width) / 2, (height + HEIGHT) / 2 + UNDER_THE_BOOK)
        row.visitWidgets(::addRenderableWidget)
    }

    private fun askedTheStand(onAStand: BookBeingRead.OnAStand, asked: StandAsked) {
        sendToServer(BookStandAskPayload(onAStand.pos, onAStand.place, asked))
        onClose()
    }

    private fun asked(pos: BlockPos, asked: LecternBooks.Asked) {
        sendToServer(LecternBookPayload(pos, asked))
        onClose()
    }

    /** Whether the panel's spread is the one open, which is when this screen composes the panel's picture. */
    val isShowingItsPanel: Boolean get() = spread == 0

    /** The panel's tick while the screen is up: its camera's environment probe, and the wait for an answer. */
    override fun tick() {
        super.tick()
        LinkingPanel.tick()
    }

    /**
     * Gives a hand's ring back, on every way out rather than only the link path.
     *
     * A lectern's is handed back to [OpenBookPanels] instead, which keeps it while that lectern is still the one
     * to show, so closing the screen does not load the panel again from mist.
     */
    override fun removed() {
        super.removed()
        if (held is BookBeingRead.InHand && !handingTheLinkOver) LinkingPanel.release()
        if (hasToldTheServerItIsOpen) sendToServer(BookHeldOpen(null))
    }

    /** Set as the panel is clicked: the link's transit takes the panel over, and gives it back on arriving. */
    private var handingTheLinkOver = false

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, a)
        val left = (width - WIDTH) / 2
        val top = (height - HEIGHT) / 2

        ParchmentSurface.draw(graphics, Rect(left, top, WIDTH, HEIGHT))
        // The spine, so it reads as two pages rather than one sheet.
        graphics.fill(left + WIDTH / 2 - 1, top + 1, left + WIDTH / 2 + 1, top + HEIGHT - 1, ParchmentSurface.EDGE)

        if (spread == 0) {
            drawPanel(graphics, left, top, mouseX, mouseY)
            // A linking book's panel has the right leaf to itself and nothing faces it: the book is a door to
            // a place, and has no words to show (design §7.8.2).
            if (panelPage == BookPage.LEFT) {
                for ((index, line) in titleLines.withIndex()) {
                    scaled(graphics, left + RIGHT_COLUMN_X, top + TITLE_Y + index * titleLineHeight(), TITLE_SCALE) {
                        graphics.text(font, line, 0, 0, ParchmentSurface.INK, false)
                    }
                }
            }
        } else {
            drawPage(graphics, left + LEFT_COLUMN_X, top, leftPageOf(spread))
        }
        drawPage(graphics, left + RIGHT_COLUMN_X, top, rightPageOf(spread))
        drawTurningCorners(graphics, left, top, mouseX, mouseY)
    }

    /**
     * The panel: one blit of its finished picture, frame and all — the picture a lectern's book shows too
     * (design §7.8.2) — and what a wait adds to it, and a pointer where clicking it links.
     */
    private fun drawPanel(graphics: GuiGraphicsExtractor, left: Int, top: Int, mouseX: Int, mouseY: Int) {
        val x = left + panelAcrossTheBook()
        val y = top + PANEL_Y
        val picture = PanelComposite.composeLive(LinkingPanel.source, Minecraft.getInstance().deltaTracker)
        val frame = PanelPicture.FRAME_WIDTH
        // V backwards: a render target's origin is at its bottom.
        graphics.blit(
            picture,
            PanelTarget.sampler(),
            x - frame,
            y - frame,
            x + PanelPicture.WIDTH + frame,
            y + PanelPicture.HEIGHT + frame,
            0.0f,
            1.0f,
            1.0f,
            0.0f,
        )
        if (linksFromThePanel && overPanel(mouseX.toDouble(), mouseY.toDouble())) {
            graphics.fill(x, y, x + PanelPicture.WIDTH, y + PanelPicture.HEIGHT, PANEL_LIT)
        }
        drawWaiting(graphics, x, y)
    }

    /**
     * A thread of movement under the panel while there is still nothing in it.
     *
     * Not diegetic, and a deliberate exception: a black rectangle says nothing about whether it is coming.
     * It stays an exception by being scarce — nothing at all for the first [BEFORE_SAYING_SO_NANOS], which
     * an Age whose footing is near its origin never exceeds, and gone the instant a chunk is drawn.
     *
     * It travels rather than fills because the client has nothing to fill it with: until the server sends
     * the level payload it does not know the Age exists, let alone how far along it is.
     */
    private fun drawWaiting(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        if (!LinkingPanel.isWaiting) return
        val waited = System.nanoTime() - openedAt
        if (waited < BEFORE_SAYING_SO_NANOS) return

        // Along the panel's own bottom border, which is the track: a picture with something moving in its
        // frame rather than a picture with a bar under it.
        val along = y + PanelPicture.HEIGHT
        val throughSweep = ((waited % SWEEP_NANOS).toDouble() / SWEEP_NANOS).toFloat()
        // Back and forth, so the mark never jumps from one end of the border to the other.
        val alongTheTrack = if (throughSweep < 0.5f) throughSweep * 2 else (1.0f - throughSweep) * 2
        val from = x + ((PanelPicture.WIDTH - WAITING_MARK) * alongTheTrack).toInt()
        graphics.fill(from, along, from + WAITING_MARK, along + WAITING_HEIGHT, WAITING_INK)
    }

    /** One page of writing, or nothing where the book has no such page. */
    private fun drawPage(graphics: GuiGraphicsExtractor, x: Int, top: Int, at: Int) {
        val page = pages.getOrNull(at) ?: return
        var y = top + writingBeginsOn(at)
        for (line in page) {
            line.draw(graphics, x, y)
            y += line.height
        }
    }

    /**
     * The outer corner of a page there is somewhere to turn to, lit under the pointer.
     *
     * A corner rather than the whole page: the page is what you click, but lighting all of it under the
     * writing reads as a selection rather than as a page about to lift.
     */
    private fun drawTurningCorners(graphics: GuiGraphicsExtractor, left: Int, top: Int, mouseX: Int, mouseY: Int) {
        val bottom = top + HEIGHT - 1
        if (canTurnForward() && overRightPage(mouseX.toDouble(), mouseY.toDouble())) {
            val right = left + WIDTH - 1
            graphics.fill(right - TURNING_CORNER, bottom - TURNING_CORNER, right, bottom, PANEL_LIT)
        }
        if (spread > 0 && overLeftPage(mouseX.toDouble(), mouseY.toDouble())) {
            graphics.fill(left + 1, bottom - TURNING_CORNER, left + 1 + TURNING_CORNER, bottom, PANEL_LIT)
        }
    }

    /**
     * The book cut into pages: its pages as laid, glossed word for word, and then what they say in English,
     * starting on a page of its own.
     */
    private fun paginate(): List<List<Line>> {
        // A linking book's right leaf is its panel's, and it has no writing to turn to.
        if (panelPage == BookPage.RIGHT) return emptyList()
        val glossed = pagesOf(glossedLines(), firstPage = 0)
        return glossed + pagesOf(proseLines(), firstPage = glossed.size)
    }

    /** [lines] cut into pages, the first of them being page [firstPage] of the book. */
    private fun pagesOf(lines: List<Line>, firstPage: Int): List<List<Line>> {
        val cut = mutableListOf<List<Line>>()
        var page = mutableListOf<Line>()
        var used = 0
        for (line in lines) {
            if (page.isNotEmpty() && used + line.height > roomOn(firstPage + cut.size)) {
                cut += page
                page = mutableListOf()
                used = 0
            }
            page += line
            used += line.height
        }
        if (page.isNotEmpty()) cut += page
        return cut
    }

    /**
     * The pages the writer laid, in their order, each set over its reading.
     *
     * A line is a run of columns rather than a run of text, so a page break can only fall between columns.
     */
    private fun glossedLines(): List<Line> {
        val lines = mutableListOf<Line>()
        var line = mutableListOf<Column>()
        var used = 0
        for (column in book.get(AgeComponents.BOOK_WORDS).orEmpty().flatMap(::columnsOf)) {
            if (line.isNotEmpty() && used + column.width > COLUMN_WIDTH) {
                lines += GlossedLine(line)
                line = mutableListOf()
                used = 0
            }
            line += column
            used += column.width
        }
        if (line.isNotEmpty()) lines += GlossedLine(line)
        return lines
    }

    /**
     * One page, **broken into a column per part**: `polished_deepslate` is two words wearing one name, and
     * setting it whole would put "Polished Deepslate" under a script that plainly has two pieces. Where the
     * two sides do not divide alike — an authored name need not follow its id — the word is set whole. A word the
     * server no longer has keeps its script over an unintelligible gloss, and a retired one reads as what it became.
     */
    private fun columnsOf(written: Identifier): List<Column> {
        if (KnownWords.isGone(written)) return listOf(Column(KnownWords.scriptText(written), UNINTELLIGIBLE))
        val word = KnownWords.currentIdOf(written)
        val script = KnownWords.scriptParts(word.path)
        val reading = WordNames.readable(word)
        val readParts = reading.string.split(' ').filter { it.isNotBlank() }
        if (script.isEmpty() || script.size != readParts.size) {
            return listOf(Column(KnownWords.scriptText(word), reading))
        }
        return script.indices.map { Column(script[it], Component.literal(readParts[it])) }
    }

    /** What the book says, written in this client's language and wrapped to the writing column. */
    private fun proseLines(): List<Line> {
        val clauses = book.get(AgeComponents.BOOK_READING).orEmpty()
        val prose = ReadoutWriting.sentencesOf(clauses).joinToString(" ")
        if (prose.isEmpty()) return emptyList()
        return font.split(Component.literal(prose), (COLUMN_WIDTH / PROSE_SCALE).toInt()).map(::ProseLine)
    }

    private fun scriptHeight(): Int = (font.lineHeight * SCRIPT_SCALE).toInt() + 1

    /** The Age's name wrapped to the writing column, so a long one runs onto a second line rather than off the leaf. */
    private val titleLines: List<FormattedCharSequence> by lazy {
        font.split(book.hoverName, (COLUMN_WIDTH / TITLE_SCALE).toInt())
    }

    private fun titleLineHeight(): Int = (font.lineHeight * TITLE_SCALE).toInt()

    /** Where writing starts down a page — the first one begins under the title, however many lines it took. */
    private fun writingBeginsOn(page: Int): Int =
        if (page == 0) TITLE_Y + titleLines.size * titleLineHeight() + UNDER_THE_TITLE else TOP_MARGIN

    private fun roomOn(page: Int): Int = HEIGHT - writingBeginsOn(page) - BOTTOM_MARGIN

    /** Which page of writing sits where, given a spread. The first spread's left leaf is the panel. */
    private fun leftPageOf(spread: Int): Int = 2 * spread - 1

    private fun rightPageOf(spread: Int): Int = 2 * spread

    private fun canTurnForward(): Boolean = leftPageOf(spread + 1) <= pages.lastIndex

    /** One line of a page, which draws itself and says how much of the page it takes. */
    private sealed interface Line {
        val height: Int

        fun draw(graphics: GuiGraphicsExtractor, x: Int, y: Int)
    }

    /** A run of columns that fits the writing column, set as script over reading. */
    private inner class GlossedLine(private val words: List<Column>) : Line {
        override val height: Int = scriptHeight() + (font.lineHeight * READING_SCALE).toInt() + LINE_GAP

        override fun draw(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
            var column = x
            for (word in words) {
                scaled(graphics, column, y, SCRIPT_SCALE) {
                    graphics.text(font, word.script, 0, 0, ParchmentSurface.INK, false)
                }
                scaled(graphics, column, y + scriptHeight(), READING_SCALE) {
                    graphics.text(font, word.reading, 0, 0, ParchmentSurface.FAINT_INK, false)
                }
                column += word.width
            }
        }
    }

    /** A line of the English, with no script over it. */
    private inner class ProseLine(private val text: FormattedCharSequence) : Line {
        override val height: Int = (font.lineHeight * PROSE_SCALE).toInt() + PROSE_LEADING

        override fun draw(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
            scaled(graphics, x, y, PROSE_SCALE) {
                graphics.text(font, text, 0, 0, ParchmentSurface.INK, false)
            }
        }
    }

    /**
     * One column: a word as the script sets it, over what it says.
     *
     * [width] is the wider of the two at their own scales, so the pair occupies a column of its own and the
     * next starts clear of it — which is what keeps a reading under the word it belongs to rather than
     * under whatever happens to be above it.
     */
    private inner class Column(val script: Component, val reading: Component) {
        val width: Int = maxOf(
            (font.width(script) * SCRIPT_SCALE).toInt(),
            (font.width(reading) * READING_SCALE).toInt(),
        ) + COLUMN_GAP
    }

    /** Draws [body] at [scale] with the origin moved to ([x], [y]), since text is placed by its corner. */
    private fun scaled(graphics: GuiGraphicsExtractor, x: Int, y: Int, scale: Float, body: () -> Unit) {
        graphics.pose().pushMatrix()
        graphics.pose().translate(x.toFloat(), y.toFloat())
        graphics.pose().scale(scale, scale)
        body()
        graphics.pose().popMatrix()
    }

    /** Anywhere on the open book, spine and edges included — so what is *not* this is the world behind it. */
    private fun overTheBook(mouseX: Double, mouseY: Double): Boolean {
        val left = (width - WIDTH) / 2
        val top = (height - HEIGHT) / 2
        return mouseX >= left && mouseX <= left + WIDTH && mouseY >= top && mouseY <= top + HEIGHT
    }

    /** How far across the book the panel begins: [PANEL_X] into whichever leaf it is on. */
    private fun panelAcrossTheBook(): Int = PANEL_X + if (panelPage == BookPage.RIGHT) WIDTH / 2 else 0

    private fun overPanel(mouseX: Double, mouseY: Double): Boolean {
        val panel = panelOnScreen()
        return mouseX >= panel.x && mouseX <= panel.right && mouseY >= panel.y && mouseY <= panel.bottom
    }

    /** Where the panel's picture is on screen, inside its frame. */
    private fun panelOnScreen(): Rect = Rect(
        (width - WIDTH) / 2 + panelAcrossTheBook(),
        (height - HEIGHT) / 2 + PANEL_Y,
        PanelPicture.WIDTH,
        PanelPicture.HEIGHT,
    )

    private fun overLeftPage(mouseX: Double, mouseY: Double): Boolean =
        overLeaf(mouseX, mouseY, from = 1, to = WIDTH / 2 - 1)

    private fun overRightPage(mouseX: Double, mouseY: Double): Boolean =
        overLeaf(mouseX, mouseY, from = WIDTH / 2 + 1, to = WIDTH - 1)

    private fun overLeaf(mouseX: Double, mouseY: Double, from: Int, to: Int): Boolean {
        val left = (width - WIDTH) / 2
        val top = (height - HEIGHT) / 2
        val withinTheLeaf = mouseX >= left + from && mouseX <= left + to
        return withinTheLeaf && mouseY >= top + 1 && mouseY <= top + HEIGHT - 1
    }

    /**
     * **The panel is the only thing that links**, and it is asked first: a click that turned a page instead
     * would be a click that failed to strand you, but one that linked instead of turning is a book spent.
     */
    override fun mouseClicked(event: net.minecraft.client.input.MouseButtonEvent, doubleClick: Boolean): Boolean {
        // **Right-click shuts the book, wherever it lands.** The book was opened with a right-click and
        // closing it the same way is what a hand does; escape alone left the only way out on the keyboard.
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
            onClose()
            return true
        }
        // A lectern's buttons stand under the book, so they are asked before a click off it shuts the screen.
        if (children().any { it.isMouseOver(event.x, event.y) }) return super.mouseClicked(event, doubleClick)
        // **And so does clicking off the book**, which is what a screen with a small object in the middle
        // of it reads as. Everything inside is a page, the panel or the spine, and each is handled below.
        if (!overTheBook(event.x, event.y)) {
            onClose()
            return true
        }
        val clickedThePanel = spread == 0 && overPanel(event.x, event.y)
        if (clickedThePanel && linksFromThePanel) {
            sendToServer(if (held is BookBeingRead.InHand) LinkRequest(held.hand) else LinkFromAnOpenBook(held))
            handingTheLinkOver = true
            LinkTransitOpener.begin(held)
            return true
        }
        if (canTurnForward() && overRightPage(event.x, event.y)) {
            spread++
            return true
        }
        if (spread > 0 && overLeftPage(event.x, event.y)) {
            spread--
            return true
        }
        return super.mouseClicked(event, doubleClick)
    }

    override fun isPauseScreen(): Boolean = false

    private companion object {
        /** The gloss under a word the server no longer has: the script is still on the page, and means nothing. */
        val UNINTELLIGIBLE: Component =
            Component.translatable("book.agesandtheart.unintelligible_word").withStyle(ChatFormatting.UNDERLINE)

        const val WIDTH = 256
        const val HEIGHT = 180

        const val BUTTON_WIDTH = 80
        const val BUTTON_GAP = 4

        /** How far under the book the lectern's buttons stand. */
        const val UNDER_THE_BOOK = 6

        /** Vanilla's own "Take Book", which its lectern screen says. */
        const val TAKE_BOOK = "lectern.take_book"
        const val SEND_BACK = "book.agesandtheart.send_back"
        const val SEND_BACK_SHORTCUT = "book.agesandtheart.send_back.shortcut"
        const val CLOSE_BOOK = "book.agesandtheart.close_book"
        const val CLOSE_BOOK_SHORTCUT = "book.agesandtheart.close_book.shortcut"
        const val SNEAK_KEY = "key.sneak"
        const val USE_KEY = "key.use"

        /** Centred on the leaf, which the writing columns are not: they carry a book's wider outer margin. */
        const val PANEL_X = (WIDTH / 2 - PanelPicture.WIDTH) / 2
        const val PANEL_Y = 30

        /** Where each leaf's writing column begins, clear of the spine and the outer edge. */
        const val LEFT_COLUMN_X = 18
        const val RIGHT_COLUMN_X = 140

        const val TITLE_Y = 16

        /** The space between the title's last line and the writing under it. */
        const val UNDER_THE_TITLE = 8
        const val TOP_MARGIN = 16
        const val BOTTOM_MARGIN = 14

        /** The writing column itself. */
        const val COLUMN_WIDTH = WIDTH / 2 - 30

        /** The corner that lights when a page has somewhere to turn to. */
        const val TURNING_CORNER = 14

        /** Title, script, reading — each a step down, so the hierarchy is the size. */
        const val TITLE_SCALE = 1.15f
        const val SCRIPT_SCALE = 0.9f
        const val READING_SCALE = 0.7f

        /** The English at the back, a step up from a gloss's reading since it is read on its own. */
        const val PROSE_SCALE = 0.8f

        /** Between one glossed line and the next, so a pair reads as a pair. */
        const val LINE_GAP = 5

        /** Between one line of the English and the next. */
        const val PROSE_LEADING = 2

        /** Clear space after a column, so two of them do not read as one word. */
        const val COLUMN_GAP = 4

        val PANEL_LIT = 0x18FFFFFF

        /** How long a panel may be empty before it admits to it. */
        const val BEFORE_SAYING_SO_NANOS = 2_000_000_000L

        /** One pass of the mark along the track. */
        const val SWEEP_NANOS = 1_600_000_000L

        const val WAITING_HEIGHT = 2
        const val WAITING_MARK = 22

        /** Read against [ParchmentSurface.EDGE], which it travels along. */
        val WAITING_INK = 0xAA2B2118.toInt()
    }
}
