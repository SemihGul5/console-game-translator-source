package com.abrebostudio.consolegametranslator

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.plus
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreFoundation.CFDataCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.Foundation.CFBridgingRelease
import platform.Foundation.NSData
import platform.Foundation.base64EncodedStringWithOptions
import platform.Foundation.create
import platform.ImageIO.CGImageDestinationAddImage
import platform.ImageIO.CGImageDestinationCreateWithData
import platform.ImageIO.CGImageDestinationFinalize
import platform.posix.memcpy
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Android's whole video frame: BackgroundVideoFrameReader reads back 1280×720, so OCR crops have its sizes. */
const val IOS_OCR_FRAME_WIDTH = 1280
const val IOS_OCR_FRAME_HEIGHT = 720
private const val MAX_COPY_WIDTH = 1600

/**
 * Where an OCR area is in a decoded iOS frame ([sourceLeft]… in that frame's pixels) and the size the crop is
 * scaled to ([width] × [height]). The same sizes as SubtitleOcrController.capture on Android: the area's bounds on
 * a 1280×720 frame (`ocrFrameBounds`), scaled by its capture scale (at most 1600 px for the whole width).
 */
class IosOcrCrop(
    val sourceLeft: Double, val sourceTop: Double, val sourceWidth: Double, val sourceHeight: Double,
    val width: Int, val height: Int,
)

fun iosOcrCrop(frameWidth: Int, frameHeight: Int, left: Float, top: Float, width: Float, height: Float,
    captureScale: Float): IosOcrCrop {
    require(frameWidth > 0 && frameHeight > 0)
    val bounds = ocrFrameBounds(IOS_OCR_FRAME_WIDTH, IOS_OCR_FRAME_HEIGHT, floatArrayOf(left, top, width, height))
    val sx = frameWidth.toDouble() / IOS_OCR_FRAME_WIDTH
    val sy = frameHeight.toDouble() / IOS_OCR_FRAME_HEIGHT
    val scale = (IOS_OCR_FRAME_WIDTH * captureScale).roundToInt().coerceIn(1, MAX_COPY_WIDTH).toFloat() /
        IOS_OCR_FRAME_WIDTH
    return IosOcrCrop(bounds.left * sx, bounds.top * sy, bounds.width * sx, bounds.height * sy,
        (bounds.width * scale).roundToInt().coerceAtLeast(1), (bounds.height * scale).roundToInt().coerceAtLeast(1))
}

/**
 * The capture scale of OCR area [index] as RemotePlayController.kt configures it: the area's own settings
 * (`ocr_region_settings_json`, default 1×) when saved, else the global setting (`ocr_capture_scale_tenths`).
 */
fun iosAreaCaptureScale(savedAreaSettings: List<Map<Any?, *>>, index: Int, globalScale: Double): Float =
    savedAreaSettings.getOrNull(index)?.let { OcrRegionSettings.fromMap(it).captureScale }
        ?: OcrRegionSettings.fromMap(mapOf("ocrCaptureScale" to globalScale)).captureScale

/**
 * A crop's pixels for the shared decision code ([OcrPixels]): ARGB ints, as Android's Bitmap.getPixel gives them.
 * Built from the BGRA bytes of a decoded frame (on a little-endian device one BGRA pixel is one ARGB int).
 */
@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
class BgraOcrPixels(override val width: Int, override val height: Int, private val argb: IntArray) : OcrPixels {
    init {
        require(width > 0 && height > 0 && argb.size >= width * height)
    }

    override val isRecycled: Boolean get() = false

    override fun getPixel(x: Int, y: Int): Int {
        require(x in 0 until width && y in 0 until height) { "x=$x y=$y outside $width×$height" }
        return argb[y * width + x]
    }

    override fun getPixels(pixels: IntArray, offset: Int, stride: Int, x: Int, y: Int, width: Int, height: Int) {
        require(x >= 0 && y >= 0 && width >= 0 && height >= 0 && x + width <= this.width && y + height <= this.height)
        for (row in 0 until height) argb.copyInto(pixels, offset + row * stride, (y + row) * this.width + x,
            (y + row) * this.width + x + width)
    }

    override fun pngBase64(left: Int, top: Int, width: Int, height: Int): String {
        val l = left.coerceIn(0, this.width - 1)
        val t = top.coerceIn(0, this.height - 1)
        val w = width.coerceIn(1, this.width - l)
        val h = height.coerceIn(1, this.height - t)
        val part = IntArray(w * h)
        getPixels(part, 0, w, l, t, w, h)
        return pngOf(part, w, h)?.base64EncodedStringWithOptions(0u) ?: ""
    }

    /** The pixels [left], [top], [width] × [height] (inside this crop) as a crop of their own. */
    fun part(left: Int, top: Int, width: Int, height: Int): BgraOcrPixels {
        val part = IntArray(width * height)
        getPixels(part, 0, width, left, top, width, height)
        return BgraOcrPixels(width, height, part)
    }

    /**
     * These pixels shrunk to [width] × [height] without filtering, as brightness (0–255) into [out]: Android's
     * `Bitmap.createScaledBitmap(crop, width, height, false)` (nearest pixel centre), then
     * (R·299 + G·587 + B·114) / 1000 per pixel (SubtitleOcrController.readPhone/screenLook).
     */
    fun nearestLuma(width: Int, height: Int, out: IntArray) {
        require(width > 0 && height > 0 && out.size >= width * height)
        for (y in 0 until height) {
            val sy = ((y * 2 + 1).toLong() * this.height / (height * 2)).toInt().coerceIn(0, this.height - 1)
            for (x in 0 until width) {
                val sx = ((x * 2 + 1).toLong() * this.width / (width * 2)).toInt().coerceIn(0, this.width - 1)
                val pixel = argb[sy * this.width + sx]
                out[y * width + x] = (((pixel shr 16) and 0xff) * 299 + ((pixel shr 8) and 0xff) * 587 + (pixel and 0xff) * 114) / 1000
            }
        }
    }

    /** The pixels as BGRA bytes (4 per pixel, no row padding) for an image (Swift OcrFrameReader.image). */
    fun bgraData(): NSData = argb.usePinned { pinned ->
        NSData.create(bytes = pinned.addressOf(0), length = (width * height * 4).convert())
    }

    /** A copy of the ARGB pixels (for the image enhancement modes, which may reuse their input). */
    fun argbCopy(): IntArray = argb.copyOf(width * height)

    companion object {
        /** Copies [height] rows of [width] BGRA pixels, [bytesPerRow] apart, from [data]. */
        fun fromBgra(data: NSData, width: Int, height: Int, bytesPerRow: Int): BgraOcrPixels {
            require(width > 0 && height > 0 && bytesPerRow >= width * 4 && data.length.toLong() >= bytesPerRow.toLong() * (height - 1) + width * 4L)
            val argb = IntArray(width * height)
            val base = data.bytes!!.reinterpret<kotlinx.cinterop.ByteVar>()
            argb.usePinned { out ->
                for (row in 0 until height) {
                    memcpy(out.addressOf(row * width), base + row.toLong() * bytesPerRow, (width * 4).convert())
                }
            }
            return BgraOcrPixels(width, height, argb)
        }

        /** [argb] (opaque video pixels) as PNG bytes. */
        private fun pngOf(argb: IntArray, width: Int, height: Int): NSData? {
            val space = CGColorSpaceCreateDeviceRGB() ?: return null
            try {
                return argb.usePinned { pinned ->
                    val context = CGBitmapContextCreate(pinned.addressOf(0), width.convert(), height.convert(), 8u,
                        (width * 4).convert(), space,
                        CGImageAlphaInfo.kCGImageAlphaNoneSkipFirst.value or kCGBitmapByteOrder32Little) ?: return@usePinned null
                    val image = CGBitmapContextCreateImage(context)
                    CGContextRelease(context)
                    if (image == null) return@usePinned null
                    val buffer = CFDataCreateMutable(null, 0) ?: run { CGImageRelease(image); return@usePinned null }
                    val type = platform.CoreFoundation.CFStringCreateWithCString(null, "public.png",
                        platform.CoreFoundation.kCFStringEncodingUTF8)
                    val destination = CGImageDestinationCreateWithData(buffer, type, 1u, null)
                    if (type != null) CFRelease(type)
                    var done = false
                    if (destination != null) {
                        CGImageDestinationAddImage(destination, image, null)
                        done = CGImageDestinationFinalize(destination)
                        CFRelease(destination)
                    }
                    CGImageRelease(image)
                    if (done) CFBridgingRelease(buffer) as? NSData else { CFRelease(buffer); null }
                }
            } finally {
                CGColorSpaceRelease(space)
            }
        }
    }
}

/**
 * The part [region] (shares of the crop: left, top, width, height) of a [width] × [height] crop as pixels
 * (left, top, width, height), with SubtitleOcrController.cropShare's rounding; null for the whole crop (Android
 * reads the crop itself then).
 */
fun iosCropShare(width: Int, height: Int, region: FloatArray): IntArray? {
    if (region[0] <= 0f && region[1] <= 0f && region[2] >= 1f && region[3] >= 1f) return null
    val left = (region[0] * width).toInt().coerceIn(0, width - 1)
    val top = (region[1] * height).toInt().coerceIn(0, height - 1)
    val partWidth = (region[2] * width).toInt().coerceIn(1, width - left)
    val partHeight = (region[3] * height).toInt().coerceIn(1, height - top)
    return intArrayOf(left, top, partWidth, partHeight)
}

/**
 * The rotation of a line from its corners (top left, top right, …), in degrees, clockwise positive in image
 * coordinates: what ML Kit's `Line.getAngle` gives on Android (iOS reads text with Apple Vision, which has no angle).
 */
fun ocrLineAngle(corners: List<OcrPoint>?): Float {
    if (corners == null || corners.size < 2) return 0f
    val dx = (corners[1].x - corners[0].x).toDouble()
    val dy = (corners[1].y - corners[0].y).toDouble()
    if (dx == 0.0 && dy == 0.0) return 0f
    return (atan2(dy, dx) * 180.0 / PI).toFloat()
}

/** A line read by Apple Vision as the shared model's [OcrLine] (its angle from the corners: [ocrLineAngle]). */
fun visionOcrLine(text: String, box: OcrRect, corners: List<OcrPoint>?, elements: List<OcrElement>,
    confidence: Float): OcrLine =
    OcrLine(text, box, corners?.takeIf { it.size == 4 }?.toTypedArray(), elements, confidence, ocrLineAngle(corners))

/**
 * Apple Vision's lines grouped into blocks the way ML Kit groups lines into paragraphs: a line joins the block above
 * it when it starts close below that block's last line (within ¾ of the smaller line height), the two lines are of
 * a similar height and they overlap horizontally. Blocks and their lines are in reading order (top, then left).
 */
fun visionOcrText(lines: List<OcrLine>): OcrText {
    fun box(line: OcrLine) = line.boundingBox ?: OcrRect(0, 0, 0, 0)
    val ordered = lines.filter { it.text.isNotBlank() }.sortedWith(compareBy({ box(it).top }, { box(it).left }))
    val groups = mutableListOf<MutableList<OcrLine>>()
    for (line in ordered) {
        val b = box(line)
        val h = (b.bottom - b.top).coerceAtLeast(1)
        val group = groups.lastOrNull { group ->
            val last = box(group.last())
            val lastHeight = (last.bottom - last.top).coerceAtLeast(1)
            val left = group.minOf { box(it).left }
            val right = group.maxOf { box(it).right }
            val gap = b.top - last.bottom
            gap <= min(h, lastHeight) * 3 / 4 && gap >= -min(h, lastHeight) / 2 &&
                max(h, lastHeight) <= min(h, lastHeight) * 8 / 5 &&
                b.left < right && b.right > left
        }
        if (group != null) group.add(line) else groups.add(mutableListOf(line))
    }
    val blocks = groups.map { group ->
        val boxes = group.map(::box)
        OcrTextBlock(group.joinToString("\n") { it.text },
            OcrRect(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom }),
            group)
    }.sortedWith(compareBy({ it.boundingBox!!.top }, { it.boundingBox!!.left }))
    return OcrText(blocks.joinToString("\n") { it.text }, blocks)
}
