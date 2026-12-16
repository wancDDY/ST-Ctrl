package com.tavern.app.console

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import com.tavern.app.console.pages.serviceAddressIssue

class ServiceAddressTest {
    @Test
    fun aCompleteAddressAndAnEmbeddingModelPass() {
        assertNull(serviceAddressIssue("https://api.openai.com/v1", "text-embedding-3-small"))
        assertNull(serviceAddressIssue("http://192.168.1.9:11434/v1", "bge-m3"))
    }

    @Test
    fun aHalfFilledRowIsNotReportedAsWrong() {
        assertNull(serviceAddressIssue("", "text-embedding-3-small"))
        assertNull(serviceAddressIssue("https://api.openai.com/v1", ""))
    }

    @Test
    fun theThreeUsualMistakesEachNameTheirFix() {
        assertEquals(
            "去掉地址末尾的斜杠",
            serviceAddressIssue("https://api.openai.com/v1/", "text-embedding-3-small"),
        )
        assertEquals(
            "地址通常以 /v1 结尾",
            serviceAddressIssue("https://api.openai.com", "text-embedding-3-small"),
        )
        assertEquals(
            "地址以 http:// 或 https:// 开头",
            serviceAddressIssue("api.openai.com/v1", "text-embedding-3-small"),
        )
    }

    @Test
    fun aChatModelInTheEmbeddingFieldIsCalledOut() {
        assertEquals(
            "这里填向量模型，不是聊天模型，如 text-embedding-3-small",
            serviceAddressIssue("https://api.openai.com/v1", "gpt-4o-mini"),
        )
        // A name carrying both words is left alone: guessing wrong here would block a working setup.
        assertNull(serviceAddressIssue("https://api.deepseek.com/v1", "embed-chat-lite"))
    }
}
