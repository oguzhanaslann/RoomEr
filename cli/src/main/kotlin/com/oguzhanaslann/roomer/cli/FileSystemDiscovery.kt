package com.oguzhanaslann.roomer.cli

import com.oguzhanaslann.roomer.discovery.DiscoveredDatabase
import com.oguzhanaslann.roomer.discovery.SchemaFileMatch
import com.oguzhanaslann.roomer.discovery.SchemaPathMatcher
import java.io.IOException
import java.nio.file.FileVisitOption
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * One schema selection ready to be parsed by the CLI.
 *
 * [singleFileVersion] is non-null only when the user passed a single `.json` file PATH (FR-64.3),
 * in which case export names the file `<dbName>.<version>.mmd`.
 */
data class SelectedSchema(
    val database: DiscoveredDatabase,
    val file: Path,
    val displayPath: String,
    val isSingleFile: Boolean = false,
)

/** Error raised when a user-supplied PATH does not exist or cannot be inspected. */
class DiscoveryInputException(message: String) : RuntimeException(message)

/**
 * Pure `java.nio` schema discovery sharing path rules with the plugin via `:discovery` (FR-64–FR-67).
 * Never follows symbolic links (FR-66).
 */
object FileSystemDiscovery {

    fun discover(rawPaths: List<String>, workingDir: Path): List<SelectedSchema> {
        val cwd = workingDir.toAbsolutePath().normalize()
        val effectivePaths = if (rawPaths.isEmpty()) listOf(".") else rawPaths

        val matchesByFile = LinkedHashMap<String, SchemaFileMatch>()
        val singleFilePaths = HashSet<String>()

        for (raw in effectivePaths) {
            val resolved = cwd.resolve(raw).normalize()
            if (!Files.exists(resolved)) {
                throw DiscoveryInputException("Path does not exist: $raw")
            }

            when {
                Files.isRegularFile(resolved) -> {
                    val fileName = resolved.fileName?.toString().orEmpty()
                    if (!fileName.endsWith(".json", ignoreCase = true)) {
                        throw DiscoveryInputException("Expected a .json schema file or directory: $raw")
                    }
                    val folder = resolved.parent ?: cwd
                    val dbName = folder.fileName?.toString().orEmpty().ifEmpty { "database" }
                    val version = SchemaPathMatcher.versionOf(fileName) ?: 0
                    val filePath = normalize(resolved)
                    val match = SchemaFileMatch(
                        folderPath = normalize(folder),
                        databaseName = dbName,
                        version = version,
                        filePath = filePath,
                    )
                    matchesByFile[filePath] = match
                    singleFilePaths.add(filePath)
                }

                Files.isDirectory(resolved) -> {
                    val directVersions = findDirectVersionFiles(resolved)
                    if (directVersions.isNotEmpty()) {
                        // Database folder (FR-64.2): only its latest version is used.
                        val dbName = resolved.fileName?.toString().orEmpty().ifEmpty { "database" }
                        val latest = directVersions.maxBy { it.second }
                        val filePath = normalize(latest.first)
                        matchesByFile.putIfAbsent(
                            filePath,
                            SchemaFileMatch(
                                folderPath = normalize(resolved),
                                databaseName = dbName,
                                version = latest.second,
                                filePath = filePath,
                            ),
                        )
                    } else {
                        // Project folder (FR-64.1): recursive walk without following symlinks.
                        walkProjectFolder(resolved) { match ->
                            matchesByFile.putIfAbsent(match.filePath, match)
                        }
                    }
                }
            }
        }

        val grouped = SchemaPathMatcher.group(matchesByFile.values, basePath = normalize(cwd))
        val sorted = grouped.sortedWith(compareBy({ it.name }, { it.location }, { it.folderPath }))
        return sorted.map { db ->
            val file = Path.of(db.latestFilePath).normalize()
            SelectedSchema(
                database = db,
                file = file,
                displayPath = relativeDisplayPath(cwd, file),
                isSingleFile = db.latestFilePath in singleFilePaths,
            )
        }
    }

    private fun findDirectVersionFiles(dir: Path): List<Pair<Path, Int>> {
        val result = mutableListOf<Pair<Path, Int>>()
        Files.newDirectoryStream(dir).use { stream ->
            for (entry in stream) {
                if (Files.isRegularFile(entry) && !Files.isSymbolicLink(entry)) {
                    val version = SchemaPathMatcher.versionOf(entry.fileName.toString())
                    if (version != null) result.add(entry.normalize() to version)
                }
            }
        }
        return result
    }

    private fun walkProjectFolder(root: Path, onMatch: (SchemaFileMatch) -> Unit) {
        Files.walkFileTree(
            root,
            emptySet<FileVisitOption>(),
            Int.MAX_VALUE,
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (dir == root) return FileVisitResult.CONTINUE
                    if (attrs.isSymbolicLink) return FileVisitResult.SKIP_SUBTREE
                    val name = dir.fileName?.toString().orEmpty()
                    if (name in SchemaPathMatcher.SKIPPED_DIRECTORIES || name.startsWith(".")) {
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (!attrs.isSymbolicLink && attrs.isRegularFile) {
                        val name = file.fileName?.toString().orEmpty()
                        if (SchemaPathMatcher.versionOf(name) != null) {
                            SchemaPathMatcher.match(normalize(file))?.let(onMatch)
                        }
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult =
                    FileVisitResult.CONTINUE
            },
        )
    }

    fun relativeDisplayPath(cwd: Path, path: Path): String {
        val normCwd = cwd.toAbsolutePath().normalize()
        val normPath = path.toAbsolutePath().normalize()
        val rel = try {
            normCwd.relativize(normPath)
        } catch (_: IllegalArgumentException) {
            normPath
        }
        return rel.toString().replace('\\', '/')
    }

    private fun normalize(path: Path): String = path.toAbsolutePath().normalize().toString().replace('\\', '/')
}
