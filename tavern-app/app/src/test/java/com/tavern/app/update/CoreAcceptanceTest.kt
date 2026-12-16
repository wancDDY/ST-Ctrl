package com.tavern.app.update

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
}
