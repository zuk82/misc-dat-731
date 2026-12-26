package com.example.asu.core

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Prevents the feature-package cycles that previously coupled monitor, planner, accessibility, policy and data. */
class PackageDependencyArchitectureTest {
    @Test
    fun productionFeaturePackagesHaveNoDependencyCycles() {
        val root = productionRoot()
        val packagePattern = Regex("^\\s*package\\s+([\\w.]+)", RegexOption.MULTILINE)
        val importPattern = Regex("^\\s*import\\s+com\\.example\\.asu\\.([\\w.]+)", RegexOption.MULTILINE)
        val packages = linkedSetOf<String>()
        val edges = linkedMapOf<String, MutableSet<String>>()

        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val source = file.readText()
            val packageName = packagePattern.find(source)?.groupValues?.get(1) ?: return@forEach
            val from = packageName.removePrefix("com.example.asu").trimStart('.').substringBefore('.')
            if (from.isBlank()) return@forEach // The root package is the composition layer.
            packages += from
            val dependencies = edges.getOrPut(from) { linkedSetOf() }
            importPattern.findAll(source).forEach { match ->
                val to = match.groupValues[1].substringBefore('.')
                if (to.isNotBlank() && to != from && to != "R" && to != "BuildConfig") {
                    dependencies += to
                }
            }
        }

        val state = mutableMapOf<String, Int>()
        val path = mutableListOf<String>()

        fun findCycle(node: String): List<String>? {
            when (state[node]) {
                1 -> {
                    val start = path.indexOf(node).coerceAtLeast(0)
                    return path.subList(start, path.size).toList() + node
                }
                2 -> return null
            }
            state[node] = 1
            path += node
            for (dependency in edges[node].orEmpty().filter { it in packages }.sorted()) {
                findCycle(dependency)?.let { return it }
            }
            path.removeAt(path.lastIndex)
            state[node] = 2
            return null
        }

        val cycle = packages.sorted().firstNotNullOfOrNull(::findCycle)
        assertTrue("Feature package dependency cycle detected: ${cycle?.joinToString(" -> ")}", cycle == null)
    }

    @Test
    fun coreDoesNotImportFeaturePackages() {
        val coreRoot = File(productionRoot(), "core")
        val importPattern = Regex("^\\s*import\\s+com\\.example\\.asu\\.([\\w.]+)", RegexOption.MULTILINE)
        val violations = coreRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                importPattern.findAll(file.readText()).map { match ->
                    "${file.name}: ${match.groupValues[1]}"
                }
            }
            .filter { !it.substringAfter(": ").startsWith("core.") }
            .toList()

        assertTrue("core must depend only on core contracts, not feature packages: $violations", violations.isEmpty())
    }

    private fun productionRoot(): File {
        return listOf(
            File("src/main/kotlin/com/example/asu"),
            File("app/src/main/kotlin/com/example/asu")
        ).firstOrNull { it.isDirectory }
            ?: error("Production Kotlin source root not found")
    }
}
