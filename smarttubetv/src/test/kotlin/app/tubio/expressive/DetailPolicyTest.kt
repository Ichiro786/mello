package app.tubio.expressive

import org.junit.Test

class DetailPolicyTest {
    @Test fun actionPrecedencePreservesPlaybackAndMusic() {
        fun route(
            play: Boolean = false, badge: Boolean = false, creator: Boolean = false,
            uploads: Boolean = false, playlist: Boolean = false, nested: Boolean = false,
            music: Boolean = false, reload: Boolean = false,
        ) = detailTarget(play, badge, creator, uploads, playlist, nested, music, reload)
        check(route(play = true, creator = true, playlist = true) == DetailTarget.Delegate)
        check(route(play = true, badge = true, playlist = true) == DetailTarget.Uploads)
        check(route(play = true, badge = true, playlist = true, creator = true) == DetailTarget.Channel)
        check(route(uploads = true, nested = true) == DetailTarget.Channel)
        check(route(nested = true) == DetailTarget.Uploads)
        check(route(creator = true) == DetailTarget.Channel)
        check(route(playlist = true, music = true) == DetailTarget.Delegate)
        check(route(reload = true) == DetailTarget.Uploads)
        check(route() == DetailTarget.Delegate)
    }

    @Test fun allUploadTransportBranches() {
        check(detailLoad(true, true, true, true) == DetailLoad.Loaded)
        check(detailLoad(false, true, false, true) == DetailLoad.Item)
        check(detailLoad(false, false, true, true) == DetailLoad.Item)
        check(detailLoad(false, false, false, true) == DetailLoad.Reload)
        check(detailLoad(false, false, false, false) == DetailLoad.Metadata)
    }

    @Test fun lateCallbackFromAAfterBackCannotTouchB() {
        data class Visit(val name: String)
        var valid = true
        val first = Visit("same playlist")
        val second = Visit("same playlist")
        val disposed = ArrayList<Visit>()
        lateinit var stack: DetailTrail<Visit>
        stack = DetailTrail({ valid }) {
            check(!stack.contains(it))
            disposed.add(it)
        }
        check(stack.push(null, first))
        check(stack.pop(first))
        check(stack.push(null, second))
        check(!stack.contains(first) && stack.contains(second))
        check(!stack.pop(first) && stack.active(second))
        check(disposed.single() === first)
        valid = false
        check(!stack.active(second) && !stack.contains(second))
        stack.close()
        stack.close()
        check(disposed.size == 2 && disposed[1] === second)
        valid = true
        check(!stack.push(null, Visit("new account")))
    }

    @Test fun continuationItemSurvivesWatchThenOriginalCardSurvivesBack() {
        class Visit(val cards: MutableList<Any>, var focus: DetailCursor)
        val parent = Visit(MutableList(9) { Any() }, DetailCursor(0, 6))
        val source = parent.cards[6]
        val child = Visit(MutableList(12) { Any() }, DetailCursor(0, 11))
        val visits = DetailTrail<Visit>({ true }) {}
        check(visits.push(null, parent))
        check(visits.push(parent, child))
        val counts = listOf(13) // the tail is the load-more cell
        child.focus = child.focus.move(DetailDirection.Down, 3, counts, 4)
        check(child.focus.cell == 12)
        val continuation = Any()
        child.cards.add(continuation)
        // Watch owns an Activity, not a third visit.
        child.cards.add(Any())
        val afterWatch = requireNotNull(visits.current)
        check(afterWatch.cards[afterWatch.focus.cell] === continuation)
        check(visits.pop(afterWatch))
        check(visits.current === parent && parent.cards[parent.focus.cell] === source)
        check(visits.pop(parent) && visits.current == null)
    }

    @Test fun gridEdgesHeaderAndShortShelfClamp() {
        val short = listOf(9)
        val cell = DetailCursor(0, 7)
        check(cell.move(DetailDirection.Right, 2, short, 4) == cell)
        check(cell.move(DetailDirection.Down, 2, short, 4) == DetailCursor(0, 8))
        check(DetailCursor(0, 8).move(DetailDirection.Left, 2, short, 4) == DetailCursor(0, 8))
        val card = DetailCursor(0, 2)
        val head = card.move(DetailDirection.Up, 2, short, 4)
        check(head == DetailCursor())
        check(head.move(DetailDirection.Down, 2, short, 4, card) == card)
        check(cell.move(DetailDirection.Down, 2, listOf(9, 0, 2), 0) == DetailCursor(2, 1))
        check(DetailCursor(0, 2).clamp(1, listOf(2)) == DetailCursor(0, 1))
        check(DetailCursor().move(DetailDirection.Down, 1, emptyList(), 4) == DetailCursor())
    }

    @Test fun cursorRetryAndLoopGuardsArePerShelf() {
        val first = DetailPages()
        val second = DetailPages()
        first.advance("a")
        second.advance("a")
        check(first.start() && !first.start())
        check(second.start())
        first.fail()
        check(first.failed && first.next == "a" && first.start())
        first.advance("b")
        check(first.start())
        first.advance("a")
        check(first.next == null && !first.start())
        check(second.loading && second.next == "a")
        second.advance(" ")
        check(second.next == null && !second.start())
    }
}
