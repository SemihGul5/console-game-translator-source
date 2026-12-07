package com.abrebostudio.consolegametranslator

/** The socket's own exceptions, as before the move to the shared module. */
actual typealias AdbIoException = java.io.IOException

actual typealias AdbTimeoutException = java.net.SocketTimeoutException
