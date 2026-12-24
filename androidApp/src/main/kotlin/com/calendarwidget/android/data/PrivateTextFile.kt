package com.calendarwidget.android.data

import android.content.Context
import android.util.AtomicFile
import com.calendarwidget.shared.data.TextFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** Atomic, so a crash while saving never leaves a half-written file. */
class PrivateTextFile(context: Context, name: String) : TextFile {
    private val file = AtomicFile(File(context.filesDir, name))

    override suspend fun read(): String? = withContext(Dispatchers.IO) {
        try {
            file.readFully().decodeToString()
        } catch (_: FileNotFoundException) {
            null
        }
    }

    override suspend fun write(text: String) = withContext(Dispatchers.IO) {
        val stream = file.startWrite()
        try {
            stream.write(text.encodeToByteArray())
            file.finishWrite(stream)
        } catch (e: IOException) {
            file.failWrite(stream)
            throw e
        }
    }
}
