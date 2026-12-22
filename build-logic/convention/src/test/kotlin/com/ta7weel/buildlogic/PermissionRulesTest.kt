package com.ta7weel.buildlogic

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PermissionRulesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun manifest(body: String) = folder.newFile().apply {
        writeText(
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                $body
                <application />
            </manifest>
            """.trimIndent()
        )
    }

    @Test
    fun `every kind of permission request is found`() {
        val file = manifest(
            """
            <uses-permission android:name="android.permission.INTERNET" />
            <uses-permission-sdk-23 android:name="android.permission.CAMERA" />
            """
        )
        assertEquals(
            setOf("android.permission.CAMERA", "android.permission.INTERNET"),
            PermissionRules.requested(file)
        )
    }

    @Test
    fun `comments are ignored and the application id is filled in`() {
        val lines = listOf("# why", "", "\${applicationId}.INTERNAL", " android.permission.INTERNET ")
        assertEquals(
            setOf("android.permission.INTERNET", "com.example.INTERNAL"),
            PermissionRules.approved(lines, "com.example")
        )
    }

    @Test
    fun `an extra permission is a violation`() {
        assertEquals(
            listOf("android.permission.CAMERA is requested but not approved."),
            PermissionRules.violations(setOf("android.permission.CAMERA"), emptySet())
        )
    }

    @Test
    fun `an approved permission nobody requests is a violation`() {
        assertEquals(1, PermissionRules.violations(emptySet(), setOf("android.permission.CAMERA")).size)
    }

    @Test
    fun `matching lists pass`() {
        val same = setOf("android.permission.INTERNET")
        assertEquals(emptyList<String>(), PermissionRules.violations(same, same))
    }
}
