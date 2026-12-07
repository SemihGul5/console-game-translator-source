package com.abrebostudio.consolegametranslator

/**
 * SubtitleOcrController's image enhancement (preprocessing modes 1–9, see preprocessingModeName) of a crop's ARGB
 * pixels: [input] holds [width] × [height] pixels row by row; the result may reuse [input]. Mode 0 returns [input].
 * Applied only after the exact user-selected crop. Moved from the app (3e-3b) so iOS enhances its crops the same way;
 * pinned by OcrPreprocessTest (golden/ocr-preprocess.json, written by the app's code before the move).
 */
fun ocrPreprocessPixels(input: IntArray, width: Int, height: Int, mode: Int): IntArray {
    if (mode == 0) return input
    val size = width * height
    if (mode == 8) return isolateYellowText(input, width, height)
    if (mode == 9) return adaptiveColorChannel(input, width, height)
    // Mode 2 only needs the source pixels for this grayscale conversion;
    // reuse the pixel array to avoid a second full-size allocation.
    val gray = if (mode == 2) input else IntArray(size)
    var sum = 0L
    for (i in input.indices) {
        val pixel = input[i]
        val value = (Color.red(pixel) * 299 + Color.green(pixel) * 587 + Color.blue(pixel) * 114) / 1000
        gray[i] = value
        sum += value
    }
    if (mode in 5..7) {
        val brightTextOnDark = when (mode) {
            5 -> true
            6 -> false
            else -> sum / size < 128
        }
        return adaptiveThreshold(gray, width, height, brightTextOnDark, 2)
    }
    // Modes 1, 2 and 4 read only the current gray pixel after their
    // neighborhood/integral data is ready, so the output can reuse gray.
    val output = if (mode == 1 || mode == 2 || mode == 4) gray else IntArray(size)
    if (mode == 1) {
        for (i in gray.indices) {
            val value = (((gray[i] - 128) * 1.65f) + 128f).toInt().coerceIn(0, 255)
            output[i] = Color.rgb(value, value, value)
        }
    } else if (mode == 3) {
        // Mild unsharp mask to restore subtitle edges softened by stream
        // compression. This runs on the already cropped OCR bitmap only.
        for (y in 0 until height) {
            for (x in 0 until width) {
                var neighborhood = 0
                var samples = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val nx = (x + dx).coerceIn(0, width - 1)
                    val ny = (y + dy).coerceIn(0, height - 1)
                    neighborhood += gray[ny * width + nx]
                    samples++
                }
                val index = y * width + x
                val blur = neighborhood / samples
                val value = (gray[index] + (gray[index] - blur) * 1.5f)
                    .toInt().coerceIn(0, 255)
                output[index] = Color.rgb(value, value, value)
            }
        }
    } else if (mode == 4) {
        // Local contrast normalization compensates for gradients and glow
        // using one integer integral image and a fixed local gain.
        val integral = buildIntegralImage(gray, width, height)
        val stride = width + 1
        val radius = 12
        for (y in 0 until height) {
            val top = (y - radius).coerceAtLeast(0)
            val bottom = (y + radius + 1).coerceAtMost(height)
            for (x in 0 until width) {
                val left = (x - radius).coerceAtLeast(0)
                val right = (x + radius + 1).coerceAtMost(width)
                val area = (right - left) * (bottom - top)
                val sumLocal = integral[bottom * stride + right] - integral[top * stride + right] -
                    integral[bottom * stride + left] + integral[top * stride + left]
                val localMean = sumLocal / area
                val index = y * width + x
                val value = (128 + (gray[index] - localMean) * 2)
                    .coerceIn(0, 255)
                output[index] = Color.rgb(value, value, value)
            }
        }
    } else {
        // Integral image makes adaptive thresholding O(width * height),
        // keeping the optional filter cheap even for 3x crops.
        val stride = width + 1
        val integral = IntArray((width + 1) * (height + 1))
        for (y in 0 until height) {
            var rowSum = 0
            for (x in 0 until width) {
                rowSum += gray[y * width + x]
                integral[(y + 1) * stride + x + 1] = integral[y * stride + x + 1] + rowSum
            }
        }
        val radius = 12
        val brightTextOnDark = sum / size < 128
        for (y in 0 until height) {
            val top = (y - radius).coerceAtLeast(0)
            val bottom = (y + radius + 1).coerceAtMost(height)
            for (x in 0 until width) {
                val left = (x - radius).coerceAtLeast(0)
                val right = (x + radius + 1).coerceAtMost(width)
                val area = (right - left) * (bottom - top)
                val localSum = integral[bottom * stride + right] - integral[top * stride + right] -
                    integral[bottom * stride + left] + integral[top * stride + left]
                val localMean = localSum / area
                val glyph = if (brightTextOnDark) gray[y * width + x] > localMean + 8
                    else gray[y * width + x] < localMean - 8
                val value = if (glyph) 0 else 255
                output[y * width + x] = Color.rgb(value, value, value)
            }
        }
    }
    return output
}

/** Fast color-difference mask for yellow game text over blue/cool backgrounds. */
private fun isolateYellowText(pixels: IntArray, width: Int, height: Int): IntArray {
    val output = IntArray(pixels.size)
    for (index in pixels.indices) {
        val pixel = pixels[index]
        val red = Color.red(pixel)
        val green = Color.green(pixel)
        val blue = Color.blue(pixel)
        // Blue/cyan backgrounds have a large blue channel. Yellow glyphs
        // have both red and green above blue; this simple chroma contrast
        // preserves that distinction instead of flattening it to grayscale.
        val yellowContrast = minOf(red, green) - blue
        val isYellowGlyph = red >= 90 && green >= 75 && yellowContrast >= 18
        output[index] = if (isYellowGlyph) Color.BLACK else Color.WHITE
    }
    return output
}

/** Picks the RGB channel with the strongest per-crop contrast, then thresholds it. */
private fun adaptiveColorChannel(pixels: IntArray, width: Int, height: Int): IntArray {
    val sums = LongArray(3)
    val squaredSums = LongArray(3)
    var sampleCount = 0
    // Estimate channel contrast on a sparse grid to keep this adaptive
    // choice cheap; the selected channel is still applied to every pixel.
    for (y in 0 until height step 8) {
        for (x in 0 until width step 8) {
            val pixel = pixels[y * width + x]
            val red = Color.red(pixel).toLong()
            val green = Color.green(pixel).toLong()
            val blue = Color.blue(pixel).toLong()
            sums[0] += red
            sums[1] += green
            sums[2] += blue
            squaredSums[0] += red * red
            squaredSums[1] += green * green
            squaredSums[2] += blue * blue
            sampleCount++
        }
    }
    val count = sampleCount.toDouble()
    var selectedChannel = 0
    var highestVariance = -1.0
    for (channel in 0..2) {
        val mean = sums[channel] / count
        val variance = squaredSums[channel] / count - mean * mean
        if (variance > highestVariance) {
            highestVariance = variance
            selectedChannel = channel
        }
    }
    val channelPixels = IntArray(pixels.size)
    for (index in pixels.indices) {
        val pixel = pixels[index]
        channelPixels[index] = when (selectedChannel) {
            0 -> Color.red(pixel)
            1 -> Color.green(pixel)
            else -> Color.blue(pixel)
        }
    }
    val brightTextOnDark = sums[selectedChannel] / count < 128.0
    return adaptiveThreshold(
        channelPixels,
        width,
        height,
        brightTextOnDark,
        thresholdOffset = 4,
    )
}

/** Local adaptive thresholding with selectable light/dark text polarity. */
private fun adaptiveThreshold(
    gray: IntArray,
    width: Int,
    height: Int,
    brightTextOnDark: Boolean,
    thresholdOffset: Int,
): IntArray {
    val stride = width + 1
    val integral = buildIntegralImage(gray, width, height)
    // The integral image already contains all neighborhood data, so gray
    // can be overwritten in place as each output pixel is produced.
    val output = gray
    val radius = 12
    for (y in 0 until height) {
        val top = (y - radius).coerceAtLeast(0)
        val bottom = (y + radius + 1).coerceAtMost(height)
        for (x in 0 until width) {
            val left = (x - radius).coerceAtLeast(0)
            val right = (x + radius + 1).coerceAtMost(width)
            val area = (right - left) * (bottom - top)
            val sumLocal = integral[bottom * stride + right] - integral[top * stride + right] -
                integral[bottom * stride + left] + integral[top * stride + left]
            val localMean = sumLocal / area
            val pixel = gray[y * width + x]
            // A small offset keeps faint strokes while the local mean adapts
            // to gradients. Users can force either text polarity.
            val isGlyph = if (brightTextOnDark) {
                pixel >= localMean + thresholdOffset
            } else {
                pixel <= localMean - thresholdOffset
            }
            output[y * width + x] = if (isGlyph) Color.BLACK else Color.WHITE
        }
    }
    return output
}

private fun buildIntegralImage(gray: IntArray, width: Int, height: Int): IntArray {
    val stride = width + 1
    val integral = IntArray((width + 1) * (height + 1))
    for (y in 0 until height) {
        var rowSum = 0
        for (x in 0 until width) {
            rowSum += gray[y * width + x]
            integral[(y + 1) * stride + x + 1] = integral[y * stride + x + 1] + rowSum
        }
    }
    return integral
}

/** android.graphics.Color's arithmetic (AOSP), which the code above was written with on Android. */
private object Color {
    const val BLACK = 0xFF000000.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    fun red(color: Int) = (color shr 16) and 0xFF
    fun green(color: Int) = (color shr 8) and 0xFF
    fun blue(color: Int) = color and 0xFF
    fun rgb(red: Int, green: Int, blue: Int) = (0xFF shl 24) or (red shl 16) or (green shl 8) or blue
}
