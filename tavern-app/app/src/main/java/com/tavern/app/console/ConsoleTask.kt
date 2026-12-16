package com.tavern.app.console

/**
 * One operation the console reports in the top bar while it runs.
 *
 * The task island is the only surface that outlives the page that started the work, so every
 * operation that keeps running after its screen is gone has to be listed here. [kind] names the
 * operation in the list, is what a completion notice is keyed by, and the constants below are the
 * only list of those names; a tap on the island opens the one task centre page for all of them.
 *
 * [label] has to survive a slot that is roughly a dozen characters wide, so it carries what
 * identifies the task and nothing else; [detail] holds the rest and is shown where there is
 * room for it.
 */
data class ConsoleTask(
    val kind: String,
    val label: String,
    val detail: String? = null,
) {
    companion object {
        const val BACKUP = "backup"
        const val AUTO_BACKUP = "auto_backup_task"
        const val RESTORE = "restore"
        const val EXTENSION_INSTALL = "extension_install"
        const val MEMORY_SCAN = "memory_scan"
        const val MEMORY = "memory"
    }
}
