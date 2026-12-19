package com.oguzhanaslann.roomer.cli

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.PrintHelpMessage
import com.github.ajalt.clikt.core.PrintMessage
import com.github.ajalt.clikt.core.ProgramResult
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.parse
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.multiple
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.versionOption
import com.github.ajalt.clikt.parameters.types.choice
import com.oguzhanaslann.roomer.export.MermaidGenerator
import com.oguzhanaslann.roomer.model.ParseResult
import com.oguzhanaslann.roomer.parser.SchemaParser
import java.io.IOException
import java.io.PrintWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties

/** Exit codes per spec FR-75. */
object ExitCodes {
    const val OK = 0
    const val BROKEN_SCHEMA = 1
    const val USAGE_ERROR = 2
}

/** Injectable runtime environment for in-process testing. */
data class CliEnvironment(
    val workingDir: Path = Path.of("").toAbsolutePath().normalize(),
    val out: (String) -> Unit = { print(it) },
    val err: (String) -> Unit = { System.err.println(it) },
)

fun readCliVersion(): String {
    val stream = RoomerCommand::class.java.classLoader.getResourceAsStream("roomer-cli.properties")
        ?: return "dev"
    return stream.use {
        Properties().apply { load(it) }.getProperty("version") ?: "dev"
    }
}

class RoomerCommand(private val env: CliEnvironment = CliEnvironment()) : CliktCommand(name = "roomer") {
    init {
        versionOption(readCliVersion(), message = { "roomer $it" })
        subcommands(CheckCommand(env), ExportCommand(env))
    }

    override fun help(context: Context): String =
        "Check and export Room schema JSON files from the command line."

    override fun helpEpilog(context: Context): String =
        """
        Exit codes:
          0  Success: every selected schema parsed (and, for export, was written)
          1  At least one schema is broken
          2  Usage or input error (missing path, no schemas found, invalid options, write error)
        """.trimIndent()

    override fun run() = Unit
}

class CheckCommand(private val env: CliEnvironment) : CliktCommand(name = "check") {
    private val paths by argument(help = "Project folders, database folders, or schema .json files (default: .)")
        .multiple()

    override fun help(context: Context): String =
        "Parse selected Room schema files and fail if any are broken."

    override fun run() {
        val selected = discoverOrFail(paths, env)
        var errors = 0

        for (item in selected) {
            val content = try {
                Files.readString(item.file, StandardCharsets.UTF_8)
            } catch (e: IOException) {
                env.err("${item.displayPath}: unable to read file: ${e.message ?: e.javaClass.simpleName}")
                errors++
                continue
            }

            when (val result = SchemaParser.parse(content, item.database.name, item.displayPath)) {
                is ParseResult.Success -> Unit
                is ParseResult.Failure -> {
                    env.err("${item.displayPath}: ${result.error.reason}")
                    errors++
                }
            }
        }

        val dbWord = if (selected.size == 1) "database" else "databases"
        val errWord = if (errors == 1) "error" else "errors"
        env.err("check: ${selected.size} $dbWord, $errors $errWord")
        if (errors > 0) throw ProgramResult(ExitCodes.BROKEN_SCHEMA)
    }
}

class ExportCommand(private val env: CliEnvironment) : CliktCommand(name = "export") {
    private val paths by argument(help = "Project folders, database folders, or schema .json files (default: .)")
        .multiple()
    private val outputDir by option("--output", "-o", help = "Directory to write diagram files into")
    private val stdout by option("--stdout", help = "Print output to stdout (single database only)").flag()
    private val format by option("--format", "-f", help = "Output format: mmd (default) or md")
        .choice("mmd", "md")
        .default("mmd")

    override fun help(context: Context): String =
        "Export selected Room schemas as Mermaid (.mmd) or Markdown (.md) diagrams."

    override fun run() {
        if ((outputDir != null) == stdout) {
            env.err("Specify exactly one of --output DIR or --stdout.")
            throw ProgramResult(ExitCodes.USAGE_ERROR)
        }

        val selected = discoverOrFail(paths, env)
        if (stdout && selected.size != 1) {
            val names = selected.joinToString(", ") { it.database.name }
            env.err("--stdout requires exactly one database, found ${selected.size}: $names. Use --output DIR or a narrower PATH.")
            throw ProgramResult(ExitCodes.USAGE_ERROR)
        }

        val fileNames = if (outputDir != null) computeOutputFileNames(selected, format, env.workingDir) else emptyMap()
        val targetDir = outputDir?.let { env.workingDir.resolve(it).normalize() }
        if (targetDir != null) {
            if (Files.exists(targetDir) && !Files.isDirectory(targetDir)) {
                env.err("Output path is not a directory: $outputDir")
                throw ProgramResult(ExitCodes.USAGE_ERROR)
            }
            try {
                Files.createDirectories(targetDir)
            } catch (e: IOException) {
                env.err("Cannot create output directory $outputDir: ${e.message ?: e.javaClass.simpleName}")
                throw ProgramResult(ExitCodes.USAGE_ERROR)
            }
        }

        var errors = 0
        var written = 0

        for (item in selected) {
            val content = try {
                Files.readString(item.file, StandardCharsets.UTF_8)
            } catch (e: IOException) {
                env.err("${item.displayPath}: unable to read file: ${e.message ?: e.javaClass.simpleName}")
                errors++
                continue
            }

            when (val result = SchemaParser.parse(content, item.database.name, item.displayPath)) {
                is ParseResult.Failure -> {
                    env.err("${item.displayPath}: ${result.error.reason}")
                    errors++
                }

                is ParseResult.Success -> {
                    val mermaid = MermaidGenerator.generate(result.database)
                    val rendered = if (format == "md") {
                        "# ${result.database.name} (version ${result.database.version})\n\n```mermaid\n$mermaid```\n"
                    } else {
                        mermaid
                    }
                    if (stdout) {
                        env.out(rendered)
                        written++
                    } else {
                        val outFile = targetDir!!.resolve(fileNames.getValue(item.database.latestFilePath))
                        try {
                            Files.writeString(outFile, rendered, StandardCharsets.UTF_8)
                            written++
                        } catch (e: IOException) {
                            env.err("Cannot write $outFile: ${e.message ?: e.javaClass.simpleName}")
                            throw ProgramResult(ExitCodes.USAGE_ERROR)
                        }
                    }
                }
            }
        }

        if (!stdout) {
            val dbWord = if (selected.size == 1) "database" else "databases"
            val fileWord = if (written == 1) "file" else "files"
            env.err("export: ${selected.size} $dbWord, $written $fileWord written to $outputDir")
        }
        if (errors > 0) throw ProgramResult(ExitCodes.BROKEN_SCHEMA)
    }
}

private fun discoverOrFail(paths: List<String>, env: CliEnvironment): List<SelectedSchema> {
    val selected = try {
        FileSystemDiscovery.discover(paths, env.workingDir)
    } catch (e: DiscoveryInputException) {
        env.err(e.message ?: "Invalid input path.")
        throw ProgramResult(ExitCodes.USAGE_ERROR)
    }
    if (selected.isEmpty()) {
        val searched = if (paths.isEmpty()) "." else paths.joinToString(", ")
        env.err(
            "No Room schema files found under: $searched. " +
                "Enable exportSchema = true in your @Database annotation and configure schemaDirectory in the Room Gradle plugin.",
        )
        throw ProgramResult(ExitCodes.USAGE_ERROR)
    }
    return selected
}

/** Computes deterministic, unique output file names per FR-72. */
internal fun computeOutputFileNames(
    selected: List<SelectedSchema>,
    extension: String,
    cwd: Path,
): Map<String, String> {
    val byName = selected.groupBy { it.database.name }
    return selected.associate { item ->
        val db = item.database
        val baseName = when {
            item.isSingleFile -> "${db.name}.${db.latestVersion}"
            byName.getValue(db.name).size == 1 -> db.name
            else -> {
                val locSlug = db.location.replace(", ", ".").replace('/', '.')
                val candidate = if (locSlug.isBlank() || locSlug == ".") db.name else "${db.name}.$locSlug"
                val sameLocation = byName.getValue(db.name).count {
                    val s = it.database.location.replace(", ", ".").replace('/', '.')
                    (if (s.isBlank() || s == ".") it.database.name else "${it.database.name}.$s") == candidate
                }
                if (sameLocation == 1) {
                    candidate
                } else {
                    val relFolder = FileSystemDiscovery.relativeDisplayPath(cwd, Path.of(db.folderPath))
                        .replace('/', '.')
                    "${db.name}.$relFolder"
                }
            }
        }
        db.latestFilePath to "$baseName.$extension"
    }
}

/**
 * Executes the CLI and returns the exit code per FR-75 (mapping Clikt usage errors to 2).
 */
fun runRoomerCli(args: List<String>, env: CliEnvironment = CliEnvironment()): Int {
    val command = RoomerCommand(env)
    return try {
        command.parse(args)
        ExitCodes.OK
    } catch (e: ProgramResult) {
        e.statusCode
    } catch (e: PrintHelpMessage) {
        val text = e.context?.command?.getFormattedHelp(e) ?: e.message.orEmpty()
        env.out(text + "\n")
        ExitCodes.OK
    } catch (e: PrintMessage) {
        val text = e.message.orEmpty()
        if (e.printError) env.err(text) else env.out(text + "\n")
        e.statusCode
    } catch (e: UsageError) {
        env.err(e.message ?: "Usage error.")
        ExitCodes.USAGE_ERROR
    } catch (e: CliktError) {
        if (e.statusCode == 0) {
            e.message?.let { env.out(it + "\n") }
            ExitCodes.OK
        } else {
            env.err(e.message ?: "Error.")
            ExitCodes.USAGE_ERROR
        }
    }
}
