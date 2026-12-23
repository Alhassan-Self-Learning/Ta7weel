package com.ta7weel.core.files

import android.content.ClipData
import android.content.Intent
import android.net.Uri

/** Hands saved files to other apps. They may read exactly these files, because the permission is given here by name. */
object FileIntents {
    /** Android refuses to pass on much more than this many addresses at once. */
    const val MOST_SHARED = 500

    fun view(file: Uri, mimeType: String): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(file, mimeType)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

    /** [files] are addresses with their types. There has to be at least one. */
    fun share(files: List<Pair<Uri, String>>): Intent {
        val addresses = files.map { it.first }
        val types = files.map { it.second }.distinct()
        val intent = if (addresses.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, addresses.single())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(addresses))
        }
        intent.type = types.singleOrNull() ?: "*/*"
        intent.clipData = ClipData(null, types.toTypedArray(), ClipData.Item(addresses.first())).apply {
            addresses.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
