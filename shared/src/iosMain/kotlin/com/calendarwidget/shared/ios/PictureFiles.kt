package com.calendarwidget.shared.ios

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.timeIntervalSinceNow
import platform.Foundation.writeToFile

/**
 * The pieces of one timeline that were drawn already. Also as files, because iOS often ends the widget's
 * process soon, and the first tap on an arrow would otherwise have to wait until everything is drawn again.
 */
@OptIn(ExperimentalForeignApi::class)
internal class PictureFiles(key: String) {
    private val name = "${key.hashCode().toUInt()}-${key.reversed().hashCode().toUInt()}"
    private val made = HashMap<Int, NSData>()

    fun get(index: Int, draw: () -> NSData): NSData = made.getOrPut(index) {
        val path = "$folder/$name-$index.jpg"
        // Without a file, everything still works.
        NSData.dataWithContentsOfFile(path) ?: draw().also { it.writeToFile(path, atomically = true) }
    }

    companion object {
        private const val KEPT_SECONDS = 3 * 3600.0

        private val files = NSFileManager.defaultManager

        private val folder: String by lazy {
            val caches = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String
            "$caches/timeline".also { files.createDirectoryAtPath(it, true, null, null) }
        }

        /** Removes what no widget shows any more. */
        fun removeOld() {
            for (name in files.contentsOfDirectoryAtPath(folder, null).orEmpty()) {
                val path = "$folder/$name"
                val made = files.attributesOfItemAtPath(path, null)?.get(NSFileModificationDate) as? NSDate ?: continue
                if (made.timeIntervalSinceNow < -KEPT_SECONDS) files.removeItemAtPath(path, null)
            }
        }
    }
}
