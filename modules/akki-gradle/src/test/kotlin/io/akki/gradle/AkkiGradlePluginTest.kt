package io.akki.gradle

import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import java.util.jar.JarFile
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.params.provider.ValueSource

class AkkiGradlePluginTest {
    @Test
    fun `lowers logger calls in a consumer project`(@TempDir projectDirectory: Path) {
        val output = build(projectDirectory)
        assertContains(output, "AKKI name=consumer.OrderService eager=1 lazy=0")
    }

    @Test
    fun `discovers the slf4j backend on the classpath`(@TempDir projectDirectory: Path) {
        val output = build(projectDirectory, consumer = Consumer.Slf4j)
        val line = lineOf(Consumer.Slf4j, """log.info("received""")

        assertTrue(
            output.contains("AKKI INFO consumer.OrderService [consumer.OrderService.handle:$line] - received A-1"),
            output,
        )
        assertTrue(output.contains("AKKI evaluated=0"), output)
    }

    @Test
    fun `resolves the published slf4j dependencies from Maven POMs`(@TempDir projectDirectory: Path) {
        prepareConsumer(projectDirectory, Consumer.Slf4j, pomOnly = true)

        val output = runConsumer(projectDirectory).output
        val line = lineOf(Consumer.Slf4j, """log.info("received""")

        assertContains(output, "AKKI INFO consumer.OrderService [consumer.OrderService.handle:$line] - received A-1")
        assertContains(output, "AKKI evaluated=0")
    }

    @Test
    fun `logs through slf4j-simple in an isolated consumer`(@TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.SimpleSlf4j,
            extra = """
                application {
                    applicationDefaultJvmArgs = listOf(
                        "-Dorg.slf4j.simpleLogger.defaultLogLevel=" + providers.gradleProperty("simpleLevel").get(),
                    )
                }
            """.trimIndent(),
        )
        val verbose: String = runConsumer(projectDirectory, "-PsimpleLevel=trace").output
        assertContains(verbose, "TRACE consumer.OrderService - trace message")
        assertContains(verbose, "DEBUG consumer.OrderService - debug message")
        assertContains(verbose, "INFO consumer.OrderService - order=A-1 tenant=null received A-1")
        assertContains(verbose, "WARN consumer.OrderService - warn message")
        assertContains(verbose, "ERROR consumer.OrderService - failed")
        assertContains(verbose, "java.lang.IllegalStateException: boom")
        assertContains(verbose, "AKKI evaluated=2")
        assertFalse(verbose.contains("multiple SLF4J providers"), verbose)

        val quiet: String = runConsumer(projectDirectory, "-PsimpleLevel=info").output
        assertContains(quiet, "INFO consumer.OrderService - order=A-1 tenant=null received A-1")
        assertContains(quiet, "AKKI evaluated=0")
        assertFalse(quiet.contains("trace message"), quiet)
        assertFalse(quiet.contains("debug message"), quiet)
    }

    @Test
    fun `reads the logger name style at JVM startup before main`(@TempDir projectDirectory: Path) {
        prepareBootstrapConsumer(projectDirectory)

        val source = runConsumer(projectDirectory, "-PloggerNameStyle=source").output
        assertContains(source, "AKKI entered main")
        assertContains(source, "AKKI name=consumer.Owner.Nested")

        val jvm = runConsumer(projectDirectory, "-PloggerNameStyle=jvm-class").output
        assertContains(jvm, "AKKI entered main")
        assertContains(jvm, "AKKI name=consumer.Owner\$Nested")
    }

    @Test
    fun `reports an invalid startup style and names loggers in the default style`(@TempDir projectDirectory: Path) {
        prepareBootstrapConsumer(projectDirectory)

        val output = runConsumer(projectDirectory, "-PloggerNameStyle=invalid").output
        assertContains(
            output,
            "akki: unknown value 'invalid' set by the system property 'io.akki.loggerNameStyle': " +
                "expected 'source' or 'jvm-class'; using 'source'",
        )
        assertContains(output, "AKKI entered main")
        assertContains(output, "AKKI name=consumer.Owner.Nested")
    }

    @Test
    fun `ships the configured logger name style with the compiled classes`(@TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.Bootstrap,
            extra = """
                akki {
                    jvm {
                        loggerNameStyle.set(providers.gradleProperty("style").map(io.akki.gradle.LoggerNameStyle::valueOf))
                    }
                }
            """.trimIndent(),
        )

        val jvm = runConsumer(projectDirectory, "test", "jar", "-Pstyle=JVM_CLASS")
        assertEquals(TaskOutcome.SUCCESS, jvm.task(":test")?.outcome, jvm.output)
        assertContains(jvm.output, "AKKI startup style=null")
        assertContains(jvm.output, "AKKI name=consumer.Owner\$Nested")
        assertContains(jvm.output, "AKKI test name=consumer.Owner\$Nested")
        assertEquals("io.akki.loggerNameStyle=jvm-class\n", akkiProperties(projectDirectory))
        assertEquals("io.akki.loggerNameStyle=jvm-class\n", jarEntry(projectDirectory, AKKI_PROPERTIES))

        val repeated = runConsumer(projectDirectory, "test", "jar", "-Pstyle=JVM_CLASS")
        assertContains(repeated.output, "Reusing configuration cache.")
        assertEquals(TaskOutcome.UP_TO_DATE, repeated.task(":test")?.outcome, repeated.output)
        assertEquals(TaskOutcome.UP_TO_DATE, repeated.task(":jar")?.outcome, repeated.output)
        assertContains(repeated.output, "AKKI name=consumer.Owner\$Nested")

        val source = runConsumer(projectDirectory, "test", "jar", "-Pstyle=SOURCE")
        assertEquals(TaskOutcome.SUCCESS, source.task(":test")?.outcome, source.output)
        assertContains(source.output, "AKKI startup style=null")
        assertContains(source.output, "AKKI name=consumer.Owner.Nested")
        assertContains(source.output, "AKKI test name=consumer.Owner.Nested")
        assertEquals("io.akki.loggerNameStyle=source\n", jarEntry(projectDirectory, AKKI_PROPERTIES))
    }

    @Test
    fun `lets a system property override the shipped logger name style`(@TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.Bootstrap,
            extra = """
                akki {
                    jvm {
                        loggerNameStyle = io.akki.gradle.LoggerNameStyle.JVM_CLASS
                    }
                }

                application {
                    applicationDefaultJvmArgs = listOf("-Dio.akki.loggerNameStyle=source")
                }

                tasks.test {
                    systemProperty("io.akki.loggerNameStyle", "source")
                }
            """.trimIndent(),
        )

        val output = runConsumer(projectDirectory, "test").output

        assertContains(output, "AKKI name=consumer.Owner.Nested")
        assertContains(output, "AKKI test name=consumer.Owner.Nested")
    }

    @Test
    fun `ships no logger name style until one is configured`(@TempDir projectDirectory: Path) {
        prepareConsumer(projectDirectory, Consumer.Bootstrap)

        val output = runConsumer(projectDirectory, "jar").output

        assertContains(output, "AKKI startup style=null")
        assertContains(output, "AKKI name=consumer.Owner.Nested")
        assertEquals(null, akkiProperties(projectDirectory))
        assertEquals(null, jarEntry(projectDirectory, AKKI_PROPERTIES))
    }

    @Test
    fun `ships the selected backend with the compiled classes`(@TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.Selected,
            extra = """
                akki {
                    jvm {
                        backend.set(
                            providers.gradleProperty("backend").map { io.akki.gradle.AkkiBackend.fromClassName(it) },
                        )
                    }
                }
            """.trimIndent(),
        )
        projectDirectory.resolve("src/main/resources/META-INF/services/io.akki.backend.LogBackend")
            .also { it.parent.createDirectories() }
            .writeText("consumer.DeclaredBackend\n")

        val declared: String = runConsumer(projectDirectory).output
        assertContains(declared, "AKKI DECLARED consumer.OrderService - received A-1")
        assertEquals(null, akkiProperties(projectDirectory))

        val selected: String = runConsumer(projectDirectory, "-Pbackend=$SLF4J_BACKEND").output
        val line = lineOf(Consumer.Selected, """log.info("received""")
        assertContains(selected, "AKKI INFO consumer.OrderService [consumer.OrderService.handle:$line] - received A-1")
        assertFalse(selected.contains("AKKI DECLARED"), selected)
        assertEquals("io.akki.backend=$SLF4J_BACKEND\n", akkiProperties(projectDirectory))
    }

    @Test
    fun `reads the selected backend from the resource on the module path`(@TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.ModularSelected,
            extra = """
                akki {
                    jvm {
                        backend.set(
                            providers.gradleProperty("backend").map { io.akki.gradle.AkkiBackend.fromClassName(it) },
                        )
                    }
                }
            """.trimIndent(),
        )

        val declared: String = runConsumer(projectDirectory).output
        assertContains(declared, "AKKI DECLARED consumer.OrderService - received A-1")

        val selected: String = runConsumer(projectDirectory, "-Pbackend=$SLF4J_BACKEND").output
        val line = lineOf(Consumer.ModularSelected, """log.info("received""")
        assertContains(selected, "AKKI INFO consumer.OrderService [consumer.OrderService.handle:$line] - received A-1")
        assertFalse(selected.contains("AKKI DECLARED"), selected)
    }

    @Test
    fun `rejects a backend that is not a class name`(@TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.Core,
            extra = """akki { jvm { backend = io.akki.gradle.AkkiBackend.fromClassName("akki-slf4j") } }""",
        )

        val output: String = consumerRunner(projectDirectory).buildAndFail().output

        assertContains(
            output,
            "akki: 'akki-slf4j' is not a class name: expected the class name of a LogBackend, " +
                "for example com.example.TenantBackend",
        )
    }

    @Test
    fun `ships a backend class name outside ASCII in a form the runtime reads back`(@TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.Core,
            extra = """akki { jvm { backend = io.akki.gradle.AkkiBackend.fromClassName("consumer.Журнал") } }""",
        )

        gradleRunner(projectDirectory, "processResources").build()

        val shipped = Properties().apply {
            projectDirectory.resolve("build/resources/main/$AKKI_PROPERTIES").inputStream().use(::load)
        }
        assertEquals("consumer.Журнал", shipped.getProperty("io.akki.backend"))
    }

    @Test
    fun `logs through System Logger and adds its backend instead of slf4j`(@TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.Bare,
            extra = """
                $SYSTEM_LOGGER

                tasks.register("akkiBackends") {
                    doLast {
                        val backends = configurations.getByName("runtimeClasspath").incoming.resolutionResult.allComponents
                            .mapNotNull { it.moduleVersion }
                            .filter { it.group == "$GROUP" && (it.name == "akki-slf4j" || it.name == "akki-system") }
                        println("AKKI backends=" + backends.map { it.name })
                    }
                }
            """.trimIndent(),
        )

        val output: String = runConsumer(projectDirectory).output
        assertContains(output, "consumer.OrderService handle\nINFO: received A-1")
        assertFalse(output.contains("akki:"), output)
        assertEquals("io.akki.backend=$SYSTEM_BACKEND\n", akkiProperties(projectDirectory))

        val backends: String = GradleRunner.create()
            .withProjectDir(projectDirectory.toFile())
            .withArguments("akkiBackends", "--console=plain")
            .build()
            .output
        assertContains(backends, "AKKI backends=[akki-system]")
    }

    @Test
    fun `selects System Logger over an slf4j backend that a dependency brings`(@TempDir projectDirectory: Path) {
        prepareConsumer(projectDirectory, Consumer.Slf4j, extra = SYSTEM_LOGGER)

        val output: String = runConsumer(projectDirectory).output

        assertContains(output, "consumer.OrderService handle\nINFO: received A-1")
        assertFalse(output.contains("AKKI INFO"), output)
        assertFalse(output.contains("akki:"), output)
        assertContains(output, "AKKI evaluated=0")
    }

    @Test
    fun `ships the slf4j context target with the compiled classes`(@TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.Bootstrap,
            extra = "akki { jvm { slf4j { context = io.akki.gradle.Slf4jContext.MDC } } }",
        )

        runConsumer(projectDirectory, "jar")

        assertEquals("io.akki.slf4j.context=mdc\n", akkiProperties(projectDirectory))
        assertEquals("io.akki.slf4j.context=mdc\n", jarEntry(projectDirectory, AKKI_PROPERTIES))
    }

    @Test
    fun `rejects an slf4j setting while selecting System Logger`(@TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.Core,
            extra = """
                akki {
                    jvm {
                        backend = io.akki.gradle.AkkiBackend.SYSTEM_LOGGER
                        slf4j { context = io.akki.gradle.Slf4jContext.MDC }
                    }
                }
            """.trimIndent(),
        )

        val output: String = consumerRunner(projectDirectory).buildAndFail().output

        assertContains(output, "Execution failed for task ':writeMainAkkiProperties'")
        assertContains(
            output,
            "akki: akki.jvm.slf4j configures akki-slf4j, but akki.jvm.backend selects akki-system. " +
                "Select another backend or remove the setting",
        )
    }

    @Test
    fun `ships an slf4j setting with a backend of the application`(@TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.Bootstrap,
            extra = """
                akki {
                    jvm {
                        backend = io.akki.gradle.AkkiBackend.NONE
                        slf4j { context = io.akki.gradle.Slf4jContext.MDC }
                    }
                }
            """.trimIndent(),
        )

        runConsumer(projectDirectory, "jar")

        assertEquals("io.akki.slf4j.context=mdc\n", akkiProperties(projectDirectory))
    }

    @Test
    fun `writes to stderr after an slf4j-api downgrade`(@TempDir projectDirectory: Path) {
        val output = build(
            projectDirectory,
            consumer = Consumer.Slf4j,
            extra = """configurations.all { resolutionStrategy.force("org.slf4j:slf4j-api:1.7.36") }""",
        )

        assertContains(output, "writing INFO and higher to stderr. $SLF4J_HINT")
        assertContains(output, "INFO  consumer.OrderService - received A-1")
        assertContains(output, "AKKI evaluated=0")
    }

    @Test
    fun `preserves the slf4j version of an slf4j 1 application`(@TempDir projectDirectory: Path) {
        val output = build(projectDirectory, consumer = Consumer.LegacySlf4j)

        assertContains(output, "writing INFO and higher to stderr. $SLF4J_HINT")
        assertContains(output, "INFO  consumer.OrderService - received A-1")
        assertContains(output, "INFO consumer.Application - application record")
        assertContains(output, "AKKI slf4j-api=1.7.36")
    }

    @Test
    fun `runs on the module path and binds the backend as a service`(@TempDir projectDirectory: Path) {
        val output = build(projectDirectory, consumer = Consumer.Modular)
        val line = lineOf(Consumer.Modular, """log.info("received""")

        assertTrue(
            output.contains("AKKI INFO consumer.OrderService [consumer.OrderService.handle:$line] - received A-1"),
            output,
        )
        assertContains(output, "AKKI modules=consumer,io.akki.core slf4j=true")
    }

    @Test
    fun `binds System Logger as a service on the module path`(@TempDir projectDirectory: Path) {
        val output = build(projectDirectory, consumer = Consumer.Modular, extra = SYSTEM_LOGGER)

        assertContains(output, "consumer.OrderService handle\nINFO: received A-1")
        assertContains(output, "AKKI modules=consumer,io.akki.core slf4j=false")
    }

    @Test
    fun `keeps every level until a threshold is configured`(@TempDir projectDirectory: Path) {
        val output = build(projectDirectory, consumer = Consumer.Clipped)

        assertContains(output, "AKKI records=debug A-1,info A-1")
        assertFalse(output.contains("akki: minLevel"), output)
    }

    @Test
    fun `removes records below the configured threshold`(@TempDir projectDirectory: Path) {
        val output = build(
            projectDirectory,
            consumer = Consumer.Clipped,
            extra = """
                akki {
                    compilerOptions {
                        minLevel = io.akki.gradle.MinLevel.INFO
                    }
                }
            """.trimIndent(),
        )

        assertContains(output, "AKKI records=info A-1")
        assertContains(output, "akki: minLevel=info, lower-level records are removed from the bytecode")
    }

    @Test
    fun `adds the same compiler plugin artifact for every Kotlin release`(@TempDir projectDirectory: Path) {
        prepareConsumer(projectDirectory, Consumer.Bare)

        val output = GradleRunner.create()
            .withProjectDir(projectDirectory.toFile())
            .withArguments("dependencies", "--configuration", "kotlinCompilerPluginClasspathMain", "--console=plain")
            .build()
            .output

        assertContains(output, "$GROUP:akki-compiler:$VERSION")
    }

    @ParameterizedTest(name = "Kotlin {0}")
    @MethodSource("io.akki.gradle.KotlinVersions#tested")
    fun `compiles and runs on every tested Kotlin release`(kotlinVersion: String, @TempDir projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.Compatibility,
            extra = "akki { compilerOptions { minLevel = io.akki.gradle.MinLevel.INFO } }",
            kotlinVersion = kotlinVersion,
        )

        val output = runConsumer(projectDirectory).output

        assertContains(output, "akki: minLevel=info")
        assertContains(
            output,
            "AKKI records=INFO consumer.Service created, INFO consumer.Service handled A-1, " +
                "INFO audit audited A-1, INFO consumer.Service explicit A-1, WARN consumer.Service folded A-1, " +
                "INFO consumer.CompatibilityMain traced A-2, INFO consumer.CompatibilityMain top-level",
        )
    }

    @ParameterizedTest(name = "Kotlin {0}")
    @MethodSource("io.akki.gradle.KotlinVersions#rejected")
    fun `fails the compilation on a Kotlin release older than every adapter`(
        kotlinVersion: String,
        @TempDir projectDirectory: Path,
    ) {
        prepareConsumer(projectDirectory, Consumer.Compatibility, kotlinVersion = kotlinVersion)

        val result = consumerRunner(projectDirectory).buildAndFail()

        assertEquals(TaskOutcome.FAILED, result.task(":compileKotlin")?.outcome, result.output)
        assertContains(
            result.output,
            "akki: compiler plugin $VERSION cannot start. Kotlin $kotlinVersion is not supported.",
        )
    }

    @Test
    fun `applies only to JVM compilations`(@TempDir projectDirectory: Path) {
        publishRepository(projectDirectory)
        projectDirectory.resolve("settings.gradle.kts").writeText(settings())
        projectDirectory.resolve("build.gradle.kts").writeText(
            """
            plugins {
                kotlin("multiplatform") version "${property("akki.kotlin.version")}"
                id("$PLUGIN_ID") version "$VERSION"
            }

            repositories {
                mavenCentral()
                maven { url = uri("$REPOSITORY") }
            }

            kotlin {
                jvm()
                js { nodejs() }
            }

            tasks.register("akkiDependencies") {
                doLast {
                    for (compilation in listOf("jvm", "js")) {
                        for (name in listOf(compilation + "CompileClasspath", compilation + "RuntimeClasspath")) {
                            val akki = configurations.getByName(name).allDependencies.filter { it.group == "$GROUP" }
                            println("AKKI " + name + " " + akki.map { it.name }.sorted())
                        }
                    }
                }
            }
            """.trimIndent()
        )
        projectDirectory.resolve("src/commonMain/kotlin/consumer").createDirectories()
            .resolve("Shared.kt").writeText("package consumer\n\nfun shared(): String = \"shared\"\n")
        projectDirectory.resolve("src/jvmMain/kotlin/consumer").createDirectories()
            .resolve("BareMain.kt").writeText(fixture("consumer/BareMain.kt"))

        val output = GradleRunner.create()
            .withProjectDir(projectDirectory.toFile())
            .withArguments("akkiDependencies", "compileKotlinJvm", "compileKotlinJs", "--console=plain")
            .build()
            .output

        assertContains(output, "AKKI jvmCompileClasspath [akki-core]")
        assertContains(output, "AKKI jvmRuntimeClasspath [akki-core, akki-slf4j]")
        assertContains(output, "AKKI jsCompileClasspath []")
        assertContains(output, "AKKI jsRuntimeClasspath []")
    }

    @Test
    fun `supplies core and the slf4j backend to consumers without runtime dependencies`(@TempDir projectDirectory: Path) {
        val output = build(projectDirectory, consumer = Consumer.Bare)

        assertContains(output, "writing INFO and higher to stderr. $SLF4J_HINT")
        assertTrue(output.contains("INFO  consumer.OrderService - received A-1"), output)
    }

    @Test
    fun `adds no backend when the jvm block selects none`(@TempDir projectDirectory: Path) {
        val output = build(
            projectDirectory,
            consumer = Consumer.Bare,
            extra = "akki { jvm { backend = io.akki.gradle.AkkiBackend.NONE } }",
        )

        assertContains(output, "akki: no backend is available, writing INFO and higher to stderr. $ADD_BACKEND_HINT")
        assertFalse(output.contains(SLF4J_HINT), output)
        assertTrue(output.contains("INFO  consumer.OrderService - received A-1"), output)
        assertEquals(null, akkiProperties(projectDirectory))
    }

    @ParameterizedTest(name = "pomOnly={0}")
    @ValueSource(booleans = [false, true])
    fun `resolves every artifact of the BOM without a version`(pomOnly: Boolean, @TempDir projectDirectory: Path) {
        publishRepository(projectDirectory)
        projectDirectory.resolve("settings.gradle.kts").writeText(settings())
        projectDirectory.resolve("build.gradle.kts").writeText(
            """
            plugins {
                `java-library`
            }

            repositories {
                mavenCentral()
                maven {
                    url = uri("$REPOSITORY")
                    ${if (pomOnly) POM_ONLY else ""}
                }
            }

            dependencies {
                implementation(platform("$GROUP:akki-bom:$VERSION"))
            ${BOM_ARTIFACTS.joinToString("\n") { """    implementation("$GROUP:$it")""" }}
            }

            tasks.register("resolveBom") {
                doLast {
                    configurations.getByName("runtimeClasspath").incoming.resolutionResult.allComponents
                        .mapNotNull { it.moduleVersion }
                        .filter { it.group == "$GROUP" }
                        .forEach { println("AKKI " + it.name + "=" + it.version) }
                }
            }
            """.trimIndent()
        )

        val output = GradleRunner.create()
            .withProjectDir(projectDirectory.toFile())
            .withArguments("resolveBom", "--console=plain")
            .build()
            .output

        BOM_ARTIFACTS.forEach { assertContains(output, "AKKI $it=$VERSION\n") }
    }

    @Test
    fun `consumes BOM-managed core and test APIs from common source sets`(@TempDir projectDirectory: Path) {
        publishRepository(projectDirectory)
        projectDirectory.resolve("settings.gradle.kts").writeText(settings())
        projectDirectory.resolve("build.gradle.kts").writeText(
            """
            plugins {
                kotlin("multiplatform") version "${property("akki.kotlin.version")}"
                id("$PLUGIN_ID") version "$VERSION"
            }

            repositories {
                mavenCentral()
                maven { url = uri("$REPOSITORY") }
            }

            kotlin {
                jvm()
                sourceSets {
                    commonMain.dependencies {
                        implementation(project.dependencies.platform("$GROUP:akki-bom:$VERSION"))
                        implementation("$GROUP:akki-core")
                    }
                    commonTest.dependencies {
                        implementation(kotlin("test"))
                        implementation("$GROUP:akki-test")
                    }
                }
            }
            """.trimIndent()
        )
        projectDirectory.resolve("src/commonMain/kotlin/consumer").createDirectories()
            .resolve("SharedService.kt").writeText(fixture("consumer/SharedService.kt"))
        projectDirectory.resolve("src/commonTest/kotlin/consumer").createDirectories()
            .resolve("SharedServiceTest.kt").writeText(fixture("consumer/SharedServiceTest.kt"))

        val result = GradleRunner.create()
            .withProjectDir(projectDirectory.toFile())
            .withArguments("jvmTest", "--stacktrace", "--configuration-cache", "--console=plain")
            .build()

        assertEquals(TaskOutcome.SUCCESS, result.task(":jvmTest")?.outcome, result.output)
    }

    @Test
    fun `locks core version against a newer direct dependency`(@TempDir projectDirectory: Path) {
        checkVersionLock(projectDirectory, transitive = false)
    }

    @Test
    fun `locks core version on the compile classpath against a newer transitive dependency`(
        @TempDir projectDirectory: Path,
    ) {
        checkVersionLock(projectDirectory, transitive = true)
    }

    @Test
    fun `locks the jvm artifact of core on the compile classpath against a newer transitive dependency`(
        @TempDir projectDirectory: Path,
    ) {
        checkVersionLock(projectDirectory, transitive = true, artifact = "akki-core-jvm")
    }

    @Test
    fun `locks a test module version against a newer direct dependency`(@TempDir projectDirectory: Path) {
        checkVersionLock(projectDirectory, transitive = false, artifact = "akki-test-coroutines")
    }

    @Test
    fun `raises an older akki module to the plugin version`(@TempDir projectDirectory: Path) {
        val repository = publishRepository(projectDirectory)
        val olderVersion = "0.0.1"
        publish(repository, GROUP, "akki-coroutines", null, version = olderVersion)
        publish(
            repository,
            GROUP,
            "akki-test-coroutines",
            null,
            dependencies = listOf(Triple(GROUP, "akki-coroutines", olderVersion)),
            version = olderVersion,
        )

        val output = resolveAkkiModules(
            projectDirectory,
            configuration = "testRuntimeClasspath",
            dependency = """testImplementation("$GROUP:akki-test-coroutines:$olderVersion")""",
        )

        listOf("akki-core", "akki-test", "akki-coroutines", "akki-test-coroutines").forEach {
            assertContains(output, "AKKI $it=$VERSION\n")
            assertContains(output, "AKKI $it-jvm=$VERSION\n")
        }
    }

    @Test
    fun `lowers on the compile classpath every akki module that a dependency brings at a newer version`(
        @TempDir projectDirectory: Path,
    ) {
        val output = resolveNewerTransitiveAkkiModules(projectDirectory, "compileClasspath", newerVersion = "999.0.0")

        BOM_ARTIFACTS.forEach { assertContains(output, "AKKI $it=$VERSION\n") }
    }

    @Test
    fun `keeps on the runtime classpath every akki module that a dependency brings at a newer version`(
        @TempDir projectDirectory: Path,
    ) {
        val newerVersion = "999.0.0"
        val output = resolveNewerTransitiveAkkiModules(projectDirectory, "runtimeClasspath", newerVersion)

        BOM_ARTIFACTS.forEach { assertContains(output, "AKKI $it=$newerVersion\n") }
    }

    @Test
    fun `leaves the core version of a published library open to its consumers`(@TempDir projectDirectory: Path) {
        val repository = publishRepository(projectDirectory)
        val newerVersion = "999.0.0"
        publish(repository, GROUP, "akki-core", path("akki.core.jar"), version = newerVersion)
        val library = projectDirectory.resolve("library").createDirectories()
        library.resolve("settings.gradle.kts").writeText(settings("library", "../$REPOSITORY"))
        library.resolve("build.gradle.kts").writeText(
            """
            plugins {
                kotlin("jvm") version "${property("akki.kotlin.version")}"
                id("$PLUGIN_ID") version "$VERSION"
                `maven-publish`
            }

            group = "consumer"
            version = "$VERSION"

            repositories {
                mavenCentral()
                maven { url = uri("../$REPOSITORY") }
            }

            publishing {
                publications { create<MavenPublication>("library") { from(components["java"]) } }
                repositories { maven { url = uri("../$REPOSITORY") } }
            }
            """.trimIndent()
        )
        library.resolve("src/main/kotlin/consumer").createDirectories()
            .resolve("SharedService.kt").writeText(fixture("consumer/SharedService.kt"))
        GradleRunner.create()
            .withProjectDir(library.toFile())
            .withArguments("publish", "--console=plain")
            .build()
        val application = projectDirectory.resolve("application").createDirectories()
        application.resolve("settings.gradle.kts").writeText(settings("application", "../$REPOSITORY"))
        application.resolve("build.gradle.kts").writeText(
            """
            plugins {
                kotlin("jvm") version "${property("akki.kotlin.version")}"
            }

            repositories {
                mavenCentral()
                maven { url = uri("../$REPOSITORY") }
            }

            dependencies {
                implementation("consumer:library:$VERSION")
                implementation("$GROUP:akki-core:$newerVersion")
            }

            tasks.register("resolveCore") {
                val runtimeClasspath = configurations.runtimeClasspath
                doLast {
                    val akki = runtimeClasspath.get().incoming.resolutionResult.allComponents
                        .mapNotNull { it.moduleVersion }
                        .filter { it.group == "$GROUP" }
                    println("AKKI core=" + akki.single { it.name == "akki-core" }.version)
                    println("AKKI slf4j=" + akki.single { it.name == "akki-slf4j" }.version)
                }
            }
            """.trimIndent()
        )

        val output = GradleRunner.create()
            .withProjectDir(application.toFile())
            .withArguments("resolveCore", "--console=plain")
            .build()
            .output

        assertContains(output, "AKKI core=$newerVersion\n")
        assertContains(output, "AKKI slf4j=$VERSION\n")
    }

    @Test
    fun `aligns akki modules in a consumer without the plugin`(@TempDir projectDirectory: Path) {
        val repository = publishRepository(projectDirectory)
        val olderVersion = "0.0.1"
        publish(repository, GROUP, "akki-coroutines", null, version = olderVersion)
        publish(
            repository,
            GROUP,
            "akki-test-coroutines",
            null,
            dependencies = listOf(Triple(GROUP, "akki-coroutines", olderVersion)),
            version = olderVersion,
        )
        val application = projectDirectory.resolve("application").createDirectories()
        application.resolve("settings.gradle.kts").writeText(settings("application", "../$REPOSITORY"))
        application.resolve("build.gradle.kts").writeText(
            """
            plugins {
                kotlin("jvm") version "${property("akki.kotlin.version")}"
            }

            repositories {
                mavenCentral()
                maven { url = uri("../$REPOSITORY") }
            }

            dependencies {
                implementation("$GROUP:akki-slf4j:$VERSION")
                testImplementation("$GROUP:akki-test-coroutines:$olderVersion")
            }

            tasks.register("resolveAkki") {
                val classpath = configurations.testRuntimeClasspath
                doLast {
                    classpath.get().incoming.resolutionResult.allComponents
                        .mapNotNull { it.moduleVersion }
                        .filter { it.group == "$GROUP" }
                        .forEach { println("AKKI " + it.name + "=" + it.version) }
                }
            }
            """.trimIndent()
        )

        val output = GradleRunner.create()
            .withProjectDir(application.toFile())
            .withArguments("resolveAkki", "--console=plain")
            .build()
            .output

        listOf("akki-core", "akki-slf4j", "akki-coroutines", "akki-test-coroutines").forEach {
            assertContains(output, "AKKI $it=$VERSION\n")
        }
    }

    @Test
    fun `keeps a newer slf4j backend that a dependency brings on the runtime classpath`(@TempDir projectDirectory: Path) {
        val repository = publishRepository(projectDirectory)
        val newerVersion = "999.0.0"
        publish(repository, GROUP, "akki-slf4j", path("akki.slf4j.jar"), version = newerVersion)
        publish(repository, "consumer", "library", null, dependencies = listOf(Triple(GROUP, "akki-slf4j", newerVersion)))
        projectDirectory.resolve("settings.gradle.kts").writeText(settings())
        projectDirectory.resolve("build.gradle.kts").writeText(
            buildScript(consumer = Consumer.Bare) + "\n" +
                """
                dependencies {
                    implementation("consumer:library:$VERSION")
                }

                tasks.register("resolveSlf4j") {
                    doLast {
                        val slf4j = configurations.runtimeClasspath.get().resolvedConfiguration.resolvedArtifacts
                            .single { it.moduleVersion.id.group == "$GROUP" && it.name == "akki-slf4j" }
                        check(slf4j.file.isFile)
                        println("AKKI runtimeClasspath slf4j=" + slf4j.moduleVersion.id.version)
                    }
                }
                """.trimIndent()
        )

        val output = GradleRunner.create()
            .withProjectDir(projectDirectory.toFile())
            .withArguments("resolveSlf4j", "--console=plain")
            .build()
            .output

        assertContains(output, "AKKI runtimeClasspath slf4j=$newerVersion\n")
    }

    private fun checkVersionLock(projectDirectory: Path, transitive: Boolean, artifact: String = "akki-core") {
        val repository = publishRepository(projectDirectory)
        val newerVersion = "999.0.0"
        publish(repository, GROUP, artifact, path("akki.core.jar"), version = newerVersion)
        publish(
            repository,
            "consumer",
            "library",
            path("akki.slf4j.jar"),
            dependencies = listOf(Triple(GROUP, artifact, newerVersion)),
        )
        val dependency = if (transitive) "consumer:library:$VERSION" else "$GROUP:$artifact:$newerVersion"
        projectDirectory.resolve("settings.gradle.kts").writeText(settings())
        projectDirectory.resolve("build.gradle.kts").writeText(
            buildScript(consumer = Consumer.Bare) + "\n" +
                """
                dependencies {
                    implementation("$dependency")
                }

                tasks.register("resolveCore") {
                    doLast {
                        val core = configurations.compileClasspath.get().resolvedConfiguration.resolvedArtifacts
                            .single { it.moduleVersion.id.group == "$GROUP" && it.name == "akki-core-jvm" }
                        check(core.file.isFile)
                        println("AKKI compileClasspath core=" + core.moduleVersion.id.version)
                        val runtime = configurations.runtimeClasspath.get().incoming.resolutionResult.allComponents
                            .mapNotNull { it.moduleVersion }
                            .single { it.group == "$GROUP" && it.name == "$artifact" }
                        println("AKKI runtimeClasspath $artifact=" + runtime.version)
                    }
                }
                """.trimIndent()
        )
        val runner = GradleRunner.create()
            .withProjectDir(projectDirectory.toFile())
            .withArguments("resolveCore", "--console=plain")
        val result = if (transitive) runner.build() else runner.buildAndFail()
        val output = result.output
        if (transitive) {
            assertContains(output, "AKKI compileClasspath core=$VERSION\n")
            assertContains(output, "AKKI runtimeClasspath $artifact=$newerVersion\n")
        } else {
            assertContains(output, "Cannot find a version of '$GROUP:$artifact'")
            assertContains(output, "strictly $VERSION")
            assertContains(output, "$GROUP:$artifact:$newerVersion")
            assertContains(output, "akki modules must match the compiler plugin version")
        }
    }

    private fun resolveNewerTransitiveAkkiModules(
        projectDirectory: Path,
        configuration: String,
        newerVersion: String,
    ): String {
        val repository = publishRepository(projectDirectory)
        BOM_ARTIFACTS.forEach { publish(repository, GROUP, it, null, version = newerVersion) }
        publish(
            repository,
            "consumer",
            "library",
            null,
            dependencies = BOM_ARTIFACTS.map { Triple(GROUP, it, newerVersion) },
        )
        return resolveAkkiModules(
            projectDirectory,
            configuration = configuration,
            dependency = """implementation("consumer:library:$VERSION")""",
        )
    }

    private fun resolveAkkiModules(projectDirectory: Path, configuration: String, dependency: String): String {
        projectDirectory.resolve("settings.gradle.kts").writeText(settings())
        projectDirectory.resolve("build.gradle.kts").writeText(
            buildScript(consumer = Consumer.Bare) + "\n" +
                """
                dependencies {
                    $dependency
                }

                tasks.register("resolveAkki") {
                    doLast {
                        configurations.getByName("$configuration").incoming.resolutionResult.allComponents
                            .mapNotNull { it.moduleVersion }
                            .filter { it.group == "$GROUP" }
                            .forEach { println("AKKI " + it.name + "=" + it.version) }
                    }
                }
                """.trimIndent()
        )
        return GradleRunner.create()
            .withProjectDir(projectDirectory.toFile())
            .withArguments("resolveAkki", "--console=plain")
            .build()
            .output
    }

    private fun akkiProperties(projectDirectory: Path): String? =
        projectDirectory.resolve("build/resources/main/$AKKI_PROPERTIES").takeIf { it.exists() }?.readText()

    private fun jarEntry(projectDirectory: Path, name: String): String? =
        JarFile(projectDirectory.resolve("build/libs/consumer.jar").toFile()).use { jar ->
            jar.getJarEntry(name)?.let { jar.getInputStream(it).reader().readText() }
        }

    private fun build(projectDirectory: Path, consumer: Consumer = Consumer.Core, extra: String = ""): String {
        prepareConsumer(projectDirectory, consumer, extra)
        return runConsumer(projectDirectory).output
    }

    private fun prepareBootstrapConsumer(projectDirectory: Path) {
        prepareConsumer(
            projectDirectory,
            Consumer.Bootstrap,
            extra = """
                application {
                    applicationDefaultJvmArgs = listOf(
                        "-Dio.akki.loggerNameStyle=" + providers.gradleProperty("loggerNameStyle").get(),
                    )
                }
            """.trimIndent(),
        )
    }

    private fun prepareConsumer(
        projectDirectory: Path,
        consumer: Consumer,
        extra: String = "",
        pomOnly: Boolean = false,
        kotlinVersion: String = property("akki.kotlin.version"),
    ) {
        publishRepository(projectDirectory)
        projectDirectory.resolve("settings.gradle.kts").writeText(settings())
        projectDirectory.resolve("build.gradle.kts")
            .writeText(buildScript(consumer, kotlinVersion, pomOnly) + "\n" + extra)
        projectDirectory.resolve("src/main/kotlin/consumer").createDirectories()
        projectDirectory.resolve("src/main/kotlin/consumer/${consumer.source}")
            .writeText(fixture("consumer/${consumer.source}"))
        consumer.resource?.let {
            projectDirectory.resolve("src/main/resources").createDirectories().resolve(it)
                .writeText(fixture("consumer/$it"))
        }
        consumer.test?.let {
            projectDirectory.resolve("src/test/kotlin/consumer").createDirectories().resolve(it)
                .writeText(fixture("consumer/$it"))
        }
        if (consumer.modular) {
            val provides = consumer.provides?.let { "    provides io.akki.backend.LogBackend with $it;\n" } ?: ""
            projectDirectory.resolve("src/main/java").createDirectories().resolve("module-info.java")
                .writeText("module consumer {\n    requires io.akki.core;\n$provides}\n")
        }

    }

    private fun runConsumer(projectDirectory: Path, vararg arguments: String): BuildResult =
        consumerRunner(projectDirectory, *arguments).build()

    private fun consumerRunner(projectDirectory: Path, vararg arguments: String): GradleRunner =
        gradleRunner(projectDirectory, "run", *arguments)

    private fun publish(
        repository: Path,
        group: String,
        artifact: String,
        jar: Path?,
        dependencies: List<Triple<String, String, String>> = emptyList(),
        version: String = VERSION,
    ) {
        val module = repository.resolve("${group.replace('.', '/')}/$artifact/$version").createDirectories()
        jar?.let { Files.copy(it, module.resolve("$artifact-$version.jar")) }
        val declarations = dependencies.joinToString("\n") { (dependencyGroup, dependencyName, dependencyVersion) ->
            """
            |    <dependency>
            |      <groupId>$dependencyGroup</groupId>
            |      <artifactId>$dependencyName</artifactId>
            |      <version>$dependencyVersion</version>
            |    </dependency>
            """.trimMargin()
        }
        module.resolve("$artifact-$version.pom").writeText(
            """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
              <modelVersion>4.0.0</modelVersion>
              <groupId>$group</groupId>
              <artifactId>$artifact</artifactId>
              <version>$version</version>
              ${if (jar == null) "<packaging>pom</packaging>" else ""}
              <dependencies>
            $declarations
              </dependencies>
            </project>
            """.trimIndent()
        )
    }

    private fun settings(name: String = "consumer", repository: String = REPOSITORY): String =
        """
        pluginManagement {
            repositories {
                maven { url = uri("$repository") }
                mavenCentral()
            }
        }

        rootProject.name = "$name"
        """.trimIndent()

    private fun buildScript(
        consumer: Consumer,
        kotlinVersion: String = property("akki.kotlin.version"),
        pomOnly: Boolean = false,
    ): String =
        """
        plugins {
            application
            kotlin("jvm") version "$kotlinVersion"
            id("$PLUGIN_ID") version "$VERSION"
        }

        repositories {
            mavenCentral()
            maven {
                url = uri("$REPOSITORY")
                ${if (pomOnly) POM_ONLY else ""}
            }
        }

        dependencies {
        ${dependencies(consumer)}
        }


        application {
            mainClass.set("${consumer.mainClass}")
            ${if (consumer.modular) "mainModule.set(\"consumer\")" else ""}
        }

        ${if (consumer.modular) PATCH_MODULE else ""}

        ${if (consumer.test != null) "tasks.test { testLogging.showStandardStreams = true }" else ""}
        """.trimIndent()

    private fun dependencies(consumer: Consumer): String = when (consumer) {
        Consumer.Bare, Consumer.Compatibility -> emptyList()
        Consumer.Core, Consumer.Clipped ->
            listOf("""implementation("$GROUP:akki-core:$VERSION")""")
        Consumer.Bootstrap -> listOf(
            """implementation("$GROUP:akki-core:$VERSION")""",
            """testImplementation(kotlin("test"))""",
        )
        Consumer.SimpleSlf4j -> listOf(
            """runtimeOnly("org.slf4j:slf4j-simple:${property("akki.slf4j.version")}")""",
        )
        Consumer.Slf4j -> listOf(
            """implementation("$GROUP:akki-slf4j:$VERSION")""",
            """runtimeOnly("ch.qos.logback:logback-classic:${property("akki.logback.version")}")""",
        )
        Consumer.Modular, Consumer.Selected, Consumer.ModularSelected -> listOf(
            """runtimeOnly("ch.qos.logback:logback-classic:${property("akki.logback.version")}")""",
        )
        Consumer.LegacySlf4j -> listOf(
            """implementation("org.slf4j:slf4j-api:1.7.36")""",
            """runtimeOnly("ch.qos.logback:logback-classic:1.2.13")""",
        )
    }.joinToString("\n") { "    $it" }

    private fun lineOf(consumer: Consumer, marker: String): Int =
        fixture("consumer/${consumer.source}").lines().indexOfFirst { it.contains(marker) } + 1

    private fun fixture(name: String): String =
        requireNotNull(javaClass.getResource("/$name")) { "no fixture /$name" }.readText()

    private enum class Consumer(
        val source: String,
        val mainClass: String,
        val resource: String?,
        val modular: Boolean = false,
        val test: String? = null,
        val provides: String? = null,
    ) {
        Bare("BareMain.kt", "consumer.BareMainKt", null),
        Core("Main.kt", "consumer.MainKt", null),
        Slf4j("Slf4jMain.kt", "consumer.Slf4jMainKt", "logback.xml"),
        SimpleSlf4j("SimpleSlf4jMain.kt", "consumer.SimpleSlf4jMainKt", null),
        Bootstrap("BootstrapMain.kt", "consumer.BootstrapMainKt", null, test = "BootstrapTest.kt"),
        Clipped("ClippedMain.kt", "consumer.ClippedMainKt", null),
        Modular("ModularMain.kt", "consumer.ModularMainKt", "logback.xml", modular = true),
        Selected("SelectedMain.kt", "consumer.SelectedMainKt", "logback.xml"),
        ModularSelected(
            "SelectedMain.kt",
            "consumer.SelectedMainKt",
            "logback.xml",
            modular = true,
            provides = "consumer.DeclaredBackend",
        ),
        Compatibility("CompatibilityMain.kt", "consumer.CompatibilityMainKt", null),
        LegacySlf4j("LegacySlf4jMain.kt", "consumer.LegacySlf4jMainKt", null),
    }

    private companion object {
        val BOM_ARTIFACTS: List<String> = requireNotNull(System.getProperty("akki.bom.artifacts")).split(',')

        const val POM_ONLY: String = "metadataSources { mavenPom(); artifact(); ignoreGradleMetadataRedirection() }"

        const val PATCH_MODULE: String =
            "tasks.compileJava { options.compilerArgs.addAll(listOf(\"--patch-module\", \"consumer=\" + " +
                "sourceSets[\"main\"].output.asPath)) }"

        const val SLF4J_HINT: String = "Add an SLF4J 2 provider to the runtime classpath, for example logback-classic."

        const val ADD_BACKEND_HINT: String = "Add a backend such as akki-slf4j to the runtime classpath."

        const val AKKI_PROPERTIES: String = "META-INF/akki.properties"

        const val SLF4J_BACKEND: String = "io.akki.slf4j.Slf4jBackend"

        const val SYSTEM_BACKEND: String = "io.akki.system.SystemLoggerBackend"

        val SYSTEM_LOGGER: String =
            """
            akki {
                jvm {
                    backend = io.akki.gradle.AkkiBackend.SYSTEM_LOGGER
                }
            }

            application {
                applicationDefaultJvmArgs = listOf("-Duser.language=en")
            }
            """.trimIndent()
    }
}
