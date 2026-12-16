package com.tavern.app.console.pages

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which extension a run writes to, and which second run is therefore refused.
 *
 * Two installs of different extensions are two tasks; two runs that would unpack into the same
 * extension folder are one task too many. The key is what tells them apart, so it is pinned here
 * rather than left to the page that happens to start the work.
 */
class ExtensionTaskKeyTest {

    @Test
    fun aRepositoryAddressKeysTheRunByItsRepositoryName() {
        assertEquals("prompt-template", extensionTaskKey("https://github.com/owner/Prompt-Template", "whatever"))
        assertEquals("prompt-template", extensionTaskKey("https://github.com/owner/Prompt-Template.git", "other"))
        // The short name is what is written under third-party/, whatever the display label says.
        assertEquals("st-helper", extensionTaskKey("https://github.com/owner/ST-Helper", "酒馆助手"))
    }

    @Test
    fun aDirectArchiveKeysTheRunByItsFileOrDisplayName() {
        assertEquals("my-ext", extensionTaskKey("https://example.invalid/files/My-Ext.zip", "My-Ext.zip"))
        assertEquals("extra-zip", extensionTaskKey("content://doc/1", "Extra-Zip.zip"))
        assertEquals("甲扩展", extensionTaskKey("content://doc/2", "甲扩展.zip"))
    }

    @Test
    fun theSameExtensionTwiceIsRefusedAndAnotherExtensionIsNot() {
        val running = listOf(
            extensionTaskKey("https://github.com/owner/Prompt-Template", "Prompt-Template"),
            extensionTaskKey("content://doc/9", "Other.zip"),
        )
        // Same repository under different casing and a different label is still the same folder.
        assertTrue(extensionTaskBusy(running, extensionTaskKey("https://github.com/owner/prompt-template", "x")))
        assertTrue(extensionTaskBusy(running, "prompt-template"))
        assertTrue(extensionTaskBusy(running, extensionTaskKey("content://doc/1", "Other.zip")))
        // A different extension runs beside them.
        assertFalse(extensionTaskBusy(running, extensionTaskKey("content://doc/2", "Third.zip")))
        assertFalse(extensionTaskBusy(running, extensionTaskKey("https://github.com/owner/Other-Plugin", "Other-Plugin")))
    }

    @Test
    fun nothingIsBlockedWhileNoRunIsInFlight() {
        assertFalse(extensionTaskBusy(emptyList(), "prompt-template"))
    }

    @Test
    fun everySupportedHostKeysAnAddressByItsRepositoryName() {
        // GitHub, GitLab and Gitee all install into third-party/<repo short name>.
        assertEquals("my-plugin", extensionTaskKey("https://github.com/owner/My-Plugin", "anything"))
        assertEquals("my-plugin", extensionTaskKey("https://gitlab.com/owner/My-Plugin", "anything"))
        assertEquals("my-plugin", extensionTaskKey("https://gitee.com/owner/My-Plugin", "anything"))
    }

    @Test
    fun suffixesCasingAndTrailingSlashesAllLandOnTheSameKey() {
        val keys = listOf(
            "https://github.com/owner/My-Plugin",
            "https://github.com/owner/My-Plugin.git",
            "https://github.com/owner/my-plugin/",
            "https://gitlab.com/owner/My-Plugin.git",
            "https://gitee.com/owner/my-plugin/",
        ).map { extensionTaskKey(it, "unrelated") }.toSet()
        assertEquals(setOf("my-plugin"), keys)
    }

    @Test
    fun anInstallAndItsUpdateAgreeOnTheKeyWhateverNameEachCarries() {
        // The install only has the address; the update also passes the manifest's display name.
        val installKey = extensionTaskKey("https://gitlab.com/owner/My-Plugin", "My-Plugin")
        val updateKey = extensionTaskKey("https://gitlab.com/owner/My-Plugin", "酒馆助手")
        assertEquals(installKey, updateKey)
        val giteeInstall = extensionTaskKey("https://gitee.com/owner/My-Plugin", "My-Plugin")
        val giteeUpdate = extensionTaskKey("https://gitee.com/owner/My-Plugin.git", "酒馆助手")
        assertEquals(giteeInstall, giteeUpdate)
        // Same extension twice from two hosts still counts as busy for the second start.
        assertTrue(extensionTaskBusy(listOf(installKey), updateKey))
    }

    @Test
    fun differentExtensionsAndDifferentHostsAreNotBlockedByEachOther() {
        val a = extensionTaskKey("https://gitlab.com/owner/My-Plugin", "My-Plugin")
        val b = extensionTaskKey("https://gitlab.com/owner/Other-Plugin", "Other-Plugin")
        val giteeSameName = extensionTaskKey("https://gitee.com/owner/My-Plugin", "My-Plugin")
        assertFalse(extensionTaskBusy(listOf(a), b))
        assertTrue(extensionTaskBusy(listOf(a), giteeSameName))
    }

    @Test
    fun aDirectLinkOrPickedFileFallsBackToItsFileName() {
        assertEquals("t06-ext-a", extensionTaskKey("http://127.0.0.1:18080/t06-ext-a.zip", "t06-ext-a.zip"))
        assertEquals("t06-ext-a", extensionTaskKey("content://doc/1", "t06-ext-a.zip"))
        assertEquals("甲扩展", extensionTaskKey("content://doc/2", "甲扩展.zip"))
        // A repository page is not a direct link: its key comes from the repository, not the name.
        assertEquals("my-plugin", extensionTaskKey("https://github.com/owner/My-Plugin", "My-Plugin"))
        // A direct link keeps its archive name even when an update passes the manifest name.
        assertEquals("t06-ext-a", extensionTaskKey("http://127.0.0.1:18080/t06-ext-a.zip", "酒馆助手"))
        assertEquals(
            extensionTaskKey("http://127.0.0.1:18080/t06-ext-a.zip", "t06-ext-a.zip"),
            extensionTaskKey("http://127.0.0.1:18080/t06-ext-a.zip", "酒馆助手"),
        )
    }
}
