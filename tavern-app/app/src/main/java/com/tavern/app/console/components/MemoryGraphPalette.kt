package com.tavern.app.console.components

import androidx.compose.ui.graphics.Color
import com.tavern.app.console.memory.MemoryEdgeKind
import com.tavern.app.console.memory.MemoryNodeKind

/**
 * One colour per kind, shared by the flat map and the cylinder.
 *
 * They are chosen to stay apart on both plates: teal for the cast, amber for what they carry,
 * violet for what they promised, rose for what turned, slate for dust. A person and a prop sharing
 * a hue was half of why the map read as a single mass. The colours live in one place because a
 * kind retuned in one view only is a difference nobody notices until the two maps sit side by side.
 */
internal fun memoryNodeColor(kind: MemoryNodeKind): Color = when (kind) {
    MemoryNodeKind.SCENE -> Color(0xFF1D4ED8)
    MemoryNodeKind.PERSON -> Color(0xFF0D9488)
    MemoryNodeKind.PLACE -> Color(0xFF0369A1)
    MemoryNodeKind.ITEM -> Color(0xFFB45309)
    MemoryNodeKind.PROMISE -> Color(0xFF7C3AED)
    MemoryNodeKind.EVENT -> Color(0xFFDB2777)
    MemoryNodeKind.ENTRY -> Color(0xFF94A3B8)
}

/**
 * Edges are coloured by what they mean, not by what they join. Drawn in one grey, a key in
 * someone's pocket and a master-apprentice bond look the same, and the only way to tell them
 * apart is to zoom in and read a label that is not there.
 */
internal fun memoryEdgeColor(kind: MemoryEdgeKind): Color = when (kind) {
    MemoryEdgeKind.PRESENCE -> Color(0xFF0EA5E9)
    MemoryEdgeKind.AT -> Color(0xFF059669)
    MemoryEdgeKind.HOLD -> Color(0xFFD97706)
    MemoryEdgeKind.RELATION -> Color(0xFFDB2777)
    MemoryEdgeKind.PROMISE -> Color(0xFF7C3AED)
    MemoryEdgeKind.CAUSE -> Color(0xFF64748B)
    MemoryEdgeKind.OTHER -> Color(0xFF94A3B8)
}
