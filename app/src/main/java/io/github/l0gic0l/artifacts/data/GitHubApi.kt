package io.github.l0gic0l.artifacts.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit

open class GitHubException(val code: Int, message: String) : IOException(message)

/** GitHub answers no more questions before [until]. */
class RateLimitException(code: Int, val until: Instant) : GitHubException(code, "Rate limit")

/** A file came that is not the one that was uploaded. */
class DamagedFileException : IOException("Not the file that was released")

/** GitHub as seen with [token], or as anyone sees it if that is blank. */
class GitHubApi(private val token: String = "", private val api: String = "https://api.github.com", private val web: String = "https://github.com") {
    private val signedIn = token.isNotBlank()

    private fun request(url: String, accept: String = "application/vnd.github+json") = Request.Builder()
        .url(url)
        .apply { if (signedIn) header("Authorization", "Bearer $token") }
        .header("Accept", accept)
        .header("X-GitHub-Api-Version", "2022-11-28")
        .build()

    private inline fun <reified T> get(url: String): T =
        client.newCall(request(url)).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw refusal(response, body)
            json.decodeFromString<T>(body)
        }

    private fun refusal(response: Response, body: String): GitHubException {
        val until = response.header("X-RateLimit-Reset")?.toLongOrNull()
        if (response.code in setOf(403, 429) && response.header("X-RateLimit-Remaining") == "0" && until != null) return RateLimitException(response.code, Instant.ofEpochSecond(until))
        return GitHubException(response.code, body.take(200))
    }

    suspend fun me(): User = withContext(Dispatchers.IO) { get("$api/user") }

    /** Every repo the token can see, most recently pushed first. Without a token, the public ones of [owner]. */
    suspend fun repos(owner: String): List<Repo> = withContext(Dispatchers.IO) {
        val from = if (signedIn) "$api/user/repos?affiliation=owner,collaborator,organization_member" else "$api/users/$owner/repos?type=owner"
        val all = mutableListOf<Repo>()
        var page = 1
        while (true) {
            val batch: List<Repo> = get("$from&per_page=100&page=$page&sort=pushed")
            all += batch
            if (batch.size < 100) break
            page++
        }
        all
    }

    suspend fun artifacts(fullName: String, perPage: Int = 100): ArtifactsResponse =
        withContext(Dispatchers.IO) {
            get("$api/repos/$fullName/actions/artifacts?per_page=$perPage")
        }

    /** The latest full release, or null if the repo has none. */
    suspend fun latestRelease(fullName: String): Release? = withContext(Dispatchers.IO) {
        if (!signedIn && !hasRelease(fullName)) return@withContext null
        try {
            get<Release>("$api/repos/$fullName/releases/latest")
        } catch (e: GitHubException) {
            if (e.code == 404) null else throw e
        }
    }

    /** Asks GitHub's website, which leads on to the latest release if there is one. That does not use up the few questions to the API. */
    private fun hasRelease(fullName: String): Boolean =
        website.newCall(Request.Builder().url("$web/$fullName/releases/latest").head().build()).execute().use { response ->
            // A renamed repo leads on to its new name first (301). Then, or if the website is not itself, the API has to say.
            if (response.code == 302) "/releases/tag/" in response.header("Location").orEmpty() else response.code != 404
        }

    /** Where to get the file of a release: only the API takes a token, which private repos need. */
    fun fileUrl(asset: ReleaseAsset) = if (signedIn) asset.url else asset.publicUrl

    /** Which app a released APK holds, without downloading all of it. */
    suspend fun apkId(asset: ReleaseAsset): ApkId = withContext(Dispatchers.IO) {
        readApkId(asset.size) { from, until ->
            val part = request(fileUrl(asset), FILE).newBuilder().header("Range", "bytes=$from-${until - 1}").build()
            client.newCall(part).execute().use { response ->
                // 200 would be the whole file.
                if (response.code != 206) throw GitHubException(response.code, "No part of ${asset.name}")
                response.body?.bytes() ?: throw IOException("Empty response")
            }
        }
    }

    /**
     * Downloads an artifact zip, or a release's file with [accept] set to [FILE]. GitHub answers with a redirect to blob storage;
     * OkHttp drops the Authorization header when the host changes, as required.
     */
    suspend fun download(url: String, dest: File, accept: String = "application/vnd.github+json", onProgress: (read: Long, total: Long) -> Unit) =
        withContext(Dispatchers.IO) {
            client.newCall(request(url, accept)).execute().use { response ->
                if (!response.isSuccessful) {
                    throw refusal(response, response.body?.string().orEmpty())
                }
                val body = response.body ?: throw IOException("Empty response")
                val total = body.contentLength()
                body.byteStream().use { input ->
                    dest.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var read = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            read += n
                            onProgress(read, total)
                        }
                    }
                }
            }
        }

    /** Downloads the file of a release to [dest], and refuses one that is not what was uploaded, as far as GitHub knows that. */
    suspend fun download(asset: ReleaseAsset, dest: File, onProgress: (read: Long) -> Unit = {}) {
        download(fileUrl(asset), dest, FILE) { read, _ -> onProgress(read) }
        val expected = asset.sha256 ?: return
        if (withContext(Dispatchers.IO) { sha256(dest) }.equals(expected, ignoreCase = true)) return
        dest.delete()
        throw DamagedFileException()
    }

    companion object {
        const val FILE = "application/octet-stream"
        val json = Json { ignoreUnknownKeys = true }
        val client: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
        private val website = client.newBuilder().followRedirects(false).build()
    }
}
