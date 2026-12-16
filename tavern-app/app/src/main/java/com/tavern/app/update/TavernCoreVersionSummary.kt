package com.tavern.app.update

object TavernCoreVersionSummary {
    const val version = "1.19.1"
    const val intro = "以下内容摘译自 SillyTavern 上游 1.19.1 更新日志；ST Ctrl 为非官方第三方项目。"

    val sections = listOf(
        VersionSection(
            title = "安全修复",
            summary = "修了三处能被构造内容利用的问题，上游建议所有使用者更新。",
            items = listOf(
                "消息与作者注释里的 style 块此前可以提前闭合标签，角色卡、导入的聊天或模型回复中夹带的构造内容因此能在页面里执行脚本。",
                "CharX 与 BYAF 导入遇到无法用作文件夹名的角色名时，辅助图片会落到其他角色卡旁边，可能把它们覆盖。",
                "用户备份与删除接口此前接受不存在的用户标识。",
            ),
        ),
    )

    /** The core ships inside the APK, so only this build's notes can ever be asked for. */
    fun summaryFor(version: String): Pair<String, List<VersionSection>>? {
        return if (version == this.version) intro to sections else null
    }
}
