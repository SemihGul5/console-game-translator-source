package com.abrebostudio.consolegametranslator

actual open class AdbIoException actual constructor(message: String?) : Exception(message)

actual class AdbTimeoutException actual constructor(message: String?) : AdbIoException(message)
