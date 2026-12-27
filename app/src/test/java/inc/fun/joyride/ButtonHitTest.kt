package inc.`fun`.joyride.skydive

import org.junit.Assert.assertEquals
import org.junit.Test

class ButtonHitTest {
    private class Node(
        override val clickable: Boolean = false,
        override val blocked: Boolean = false,
        override val order: Int = 0,
        val accepted: Boolean = true,
        val children: List<Node?> = emptyList()
    ) : HitNode {
        var calls = 0
        override val childCount get() = children.size
        override fun childAtPoint(index: Int) = children[index]
        override fun click(): Boolean { calls++; return accepted }
    }

    @Test fun playStoreMenuLabelClicksParentOnce() {
        val row = Node(clickable = true, children = listOf(Node(children = listOf(Node()))))
        val card = Node(clickable = true, children = listOf(null, row, null))
        assertEquals(ButtonHit.Clicked, clickAtPoint(card))
        assertEquals(1, row.calls)
        assertEquals(0, card.calls)
    }

    @Test fun canvasAllowsCoordinateTap() {
        assertEquals(ButtonHit.Missing, clickAtPoint(Node(children = listOf(null, Node()))))
    }

    @Test fun failedActionMustNotBecomeAnotherTap() {
        val row = Node(clickable = true, accepted = false)
        assertEquals(ButtonHit.Rejected, clickAtPoint(row))
        assertEquals(1, row.calls)
    }

    @Test fun protectedChildBlocksAncestor() {
        val row = Node(clickable = true, children = listOf(Node(blocked = true)))
        assertEquals(ButtonHit.Rejected, clickAtPoint(row))
        assertEquals(0, row.calls)
    }

    @Test fun overlappingViewsUseFrontmost() {
        val top = Node(clickable = true, order = 2)
        val bottom = Node(clickable = true, order = 1)
        assertEquals(ButtonHit.Clicked, clickAtPoint(Node(children = listOf(top, bottom))))
        assertEquals(1, top.calls)
        assertEquals(0, bottom.calls)
    }

    @Test fun oversizedTreeNeverClicksPartialMatch() {
        val root = Node(clickable = true, children = List(400) { null })
        assertEquals(ButtonHit.Rejected, clickAtPoint(root))
        assertEquals(0, root.calls)
    }

    @Test fun diagnosticDistinguishesMissingFromBlocked() {
        val events = mutableListOf<String>()
        assertEquals(ButtonHit.Missing, clickAtPoint(Node()) { events.add(it) })
        assertEquals(ButtonHit.Rejected, clickAtPoint(Node(blocked = true)) { events.add(it) })
        assertEquals(listOf("no_actionable_node depth=0", "blocked_node depth=0"), events)
    }

    @Test fun diagnosticIdentifiesParentWithoutRepeatingClick() {
        val events = mutableListOf<String>()
        val row = Node(clickable = true, children = listOf(Node()))
        assertEquals(ButtonHit.Clicked, clickAtPoint(Node(children = listOf(row))) { events.add(it) })
        assertEquals(listOf("candidate depth=1"), events)
        assertEquals(1, row.calls)
    }
}
