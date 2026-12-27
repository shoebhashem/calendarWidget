package com.calendarwidget.shared.ios

import com.calendarwidget.shared.timeline.Size
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.autoreleasepool
import platform.CoreGraphics.CGSizeMake
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage

/** Works on any thread. [scale] is the number of pixels in a point. */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal fun picture(size: Size, scale: Double, draw: (IosSkyCanvas) -> Unit): UIImage = autoreleasepool {
    val format = UIGraphicsImageRendererFormat().apply {
        this.scale = scale
        opaque = true
    }
    UIGraphicsImageRenderer(CGSizeMake(size.width.toDouble(), size.height.toDouble()), format).imageWithActions { context ->
        context?.CGContext?.let { draw(IosSkyCanvas(it, size)) }
    }
}
