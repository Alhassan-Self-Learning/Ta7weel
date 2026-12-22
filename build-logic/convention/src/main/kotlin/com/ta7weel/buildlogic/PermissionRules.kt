package com.ta7weel.buildlogic

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** Compares the permissions in a merged manifest with the approved list. */
object PermissionRules {
    private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    private const val APPLICATION_ID = "\${applicationId}"
    private val permissionTags = listOf("uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m")

    fun requested(manifest: File): Set<String> {
        val document = DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(manifest)
        return permissionTags
            .flatMap { tag ->
                val nodes = document.getElementsByTagName(tag)
                (0 until nodes.length).map { (nodes.item(it) as Element).getAttributeNS(ANDROID_NS, "name") }
            }
            .toSortedSet()
    }

    /** One permission per line. Blank lines and lines starting with `#` are ignored. */
    fun approved(lines: List<String>, applicationId: String): Set<String> = lines
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { it.replace(APPLICATION_ID, applicationId) }
        .toSortedSet()

    fun violations(requested: Set<String>, approved: Set<String>): List<String> =
        (requested - approved).map { "$it is requested but not approved." } +
            (approved - requested).map { "$it is approved but no longer requested. Remove it from the list." }
}
