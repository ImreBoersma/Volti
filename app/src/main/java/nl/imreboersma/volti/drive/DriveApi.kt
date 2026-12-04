package nl.imreboersma.volti.drive

import android.net.TrafficStats
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

/** Volti's tag on its Google Drive traffic. */
private const val DRIVE_TRAFFIC_TAG = 0x766F6C74 // "volt"

// A request stops when Drive does not answer. On a stage with bad Wi-Fi, I must not wait minutes for it.
private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 30_000

/** The most Volti reads of one answer from Drive (not a download). Much more than a full page, less than memory. */
private const val MAX_ANSWER_BYTES = 8 * 1024 * 1024

/** Drive refused. [status] is the HTTP status. 401 means that the access token expired, 403 and 404 mean no access. */
class DriveException(val status: Int, message: String) : IOException(message)

/**
 * The read-only calls that Volti makes to the REST API of Drive, over plain HTTPS. There is no client library, so
 * Volti can reach nothing more than this. [token] is the access token from the Authorization API.
 */
class DriveApi(private val token: String) {

    suspend fun folderInfo(folder: DriveFolderLink): DriveFolderInfo =
        parseFolderInfo(get("files/${folder.id}?fields=name,mimeType&supportsAllDrives=true", folder))

    suspend fun listPage(folder: DriveFolderLink, pageToken: String?): DrivePage {
        // parseFolderLink and walkDriveFolder check the IDs.
        val query = "'${folder.id}' in parents and trashed = false"
        val params = buildString {
            append("files?q=").append(encode(query))
            append("&fields=").append(encode("nextPageToken,files(id,name,mimeType,md5Checksum,size,resourceKey)"))
            append("&pageSize=1000&supportsAllDrives=true&includeItemsFromAllDrives=true")
            if (pageToken != null) append("&pageToken=").append(encode(pageToken))
        }
        return parsePage(get(params, folder))
    }

    /** The content of the file, given to [read] as it arrives. */
    suspend fun <T> download(file: DriveFolderLink, read: (InputStream) -> T): T =
        request("files/${file.id}?alt=media&supportsAllDrives=true", file, read)

    /** An answer as text, at most [MAX_ANSWER_BYTES]: a page of 1,000 files is a few hundred kB. */
    private suspend fun get(path: String, folder: DriveFolderLink): String = request(path, folder) { input ->
        val bytes = input.readNBytes(MAX_ANSWER_BYTES + 1)
        if (bytes.size > MAX_ANSWER_BYTES) throw IOException("Drive's answer is larger than $MAX_ANSWER_BYTES bytes")
        bytes.decodeToString()
    }

    private suspend fun <T> request(path: String, item: DriveFolderLink, read: (InputStream) -> T): T =
        withContext(Dispatchers.IO) {
            // Tagged, so Android counts the data use as Volti's Drive traffic (and StrictMode sees no untagged socket).
            TrafficStats.setThreadStatsTag(DRIVE_TRAFFIC_TAG)
            val connection = URL("https://www.googleapis.com/drive/v3/$path").openConnection() as HttpsURLConnection
            // A connect or read blocks, and does not see that Volti no longer wants it (a setlist's time limit, the
            // sync stopped). Volti closes the connection under it, and it ends there.
            val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    connection.disconnect()
                }
            }
            try {
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.setRequestProperty("Authorization", "Bearer $token")
                item.resourceKey?.let { connection.setRequestProperty("X-Goog-Drive-Resource-Keys", "${item.id}/$it") }
                val status = connection.responseCode
                if (status != HttpURLConnection.HTTP_OK) throw DriveException(status, "Drive answered $status")
                connection.inputStream.use(read)
            } catch (e: IOException) {
                // Closed because Volti no longer wants it. That is not a network problem, so say that it was stopped.
                ensureActive()
                throw e
            } finally {
                closer.cancel()
                connection.disconnect()
                TrafficStats.clearThreadStatsTag()
            }
        }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
}
