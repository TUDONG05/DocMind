package com.example.docmind.model.repository

import org.junit.Assert.*
import org.junit.Test

class ConversationTitleTest {
    @Test fun recognizesOnlyEmptyAndLocalizedDefaultTitles() {
        listOf(null, "", " \t\n", "Cuộc trò chuyện mới", "New conversation",
            "\u00a0Cuộc  trò\nchuyện mới\u2003").forEach {
            assertTrue(ConversationTitle.isDefault(it))
        }
        listOf("My notes", "new conversation", "Cuộc trò chuyện mới về Kotlin").forEach {
            assertFalse(ConversationTitle.isDefault(it))
        }
    }

    @Test fun collapsesUnicodeWhitespaceWithoutChangingMeaning() {
        assertEquals("Tóm tắt tài liệu 📚 giúp tôi", ConversationTitle.fromFirstQuestion(
            "\t Tóm\u00a0tắt\n tài\u2003liệu\u202f📚\u0085giúp\r\n tôi  "
        ))
        assertEquals("Học Kotlin", ConversationTitle.fromFirstQuestion("Học Kotlin"))
    }

    @Test fun retainsEightyUnitsAndAddsEllipsisOnlyWhenTruncated() {
        assertEquals("a".repeat(80), ConversationTitle.fromFirstQuestion("a".repeat(80)))
        val title = ConversationTitle.fromFirstQuestion("a".repeat(81))
        assertEquals("a".repeat(79) + "…", title)
        assertEquals(80, title.length)
    }

    @Test fun neverSplitsEmojiAtTheTruncationBoundary() {
        val crossingBoundary = ConversationTitle.fromFirstQuestion("a".repeat(78) + "📚" + "b".repeat(20))
        assertEquals("a".repeat(78) + "…", crossingBoundary)
        assertFalse(crossingBoundary.any { it.isSurrogate() })
        val completeEmoji = ConversationTitle.fromFirstQuestion("a".repeat(77) + "📚" + "b".repeat(20))
        assertEquals("a".repeat(77) + "📚…", completeEmoji)
        assertEquals(80, completeEmoji.length)
    }
}
