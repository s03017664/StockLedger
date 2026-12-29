package com.personal.stockledger.ocr

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.personal.stockledger.engine.FinancialEngine
import com.personal.stockledger.engine.StatementParseResult

object StatementOcrHelper {
    fun recognizeFromUri(
        context: Context,
        uri: Uri,
        onResult: (StatementParseResult, String) -> Unit,
        onError: (String) -> Unit
    ) {
        try {
            val image = InputImage.fromFilePath(context, uri)
            val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            recognizer.process(image)
                .addOnSuccessListener { visionText ->
                    val raw = visionText.text
                    val parsed = FinancialEngine.parseHangSengStatementText(raw)
                    onResult(parsed, raw)
                }
                .addOnFailureListener { e ->
                    onError(e.localizedMessage ?: "單據識別失敗")
                }
        } catch (e: Exception) {
            onError(e.localizedMessage ?: "無法讀取圖片")
        }
    }
}
