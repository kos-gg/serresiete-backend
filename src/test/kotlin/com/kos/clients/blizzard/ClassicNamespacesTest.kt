package com.kos.clients.blizzard

import com.kos.entities.domain.WowClassicMode
import kotlin.test.Test
import kotlin.test.assertEquals

class ClassicNamespacesTest {

    @Test
    fun `builds the profile namespace of every mode with its region`() {
        assertEquals("profile-classic-us", classicNamespace(ClassicNamespaceKind.PROFILE, WowClassicMode.PROGRESSION, "us"))
        assertEquals("profile-classicann-eu", classicNamespace(ClassicNamespaceKind.PROFILE, WowClassicMode.ANNIVERSARY, "eu"))
        assertEquals("profile-classic1x-kr", classicNamespace(ClassicNamespaceKind.PROFILE, WowClassicMode.ERA, "kr"))
        assertEquals("profile-classic1x-tw", classicNamespace(ClassicNamespaceKind.PROFILE, WowClassicMode.ERA_HARDCORE, "tw"))
    }

    @Test
    fun `builds the static namespace of every mode with its region`() {
        assertEquals("static-classic-eu", classicNamespace(ClassicNamespaceKind.STATIC, WowClassicMode.PROGRESSION, "eu"))
        assertEquals("static-classicann-us", classicNamespace(ClassicNamespaceKind.STATIC, WowClassicMode.ANNIVERSARY, "us"))
        assertEquals("static-classic1x-eu", classicNamespace(ClassicNamespaceKind.STATIC, WowClassicMode.ERA, "eu"))
        assertEquals("static-classic1x-eu", classicNamespace(ClassicNamespaceKind.STATIC, WowClassicMode.ERA_HARDCORE, "eu"))
    }

    @Test
    fun `lowercases the region`() {
        assertEquals("profile-classic1x-eu", classicNamespace(ClassicNamespaceKind.PROFILE, WowClassicMode.ERA, "EU"))
    }
}
