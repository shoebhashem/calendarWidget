package com.calendarwidget.shared.ios

import com.calendarwidget.shared.data.TextFile
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.Foundation.NSError
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile

/** A file in the folder that the app shares with its widget. Only the app writes it. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class GroupTextFile(private val path: String) : TextFile {
    /** A file that is there but can't be read is an error. Taking it for empty would throw the birthdays away. */
    override suspend fun read(): String? = withContext(Dispatchers.Default) {
        if (!NSFileManager.defaultManager.fileExistsAtPath(path)) return@withContext null
        memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, error.ptr)
                ?: error("Reading failed: ${error.value?.localizedDescription}")
        }
    }

    override suspend fun write(text: String): Unit = withContext(Dispatchers.Default) {
        memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            val written = NSString.create(string = text).writeToFile(path, atomically = true, NSUTF8StringEncoding, error.ptr)
            check(written) { "Saving failed: ${error.value?.localizedDescription}" }
        }
    }
}
