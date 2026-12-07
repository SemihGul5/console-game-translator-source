package com.abrebostudio.consolegametranslator

import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSLock
import platform.Foundation.create
import platform.Foundation.timeIntervalSince1970
import platform.posix.AF_UNSPEC
import platform.posix.EAGAIN
import platform.posix.EINPROGRESS
import platform.posix.EINTR
import platform.posix.EWOULDBLOCK
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.IPPROTO_TCP
import platform.posix.O_NONBLOCK
import platform.posix.POLLOUT
import platform.posix.SHUT_RDWR
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_ERROR
import platform.posix.SO_NOSIGPIPE
import platform.posix.SO_RCVTIMEO
import platform.posix.SO_SNDTIMEO
import platform.posix.TCP_NODELAY
import platform.posix.addrinfo
import platform.posix.close
import platform.posix.connect
import platform.posix.errno
import platform.posix.fclose
import platform.posix.fcntl
import platform.posix.fopen
import platform.posix.fread
import platform.posix.freeaddrinfo
import platform.posix.getaddrinfo
import platform.posix.gai_strerror
import platform.posix.getsockopt
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.recv
import platform.posix.send
import platform.posix.setsockopt
import platform.posix.shutdown
import platform.posix.socket
import platform.posix.socklen_tVar
import platform.posix.strerror
import platform.posix.timeval
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.toKString
import platform.posix.memcpy

/**
 * iOS side of the TV app update (stage 5a): Android's AdbClient over a posix
 * socket, with the key Swift keeps in the Keychain ([IosAdbKey]). Swift's
 * TvAppInstallChannel runs the steps on its own queue; every call blocks and
 * answers with [IosAdbAnswer] (Kotlin exceptions never reach Swift). [cancel]
 * may come from any thread: it shuts the socket down, which ends a waiting
 * read or write.
 */
class IosAdbSession(private val key: IosAdbKey, private val keyName: String, private val listener: IosAdbListener) {
    private val lock = NSLock()
    private var transport: PosixAdbTransport? = null
    private var cancelled = false
    private var client: AdbClient? = null

    /** Connects to [host]:[port] and authenticates; the TV may ask the user first ([IosAdbListener.approvalNeeded]). */
    fun connect(host: String, port: Int): IosAdbAnswer = answer {
        val connected = PosixAdbTransport.connect(host, port, CONNECT_TIMEOUT_MILLIS)
        val keep = lock.locked {
            if (cancelled) false else { transport = connected; true }
        }
        if (!keep) {
            connected.close()
            throw AdbException(AdbError.CLOSED, "cancelled")
        }
        client = AdbClient.handshake(connected, KeychainIdentity(key), keyName, onApprovalNeeded = listener::approvalNeeded)
        ""
    }

    /** Runs a shell command; the answer's text is what it printed. */
    fun shell(command: String): IosAdbAnswer = answer { connected().shell(command) }

    /** Pushes the file at [path] to [remotePath]; [IosAdbListener.sent] gets the bytes sent so far. */
    @OptIn(ExperimentalForeignApi::class)
    fun push(path: String, remotePath: String): IosAdbAnswer = answer {
        val adb = connected()
        val file = fopen(path, "rb") ?: throw AdbIoException("the APK cannot be read")
        try {
            adb.push(
                remotePath,
                modifiedSeconds = {
                    val date = NSFileManager.defaultManager.attributesOfItemAtPath(path, null)
                        ?.get(NSFileModificationDate) as? NSDate
                    (date?.timeIntervalSince1970 ?: NSDate().timeIntervalSince1970).toInt()
                },
                read = { buffer ->
                    val count = buffer.usePinned { fread(it.addressOf(0), 1u, buffer.size.convert(), file) }.toInt()
                    if (count == 0) -1 else count
                },
                progress = { listener.sent(it) },
            )
        } finally {
            fclose(file)
        }
        ""
    }

    /** Any thread: ends the connection; a call waiting on the TV fails. */
    fun cancel() {
        lock.locked {
            cancelled = true
            transport
        }?.shutdown()
    }

    /** Closes the connection (the queue that made the calls). */
    fun close() {
        lock.locked { transport.also { transport = null } }?.close()
        client = null
    }

    private fun connected(): AdbClient = client ?: throw AdbException(AdbError.CLOSED, "not connected")

    /** Android TvAppInstaller's error codes. */
    private fun answer(work: () -> String): IosAdbAnswer = try {
        IosAdbAnswer(null, "", work())
    } catch (error: AdbException) {
        val code = when (error.error) {
            AdbError.UNREACHABLE -> "unreachable"
            AdbError.REJECTED -> "rejected"
            AdbError.APPROVAL_TIMEOUT -> "approval_timeout"
            AdbError.TLS_REQUIRED -> "tls_required"
            AdbError.PUSH_FAILED -> "upload_failed"
            AdbError.CLOSED, AdbError.PROTOCOL -> "connection_lost"
        }
        IosAdbAnswer(code, error.detail, "")
    } catch (error: Throwable) {
        IosAdbAnswer("connection_lost", error.message.orEmpty(), "")
    }

    private inline fun <T> NSLock.locked(work: () -> T): T {
        lock()
        try { return work() } finally { unlock() }
    }

    private class KeychainIdentity(private val key: IosAdbKey) : AdbIdentity {
        override fun sign(token: ByteArray): ByteArray =
            key.signToken(token.toNSData())?.toByteArray() ?: throw AdbException(AdbError.PROTOCOL, "signing failed")

        override fun publicKeyPayload(name: String): ByteArray {
            val der = key.publicKeyPkcs1()?.toByteArray() ?: throw AdbException(AdbError.PROTOCOL, "no public key")
            val (modulus, exponent) = AdbPublicKey.fromPkcs1(der)
            return AdbPublicKey.payload(modulus, exponent, name)
        }
    }

    companion object {
        const val CONNECT_TIMEOUT_MILLIS = 5_000
    }
}

/** This phone's ADB key, kept by Swift in the Keychain (this device only). */
interface IosAdbKey {
    /** RSA PKCS#1 v1.5 signature of [token] as a SHA-1 digest (Security: rsaSignatureDigestPKCS1v15SHA1), or null. */
    fun signToken(token: NSData): NSData?

    /** The public key as PKCS#1 RSAPublicKey DER (SecKeyCopyExternalRepresentation), or null. */
    fun publicKeyPkcs1(): NSData?
}

/** What the TV and the transfer are doing (called on the session's queue). */
interface IosAdbListener {
    /** The TV shows "Allow USB debugging?" for this phone's key. */
    fun approvalNeeded()

    /** Bytes of the APK sent so far. */
    fun sent(bytes: Long)
}

/** [code] is null on success (Android TvAppInstaller's error codes otherwise); [text] is a shell command's output. */
class IosAdbAnswer(val code: String?, val detail: String, val text: String)

/** A TCP connection with posix sockets: blocking reads and writes with timeouts, no SIGPIPE. */
@OptIn(ExperimentalForeignApi::class)
internal class PosixAdbTransport private constructor(private val fd: Int) : AdbTransport {
    private val lock = NSLock()
    private var open = true

    override fun readFully(buffer: ByteArray) {
        var done = 0
        while (done < buffer.size) {
            val count = buffer.usePinned { recv(fd, it.addressOf(done), (buffer.size - done).convert(), 0) }
            when {
                count > 0 -> done += count.toInt()
                count == 0L -> throw AdbException(AdbError.CLOSED, "the TV closed the connection")
                errno == EINTR -> continue
                errno == EAGAIN || errno == EWOULDBLOCK -> throw AdbTimeoutException("Read timed out")
                else -> throw AdbIoException(strerror(errno)?.toKString())
            }
        }
    }

    override fun write(bytes: ByteArray) {
        var done = 0
        while (done < bytes.size) {
            val count = bytes.usePinned { send(fd, it.addressOf(done), (bytes.size - done).convert(), 0) }
            when {
                count >= 0 -> done += count.toInt()
                errno == EINTR -> continue
                errno == EAGAIN || errno == EWOULDBLOCK -> throw AdbIoException("Write timed out")
                else -> throw AdbIoException(strerror(errno)?.toKString())
            }
        }
    }

    override fun setReadTimeout(millis: Int) = setTimeout(SO_RCVTIMEO, millis)

    /** Wakes a read or write waiting on the socket; the descriptor stays until [close]. */
    fun shutdown() {
        lock.lock()
        try { if (open) shutdown(fd, SHUT_RDWR) } finally { lock.unlock() }
    }

    override fun close() {
        lock.lock()
        try {
            if (!open) return
            open = false
            shutdown(fd, SHUT_RDWR)
            close(fd)
        } finally {
            lock.unlock()
        }
    }

    private fun setTimeout(option: Int, millis: Int) = memScoped {
        val time = alloc<timeval>()
        time.tv_sec = (millis / 1000).convert()
        time.tv_usec = ((millis % 1000) * 1000).convert()
        setsockopt(fd, SOL_SOCKET, option, time.ptr, sizeOf<timeval>().convert())
        Unit
    }

    companion object {
        /** Connects within [timeoutMillis]; [AdbError.UNREACHABLE] otherwise (as Android's Socket.connect). */
        fun connect(host: String, port: Int, timeoutMillis: Int): PosixAdbTransport = memScoped {
            val hints = alloc<addrinfo>()
            hints.ai_family = AF_UNSPEC
            hints.ai_socktype = SOCK_STREAM
            hints.ai_protocol = IPPROTO_TCP
            val result = alloc<CPointerVar<addrinfo>>()
            val status = getaddrinfo(host, port.toString(), hints.ptr, result.ptr)
            if (status != 0) {
                throw AdbException(AdbError.UNREACHABLE, "$host:$port ${gai_strerror(status)?.toKString().orEmpty()}")
            }
            var failure = "no address"
            try {
                var entry = result.value
                while (entry != null) {
                    val info = entry.pointed
                    val fd = socket(info.ai_family, info.ai_socktype, info.ai_protocol)
                    if (fd >= 0) {
                        val reason = connectWithin(fd, info, timeoutMillis)
                        if (reason == null) {
                            val one = alloc<IntVar>().apply { value = 1 }
                            setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, one.ptr, sizeOf<IntVar>().convert())
                            setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, one.ptr, sizeOf<IntVar>().convert())
                            return@memScoped PosixAdbTransport(fd).apply {
                                setTimeout(SO_SNDTIMEO, AdbClient.TRANSFER_TIMEOUT_MILLIS)
                            }
                        }
                        failure = reason
                        close(fd)
                    }
                    entry = info.ai_next
                }
            } finally {
                freeaddrinfo(result.value)
            }
            throw AdbException(AdbError.UNREACHABLE, "$host:$port $failure")
        }

        /** Null when connected, else the reason. The socket is left blocking. */
        private fun kotlinx.cinterop.MemScope.connectWithin(fd: Int, info: addrinfo, timeoutMillis: Int): String? {
            val flags = fcntl(fd, F_GETFL, 0)
            fcntl(fd, F_SETFL, flags or O_NONBLOCK)
            if (connect(fd, info.ai_addr, info.ai_addrlen) != 0) {
                if (errno != EINPROGRESS) return strerror(errno)?.toKString()
                val poll = alloc<pollfd>()
                poll.fd = fd
                poll.events = POLLOUT.convert()
                val ready = poll(poll.ptr, 1u, timeoutMillis)
                if (ready == 0) return "connect timed out"
                if (ready < 0) return strerror(errno)?.toKString()
                val error = alloc<IntVar>()
                val length = alloc<socklen_tVar>().apply { value = sizeOf<IntVar>().convert() }
                getsockopt(fd, SOL_SOCKET, SO_ERROR, error.ptr, length.ptr)
                if (error.value != 0) return strerror(error.value)?.toKString()
            }
            fcntl(fd, F_SETFL, flags)
            return null
        }
    }
}

@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
private fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val bytes = ByteArray(size)
    if (size > 0) bytes.usePinned { memcpy(it.addressOf(0), this.bytes, length) }
    return bytes
}
