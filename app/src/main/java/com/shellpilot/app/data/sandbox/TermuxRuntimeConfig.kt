package com.shellpilot.app.data.sandbox

import android.content.Context
import android.os.Build
import java.io.File

/**
 * Configuration and path resolution for the self-contained Termux-compatible
 * Linux runtime environment on Android ARM64.
 */
object TermuxRuntimeConfig {

  const val RUNTIME_VERSION = "2026.04.1"
  const val DEFAULT_ARCH = "aarch64"
  const val ANDROID_ARM64_ABI = "arm64-v8a"

  // Primary and fallback repositories for Termux-compatible packages
  const val TERMUX_MAIN_REPO_URL = "https://packages.termux.dev/apt/termux-main"
  const val TERMUX_MIRROR_BFSU = "https://mirrors.bfsu.edu.cn/termux/termux-main"
  const val TERMUX_MIRROR_TUNA = "https://mirrors.tuna.tsinghua.edu.cn/termux/termux-main"

  // Upstream bootstrap rootfs URLs for Android ARM64
  const val BOOTSTRAP_ARM64_URL =
    "https://github.com/termux/termux-packages/releases/latest/download/bootstrap-aarch64.zip"

  // Standard development toolchain package groups
  val ESSENTIAL_PACKAGES = listOf("bash", "coreutils", "curl", "ca-certificates")
  val DEV_PACKAGES_GIT = listOf("git")
  val DEV_PACKAGES_PYTHON = listOf("python", "python-pip")
  val DEV_PACKAGES_NODE = listOf("nodejs", "nodejs-lts")
  val DEV_PACKAGES_GOLANG = listOf("golang")
  val DEV_PACKAGES_BUILD = listOf("make", "clang", "tar", "gzip")

  /**
   * Verifies if the host Android device is 64-bit ARM compatible.
   */
  fun isArm64Compatible(): Boolean {
    val supported = Build.SUPPORTED_ABIS ?: return false
    return supported.any { it.equals(ANDROID_ARM64_ABI, ignoreCase = true) || it.contains("arm64", ignoreCase = true) }
  }

  /**
   * Detects current device ABI list as a human-readable string.
   */
  fun detectedAbis(): String =
    Build.SUPPORTED_ABIS?.joinToString(", ") ?: ANDROID_ARM64_ABI

  /**
   * Resolves the application-private prefix directory where Linux packages reside.
   * e.g., /data/data/com.shellpilot.app/files/usr or app_files/ubuntu-rootfs/usr
   */
  fun resolvePrefixDir(context: Context): File {
    val base = context.filesDir ?: File("/data/data/com.shellpilot.app/files")
    val rootfs = File(base, "ubuntu-rootfs")
    return if (rootfs.exists()) File(rootfs, "usr") else File(base, "usr")
  }

  /**
   * Resolves the persistent project directory shared by both terminal and AI agent.
   */
  fun resolveProjectsDir(context: Context): File {
    val base = context.filesDir ?: File("/data/data/com.shellpilot.app/files")
    val rootfs = File(base, "ubuntu-rootfs")
    val projectsDir = File(rootfs, "root/projects")
    if (!projectsDir.exists()) {
      projectsDir.mkdirs()
    }
    return projectsDir
  }

  /**
   * Resolves the guest home directory.
   */
  fun resolveHomeDir(context: Context): File {
    val base = context.filesDir ?: File("/data/data/com.shellpilot.app/files")
    val rootfs = File(base, "ubuntu-rootfs")
    val homeDir = File(rootfs, "root")
    if (!homeDir.exists()) {
      homeDir.mkdirs()
    }
    return homeDir
  }

  /**
   * Builds the comprehensive guest PATH environment variable.
   * Ensures project local node_modules/.bin, user local bins, and system bins are in search path.
   */
  fun buildGuestPath(projectId: String? = null): String {
    val cleanId = projectId?.trim()?.takeIf { it.matches(Regex("^[a-zA-Z0-9_-]{1,64}$")) }
    val projectBin = cleanId?.let { "/root/projects/$it/node_modules/.bin:" }.orEmpty()
    return "${projectBin}/root/projects/node_modules/.bin:/root/.npm-global/bin:/root/.local/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
  }

  /**
   * Builds the guest NODE_PATH environment variable.
   */
  fun buildGuestNodePath(projectId: String? = null): String {
    val cleanId = projectId?.trim()?.takeIf { it.matches(Regex("^[a-zA-Z0-9_-]{1,64}$")) }
    val projectModules = cleanId?.let { "/root/projects/$it/node_modules:" }.orEmpty()
    return "${projectModules}/root/projects/node_modules:/usr/local/lib/node_modules:/root/.npm-global/lib/node_modules"
  }

  /**
   * Builds standard Linux environment variables for non-interactive and interactive sessions.
   */
  fun buildStandardEnvironment(
    projectId: String? = null,
    cols: Int = 80,
    rows: Int = 28,
  ): Map<String, String> =
    mapOf(
      "HOME" to "/root",
      "TMPDIR" to "/tmp",
      "TERM" to "xterm-256color",
      "COLORTERM" to "truecolor",
      "LANG" to "C.UTF-8",
      "PATH" to buildGuestPath(projectId),
      "NODE_PATH" to buildGuestNodePath(projectId),
      "npm_config_prefix" to "/root/.npm-global",
      "npm_config_cache" to "/root/.npm",
      "NPM_CONFIG_PREFIX" to "/root/.npm-global",
      "NPM_CONFIG_CACHE" to "/root/.npm",
      "npm_config_userconfig" to "/root/.npmrc",
      "NPM_CONFIG_USERCONFIG" to "/root/.npmrc",
      "COLUMNS" to cols.coerceIn(20, 300).toString(),
      "LINES" to rows.coerceIn(8, 120).toString(),
      "DEBIAN_FRONTEND" to "noninteractive",
      "DEBCONF_NONINTERACTIVE_SEEN" to "true",
      "NEEDRESTART_MODE" to "a",
      "NEEDRESTART_SUSPEND" to "1",
      "APT_LISTCHANGES_FRONTEND" to "none",
      "UCF_FORCE_CONFFOLD" to "1",
    )
}
