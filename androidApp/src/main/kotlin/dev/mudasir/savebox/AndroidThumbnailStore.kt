package dev.mudasir.savebox

import android.content.Context
import android.util.Log
import dev.mudasir.savebox.capture.ThumbnailStore
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.UUID

/** Saves preview images into app storage so they keep working after the CDN link expires. */
class AndroidThumbnailStore(context: Context, private val client: HttpClient) : ThumbnailStore {

    private val dir: File by lazy { File(context.filesDir, "thumbnails").apply { mkdirs() } }

    override suspend fun download(imageUrl: String): String? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(15_000) {
            runCatching {
                val response = client.get(imageUrl)
                val type = response.contentType()
                if (!response.status.isSuccess() || (type != null && type.contentType != "image")) return@runCatching null
                val bytes = response.readRawBytes()
                if (bytes.isEmpty() || bytes.size > MAX_BYTES) return@runCatching null
                val extension = when (type?.contentSubtype) {
                    "png" -> "png"
                    "webp" -> "webp"
                    else -> "jpg"
                }
                File(dir, "${UUID.randomUUID()}.$extension").apply { writeBytes(bytes) }.absolutePath
            }.onFailure { Log.w("SaveBox", "Thumbnail download failed", it) }.getOrNull()
        }
    }

    private companion object {
        const val MAX_BYTES = 5 * 1024 * 1024
    }
}
