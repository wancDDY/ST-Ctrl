package com.tavern.app.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A core package this project packed already carries the patches of its own build. The notice line
 * is how the applier tells that apart from a broken archive: re-applying the current manifest on
 * top of a different generation produced both a missing anchor and a duplicated declaration.
 */
class CoreAcceptanceTest {

    @Test
    fun `a file this project already rewrote is recognised`() {
        assertTrue(
            packageAlreadyPatched(
                "// Modified by ST-Ctrl for Android. Upstream: SillyTavern (AGPL-3.0).\n" +
                    "import crypto from 'node:crypto';",
            ),
        )
        assertFalse(packageAlreadyPatched("import crypto from 'node:crypto';"))
    }

    @Test
    fun `fork patches can opt in to prepatched files`() {
        val rewritten = "// Modified by ST-Ctrl for Android. Upstream: SillyTavern (AGPL-3.0).\n"
        assertTrue(shouldSkipBundledPatch(rewritten, applyToPatched = false))
        assertFalse(shouldSkipBundledPatch(rewritten, applyToPatched = true))
        assertFalse(shouldSkipBundledPatch("import crypto from 'node:crypto';", applyToPatched = false))
    }

    @Test
    fun `prepatched files only apply opted-in patches`() {
        val rewritten = "// Modified by ST-Ctrl for Android.\nconst x = 1;\n"
        val skipped = applyBundledPatch(rewritten, "const x = 1;", "const x = 2;", applyToPatched = false)
        assertEquals(BundledPatchOutcome.SKIPPED, skipped.outcome)
        assertEquals(rewritten, skipped.text)

        val applied = applyBundledPatch(rewritten, "const x = 1;", "const x = 2;", applyToPatched = true)
        assertEquals(BundledPatchOutcome.APPLIED, applied.outcome)
        assertTrue(applied.text.contains("const x = 2;"))
    }

    @Test
    fun `mismatched fork patch is reported instead of throwing`() {
        val rewritten = "// Modified by ST-Ctrl for Android.\nconst x = 1;\n"
        val result = applyBundledPatch(rewritten, "const y = 1;", "const y = 2;", applyToPatched = true)
        assertEquals(BundledPatchOutcome.ANCHOR_MISSING, result.outcome)
        assertEquals(rewritten, result.text)
    }

    @Test
    fun `inserted text follows the target file line endings`() {
        val rewritten = "// Modified by ST-Ctrl for Android.\r\nexport const router = express.Router();\r\n"
        val added = "const a = 1;\nconst b = 2;\n"
        val result = applyBundledPatch(
            rewritten,
            "export const router = express.Router();",
            added + "export const router = express.Router();",
            applyToPatched = true,
        )
        assertEquals(BundledPatchOutcome.APPLIED, result.outcome)
        assertTrue(result.text.contains("const a = 1;\r\nconst b = 2;\r\n"))
        assertFalse(result.text.contains("const a = 1;\nconst b"))
    }
}
