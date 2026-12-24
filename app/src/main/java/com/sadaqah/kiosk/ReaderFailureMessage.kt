package com.sadaqah.kiosk

import com.sumup.merchant.reader.api.SumUpAPI

/**
 * What to tell the operator when the card reader did not connect. [errorMessage] is
 * SumUp's own text, in its own language: it picks the translation, and is not shown.
 */
fun cardReaderFailureMessage(errorMessage: String, errorCode: Int, strings: Strings): String = when {
    errorMessage.contains("timeout", ignoreCase = true) -> strings.cardReaderTimeout
    errorMessage.contains("not found", ignoreCase = true) -> strings.cardReaderNotFound
    errorCode == SumUpAPI.Response.ResultCode.ERROR_NO_CONNECTIVITY -> strings.noConnection
    else -> strings.connectionFailed
}
