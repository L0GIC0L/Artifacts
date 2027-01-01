package io.github.l0gic0l.artifacts.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class User(val login: String)

@Serializable
data class Owner(val login: String)

@Serializable
data class Repo(
    val id: Long,
    val name: String,
    @SerialName("full_name") val fullName: String,
    val owner: Owner,
    @SerialName("private") val isPrivate: Boolean = false,
    val fork: Boolean = false,
    val archived: Boolean = false,
    val description: String? = null,
    @SerialName("pushed_at") val pushedAt: String? = null,
)

@Serializable
data class ArtifactsResponse(
    @SerialName("total_count") val totalCount: Int,
    val artifacts: List<Artifact> = emptyList(),
)

@Serializable
data class Artifact(
    val id: Long,
    val name: String,
    @SerialName("size_in_bytes") val sizeInBytes: Long,
    @SerialName("archive_download_url") val downloadUrl: String,
    val expired: Boolean = false,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("workflow_run") val workflowRun: WorkflowRun? = null,
)

@Serializable
data class WorkflowRun(
    val id: Long? = null,
    @SerialName("head_branch") val headBranch: String? = null,
    @SerialName("head_sha") val headSha: String? = null,
)

@Serializable
data class Release(
    @SerialName("tag_name") val tag: String,
    /** What is new, in Markdown. */
    val body: String? = null,
    @SerialName("published_at") val publishedAt: String? = null,
    /** Its page on GitHub. */
    @SerialName("html_url") val page: String? = null,
    val assets: List<ReleaseAsset> = emptyList(),
)

@Serializable
data class ReleaseAsset(
    val id: Long,
    val name: String,
    val size: Long,
    /** Answers with the file itself when asked for application/octet-stream. */
    val url: String,
    /** Where anyone can download the file of a public repo, without it counting as a question to GitHub's API. */
    @SerialName("browser_download_url") val publicUrl: String = url,
    /** What GitHub worked out from the file when it was uploaded, as "sha256:…". Files from before mid-2025 have none. */
    val digest: String? = null,
) {
    val sha256 get() = digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
}
