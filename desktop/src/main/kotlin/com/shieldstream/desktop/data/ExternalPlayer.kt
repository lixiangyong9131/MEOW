package com.shieldstream.desktop.data

import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.net.URI

data class ExternalPlayerOption(
    val id: String,
    val label: String,
    val executable: String,
    val argsForUrl: (String) -> List<String>,
)

object DesktopSystemUtils {
    fun copyToClipboard(text: String) {
        runCatching {
            val selection = StringSelection(text)
            Toolkit.getDefaultToolkit().systemClipboard.setContents(selection, selection)
        }
    }

    fun openFolder(dir: File) {
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(dir)
            }
        }
    }

    fun pickSubtitleFile(): File? {
        val dialog = FileDialog(null as Frame?, "Select Subtitle (.srt / .vtt / .ass)", FileDialog.LOAD)
        dialog.setFilenameFilter { _, name ->
            val lower = name.lowercase()
            lower.endsWith(".srt") || lower.endsWith(".vtt") || lower.endsWith(".ass") || lower.endsWith(".ssa")
        }
        dialog.isVisible = true
        val fileName = dialog.file ?: return null
        val dir = dialog.directory ?: return null
        return File(dir, fileName)
    }

    fun detectExternalPlayers(): List<ExternalPlayerOption> {
        val os = System.getProperty("os.name").lowercase()
        val found = ArrayList<ExternalPlayerOption>()
        if (os.contains("mac")) {
            if (File("/Applications/IINA.app").exists()) {
                val cli = File("/Applications/IINA.app/Contents/MacOS/iina-cli")
                found += ExternalPlayerOption(
                    id = "iina",
                    label = "IINA",
                    executable = if (cli.exists()) cli.absolutePath else "open",
                    argsForUrl = { url ->
                        if (cli.exists()) listOf(cli.absolutePath, "--no-stdin", url)
                        else listOf("open", "-a", "IINA", url)
                    },
                )
            }
            if (File("/Applications/VLC.app").exists()) {
                found += ExternalPlayerOption(
                    id = "vlc",
                    label = "VLC",
                    executable = "open",
                    argsForUrl = { url -> listOf("open", "-a", "VLC", url) },
                )
            }
            findOnPath("mpv")?.let { mpv ->
                found += ExternalPlayerOption(
                    id = "mpv",
                    label = "mpv",
                    executable = mpv,
                    argsForUrl = { url -> listOf(mpv, url) },
                )
            }
        } else if (os.contains("win")) {
            val candidates = listOf(
                Triple("potplayer", "PotPlayer", listOf("C:\\Program Files\\DAUM\\PotPlayer\\PotPlayerMini64.exe", "C:\\Program Files (x86)\\DAUM\\PotPlayer\\PotPlayerMini.exe")),
                Triple("vlc", "VLC", listOf("C:\\Program Files\\VideoLAN\\VLC\\vlc.exe", "C:\\Program Files (x86)\\VideoLAN\\VLC\\vlc.exe")),
                Triple("mpv", "mpv", listOfNotNull(findOnPath("mpv.exe"), "C:\\Program Files\\mpv\\mpv.exe")),
            )
            for ((id, label, paths) in candidates) {
                val exe = paths.firstOrNull { File(it).exists() } ?: continue
                found += ExternalPlayerOption(
                    id = id,
                    label = label,
                    executable = exe,
                    argsForUrl = { url -> listOf(exe, url) },
                )
            }
        }
        return found
    }

    fun launchExternalPlayer(player: ExternalPlayerOption?, url: String): Boolean {
        if (url.isBlank()) return false
        return runCatching {
            if (player != null) {
                ProcessBuilder(player.argsForUrl(url)).start()
                true
            } else if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(URI(url))
                true
            } else {
                false
            }
        }.getOrDefault(false)
    }

    private fun findOnPath(cmd: String): String? {
        val pathEnv = System.getenv("PATH") ?: return null
        return pathEnv.split(File.pathSeparatorChar)
            .map { File(it, cmd) }
            .firstOrNull { it.exists() && it.canExecute() }
            ?.absolutePath
    }
}
