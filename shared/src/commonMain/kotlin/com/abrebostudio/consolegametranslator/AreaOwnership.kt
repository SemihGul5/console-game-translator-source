package com.abrebostudio.consolegametranslator

/**
 * True when [box] (frame fractions) lies entirely inside another OCR area
 * that is not a subtitle strip (a notice or phone area the user drew;
 * [isOwnerArea] says which indices count). Such text belongs to that area:
 * the subtitle strip, which overlaps the bottom-right notification card at
 * its right end, otherwise reads the card's first letters ("G", "W",
 * "th in") and translates them ("inci", 29 Nov log). [regions] are
 * left, top, width, height; [margin] allows for OCR boxes a little larger
 * than the text.
 */
fun ownedByOtherArea(
    box: CoverBox,
    selfIndex: Int,
    regions: List<FloatArray>,
    isOwnerArea: (Int) -> Boolean,
    margin: Float = OWNER_MARGIN,
): Boolean = regions.indices.any { index ->
    if (index == selfIndex || !isOwnerArea(index)) return@any false
    val region = regions[index]
    region.size >= 4 &&
        box.left >= region[0] - margin && box.right <= region[0] + region[2] + margin &&
        box.top >= region[1] - margin && box.bottom <= region[1] + region[3] + margin
}

private const val OWNER_MARGIN = 0.01f
