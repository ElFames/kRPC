package es.fames.krpc.kodegen

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.*
import java.io.File

abstract class ProcessProtosTask : DefaultTask() {

    @get:InputFiles
    @get:SkipWhenEmpty
    abstract val inputDirectories: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun process() {
        val outputDir = outputDirectory.get().asFile

        if (outputDir.exists()) {
            outputDir.deleteRecursively()
        }
        outputDir.mkdirs()

        // Collect (protoFile, rootDir) pairs from all configured source directories
        val allSources = mutableListOf<Pair<File, File>>()
        for (rootDir in inputDirectories.files.filter { it.isDirectory }) {
            rootDir.walkTopDown()
                .filter { it.isFile && it.extension == "proto" }
                .forEach { allSources.add(it to rootDir) }
        }

        val protoMap = mutableMapOf<String, String>()
        val symbolToPackage = mutableMapOf<String, String>()
        val symbolsByFile = mutableMapOf<String, Set<String>>()

        // 1. Index symbols and packages
        allSources.forEach { (file, rootDir) ->
            val relativePath = file.relativeTo(rootDir).path.replace("\\", "/")
            protoMap[file.name] = relativePath
            val lines = file.readLines()
            val packageName = lines
                .firstOrNull { it.trim().startsWith("package ") }
                ?.trim()?.removePrefix("package ")?.removeSuffix(";")?.trim()
                ?: file.parentFile.name.replace("-", "_")
            val content = lines.joinToString("\n")
            val localSymbols = mutableSetOf<String>()
            Regex("^\\s*(?:message|enum|service)\\s+([a-zA-Z0-9_]+)", RegexOption.MULTILINE).findAll(content).forEach {
                val name = it.groupValues[1]
                symbolToPackage[name] = packageName
                localSymbols.add(name)
            }
            symbolsByFile[file.absolutePath] = localSymbols
        }

        // 2. Transform with Folder-based Packages and Selective Qualification
        allSources.forEach { (file, rootDir) ->
            val relativePath = file.relativeTo(rootDir).path.replace("\\", "/")
            val lines = file.readLines()
            val currentPackage = lines
                .firstOrNull { it.trim().startsWith("package ") }
                ?.trim()?.removePrefix("package ")?.removeSuffix(";")?.trim()
                ?: file.parentFile.name.replace("-", "_")

            val localSymbols = symbolsByFile[file.absolutePath] ?: emptySet()
            val targetFile = File(outputDir, relativePath)
            targetFile.parentFile.mkdirs()

            val processedLines = mutableListOf<String>()
            var syntaxFound = false

            for (line in lines) {
                var l = line

                // a. Folder-based Package injection
                if (!syntaxFound && l.trim().startsWith("syntax")) {
                    syntaxFound = true
                    processedLines.add(l)
                    if (!lines.any { it.trim().startsWith("package ") }) {
                        processedLines.add("")
                        processedLines.add("package $currentPackage;")
                    }
                    continue
                }

                // b. Fix imports
                if (l.trim().startsWith("import ")) {
                    l = Regex("import\\s+\"([^\"]+)\";").replace(l) { match ->
                        val imp = match.groupValues[1]
                        if (!imp.contains("/") && !imp.startsWith("google/")) {
                            val path = protoMap[imp]
                            if (path != null) "import \"$path\";" else match.value
                        } else match.value
                    }
                } else {
                    // c. Qualify types (ONLY in field definitions or RPCs)
                    symbolToPackage.forEach { (symbol, pkg) ->
                        if (pkg != currentPackage && !localSymbols.contains(symbol)) {
                            val fieldRegex = Regex("(\\s)($symbol)(\\s+[a-zA-Z0-9_]+\\s*=)")
                            l = fieldRegex.replace(l) { m -> "${m.groupValues[1]}$pkg.${m.groupValues[2]}${m.groupValues[3]}" }

                            val rpcRegex = Regex("(\\()($symbol)(\\))")
                            l = rpcRegex.replace(l) { m -> "${m.groupValues[1]}$pkg.${m.groupValues[2]}${m.groupValues[3]}" }

                            val repeatedRegex = Regex("(repeated\\s+)($symbol)(\\s+)")
                            l = repeatedRegex.replace(l) { m -> "${m.groupValues[1]}$pkg.${m.groupValues[2]}${m.groupValues[3]}" }
                        }
                    }
                }
                processedLines.add(l)
            }
            targetFile.writeText(processedLines.joinToString("\n"))
        }
    }
}
