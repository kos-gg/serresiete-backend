package com.kos.clients.blizzard

import com.kos.entities.domain.WowClassicMode

enum class ClassicNamespaceKind(val prefix: String) {
    PROFILE("profile"),
    STATIC("static")
}

fun classicNamespace(kind: ClassicNamespaceKind, mode: WowClassicMode, region: String): String =
    "${kind.prefix}-${mode.namespaceSuffix}-${region.lowercase()}"
