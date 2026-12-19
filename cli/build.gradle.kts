import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.jar.JarFile

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("com.gradleup.shadow") version "8.3.6"
}

dependencies {
    implementation(project(":model"))
    implementation(project(":parser"))
    implementation(project(":export"))
    implementation(project(":discovery"))
    implementation(kotlin("stdlib"))
    implementation("com.github.ajalt.clikt:clikt:5.0.3")

    testImplementation(kotlin("stdlib"))
    testImplementation("junit:junit:4.13.2")
}

// Reuse the parser's JSON fixtures and export's golden files.
sourceSets.test {
    resources.srcDir(rootProject.file("parser/src/test/resources"))
    resources.srcDir(rootProject.file("export/src/test/resources"))
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
}

val generateCliProperties by tasks.registering {
    val outputDir = layout.buildDirectory.dir("generated/resources/cli")
    val appVersion = project.version.toString()
    inputs.property("version", appVersion)
    outputs.dir(outputDir)
    doLast {
        val file = outputDir.get().file("roomer-cli.properties").asFile
        file.parentFile.mkdirs()
        file.writeText("version=$appVersion\n")
    }
}

sourceSets.main {
    resources.srcDir(generateCliProperties)
}

tasks.named<ShadowJar>("shadowJar") {
    archiveBaseName.set("roomer-cli")
    archiveClassifier.set("")
    archiveVersion.set(project.version.toString())
    manifest {
        attributes("Main-Class" to "com.oguzhanaslann.roomer.cli.MainKt")
    }
    mergeServiceFiles()
}

/**
 * FR-81 / AC-26.17: fail if the shadow jar contains IntelliJ or ELK classes, or if any RoomEr class
 * references Swing or AWT. Prints the jar size.
 */
val checkCliJar by tasks.registering {
    group = "verification"
    description = "Verifies the CLI shadow jar has no IntelliJ, ELK, Swing, or AWT references."
    val shadowJarTask = tasks.named<ShadowJar>("shadowJar")
    dependsOn(shadowJarTask)
    doLast {
        val jarFile = shadowJarTask.get().archiveFile.get().asFile
        val forbiddenPrefixes = listOf("com/intellij/", "org/eclipse/elk/")
        val badEntries = mutableListOf<String>()
        val badRefs = mutableListOf<String>()

        JarFile(jarFile).use { jar ->
            val entries = jar.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name
                if (forbiddenPrefixes.any { name.startsWith(it) }) {
                    badEntries.add(name)
                }
                if (name.startsWith("com/oguzhanaslann/roomer/") && name.endsWith(".class")) {
                    val bytes = jar.getInputStream(entry).readBytes()
                    val text = String(bytes, Charsets.ISO_8859_1)
                    if (text.contains("javax/swing/") || text.contains("java/awt/")) {
                        badRefs.add(name)
                    }
                }
            }
        }

        if (badEntries.isNotEmpty() || badRefs.isNotEmpty()) {
            val message = buildString {
                appendLine("Forbidden entries or references found in ${jarFile.name}:")
                badEntries.forEach { appendLine("  entry: $it") }
                badRefs.forEach { appendLine("  swing/awt ref: $it") }
            }
            throw GradleException(message)
        }

        val sizeKb = jarFile.length() / 1024
        logger.lifecycle("CLI jar check passed: ${jarFile.name} (${sizeKb} KB)")
    }
}

tasks.named("check") {
    dependsOn(checkCliJar)
}
