package com.shellpilot.app.data.sandbox

import android.system.Os
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream

/**
 * Pure-Kotlin streaming POSIX/USTAR + PAX + GNU tar.gz extractor.
 * Avoids external archive dependencies and handles Linux symlinks,
 * hardlinks, executable permission bits, and Zip-Slip path validation.
 */
object TarGzExtractor {

  private const val BLOCK_SIZE = 512

  data class ExtractionStats(
    val filesExtracted: Int,
    val directoriesCreated: Int,
    val symlinksCreated: Int,
  )

  fun extract(
    tarGzStream: InputStream,
    destinationDir: File,
    onProgress: (entriesProcessed: Int, bytesWritten: Long) -> Unit = { _, _ -> },
  ): ExtractionStats {
    if (!destinationDir.exists()) {
      destinationDir.mkdirs()
    }
    val destCanonical = destinationDir.canonicalPath

    var filesExtracted = 0
    var directoriesCreated = 0
    var symlinksCreated = 0
    var bytesWritten = 0L
    var entriesProcessed = 0

    var gnuLongName: String? = null
    var gnuLongLink: String? = null
    var paxPath: String? = null
    var paxLinkPath: String? = null
    val pendingHardLinks = mutableListOf<Pair<File, String>>()

    GZIPInputStream(BufferedInputStream(tarGzStream, 64 * 1024)).use { gzip ->
      val header = ByteArray(BLOCK_SIZE)
      val copyBuf = ByteArray(32 * 1024)

      while (true) {
        val readHeader = readFully(gzip, header, 0, BLOCK_SIZE)
        if (readHeader == 0 || (readHeader == BLOCK_SIZE && isAllZero(header))) {
          break
        }
        if (readHeader != BLOCK_SIZE) {
          throw IllegalStateException("Truncated tar archive header.")
        }
        validateHeaderChecksum(header)

        val rawName = parseTarString(header, 0, 100)
        val rawPrefix = parseTarString(header, 345, 155)
        val mode = parseOctal(header, 100, 8)
        val size = parseOctal(header, 124, 12)
        if (size < 0L) throw IllegalStateException("Invalid negative tar entry size.")
        val typeFlag = header[156].toInt().toChar()
        val rawLinkName = parseTarString(header, 157, 100)

        when (typeFlag) {
          'L' -> {
            gnuLongName = readPayloadString(gzip, size)
            skipPadding(gzip, size)
            continue
          }
          'K' -> {
            gnuLongLink = readPayloadString(gzip, size)
            skipPadding(gzip, size)
            continue
          }
          'x', 'g' -> {
            val paxBytes = readPayloadBytes(gzip, size)
            skipPadding(gzip, size)
            val paxMap = parsePaxRecords(paxBytes.toString(Charsets.UTF_8))
            if (typeFlag == 'x') {
              paxPath = paxMap["path"]
              paxLinkPath = paxMap["linkpath"]
            }
            continue
          }
        }

        val resolvedName =
          (paxPath ?: gnuLongName ?: if (rawPrefix.isNotEmpty()) "$rawPrefix/$rawName" else rawName)
            .trimStart('/')
            .removePrefix("./")
        val resolvedLink = paxLinkPath ?: gnuLongLink ?: rawLinkName

        gnuLongName = null
        gnuLongLink = null
        paxPath = null
        paxLinkPath = null

        if (resolvedName.isEmpty() || resolvedName == ".") {
          skipFully(gzip, size)
          skipPadding(gzip, size)
          continue
        }

        val outFile = File(destinationDir, resolvedName)
        val outCanonical = outFile.canonicalPath
        if (outCanonical != destCanonical && !outCanonical.startsWith("$destCanonical${File.separator}")) {
          throw SecurityException("Blocked unsafe tar path outside rootfs: $resolvedName")
        }

        when (typeFlag) {
          '5' -> {
            if (!outFile.exists()) {
              outFile.mkdirs()
              directoriesCreated++
            }
            skipFully(gzip, size)
            skipPadding(gzip, size)
          }
          '2' -> {
            outFile.parentFile?.mkdirs()
            if (outFile.exists()) {
              outFile.delete()
            }
            val created =
              runCatching {
                  Os.symlink(resolvedLink, outFile.absolutePath)
                  true
                }
                .getOrDefault(false)
            if (created) {
              symlinksCreated++
            }
            skipFully(gzip, size)
            skipPadding(gzip, size)
          }
          '1' -> {
            outFile.parentFile?.mkdirs()
            val linkTargetRel = resolvedLink.trimStart('/').removePrefix("./")
            pendingHardLinks.add(outFile to linkTargetRel)
            skipFully(gzip, size)
            skipPadding(gzip, size)
          }
          '0', '\u0000' -> {
            outFile.parentFile?.mkdirs()
            if (outFile.exists()) {
              outFile.delete()
            }
            FileOutputStream(outFile).use { fos ->
              var remaining = size
              while (remaining > 0L) {
                val toRead = minOf(copyBuf.size.toLong(), remaining).toInt()
                val n = gzip.read(copyBuf, 0, toRead)
                if (n <= 0) {
                  throw IllegalStateException("Truncated tar entry payload: $resolvedName")
                }
                fos.write(copyBuf, 0, n)
                remaining -= n
                bytesWritten += n
              }
            }
            skipPadding(gzip, size)
            val isExecutable = (mode and 0b001_001_001L) != 0L
            if (isExecutable) {
              outFile.setExecutable(true, false)
            }
            filesExtracted++
          }
          else -> {
            // Skip character/block devices, FIFOs, and vendor-specific metadata entries safely
            skipFully(gzip, size)
            skipPadding(gzip, size)
          }
        }

        entriesProcessed++
        if (entriesProcessed % 100 == 0) {
          onProgress(entriesProcessed, bytesWritten)
        }
      }
    }

    pendingHardLinks.forEach { (linkFile, targetRel) ->
      val targetFile = File(destinationDir, targetRel)
      if (targetFile.canonicalPath.startsWith("$destCanonical${File.separator}") && targetFile.exists()) {
        runCatching {
          if (linkFile.exists()) linkFile.delete()
          try {
            Os.link(targetFile.absolutePath, linkFile.absolutePath)
          } catch (_: Throwable) {
            targetFile.copyTo(linkFile, overwrite = true)
            if (targetFile.canExecute()) {
              linkFile.setExecutable(true, false)
            }
          }
        }
      }
    }

    onProgress(entriesProcessed, bytesWritten)
    return ExtractionStats(
      filesExtracted = filesExtracted,
      directoriesCreated = directoriesCreated,
      symlinksCreated = symlinksCreated,
    )
  }

  private fun readFully(input: InputStream, buf: ByteArray, offset: Int, len: Int): Int {
    var total = 0
    while (total < len) {
      val n = input.read(buf, offset + total, len - total)
      if (n < 0) break
      total += n
    }
    return total
  }

  private fun skipPadding(input: InputStream, payloadSize: Long) {
    val rem = (payloadSize % BLOCK_SIZE).toInt()
    if (rem != 0) {
      skipFully(input, (BLOCK_SIZE - rem).toLong())
    }
  }

  private fun skipFully(input: InputStream, bytesToSkip: Long) {
    var remaining = bytesToSkip
    val discard = ByteArray(4096)
    while (remaining > 0L) {
      val skipped = input.skip(remaining)
      if (skipped > 0L) {
        remaining -= skipped
      } else {
        val n = input.read(discard, 0, minOf(discard.size.toLong(), remaining).toInt())
        if (n <= 0) throw IllegalStateException("Truncated tar archive payload.")
        remaining -= n
      }
    }
  }

  private fun readPayloadBytes(input: InputStream, size: Long): ByteArray {
    val out = ByteArrayOutputStream(size.toInt().coerceIn(0, 65536))
    val buf = ByteArray(4096)
    var remaining = size
    while (remaining > 0L) {
      val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
      if (n <= 0) throw IllegalStateException("Truncated tar metadata payload.")
      out.write(buf, 0, n)
      remaining -= n
    }
    return out.toByteArray()
  }

  private fun readPayloadString(input: InputStream, size: Long): String =
    readPayloadBytes(input, size).toString(Charsets.UTF_8).trimEnd('\u0000', '\n')

  private fun isAllZero(header: ByteArray): Boolean = header.all { it == 0.toByte() }

  private fun parseTarString(buf: ByteArray, offset: Int, length: Int): String {
    var end = offset
    val max = (offset + length).coerceAtMost(buf.size)
    while (end < max && buf[end] != 0.toByte()) {
      end++
    }
    return String(buf, offset, end - offset, Charsets.UTF_8)
  }

  private fun parseOctal(buf: ByteArray, offset: Int, length: Int): Long {
    val str = parseTarString(buf, offset, length).trim { it == ' ' || it == '\u0000' }
    if (str.isEmpty()) return 0L
    var result = 0L
    for (ch in str) {
      if (ch !in '0'..'7') throw IllegalStateException("Invalid octal value in tar header.")
      if (result > (Long.MAX_VALUE - (ch - '0')) / 8L) {
        throw IllegalStateException("Tar header numeric value is too large.")
      }
      result = (result shl 3) + (ch - '0')
    }
    return result
  }

  private fun validateHeaderChecksum(header: ByteArray) {
    val expected = parseOctal(header, 148, 8)
    var unsignedSum = 0L
    var signedSum = 0L
    for (index in header.indices) {
      val value =
        if (index in 148 until 156) ' '.code
        else header[index].toInt()
      unsignedSum += value and 0xFF
      signedSum += value
    }
    if (expected != unsignedSum && expected != signedSum) {
      throw IllegalStateException("Tar header checksum mismatch.")
    }
  }

  private fun parsePaxRecords(text: String): Map<String, String> {
    val map = mutableMapOf<String, String>()
    text.lineSequence().forEach { line ->
      val spaceIdx = line.indexOf(' ')
      if (spaceIdx > 0 && spaceIdx + 1 < line.length) {
        val kv = line.substring(spaceIdx + 1)
        val eqIdx = kv.indexOf('=')
        if (eqIdx > 0) {
          val k = kv.substring(0, eqIdx)
          val v = kv.substring(eqIdx + 1)
          map[k] = v
        }
      }
    }
    return map
  }
}
