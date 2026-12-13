package com.tvmonitoring.agent.data.backend

import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.net.URI
import java.net.URISyntaxException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal class BackendUrlPolicy(private val debugHttp: Boolean) {
    fun normalize(input: String): HttpUrl? {
        val value = input.trim()
        if (value.length !in 1..2_048 || value.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
        val uri = try { URI(value) } catch (_: URISyntaxException) { return null }
        val authority = uri.rawAuthority ?: return null
        if ('@' in authority || uri.rawQuery != null || uri.rawFragment != null) return null
        val url = value.toHttpUrlOrNull() ?: return null
        if (!url.isHttps && (!debugHttp || url.host !in localDebugHosts)) return null
        return if (url.encodedPath.endsWith('/')) url else url.newBuilder().addPathSegment("").build()
    }

    private companion object {
        val localDebugHosts = setOf("10.0.2.2", "127.0.0.1", "localhost")
    }
}

internal class BackendUrlStorage(file: File) {
    private val atomicFile = AtomicFile(file)

    fun read(): String? = try {
        atomicFile.openRead().bufferedReader(Charsets.UTF_8).use { it.readLine() }
    } catch (_: FileNotFoundException) {
        null
    }

    fun save(url: HttpUrl, authorized: () -> Boolean): Boolean {
        if (!authorized()) return false
        val stream = atomicFile.startWrite()
        try {
            stream.write(url.toString().toByteArray(Charsets.UTF_8))
            if (!authorized()) {
                atomicFile.failWrite(stream)
                return false
            }
            atomicFile.finishWrite(stream)
            return true
        } catch (failure: java.io.IOException) {
            atomicFile.failWrite(stream)
            throw failure
        }
    }
}
