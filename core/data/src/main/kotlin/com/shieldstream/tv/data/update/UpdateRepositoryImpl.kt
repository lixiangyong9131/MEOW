package com.shieldstream.tv.data.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import com.shieldstream.tv.domain.AppUpdate
import com.shieldstream.tv.domain.AppVersion
import com.shieldstream.tv.domain.UpdateRepository
import com.shieldstream.tv.domain.UpdateState
import com.shieldstream.tv.strings.R as StringsR
import com.shieldstream.tv.strings.Texts
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UpdateRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    base: OkHttpClient,
    private val json: Json,
    private val version: AppVersion,
    private val texts: Texts,
) : UpdateRepository {

    override val currentVersion: String = version.name

    private val apiClient = base.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val probeClient = base.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    private val downloadClient = base.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _promptDismissed = MutableStateFlow(false)
    override val promptDismissed: StateFlow<Boolean> = _promptDismissed.asStateFlow()

    private val _showCheckResultPrompt = MutableStateFlow(false)
    override val showCheckResultPrompt: StateFlow<Boolean> = _showCheckResultPrompt.asStateFlow()

    private var checkJob: Job? = null
    private var downloadJob: Job? = null
    @Volatile private var manualCheckPending = false

    @Volatile private var lastApk: File? = null
    @Volatile private var lastWithDm = false

    init {
        cleanupStaleApks()
        restoreCachedReadyUpdate()?.let { cached ->
            _promptDismissed.value = true
            _state.value = UpdateState.ReadyToInstall(cached)
        }

        UpdateInstallReceiver.onSuccess = {
            cleanupAllCachedApks()
            manualCheckPending = false
            _showCheckResultPrompt.value = false
            _promptDismissed.value = true
            _state.value = UpdateState.UpToDate(version.name)
        }
        UpdateInstallReceiver.onFailure = { status, message ->
            val update = (_state.value as? UpdateState.Installing)?.update
                ?: (_state.value as? UpdateState.ReadyToInstall)?.update
            val apk = lastApk
            if (lastWithDm && status != PackageInstaller.STATUS_FAILURE_ABORTED && apk != null && apk.exists()) {
                Log.w(TAG, "Instalación con perfil fallida ($status): se reintenta sin él")
                scope.launch {
                    runCatching { install(apk, withProfile = false) }
                        .onFailure { _state.value = UpdateState.Failed(message, update) }
                }
            } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED && update != null && isApkFileValid(apk, update.sizeBytes)) {
                _promptDismissed.value = true
                _state.value = UpdateState.ReadyToInstall(update)
            } else {
                _state.value = UpdateState.Failed(message, update)
            }
        }
    }

    override fun check(manual: Boolean) {
        if (version.isDebug && !manual) return
        val now = System.currentTimeMillis()
        if (!manual && now - prefs.getLong(KEY_LAST_CHECK, 0) < AUTO_CHECK_INTERVAL_MS) return
        launchCheck(manual = manual, force = manual)
    }

    override fun checkIfIdle() {
        if (_state.value !is UpdateState.Idle) return
        launchCheck(manual = false, force = false)
    }

    private fun launchCheck(manual: Boolean, force: Boolean) {
        if (downloadJob?.isActive == true) {
            if (manual) _promptDismissed.value = false
            return
        }
        val currentState = _state.value
        if (checkJob?.isActive == true) {
            if (manual) {
                manualCheckPending = true
                _showCheckResultPrompt.value = true
                _promptDismissed.value = false
                if (currentState !is UpdateState.ReadyToInstall &&
                    currentState !is UpdateState.NeedsPermission &&
                    currentState !is UpdateState.Installing
                ) {
                    _state.value = UpdateState.Checking
                }
            }
            return
        }
        if (!force && (currentState is UpdateState.ReadyToInstall || currentState is UpdateState.NeedsPermission || currentState is UpdateState.Installing)) {
            return
        }

        if (manual) {
            manualCheckPending = true
            _showCheckResultPrompt.value = true
            _promptDismissed.value = false
            if (currentState !is UpdateState.ReadyToInstall && currentState !is UpdateState.NeedsPermission) {
                _state.value = UpdateState.Checking
            }
        } else if (!manualCheckPending) {
            _showCheckResultPrompt.value = false
        }

        checkJob = scope.launch {
            val now = System.currentTimeMillis()
            runCatching { fetchLatest() }
                .onSuccess { latest ->
                    val revealPrompt = manual || manualCheckPending
                    manualCheckPending = false
                    prefs.edit().putLong(KEY_LAST_CHECK, now).apply()
                    if (latest != null && isNewer(latest.version, version.name)) {
                        val readyApk = existingReadyApk(latest)
                        if (readyApk != null) {
                            saveCachedUpdate(latest)
                            _state.value = UpdateState.ReadyToInstall(latest)
                        } else {
                            _state.value = UpdateState.Available(version.name, latest)
                        }
                        if (revealPrompt) _promptDismissed.value = false
                    } else {
                        cleanupAllCachedApks()
                        _state.value = UpdateState.UpToDate(version.name)
                        if (revealPrompt) _promptDismissed.value = false
                    }
                }
                .onFailure { err ->
                    val revealPrompt = manual || manualCheckPending
                    manualCheckPending = false
                    Log.w(TAG, "No se pudo comprobar: ${err.message}")
                    val cached = restoreCachedReadyUpdate()
                    _state.value = when {
                        cached != null -> UpdateState.ReadyToInstall(cached)
                        revealPrompt -> UpdateState.Failed(texts.get(StringsR.string.data_couldn_t_check_for_a_new_version), null)
                        else -> UpdateState.Idle
                    }
                    if (revealPrompt) _promptDismissed.value = false
                }
        }
    }

    override fun downloadAndInstall() {
        if (downloadJob?.isActive == true) {
            _promptDismissed.value = false
            return
        }
        val update = when (val s = _state.value) {
            is UpdateState.Available -> s.update
            is UpdateState.ReadyToInstall -> s.update
            is UpdateState.NeedsPermission -> s.update
            is UpdateState.Installing -> s.update
            is UpdateState.Failed -> s.update ?: return
            else -> return
        }

        val cachedApk = existingReadyApk(update)
        if (cachedApk != null) {
            triggerInstall(update, cachedApk)
            return
        }

        downloadJob = scope.launch {
            runCatching {
                val apk = download(update)
                saveCachedUpdate(update)
                _state.value = UpdateState.ReadyToInstall(update)
                _promptDismissed.value = false
                apk
            }.onFailure { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "Actualización fallida: ${err.message}")
                _state.value = UpdateState.Failed(
                    texts.get(StringsR.string.data_couldn_t_download_the_update_try_again),
                    update,
                )
                _promptDismissed.value = false
            }
        }
    }

    override fun openPrompt() {
        _promptDismissed.value = false
    }

    override fun dismissPrompt() {
        manualCheckPending = false
        _showCheckResultPrompt.value = false
        _promptDismissed.value = true
    }

    private fun triggerInstall(update: AppUpdate, apk: File) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            _state.value = UpdateState.NeedsPermission(update)
            _promptDismissed.value = false
            return
        }
        scope.launch {
            _state.value = UpdateState.Installing(update)
            runCatching { install(apk) }
                .onFailure { err ->
                    Log.w(TAG, "Instalación fallida: ${err.message}")
                    _state.value = UpdateState.Failed(
                        texts.get(StringsR.string.data_couldn_t_install_the_update),
                        update,
                    )
                    _promptDismissed.value = false
                }
        }
    }

    // ------------------------------------------------------------------ GitHub + China mirrors

    private suspend fun fetchLatest(): AppUpdate? = coroutineScope {
        val apiUrl = "https://api.github.com/repos/${version.updateRepo}/releases/latest"
        val candidates = buildApiMirrorUrls(apiUrl)
        val resultChannel = Channel<Result<AppUpdate?>>(candidates.size)
        val jobs = candidates.map { url ->
            launch(Dispatchers.IO) {
                val attempt = runCatching { fetchReleaseFromUrl(url) }
                resultChannel.trySend(attempt)
            }
        }
        var lastError: Throwable? = null
        try {
            repeat(candidates.size) {
                val attempt = resultChannel.receive()
                if (attempt.isSuccess) {
                    jobs.forEach { it.cancel() }
                    return@coroutineScope attempt.getOrNull()
                }
                lastError = attempt.exceptionOrNull()
            }
        } finally {
            jobs.forEach { it.cancel() }
            resultChannel.close()
        }
        throw (lastError ?: IllegalStateException("GitHub release fetch failed"))
    }

    private fun fetchReleaseFromUrl(url: String): AppUpdate? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "MEOW/${version.name}")
            .build()
        apiClient.newCall(request).execute().use { response ->
            val contentType = response.header("Content-Type").orEmpty()
            val rawBody = response.body?.string().orEmpty()
            if (isConfirmedReleaseMissing(response.code, contentType, rawBody)) return null
            check(response.isSuccessful) { "GitHub HTTP ${response.code}" }
            check(!contentType.contains("text/html", ignoreCase = true)) { "Invalid mirror HTML response" }
            val release = json.parseToJsonElement(rawBody) as? JsonObject
                ?: error("Invalid GitHub release JSON")
            if (release["draft"]?.jsonPrimitive?.contentOrNull == "true") return null
            val tag = release["tag_name"]?.jsonPrimitive?.contentOrNull
                ?: error("Missing release tag_name")
            val assets = (release["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val apk = assets.firstOrNull { it.string("name") == APK_NAME }
                ?: assets.firstOrNull { it.string("name")?.endsWith(".apk", ignoreCase = true) == true }
                ?: return null
            return AppUpdate(
                version = tag.removePrefix("v"),
                notes = release["body"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                apkUrl = apk.string("browser_download_url") ?: return null,
                sizeBytes = apk["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
        }
    }

    private suspend fun download(update: AppUpdate): File {
        val dir = updatesDir().apply { mkdirs() }
        cleanupOtherApks(keepVersion = update.version)
        val finalFile = apkFileForVersion(update.version)
        val partFile = File(dir, "MEOW-${update.version}.apk.part")
        _state.value = UpdateState.Downloading(update, 0f)

        val candidateUrls = buildDownloadMirrorUrls(update.apkUrl)
        val rankedUrls = rankReachableMirrors(candidateUrls)
        var lastError: Throwable? = null

        for (url in rankedUrls) {
            val attempt = runCatching {
                partFile.delete()
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "MEOW/${version.name}")
                    .build()
                downloadClient.newCall(request).execute().use { response ->
                    check(response.isSuccessful) { "Descarga HTTP ${response.code}" }
                    val contentType = response.header("Content-Type").orEmpty()
                    check(!contentType.contains("text/html", ignoreCase = true)) { "Invalid mirror HTML response" }
                    val body = checkNotNull(response.body)
                    val total = body.contentLength().takeIf { it > 0 } ?: update.sizeBytes
                    body.byteStream().use { input ->
                        partFile.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var read = 0L
                            var lastShown = 0f
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n)
                                read += n
                                if (total > 0) {
                                    val progress = (read.toFloat() / total).coerceIn(0f, 1f)
                                    if (progress - lastShown >= 0.01f) {
                                        lastShown = progress
                                        _state.value = UpdateState.Downloading(update, progress)
                                    }
                                }
                            }
                        }
                    }
                    check(isApkFileValid(partFile, total)) {
                        "Downloaded APK invalid (${partFile.length()} vs $total bytes)"
                    }
                    finalFile.delete()
                    if (!partFile.renameTo(finalFile)) {
                        partFile.copyTo(finalFile, overwrite = true)
                        partFile.delete()
                    }
                }
            }
            if (attempt.isSuccess) return finalFile
            partFile.delete()
            lastError = attempt.exceptionOrNull()
            Log.w(TAG, "Mirror failed ($url): ${lastError?.message}")
        }
        throw (lastError ?: IllegalStateException("All update download mirrors failed"))
    }

    private suspend fun rankReachableMirrors(urls: List<String>): List<String> {
        if (urls.size <= 1) return urls
        val ranked = withTimeoutOrNull(3_500L) {
            coroutineScope {
                val hits = Channel<Pair<String, Long>>(urls.size)
                val jobs = urls.map { url ->
                    launch(Dispatchers.IO) {
                        val started = System.nanoTime()
                        val ok = runCatching {
                            val req = Request.Builder()
                                .url(url)
                                .header("User-Agent", "MEOW/${version.name}")
                                .header("Range", "bytes=0-0")
                                .build()
                            probeClient.newCall(req).execute().use { resp ->
                                val ct = resp.header("Content-Type").orEmpty()
                                resp.isSuccessful && !ct.contains("text/html", ignoreCase = true)
                            }
                        }.getOrDefault(false)
                        if (ok) {
                            hits.trySend(url to (System.nanoTime() - started))
                        } else {
                            hits.trySend(url to Long.MAX_VALUE)
                        }
                    }
                }
                val latencies = mutableListOf<Pair<String, Long>>()
                repeat(urls.size) { latencies += hits.receive() }
                jobs.forEach { it.cancel() }
                hits.close()
                latencies.filter { it.second != Long.MAX_VALUE }.sortedBy { it.second }.map { it.first }
            }
        }.orEmpty()
        return (ranked + urls).distinct()
    }

    // ------------------------------------------------------------------ Cache & Install

    private fun updatesDir(): File = File(context.cacheDir, "updates")

    private fun apkFileForVersion(targetVersion: String): File =
        File(updatesDir(), "MEOW-$targetVersion.apk")

    private fun existingReadyApk(update: AppUpdate): File? {
        val file = apkFileForVersion(update.version)
        return file.takeIf { isApkFileValid(it, update.sizeBytes) }
    }

    private fun saveCachedUpdate(update: AppUpdate) {
        prefs.edit()
            .putString(KEY_CACHED_VERSION, update.version)
            .putString(KEY_CACHED_NOTES, update.notes)
            .putString(KEY_CACHED_URL, update.apkUrl)
            .putLong(KEY_CACHED_SIZE, update.sizeBytes)
            .apply()
    }

    private fun restoreCachedReadyUpdate(): AppUpdate? {
        val cachedVer = prefs.getString(KEY_CACHED_VERSION, null)?.takeIf { it.isNotBlank() } ?: return null
        if (!isNewer(cachedVer, version.name)) {
            cleanupAllCachedApks()
            return null
        }
        val size = prefs.getLong(KEY_CACHED_SIZE, 0L)
        val file = apkFileForVersion(cachedVer)
        if (!isApkFileValid(file, size)) return null
        return AppUpdate(
            version = cachedVer,
            notes = prefs.getString(KEY_CACHED_NOTES, "").orEmpty(),
            apkUrl = prefs.getString(KEY_CACHED_URL, "").orEmpty(),
            sizeBytes = size.takeIf { it > 0L } ?: file.length(),
        )
    }

    private fun cleanupStaleApks() {
        val dir = updatesDir()
        if (!dir.exists()) return
        dir.listFiles()?.forEach { file ->
            if (file.name.endsWith(".part")) {
                file.delete()
                return@forEach
            }
            val fileVersion = file.name
                .takeIf { it.startsWith("MEOW-") && it.endsWith(".apk") }
                ?.removePrefix("MEOW-")
                ?.removeSuffix(".apk")
            if (fileVersion == null || !isNewer(fileVersion, version.name)) {
                file.delete()
            }
        }
        val cachedVer = prefs.getString(KEY_CACHED_VERSION, null)
        if (cachedVer != null && !isNewer(cachedVer, version.name)) {
            clearCachedPrefs()
        }
    }

    private fun cleanupOtherApks(keepVersion: String) {
        val dir = updatesDir()
        if (!dir.exists()) return
        val keepName = "MEOW-$keepVersion.apk"
        dir.listFiles()?.forEach { file ->
            if (file.name != keepName) file.delete()
        }
    }

    private fun cleanupAllCachedApks() {
        updatesDir().listFiles()?.forEach { it.delete() }
        clearCachedPrefs()
    }

    private fun clearCachedPrefs() {
        prefs.edit()
            .remove(KEY_CACHED_VERSION)
            .remove(KEY_CACHED_NOTES)
            .remove(KEY_CACHED_URL)
            .remove(KEY_CACHED_SIZE)
            .apply()
    }

    private fun install(apk: File, withProfile: Boolean = true) {
        val dm = if (withProfile) runCatching { dexMetadata(apk) }.getOrNull() else null
        lastApk = apk
        lastWithDm = dm != null
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            .apply { setAppPackageName(context.packageName) }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("bambi.apk", 0, apk.length()).use { output ->
                    input.copyTo(output)
                    session.fsync(output)
                }
            }
            if (dm != null) {
                session.openWrite("bambi.dm", 0, dm.size.toLong()).use { output ->
                    output.write(dm)
                    session.fsync(output)
                }
            }
            val intent = Intent(context, UpdateInstallReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(context, sessionId, intent, flags)
            session.commit(pending.intentSender)
        }
    }

    private fun dexMetadata(apk: File): ByteArray? {
        if (Build.VERSION.SDK_INT !in 28..30) return null
        val profile = ZipFile(apk).use { zip ->
            val entry = zip.getEntry("assets/dexopt/baseline.prof") ?: return null
            zip.getInputStream(entry).use { it.readBytes() }
        }
        val header = "pro\u0000010\u0000".toByteArray(Charsets.ISO_8859_1)
        if (profile.size <= header.size || !profile.copyOfRange(0, header.size).contentEquals(header)) return null
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val entry = ZipEntry("primary.prof").apply {
                method = ZipEntry.STORED
                size = profile.size.toLong()
                compressedSize = profile.size.toLong()
                crc = CRC32().apply { update(profile) }.value
            }
            zip.putNextEntry(entry)
            zip.write(profile)
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    private fun JsonObject.string(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull

    companion object {
        private const val TAG = "Update"
        private const val KEY_LAST_CHECK = "last_check"
        private const val KEY_CACHED_VERSION = "cached_version"
        private const val KEY_CACHED_NOTES = "cached_notes"
        private const val KEY_CACHED_URL = "cached_apk_url"
        private const val KEY_CACHED_SIZE = "cached_size_bytes"
        private const val AUTO_CHECK_INTERVAL_MS = 6 * 3_600_000L
        private const val MIN_APK_BYTES = 1_000_000L
        const val APK_NAME = "Bambi.apk"

        internal fun isConfirmedReleaseMissing(code: Int, contentType: String, body: String): Boolean =
            code == 404 &&
                !contentType.contains("text/html", ignoreCase = true) &&
                body.contains("Not Found", ignoreCase = true)

        internal fun buildApiMirrorUrls(apiUrl: String): List<String> = listOf(
            "https://hk.gh-proxy.org/$apiUrl",
            "https://edgeone.gh-proxy.org/$apiUrl",
            "https://gh-proxy.com/$apiUrl",
            apiUrl,
        )

        internal fun buildDownloadMirrorUrls(apkUrl: String): List<String> =
            if (apkUrl.startsWith("https://github.com/")) {
                listOf(
                    "https://hk.gh-proxy.org/$apkUrl",
                    "https://edgeone.gh-proxy.org/$apkUrl",
                    "https://gh-proxy.com/$apkUrl",
                    "https://ghfast.top/$apkUrl",
                    apkUrl,
                )
            } else {
                listOf(apkUrl)
            }

        internal fun isApkFileValid(file: File?, expectedBytes: Long): Boolean {
            if (file == null || !file.exists() || !file.isFile) return false
            val len = file.length()
            if (len <= MIN_APK_BYTES) return false
            return expectedBytes <= 0L || len == expectedBytes
        }

        /** "1.0.10" > "1.0.9"; ignora sufijos ("-pruebas"). */
        fun isNewer(candidate: String, current: String): Boolean {
            fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val a = parts(candidate)
            val b = parts(current)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
