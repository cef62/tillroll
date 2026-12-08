package app.tillroll.shared.receipt

import kotlinx.serialization.Serializable

/**
 * What OCR read from one receipt photo: the file format of `<image>.ocr.json` (spike 1B, ADR 0020).
 * Lines keep their pixel box because ML Kit often splits a row ("TOTALE" ... "23,45") into separate blocks.
 */
@Serializable
data class OcrReceipt(
    val version: Int = 1,
    val engine: String = "",
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    /** Text recognition time on the phone, for the "scan to result" gate. */
    val ocrMs: Long = 0,
    /** Parser time on the phone; ocrMs + parseMs is "scan to result" (from scanned image to parsed fields). */
    val parseMs: Long = 0,
    val lines: List<OcrLine>,
)

@Serializable
data class OcrLine(
    val text: String,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    /** Index of the ML Kit text block the line came from. */
    val block: Int = 0,
)
