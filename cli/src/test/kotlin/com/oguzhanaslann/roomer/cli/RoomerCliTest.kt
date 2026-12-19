package com.oguzhanaslann.roomer.cli

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path

/**
 * Tests for the RoomEr CLI (spec US-26, AC-26.1–26.16).
 */
class RoomerCliTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun resourceText(path: String): String =
        javaClass.getResourceAsStream(path)?.bufferedReader()?.use { it.readText() }
            ?: error("Missing test resource: $path")

    private fun writeFile(root: Path, relative: String, content: String): Path {
        val file = root.resolve(relative)
        Files.createDirectories(file.parent)
        Files.writeString(file, content)
        return file
    }

    private fun run(args: List<String>, cwd: Path): Triple<Int, String, String> {
        val out = StringBuilder()
        val err = mutableListOf<String>()
        val code = runRoomerCli(args, CliEnvironment(workingDir = cwd, out = { out.append(it) }, err = { err.add(it) }))
        return Triple(code, out.toString(), err.joinToString("\n"))
    }

    @Test
    fun `check finds databases across two modules and exits 0`() {
        val root = temp.newFolder("proj").toPath()
        val valid = resourceText("/fixtures/fx-basic.json")
        writeFile(root, "app/schemas/com.acme.AppDb/1.json", valid)
        writeFile(root, "feature/data/schemas/com.acme.CacheDb/2.json", valid)

        val (code, out, err) = run(listOf("check"), root)
        assertEquals(0, code)
        assertEquals("", out)
        assertTrue("Expected summary for 2 databases, got: $err", err.contains("check: 2 databases, 0 errors"))
    }

    @Test
    fun `check skips build, dot-gradle and node_modules and ignores non-numeric files`() {
        val root = temp.newFolder("proj-skip").toPath()
        val valid = resourceText("/fixtures/fx-basic.json")
        writeFile(root, "app/schemas/com.acme.AppDb/1.json", valid)
        writeFile(root, "app/build/schemas/com.acme.DupDb/1.json", "{invalid")
        writeFile(root, ".gradle/schemas/com.acme.HiddenDb/1.json", "{invalid")
        writeFile(root, "node_modules/pkg/schemas/com.acme.NodeDb/1.json", "{invalid")
        writeFile(root, "app/schemas/x/notanumber.json", "{invalid")

        val (code, _, err) = run(listOf("check"), root)
        assertEquals(0, code)
        assertTrue("Expected 1 database, got: $err", err.contains("check: 1 database, 0 errors"))
    }

    @Test
    fun `check reports broken schema alongside valid one and exits 1`() {
        val root = temp.newFolder("proj-broken").toPath()
        val valid = resourceText("/fixtures/fx-basic.json")
        writeFile(root, "app/schemas/com.acme.GoodDb/1.json", valid)
        writeFile(root, "lib/schemas/com.acme.BadDb/3.json", "{ not json")

        val (code, out, err) = run(listOf("check"), root)
        assertEquals(1, code)
        assertEquals("", out)
        assertTrue("Expected error line for BadDb, got: $err", err.contains("lib/schemas/com.acme.BadDb/3.json:"))
        assertTrue("Expected 1 error summary, got: $err", err.contains("check: 2 databases, 1 error"))
    }

    @Test
    fun `check reports unsupported formatVersion`() {
        val root = temp.newFolder("proj-fmt").toPath()
        writeFile(root, "app/schemas/com.acme.AppDb/1.json", """{"formatVersion": 99, "database": {}}""")

        val (code, _, err) = run(listOf("check"), root)
        assertEquals(1, code)
        assertTrue("Expected formatVersion in error, got: $err", err.contains("99"))
    }

    @Test
    fun `missing path and no schemas exit 2`() {
        val root = temp.newFolder("empty").toPath()
        val (missingCode, _, missingErr) = run(listOf("check", "nope"), root)
        assertEquals(2, missingCode)
        assertTrue(missingErr.contains("nope"))

        val (emptyCode, _, emptyErr) = run(listOf("check"), root)
        assertEquals(2, emptyCode)
        assertTrue(emptyErr.contains("exportSchema = true"))
        assertTrue(emptyErr.contains("schemaDirectory"))
    }

    @Test
    fun `export stdout matches golden mmd byte for byte`() {
        val root = temp.newFolder("proj-golden").toPath()
        val valid = resourceText("/fixtures/fx-basic.json")
        val expected = resourceText("/golden/fx-basic.expected.mmd")
        writeFile(root, "app/schemas/com.acme.AppDb/1.json", valid)

        val (code, out, _) = run(listOf("export", "--stdout"), root)
        assertEquals(0, code)
        assertEquals(expected, out)
    }

    @Test
    fun `export format md wraps mermaid in markdown fence`() {
        val root = temp.newFolder("proj-md").toPath()
        val valid = resourceText("/fixtures/fx-basic.json")
        val expectedMmd = resourceText("/golden/fx-basic.expected.mmd")
        writeFile(root, "app/schemas/com.acme.AppDb/1.json", valid)

        val (code, out, _) = run(listOf("export", "--stdout", "--format", "md"), root)
        assertEquals(0, code)
        assertTrue(Regex("^# com\\.acme\\.AppDb \\(version \\d+\\)\n\n```mermaid\n").containsMatchIn(out))
        assertTrue(out.contains(expectedMmd))
        assertTrue(out.endsWith("```\n"))
    }

    @Test
    fun `export variants disambiguate filenames and preserve unrelated files`() {
        val root = temp.newFolder("proj-var").toPath()
        val valid = resourceText("/fixtures/fx-basic.json")
        writeFile(root, "app/schemas/debug/com.acme.AppDb/1.json", valid)
        writeFile(root, "app/schemas/release/com.acme.AppDb/2.json", valid)
        val outDir = root.resolve("out")
        Files.createDirectories(outDir)
        val notes = outDir.resolve("notes.txt")
        Files.writeString(notes, "keep me")

        val (code, _, _) = run(listOf("export", "--output", "out"), root)
        assertEquals(0, code)
        assertTrue(Files.exists(outDir.resolve("com.acme.AppDb.app.debug.mmd")))
        assertTrue(Files.exists(outDir.resolve("com.acme.AppDb.app.release.mmd")))
        assertEquals("keep me", Files.readString(notes))
    }

    @Test
    fun `export single json file names output with version`() {
        val root = temp.newFolder("proj-single").toPath()
        val valid = resourceText("/fixtures/fx-basic.json")
        writeFile(root, "app/schemas/com.acme.AppDb/1.json", valid)
        writeFile(root, "app/schemas/com.acme.AppDb/2.json", valid)

        val (code, _, _) = run(listOf("export", "app/schemas/com.acme.AppDb/1.json", "--output", "out"), root)
        assertEquals(0, code)
        assertTrue(Files.exists(root.resolve("out/com.acme.AppDb.1.mmd")))
        assertFalse(Files.exists(root.resolve("out/com.acme.AppDb.2.mmd")))
    }

    @Test
    fun `export usage errors exit 2`() {
        val root = temp.newFolder("proj-usage").toPath()
        val valid = resourceText("/fixtures/fx-basic.json")
        writeFile(root, "app/schemas/com.acme.Db1/1.json", valid)
        writeFile(root, "app/schemas/com.acme.Db2/1.json", valid)

        assertEquals(2, run(listOf("export"), root).first)
        assertEquals(2, run(listOf("export", "--stdout", "--output", "out"), root).first)
        assertEquals(2, run(listOf("export", "--stdout"), root).first)
        assertEquals(2, run(listOf("unknown"), root).first)
    }

    @Test
    fun `version and help exit 0`() {
        val root = temp.newFolder("proj-help").toPath()
        val (vCode, vOut, _) = run(listOf("--version"), root)
        assertEquals(0, vCode)
        assertTrue(vOut.startsWith("roomer "))

        val (hCode, hOut, _) = run(listOf("--help"), root)
        assertEquals(0, hCode)
        assertTrue(hOut.contains("check"))
        assertTrue(hOut.contains("export"))
        assertTrue(hOut.contains("Exit codes:"))
    }
}
