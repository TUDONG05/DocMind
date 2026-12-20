package com.example.docmind.view.source

import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.*
import org.junit.Test

class ChatTextFormattingTest {
    @Test fun formatsMultipleBoldTermsAndPreservesVietnameseAndEmoji() {
        val result = boldChatText("- **string**: Chuỗi ký tự [1].\n- **Việt Nam 👩‍💻**: Nội dung.")
        assertEquals("- string: Chuỗi ký tự [1].\n- Việt Nam 👩‍💻: Nội dung.", result.text)
        assertEquals(listOf("string", "Việt Nam 👩‍💻"), result.spanStyles.map {
            assertEquals(FontWeight.Bold, it.item.fontWeight)
            result.text.substring(it.start, it.end)
        })
    }

    @Test fun supportsSingleCharacterAndMultilineBold() {
        val result = boldChatText("**A** và **hai\ndòng**")
        assertEquals("A và hai\ndòng", result.text)
        assertEquals(2, result.spanStyles.size)
    }

    @Test fun keepsUnmatchedAndWhitespaceOnlyMarkersLiteral() {
        for (content in listOf("**chưa đóng", "chưa mở**", "** **", "****", "plain text")) {
            val result = boldChatText(content)
            assertEquals(content, result.text)
            assertTrue(result.spanStyles.isEmpty())
        }
    }

    @Test fun doesNotInterpretCodeOrEscapedStarsAsBold() {
        val content = "`**literal**` và ```\n**code**\n``` và \\*\\*escaped\\*\\*"
        val result = boldChatText(content)
        assertEquals(content, result.text)
        assertTrue(result.spanStyles.isEmpty())
    }

    @Test fun validBoldStillWorksAfterCodeAndEscapedStars() {
        val result = boldChatText("`**code**` \\* **đậm** [1]")
        assertEquals("`**code**` \\* đậm [1]", result.text)
        assertEquals("đậm", result.spanStyles.single().let { result.text.substring(it.start, it.end) })
    }
}
